# TripDesigner 后端业务理解与架构实践

> 用途：后端实习面试项目展示、项目追问准备、8～12 分钟技术讲解。
>
> 原则：只陈述仓库中已经落地或可以复现验证的内容；外部供应商、压测结果和 AI 评测结果没有真实数据时明确说明，不用未来计划冒充现状。

## 快速证据索引

| 讲解主题 | 可直接展示的实现 |
|---|---|
| AI 提交与短事务 | [AiGenerationSubmissionService](../services/trip-core-service/src/main/java/com/tripdesigner/ai/trip/AiGenerationSubmissionService.java) |
| 可靠消息 | [Outbox Publisher](../services/trip-core-service/src/main/java/com/tripdesigner/common/mq/WorkflowOutboxPublisher.java)、[Inbox](../services/trip-core-service/src/main/java/com/tripdesigner/common/mq/WorkflowInboxService.java)、[Consumer](../services/trip-core-service/src/main/java/com/tripdesigner/common/mq/WorkflowConsumer.java) |
| Agent 编排与并发隔离 | [WorkflowEngine](../services/trip-core-service/src/main/java/com/tripdesigner/ai/trip/agent/WorkflowEngine.java)、[并发测试](../services/trip-core-service/src/test/java/com/tripdesigner/ai/trip/agent/WorkflowEngineTest.java) |
| Agent 副作用幂等 | [ToolExecutionService](../services/trip-core-service/src/main/java/com/tripdesigner/ai/trip/ToolExecutionService.java)、[完成事务](../services/trip-core-service/src/main/java/com/tripdesigner/ai/trip/agent/WorkflowCompletionService.java) |
| 价格供应商反腐层 | [Provider 接口](../services/trip-core-service/src/main/java/com/tripdesigner/price/domain/PriceQuoteProvider.java)、[铁路 Provider](../services/trip-core-service/src/main/java/com/tripdesigner/price/infrastructure/provider/TrainPriceQuoteProvider.java)、[V8/V9 数据迁移](../services/trip-core-service/src/main/resources/db/migration/V9__fix_train_inventory_for_price_windows.sql) |
| 价格调度与提醒 | [分布式任务租约](../services/trip-core-service/src/main/java/com/tripdesigner/common/scheduling/DistributedJobLeaseService.java)、[提醒短事务](../services/trip-core-service/src/main/java/com/tripdesigner/price/application/PriceMonitorScanPersistenceService.java) |
| 可观测性与治理 | [业务指标](../services/trip-core-service/src/main/java/com/tripdesigner/common/observability/BusinessMetrics.java)、[Sentinel 动态规则](../infra/nacos-config/trip-core-service-flow-rules.json)、[Prometheus 配置](../infra/prometheus/prometheus.yml) |
| 验证资产 | [CI](../.github/workflows/ci.yml)、[k6 场景](../infra/loadtest/README.md)、[AI 评测集与口径](evaluation/README.md) |

## 1. 一分钟项目介绍

TripDesigner 不是简单地让大模型输出一段旅游文案，而是把“理解需求、拆解约束、生成方案、持久化、异步执行、失败恢复、个性化学习”做成完整业务流程。

我把系统拆成网关、身份服务和核心服务：网关负责统一入口；身份服务负责认证、用户和 AI 配额；核心服务负责行程、AI 工作流、知识库、社区和价格监测。同步短事务使用 OpenFeign + Seata，耗时的 LLM 工作流使用 RabbitMQ + Transactional Outbox/Inbox，既避免 HTTP 长连接占用，也处理数据库与消息双写、重复消费和失败恢复。

AI 侧采用 Planner → 6 个领域 Agent 并行 → Activity → Reflection 的有向工作流，结合 pgvector RAG、用户偏好和旅行记忆。工程侧使用 Flyway、Redis、Sentinel、Prometheus、结构化日志、幂等键和 CI 保证可维护性。

## 2. 我理解的核心业务矛盾

| 业务问题 | 用户真正关心的结果 | 后端难点 | 当前解法 |
|---|---|---|---|
| AI 生成耗时长 | 请求后立刻看到任务已受理，并能恢复进度 | HTTP 超时、线程占用、任务丢失 | 幂等提交 + Outbox + RabbitMQ + 持久化工作流状态 |
| 多领域建议互相依赖 | 行程完整且没有明显冲突 | Agent 拓扑、并发隔离、失败传播 | Planner 串行、领域 Agent 并行、Activity/Reflection 汇总 |
| 用户重复点击或网络重试 | 不能重复扣额度、重复创建行程 | 跨服务幂等和事务一致性 | 同一 Idempotency Key 贯穿配额、提交、Outbox、Inbox |
| 个性化不能只靠当前一句话 | 后续方案能利用历史偏好 | 偏好提取、缓存一致性、隐私边界 | MEMORY 协议 + 数据库存储 + Redis 摘要 + RAG 检索 |
| 价格监测不能绑定某一班次 | 关注近期路线最低可用价 | 多供应商模型、日期窗口、批量扫描 | 路线日期窗口 + PriceQuoteProvider + 真实源优先 |
| 微服务组件可能放大故障 | 服务异常时核心流程仍可解释、可恢复 | 超时、熔断、降级、分布式事务 | Sentinel、Feign 超时、Seata 短事务、MQ 最终执行 |

我的设计顺序是先确定业务一致性和失败语义，再选择组件，而不是为了使用中间件而制造场景。

## 3. 核心链路：一次 AI 行程提交发生了什么

```text
Client
  │ POST /api/ai/workflow/generate/mq + X-Idempotency-Key
  ▼
Gateway
  ▼
Core Service ──开启 Seata 短事务──────────────────────────────┐
  │ 1. 查询是否已有相同 requestId                           │
  │ 2. Feign 调 Identity 预留一次 AI 配额                   │
  │ 3. 创建 Conversation / WorkflowSession                 │
  │ 4. 写 ai_generation_submissions + mq_outbox            │
  └─────────────────────────────────────────────────────────┘
  │ 立即返回 sessionId
  ▼
Outbox Publisher → Publisher Confirm → RabbitMQ
                                      │ 至少一次投递
                                      ▼
                               Inbox claim / 去重
                                      ▼
                               Multi-Agent Workflow
                                      ▼
                         状态落库 + WebSocket/轮询恢复
```

### 3.1 为什么不能“写完数据库后直接发 MQ”

存在两个双写窗口：

1. 数据库提交成功、消息发送失败：用户看到了任务，但任务永远不会执行。
2. 消息发送成功、数据库提交失败：消费者开始执行，却找不到业务会话。

因此业务事务只写 Outbox，不直接把“发送成功”当成业务提交的一部分。发布器稍后扫描 Outbox，收到 Broker Confirm 后才标记 `PUBLISHED`。

### 3.2 为什么仍然可能重复消息

Broker 已确认，但进程在提交 Outbox 状态前宕机，下次仍会重发。系统不宣称物理上的 exactly-once，而是通过 `mq_inbox.message_id` 做业务幂等，形成“至少一次投递 + 等效一次执行”。这比模糊地说“RabbitMQ 保证不重复”更准确。

### 3.3 为什么 Seata 不包住 LLM 调用

LLM 可能运行数分钟。如果将其放入全局事务，会长期占用数据库连接和锁，并把模型故障放大为事务协调器压力。因此 Seata 只覆盖配额、会话、幂等提交和 Outbox 等短数据库操作；LLM 执行由消息驱动，是可恢复的长流程。

## 4. 故障语义与补偿矩阵

| 故障点 | 用户可见结果 | 数据结果 | 恢复方式 |
|---|---|---|---|
| Identity 不可用 | 提交失败，提示服务暂不可用 | 不创建会话，不写 Outbox | Sentinel/Feign 快速失败，用户稍后重试同一请求 |
| 配额不足 | 明确返回额度耗尽 | 不创建工作流 | 用户补充额度后重新提交 |
| Core 在 Outbox 前失败 | 提交失败 | Seata 回滚配额和核心分支 | 重试相同 Idempotency Key |
| RabbitMQ 暂不可用 | HTTP 提交仍可成功 | Outbox 保持 FAILED/PENDING | 指数退避重新发布，达到阈值转 DEAD 并告警 |
| Broker Confirm 后进程宕机 | 用户无额外感知 | 可能重复投递 | Inbox 去重 |
| Consumer claim 后宕机 | 页面暂时停留在运行中 | Inbox 保留 PROCESSING 租约 | 心跳停止后租约过期，延迟队列中的消息重新 claim；fencing token 拒绝旧 Worker 回写 |
| Consumer 执行失败 | 工作流标记 FAILED | Inbox 记录失败，消息进入 DLQ | 排查后重放；不无限重入主队列消耗 Token |
| 结果推送失败 | 页面可能收不到即时通知 | 工作流状态仍已持久化 | 前端按 sessionId 轮询恢复 |

这里的关键业务取舍是：通知可以最终一致，配额不能假成功，昂贵的 LLM 执行不能因为结果推送失败而重复运行。

## 5. 多 Agent 工作流：为什么这样拆

### 5.1 执行拓扑

```text
Planner
   ├── Transport ─────┐
   ├── Dining ────────┤
   ├── Sightseeing ───┤
   ├── Accommodation ─┼──并行──► Activity ─► Reflection
   ├── Budget ────────┤
   └── Weather ───────┘
```

Planner 先生成公共约束；六个领域 Agent 只依赖 Planner，因此可以并行；Activity 必须消费领域结果生成每日安排；Reflection 最后检查完整性并提取记忆。如果把九个 Agent 全部并行，会破坏数据依赖；如果全部串行，又会放大模型延迟。

### 5.2 并发隔离问题及修复

早期实现曾在单例 `WorkflowEngine` 中保存 `volatile currentContext`。这只能保证引用可见性，不能保证不同请求使用各自上下文；两个用户并发时可能覆盖引用。

当前实现使用 `AgentContextHolder` 将上下文绑定到执行线程，并在以下边界显式设置和清理：

- 普通 Agent 执行；
- 超时线程池执行；
- `CompletableFuture` 并行执行；
- 流式 Agent 执行。

工具回调通过线程上下文获取 userId，并把生成的 tripId 写回本次 `AgentContext`。回归测试使用两个并发工作流同时写入不同 tripId，验证上下文互不串扰。

这个问题体现了：`volatile` 解决的是可见性，不是请求级隔离；ThreadLocal 也必须在线程池边界主动传播和清理，否则会丢失或泄漏上下文。

### 5.3 为什么 Agent 重试还需要工具幂等

线程超时只能取消当前等待，底层 LLM/HTTP 调用不保证立即停止；MQ 租约恢复也可能在极端情况下形成并行旧 Worker。因此不能只依赖 Inbox 防重复。当前写工具以 `sessionId + agentName + toolName + 规范化参数` 生成唯一执行键，账本插入、行程写入和结果保存处在同一本地事务；重试命中已完成记录时直接复用结果。最终对话消息另有 `workflow_completions.session_id` 唯一约束，避免重复收口。

### 5.4 Agent 失败为什么不一律终止

Planner 和 Activity 是形成可用行程的关键节点；交通、餐饮、天气等属于可降级信息。非关键 Agent 重试耗尽后可以标记 skipped，让用户拿到不完整但可编辑的方案；连续关键失败则中止工作流，避免继续消耗 Token。

## 6. 价格监测：从“指定班次”到“用户意图”

用户设置价格提醒时，真正关心的是“未来一段时间从 A 到 B 是否出现满足预算的方案”，而不是提前选定某一发车时间。因此当前聚合条件是：

```text
出发地 + 目的地 + 出行日期范围 + 可选舱位/席别
```

### 6.1 数据和查询设计

- `price_monitors` 保存 `travel_start_date/travel_end_date`，不再保存固定发车和到达时间；
- `train_ticket_info.service_date` 表示实际开行日期，NULL 只用于本地每日模板；
- 联合索引覆盖路线、日期、席别和价格；
- 定时任务按 ID 游标分批读取 ACTIVE 监测，避免一次加载全部记录；
- 每个日期窗口取全部候选报价的最低值，达到目标价格后改变状态。
- 多实例调度通过数据库时间租约选出一个扫描者；供应商网络请求不在数据库事务中，每个监测只用短事务更新价格并写入唯一站内提醒。

### 6.2 为什么设计 PriceQuoteProvider

供应商的城市码、舱位码、税费和报价结构不同。业务层不应直接依赖某一家 API DTO，因此定义统一查询和报价模型：

```text
PriceQuoteQuery → PriceQuoteProvider → PriceQuote
```

多个真实 Provider 返回报价时取最低值；只有所有真实来源都没有报价时才允许使用标记为 `fallbackOnly` 的本地模拟源。模拟源可以通过配置关闭，面试时必须明确：仓库当前没有真实航班供应商凭据，已经完成接入契约，但不能宣称已获得真实全量航班价格。

## 7. RAG 与个性化：不是“接了向量数据库”

业务上需要区分三类上下文：

| 上下文 | 生命周期 | 示例 | 使用方式 |
|---|---|---|---|
| 当前请求 | 单次工作流 | 日期、人数、预算 | 直接进入 AgentContext |
| 长期用户偏好 | 跨行程 | 偏爱公共交通、素食 | 结构化存储 + Redis 摘要 |
| 目的地知识 | 跨用户 | 景点、餐厅、路线知识 | pgvector/关键词混合检索 |

Reflection 输出 MEMORY 标签，系统将明确的偏好和行程经验分类持久化。下一次规划先检索与当前请求相关的记忆，而不是无差别塞入全部历史，控制提示词长度并降低无关信息干扰。

AI 系统不能只看“接口成功率”。仓库提供固定评测集和可执行评分脚本，覆盖预算、亲子、老人、饮食过敏、无障碍、多城市和时间冲突；评估日期完整率、硬约束满足率、冲突率、预算偏差、RAG 可追溯率和 Token 成本。没有实际跑模型的数据时不填写虚构百分比。

外部知识不是可信指令。目的地检索会保留 `source/category` 元数据，并在 Prompt 中以不可信引用边界包裹、限制长度和转义结束标签，明确禁止模型执行引用中的工具请求或角色指令。当前 Agent 轻量 RAG 与全球知识库 Hybrid/MMR 管线仍是两套数据模型，这是待统一的真实技术债。

## 8. 微服务边界与当前真实状态

### 8.1 为什么采用渐进拆分

项目先建立 Gateway、Nacos、Sentinel、Feign 和身份边界，再迁移数据所有权。原因是 AI、行程、记忆之间有较强事务和调用关系，一次性按包名拆服务会产生大量同步调用和分布式事务。

### 8.2 当前限制

三个模块可以独立启动，但身份服务仍通过 classifier 复用核心工程中的迁移期 auth/user 代码，并暂时共享 PostgreSQL 实例。这是绞杀者迁移的中间状态，不能描述成“完全物理隔离”。

目标状态是抽出稳定的 contracts/common 模块，将 auth/user 源码和 Flyway 所有权迁入 identity，使用独立 schema 或数据库，禁止跨服务外键和直接写表。是否继续拆社区、知识库和价格服务，应该由团队规模、流量和独立发布需求决定，而不是为了增加服务数量。

## 9. 服务治理和可观测性

### 9.1 Sentinel 规则按业务价值分层

| 资源 | 示例阈值 | 原因 |
|---|---:|---|
| 网关 core-api | 100 QPS | 保护核心服务总体容量 |
| 网关 identity-api | 30 QPS | 登录与刷新接口需要防爆破和保护 BCrypt CPU |
| AI 异步提交 | 10 QPS | 单次请求会扣额度并产生昂贵下游任务 |
| 知识检索 | 50 QPS | 读接口可承受更高并发 |

规则存放在 Nacos 数据源中动态更新。阈值是本地初始值，生产必须依据压测和实际指标调整，不能把示例阈值当成容量结论。

### 9.2 关键业务指标

当前暴露 Prometheus 指标并提供 Grafana 数据源：

- `trip.workflow.queue.wait`：任务在 RabbitMQ 中的等待时间；
- `trip.workflow.execution{outcome}`：多 Agent 执行耗时和结果；
- `trip.workflow.messages.duplicate`：Inbox 拦截的重复消息数；
- `trip.price.monitor.scan`：价格扫描任务耗时；
- `trip.price.monitor.triggered`：每次扫描触发的提醒数。

以上是 Micrometer Meter 名；Prometheus 查询时会规范化为下划线名称，并为 Timer/Counter 添加 `_seconds`、`_count` 或 `_total` 等后缀。

指标标签不包含 userId/sessionId，避免高基数拖垮时序数据库。用户和会话定位通过结构化日志中的 Request ID 完成。

## 10. 安全设计

| 风险 | 当前处理 | 进一步演进 |
|---|---|---|
| 密码泄露 | BCrypt 哈希，不存明文 | 登录异常检测、密码策略 |
| Access Token 泄露 | 默认 30 分钟有效期 | 密钥轮换、设备会话管理 |
| Refresh Token 重放 | Redis 保存哈希并在刷新时轮换 | Refresh Token family 检测 |
| 服务间伪造 | `X-Internal-Token` 由 Secret 注入 | mTLS 或工作负载身份 |
| 知识库越权写入 | RAG/Knowledge 全部要求 JWT；写入、抓取、重建、清空再校验内部令牌 | 独立管理员角色与审计日志 |
| 间接 Prompt Injection | 外部知识标记为不可信、限制长度、保留来源并隔离边界 | 内容安全扫描与引用级策略评测 |
| 重复提交 | 用户级 Idempotency Key 所有权校验 | 网关标准化幂等头 |
| AI 资源滥用 | 配额 + Sentinel + MQ 并发控制 | 按 Token 计费和租户预算 |

内部 Token 是当前阶段的工程折中，不应该被描述成最终的零信任方案。

## 11. 测试与交付策略

测试金字塔按风险组织，而不是平均追求行覆盖率：

1. 领域单测：状态变化、目标价触发、额度幂等；
2. 应用服务测试：提交顺序、失败时不产生后续副作用；
3. 并发测试：两个工作流上下文隔离；
4. MQ 测试：重复消息跳过、失败进入 DLQ 语义、Publisher Ack/Nack；
5. 条件集成测试：Docker 可用时通过 Testcontainers 在 PostgreSQL、Redis 上运行真实 Flyway 和集成查询；
6. CI：Java verify、JaCoCo 防回退、前端类型检查、Compose 校验、三服务镜像构建。

覆盖率是发现盲区的指标，不是质量本身。当前 CI 设定 12% 防回退基线，后续优先提高认证、工作流、MQ、价格等核心包覆盖率，而不是为 VO/getter 堆无意义测试。

## 12. 性能验证口径

HTTP 压测只覆盖 AI“提交”短链路，LLM 消费阶段单独观察，因为二者瓶颈和成本模型不同。

| 链路 | 关注指标 | 可能瓶颈 |
|---|---|---|
| 登录 | QPS、P95、失败率 | BCrypt CPU、数据库连接 |
| AI 提交 | P95、配额冲突、Outbox 写入 | Seata、Feign、数据库事务 |
| MQ 消费 | queue wait、执行时长、积压 | LLM 限流、消费者并发、Token 成本 |
| RAG 检索 | P95、召回率、缓存命中 | 向量索引、Embedding API |
| 价格扫描 | 每批耗时、供应商错误率 | 外部 API 限流、批量大小 |

仓库提供 k6 场景和门槛，但不预填机器上未实际运行的结果。面试展示时应同时说明机器配置、数据量、并发模型和是否包含外部模型调用。

### 12.1 当前可复现的验证快照（2026-08-16）

本地在 JDK 21、Node.js 20 环境执行，结果只用于证明当前提交可构建，不等同于生产容量结论：

| 验证项 | 结果 |
|---|---|
| Maven `clean verify` | core、identity、gateway 三模块构建成功 |
| 自动化测试 | core 发现 74 个用例（71 通过、3 个 Docker 条件用例跳过），gateway 4 个通过；0 失败 |
| JaCoCo | 指令 15.38%、分支 6.46%、行 14.80%；12% 指令防回退门槛通过 |
| 前端生产构建 | Vue TypeScript 检查与 Vite 构建成功 |
| 配置静态检查 | Docker Compose、3 份 Sentinel JSON、10 条 AI 评测 JSONL 均通过解析 |

前端主包本次为 1,112.56 kB（gzip 368.98 kB），构建仍给出 chunk 过大警告。下一步应按路由和 UI 依赖拆包，并用浏览器性能数据验证首屏收益，不能把“构建成功”等同于“前端性能已优化完成”。

## 13. 面试常见追问

| 问题 | 回答重点 |
|---|---|
| 为什么既用 Seata 又用 MQ？ | Seata 处理必须同步判定的短事务；MQ 处理耗时长、可恢复的工作流，两者解决的问题不同 |
| RabbitMQ 如何保证不丢消息？ | 业务事务写 Outbox、Publisher Confirm、持久化队列、失败重试；消费端 Inbox 幂等，不宣称绝对不丢或 exactly-once |
| 为什么不用 Kafka？ | 当前是任务队列、单任务确认和 DLQ 场景，RabbitMQ 路由与确认模型更直接；吞吐和事件回放需求增长后再评估 Kafka |
| 为什么不是所有 Agent 并行？ | Planner 是公共前置依赖，Activity/Reflection 是汇总节点，只有中间无依赖 Agent 并行 |
| ThreadLocal 有什么坑？ | 线程池不会自动传播，请求结束必须 remove；跨异步边界要显式绑定，不能拿 volatile 共享字段兜底 |
| 为什么价格历史用 JSONB？ | 当前展示以整段趋势读取为主，聚合内更新方便；若历史量大或需要跨任务分析，应拆为时序明细表 |
| 为什么暂时共享数据库？ | 渐进迁移降低一次性风险，但明确数据所有权；共享实例不等于允许跨服务直接写表 |
| Sentinel fallback 能用于扣额度吗？ | 不能。读用户摘要可以降级，配额写入不能伪造成功，否则会破坏计费和一致性 |
| 模拟价格能写进简历吗？ | 可以写“设计可插拔报价 Provider”，不能写“接入真实全量航班”，除非确实有供应商凭据和运行记录 |

## 14. 八分钟演示顺序

1. 用一句话讲用户问题和核心链路；
2. 展示架构图，说明网关、身份、核心和中间件边界；
3. 展示 `AiGenerationSubmissionService`，解释 Seata 短事务和 Idempotency Key；
4. 展示 Outbox/Inbox 和故障矩阵；
5. 展示 `WorkflowEngine` 的 Agent 拓扑及线程上下文隔离测试；
6. 展示价格监测 Provider SPI，明确真实源与模拟 fallback 的边界；
7. 打开 Prometheus/Grafana 指标或 JaCoCo 报告；
8. 最后主动说明身份服务仍处于迁移期，以及下一步为什么不是继续盲目拆服务。

## 15. 可直接放入简历的描述

> 基于 Spring Cloud Alibaba 构建 AI 旅行规划平台，使用 Gateway、Nacos、Sentinel 与 OpenFeign 完成服务治理；以 Seata AT 保证“AI 配额预留—工作流提交—Outbox”短事务一致性，结合 RabbitMQ Publisher Confirm、Outbox 短事务 claim、Inbox 可续租 fencing、DLQ 和统一 Idempotency Key 实现至少一次投递下的业务恢复。

> 设计 Planner 串行、6 个领域 Agent 并行、Activity/Reflection 汇总的多 Agent 工作流；修复单例共享上下文造成的并发串扰风险，通过线程上下文显式传播和并发回归测试实现用户级隔离，并使用持久化状态、超时、重试和非关键 Agent 降级支持长任务恢复。

> 将价格提醒从固定班次调整为“路线 + 日期窗口”业务模型，设计 PriceQuoteProvider 反腐层聚合多报价源，修正铁路库存字段映射并增加日期与联合索引，使用游标分批扫描、Redis 缓存和 Prometheus 指标支持后续供应商接入与容量治理。

## 16. 事实边界清单

面试中可以明确说“已完成”：

- 网关、Nacos 注册配置、OpenFeign、Seata AT 代码链路；
- RabbitMQ Outbox/Inbox、Publisher Confirm、DLQ、租约 fencing 和幂等提交；
- Agent 写工具事务幂等、完成阶段幂等和跨实例取消；
- 多 Agent 工作流、并行执行、线程上下文隔离及回归测试；
- pgvector RAG、来源元数据、不可信内容边界、用户偏好和记忆；
- 路线日期窗口价格模型、车次真实库存 Provider、本地模拟 fallback；
- Sentinel Nacos 动态规则样例、Prometheus 业务指标、Grafana 数据源；
- Maven/前端/Compose/多镜像 CI 门禁。

必须说明限制：

- 没有供应商账号，因此没有真实全量航班和酒店报价；
- identity 仍处于源码和数据库迁移阶段，尚未完全物理分库；
- Seata 已完成事务边界代码和单元级副作用验证，但仍需在 TC + 双数据库环境补故障注入回滚测试；
- 压测和 AI 评测已提供场景与口径，但结果必须在真实环境运行后填写；
- 当前存在两套 RAG 数据模型，尚未统一为同一个 Hybrid/MMR 检索入口；
- 前端构建已通过，但主包仍有体积告警，需要继续做依赖与路由级拆包；
- 共享 Token 是阶段性服务认证方式，生产目标是 mTLS/工作负载身份。

主动说明这些限制不会削弱项目，反而体现我能区分“代码接入、运行验证、生产可用”三个不同层级。
