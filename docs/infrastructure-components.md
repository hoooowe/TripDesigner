# TripDesigner 基础设施组件与可靠性机制说明

本文说明项目中 Outbox、Inbox、JaCoCo 等组件或设计模式解决的问题、运行方式和职责边界。重点不是罗列技术名词，而是解释它们为什么存在，以及一次 AI 行程生成如何把这些机制串联起来。

## 1. 快速索引

| 组件或机制 | 主要作用 | 解决的问题 | 是否参与运行时请求 |
|---|---|---|---|
| API Gateway | 统一入口、路由、请求 ID | 客户端不感知服务地址 | 是 |
| Nacos | 服务注册发现、配置中心 | 实例定位、动态配置 | 是 |
| OpenFeign | 声明式服务调用 | core 调用 identity 契约 | 是 |
| Sentinel | 流控、熔断、降级 | 防止流量或慢调用击穿服务 | 是 |
| Seata AT | 跨服务短事务协调 | 配额扣减与工作流提交的一致性 | 是 |
| Transactional Outbox | 数据库事务内记录待发事件 | 数据库与 MQ 双写一致性 | 是 |
| Consumer Inbox | 消费去重、处理租约 | RabbitMQ 重复投递和 Worker 宕机恢复 | 是 |
| RabbitMQ | 长任务异步执行、削峰 | 避免 HTTP 长时间等待 | 是 |
| DLQ | 保存消费失败消息 | 隔离故障、支持排查和重放 | 是 |
| Redis | 缓存、Refresh Token、结果扇出 | 降低查询成本、跨实例通知 | 是 |
| Bucket4j | core 实例内令牌桶限流 | 第二层接口保护 | 是 |
| Flyway | 数据库版本迁移 | 结构可追踪、环境一致 | 启动阶段 |
| Prometheus / Grafana | 指标采集与展示 | 发现积压、慢调用和业务异常 | 观测侧 |
| JaCoCo | Java 测试覆盖率统计和门禁 | 防止测试覆盖持续退化 | 否，仅构建测试阶段 |

需要特别区分：Outbox、Inbox 是可靠消息设计模式，不是独立中间件；JaCoCo 是构建期质量工具，不参与线上业务请求。

## 2. AI 异步生成总链路

```text
Client
  │ POST /api/ai/workflow/generate/mq + X-Idempotency-Key
  ▼
Gateway
  ▼
Core Service ── Seata 短事务 ─────────────────────────────┐
  │ 1. Identity Service 预留 AI 配额                     │
  │ 2. 创建 Conversation / WorkflowSession              │
  │ 3. 写幂等提交记录                                     │
  │ 4. 写 mq_outbox                                      │
  └──────────────────────────────────────────────────────┘
  │ 立即返回 sessionId
  ▼
Outbox Publisher
  │ 短事务 claim + claim_token
  │ 事务外发送并等待 Publisher Confirm
  ▼
RabbitMQ
  ▼
Consumer Inbox
  │ claim + lease + heartbeat + fencing token
  ▼
Multi-Agent Workflow
  │ 工具幂等账本 + 完成幂等
  ▼
数据库状态 + RabbitMQ 结果事件
  ▼
Redis Pub/Sub → 各 core 实例 → WebSocket
  └──────────── 数据库轮询作为最终恢复通道
```

这条链路的核心原则是：短事务负责一致提交，消息负责长任务执行，幂等负责重复到达时结果不重复。

## 3. Transactional Outbox

### 3.1 为什么需要 Outbox

如果业务代码先提交数据库，再直接发送 RabbitMQ，会出现两个不一致窗口：

1. 数据库提交成功、消息发送失败：用户得到任务 ID，但任务永远不执行；
2. 消息发送成功、数据库事务回滚：消费者收到任务，却找不到对应业务数据。

Outbox 的处理方式是在同一个数据库事务中同时写业务数据和一条待发布事件。只要事务提交，任务信息就一定保存在数据库中；RabbitMQ 暂时不可用时，发布器以后还能继续发送。

项目实现：

- [WorkflowOutboxService](../services/trip-core-service/src/main/java/com/tripdesigner/common/mq/WorkflowOutboxService.java)：在提交事务中写入事件；
- [WorkflowOutboxClaimService](../services/trip-core-service/src/main/java/com/tripdesigner/common/mq/WorkflowOutboxClaimService.java)：短事务抢占待发送事件；
- [WorkflowOutboxPublisher](../services/trip-core-service/src/main/java/com/tripdesigner/common/mq/WorkflowOutboxPublisher.java)：事务提交后执行 RabbitMQ 网络发送。

### 3.2 状态变化

```text
PENDING ──claim──► SENDING ──Confirm ACK──► PUBLISHED
                       │
                       └──发送失败──► FAILED ──退避重试──► SENDING
                                           │
                                           └──超过上限──► DEAD
```

发布器使用 `FOR UPDATE SKIP LOCKED`，多个实例可以并行领取不同事件。数据库事务只负责领取，不在持有行锁时等待 RabbitMQ 网络响应。

### 3.3 claim token 的作用

事件被领取时会生成 `claim_token`。如果 Publisher A 超时后事件被 Publisher B 重新领取，A 即使稍后才收到 Broker 响应，也不能覆盖 B 的状态。

这类 token 也称 fencing token，作用是拒绝陈旧执行者的晚到写入。

### 3.4 Outbox 不能保证什么

RabbitMQ 已确认后，进程可能在更新 Outbox 为 `PUBLISHED` 前宕机。下次扫描仍会再次发送，因此 Outbox 提供的是可靠的至少一次投递，不是物理上的 exactly-once。重复执行问题必须由 Inbox 和业务幂等共同处理。

## 4. Consumer Inbox

### 4.1 为什么需要 Inbox

RabbitMQ 的消息确认模型允许消息重新投递，例如：

- Consumer 执行完成，但 ACK 前连接中断；
- Outbox 在 Broker Confirm 后、更新数据库前宕机；
- 运维人员从 DLQ 重放消息。

如果没有 Inbox，同一条 AI 任务可能重复调用模型、重复扣除资源或重复创建行程。

项目实现见 [WorkflowInboxService](../services/trip-core-service/src/main/java/com/tripdesigner/common/mq/WorkflowInboxService.java) 和 [WorkflowConsumer](../services/trip-core-service/src/main/java/com/tripdesigner/common/mq/WorkflowConsumer.java)。

### 4.2 消费状态

| 状态 | 含义 | 再次收到相同 messageId 时的行为 |
|---|---|---|
| `PROCESSING` | 某个 Worker 正在执行 | 租约有效时进入延迟队列 |
| `COMPLETED` | 已成功执行 | 直接确认，不再调用工作流 |
| `FAILED` | 执行失败 | 在最大次数内允许重新领取 |

### 4.3 lease、heartbeat 与 fencing

只记录 `PROCESSING` 会产生永久卡死：Worker claim 后宕机，没有人能把状态改回来。因此项目增加了处理租约：

- `processing_deadline`：当前处理权的到期时间；
- heartbeat：Worker 执行长任务时定期续租；
- `claim_token`：每次领取生成新的处理权标识；
- token 条件更新：只有当前持有者能完成、失败或续租。

Worker 宕机后心跳停止，租约到期，其他 Worker 可以接管。旧 Worker 即使恢复，也无法使用旧 token 覆盖新 Worker 的结果。

### 4.4 BUSY、失败和取消的区别

- 相同消息正在处理中：发送到 30 秒 TTL 延迟队列，避免立即忙等重入；
- 真正执行失败：标记 Inbox `FAILED`，拒绝消息并进入 DLQ；
- 用户主动取消：工作流状态为 `CANCELLED`，Inbox 正常完成并发布取消结果，不进入故障 DLQ。

## 5. 多层幂等

Inbox 只能防止同一消息重复消费，不能覆盖所有副作用，因此项目使用多层幂等：

| 层级 | 唯一依据 | 防止的重复 |
|---|---|---|
| HTTP 提交 | 用户 + `X-Idempotency-Key` | 重复扣额度、重复创建会话和 Outbox |
| AI 配额 | reservationId | Feign/Seata 重试时重复扣额度 |
| MQ 消费 | messageId | 相同任务消息重复执行 |
| Agent 工具 | sessionId + agentName + toolName + 参数哈希 | 超时或 Agent 重试造成重复写业务数据 |
| 工作流完成 | sessionId | 重复写最终对话消息和完成状态 |

Agent 工具账本见 [ToolExecutionService](../services/trip-core-service/src/main/java/com/tripdesigner/ai/trip/ToolExecutionService.java)。账本插入、业务写入和结果保存处于同一本地事务，业务失败时一起回滚。

## 6. RabbitMQ、Publisher Confirm 与 DLQ

RabbitMQ 在项目中负责将耗时的 LLM 工作流与 HTTP 提交解耦。

### Publisher Confirm

Publisher Confirm 表示 Broker 是否接收了消息。项目同时启用 mandatory/return 检查，避免消息成功发送到交换机但没有任何队列可路由。

Confirm 只证明 Broker 接收，不证明 Consumer 已完成业务，因此 Outbox 状态和工作流状态不能混为一谈。

### DLQ

DLQ（Dead Letter Queue）保存明确拒绝且不重新进入主队列的失败消息。它的价值是：

- 避免失败任务无限循环并持续消耗模型 Token；
- 保留故障现场供排查；
- 修复原因后可以人工或通过运维程序重放。

DLQ 不是自动补偿业务的万能机制，重放前仍要依赖 Inbox 和工具账本保证幂等。

## 7. Seata 与 MQ 为什么同时存在

Seata 和 RabbitMQ 解决的是不同问题：

| 方案 | 适合场景 | 本项目用途 |
|---|---|---|
| Seata AT | 必须同步判断成功或失败的短事务 | identity 配额预留 + core 会话、提交记录和 Outbox |
| RabbitMQ | 耗时、可异步、可恢复的长流程 | 多 Agent 和 LLM 执行 |

LLM 可能执行数分钟，不能放在 Seata 全局事务中，否则会长期占用数据库连接和锁。项目只让 Seata 覆盖短数据库操作，随后由 MQ 驱动长任务。

## 8. JaCoCo

### 8.1 JaCoCo 的作用

JaCoCo 是 Java Code Coverage 工具，在运行测试时记录哪些字节码指令、分支和代码行被执行。它主要提供：

1. 覆盖率报告：帮助发现长期没有测试的代码区域；
2. 构建门禁：覆盖率低于阈值时让 Maven `verify` 失败；
3. 防回退：避免新增代码导致整体测试覆盖持续下降。

项目配置见 [trip-core-service/pom.xml](../services/trip-core-service/pom.xml)，当前设置 12% 指令覆盖率门槛。

### 8.2 Maven 生命周期

```text
prepare-agent → test → report → check
```

- `prepare-agent`：给测试 JVM 加载 JaCoCo Agent；
- `test`：执行 JUnit 测试并产生覆盖数据；
- `report`：生成 HTML/CSV/XML 报告；
- `check`：按配置阈值决定构建是否通过。

执行命令：

```bash
./mvnw -B -ntp clean verify
```

报告位置：

```text
services/trip-core-service/target/site/jacoco/index.html
```

### 8.3 三类常见指标

| 指标 | 含义 | 注意点 |
|---|---|---|
| Instruction Coverage | JVM 字节码指令覆盖比例 | JaCoCo 门禁常用指标 |
| Branch Coverage | if/switch 等分支覆盖比例 | 更容易发现只测成功路径的问题 |
| Line Coverage | 被执行源码行比例 | 直观，但不能单独代表测试质量 |

覆盖率高不等于业务正确。只有断言了正确结果、异常语义和并发边界的测试才有价值。项目优先测试额度幂等、消息恢复、工作流隔离、价格触发和权限，而不是为 getter 或简单 VO 堆覆盖率。

## 9. Flyway

Flyway 按版本执行数据库迁移，使本地、测试和生产环境使用同一套结构演进历史。

项目迁移位于：

```text
services/trip-core-service/src/main/resources/db/migration/
```

核心规则：已经在任何数据库执行过的迁移文件不能修改。Flyway 会保存脚本 checksum，修改旧文件会触发 `Migration checksum mismatch` 并拒绝启动。正确方式是新增更高版本迁移；只有确认数据库结构和本地脚本完全一致时才能执行 repair。

V10～V13 分别补充了消息租约恢复、工具幂等、任务租约、价格提醒和工作流完成 fencing。

## 10. Nacos、OpenFeign 与 Sentinel

### Nacos

- 注册中心：服务实例启动后注册，Gateway 和 Feign 通过服务名发现实例；
- 配置中心：保存可动态调整的 Sentinel 规则和服务配置；
- local profile 使用固定地址和本地配置，允许不启动完整治理组件进行开发。

### OpenFeign

core-service 使用 OpenFeign 调用 identity-service 的用户和 AI 配额契约。Feign 负责声明式 HTTP 调用，不负责业务一致性；配额一致性仍由幂等 reservation 和 Seata 保证。

### Sentinel

Sentinel 提供入口流控和慢调用熔断。读用户摘要失败可以降级为空摘要，但配额预留不能返回“假成功”，否则会破坏计费语义。

Sentinel 的阈值只是保护起点，生产值需要根据压测、P95、错误率和下游成本调整。

## 11. Redis 与 Bucket4j

Redis 在项目中承担多个明确职责：

- 缓存行程、偏好、天气和 RAG 检索结果；
- 保存 Refresh Token 哈希，支持轮换和吊销；
- 在 cloud/prod 模式通过 Pub/Sub 将工作流结果广播到所有 core 实例。

当前 Bucket4j 令牌桶存储在 core 实例内存中，只提供单实例第二层保护；多实例入口总量由 Gateway Sentinel 补充。不能把当前 Bucket4j 描述为 Redis 分布式限流。

Redis Pub/Sub 是即时通知通道，不保存离线消息。用户错过 WebSocket 推送时，仍应通过数据库工作流状态轮询恢复结果。

## 12. Prometheus 与 Grafana

Micrometer 将 JVM、HTTP 和业务指标暴露给 Prometheus，Grafana 用于展示。项目关注的业务指标包括：

- 工作流队列等待时间；
- 工作流执行耗时及 completed/failed/cancelled 结果；
- Inbox 拦截的重复消息数；
- 价格扫描耗时和触发提醒数量。

指标标签不使用 userId 或 sessionId，避免产生高基数时序。具体用户问题通过 Request ID 和结构化日志定位。

## 13. 常见面试追问

### Outbox 为什么还需要 Inbox？

Outbox 防止事件丢失，但 Broker Confirm 与数据库状态更新之间仍可能产生重复发送；Inbox 负责消费侧去重和恢复。

### Inbox 记录 PROCESSING 不就够了吗？

不够。Worker claim 后可能宕机，永久 `PROCESSING` 会让任务永远无法恢复，所以还需要 lease、heartbeat 和 fencing token。

### 为什么不宣称 exactly-once？

网络、Broker 确认和数据库提交之间始终存在故障窗口。系统采用至少一次投递，并通过多层业务幂等获得等效一次的业务结果。

### JaCoCo 达标是否说明项目测试充分？

不说明。覆盖率只能证明代码在测试中被执行过，不能证明断言有效，也不能替代并发、故障注入、真实数据库和端到端测试。

### Seata 能不能替代 Outbox？

不能直接替代。Seata 适合同步短事务；Outbox 把已提交业务事实可靠转换为异步事件，避免把 RabbitMQ 和长耗时 LLM 放进数据库事务。

## 14. 当前能力边界

- 消息链路提供至少一次投递和业务幂等，不承诺物理 exactly-once；
- 协作式取消不能保证已经发出的 LLM HTTP 请求立即停止；
- Redis Pub/Sub 可能丢失离线通知，数据库轮询才是最终恢复通道；
- Bucket4j 当前不是跨实例分布式限流；
- JaCoCo 只覆盖 Java 测试，不能替代前端 E2E、真实模型评测或生产压测；
- Seata 仍需要在 TC + 独立数据库环境补充故障注入验证。
