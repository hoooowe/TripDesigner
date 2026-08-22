# TripDesigner 简历项目面试拷打指南

> 适用场景：后端实习、Java 后端、AI 应用工程、微服务方向面试。
>
> 使用原则：不要背组件名。每个问题都按照“业务目标 → 核心矛盾 → 方案选择 → 收益 → 边界”回答。

## 1. 面试前先统一事实口径

简历描述必须与当前代码一致，否则面试官顺着数字或组件追问，很容易暴露表述不严谨。

| 原描述 | 当前实现 | 建议口径 |
|---|---|---|
| 8-Agent | 实际为 9 个 Agent | Planner + 6 个领域 Agent + Activity + Reflection，共 9 个 |
| WebSocket 流式推送全部进度 | SSE 负责逐事件/逐内容流式输出；MQ 链路完成结果使用 WebSocket，轮询兜底 | 区分 SSE、WebSocket 和轮询的职责 |
| 线性退避重试 + 超时熔断 | Agent 最多 3 次执行机会，失败间隔 1 秒、2 秒；单 Agent 默认超时 300 秒；工作流有连续失败阈值 | 说“超时控制 + 线性退避 + 工作流级失败阈值”，不要把它描述成完整 OPEN/HALF_OPEN 熔断器 |
| 向量数据库 | PostgreSQL 16 + pgvector | 说明为什么没有一开始引入 Milvus/Elasticsearch 等独立集群 |
| 反馈循环自动学习用户偏好 | Reflection 从请求和生成复盘中抽取 AI 推断偏好，并持久化、向量化 | 不要等同于已经完成真实用户行为反馈学习或在线模型训练 |
| 效率显著提升 | 已实现 6 个领域 Agent 并行，但仓库没有伪造生产耗时数据 | 用延迟公式和实测方法说明，不报没有证据的百分比 |

### 1.1 推荐的简历项目描述

**智能旅行规划平台**

- 设计 9-Agent 有向协作工作流，采用“Planner 串行 → 交通/住宿/餐饮/景点/预算/天气 6 个领域 Agent 并行 → Activity/Reflection 汇总”的拓扑，将复杂旅行规划拆分为可编排、可观测、可降级的步骤。
- 设计用户记忆闭环：Reflection 通过 MEMORY 协议抽取 AI 推断偏好和旅行经验，分类持久化并同步索引至 pgvector；后续规划按用户和当前需求检索 Top-K 相关记忆，同时使用 Redis 缓存结构化摘要，支持跨会话个性化。
- 使用幂等提交、Transactional Outbox、RabbitMQ Publisher Confirm、Consumer Inbox、租约 fencing 与 DLQ 构建可靠异步工作流；通过 SSE 展示 Agent 级流式进度，通过 WebSocket/Redis Pub/Sub 推送异步完成结果，并以数据库状态轮询兜底。
- 为 LLM 调用增加单 Agent 超时、线性退避重试、非关键 Agent 跳过和工作流连续失败阈值；将 Planner/Activity 等关键节点与可降级领域建议区分，避免单点模型抖动导致整条行程不可用。
- 基于 PostgreSQL pgvector 构建用户记忆和目的地知识 RAG，使用 metadata 做用户/文档类型隔离，结合 Top-K、相似度阈值、Redis 检索缓存及不可信知识边界，降低无关上下文、重复检索和间接 Prompt Injection 风险。

如果简历空间有限，优先保留前三条。第四、第五条适合针对 AI 应用或中间件岗位展开。

## 2. 一分钟项目介绍

> TripDesigner 解决的是旅行规划信息分散、约束多、人工整理耗时以及通用推荐缺少个性化的问题。用户只需要输入目的地、日期、预算、人数和兴趣，系统就会创建一个可恢复的异步工作流。
>
> AI 侧不是让一个 Prompt 一次完成所有任务，而是把规划拆成 9 个 Agent：Planner 先生成公共约束，交通、住宿、餐饮、景点、预算和天气并行给出领域建议，Activity 负责把结果排进每日时间表，Reflection 最后复盘并提取可复用记忆。
>
> 工程上，长耗时 LLM 任务通过 RabbitMQ 削峰，业务数据和 Outbox 同事务提交，Publisher Confirm 确认消息到达 Broker，Consumer Inbox 和工具执行账本处理重复投递。前端通过 SSE 看实时内容，MQ 模式通过 WebSocket 接收结果，断线时仍可轮询数据库恢复。
>
> 个性化方面，我把用户偏好分成结构化摘要和向量记忆两条路径：Redis 缓存常用摘要，pgvector 按当前需求检索 Top-K 相关记忆和目的地知识。我的重点不是堆 AI 组件，而是把长任务、重复执行、模型失败、并发隔离和数据一致性这些工程问题处理清楚。

## 3. 业务闭环：一次规划是怎样完成的

```mermaid
sequenceDiagram
    participant U as 用户
    participant G as Gateway/Core
    participant DB as PostgreSQL
    participant O as Outbox Publisher
    participant MQ as RabbitMQ
    participant W as Workflow Worker
    participant V as pgvector/Redis
    participant F as SSE/WebSocket/轮询

    U->>G: 提交需求 + X-Idempotency-Key
    G->>DB: 创建会话、工作流、提交记录和 Outbox
    G-->>U: 立即返回 sessionId
    O->>MQ: 发布任务并等待 Publisher Confirm
    MQ->>W: 至少一次投递
    W->>DB: Inbox claim + fencing token
    W->>V: 获取偏好、Top-K 记忆和目的地知识
    W->>W: Planner → 6 个并行 Agent → Activity → Reflection
    W->>DB: 保存行程、步骤、工具账本和终态
    W->>V: 保存并索引 Reflection 记忆
    W->>F: 推送完成结果
    F-->>U: 展示进度或恢复最终状态
```

业务上的三个核心取舍：

1. 用户请求必须快速返回，但后台任务不能因 HTTP 断开而消失；
2. 消息允许重复到达，但昂贵的 LLM 和数据库副作用不能重复执行；
3. 个性化和实时通知可以降级，配额、会话和工作流状态不能伪造成功。

## 4. 业务点一：为什么设计多 Agent

### 4.1 业务背景

旅行规划不是单一问答，它同时包含：

- 硬约束：日期、预算、人数、城市间移动时间、营业时间；
- 软偏好：旅行节奏、住宿风格、饮食、亲子或无障碍需求；
- 多领域信息：交通、住宿、餐饮、景点、天气、预算；
- 结果一致性：不能上午安排跨城交通，下午又出现在原城市；预算总和不能明显超过用户上限。

让单个 LLM 一次完成全部内容的主要问题不是“模型不会写”，而是上下文复杂、责任混杂、失败后无法判断哪个领域需要重试，也很难观察每一步的成本和延迟。

### 4.2 为什么是现在的拓扑

```text
Planner
   ├── Transport ───────┐
   ├── Dining ──────────┤
   ├── Sightseeing ─────┤
   ├── Accommodation ───┼──并行──► Activity ─► Reflection
   ├── Budget ──────────┤
   └── Weather ─────────┘
```

- **Planner**：提取公共约束并创建行程骨架，是后续 Agent 的统一输入；
- **6 个领域 Agent**：只依赖 Planner，彼此没有强前置关系，因此使用 `CompletableFuture` 并行；
- **Activity**：消费所有领域结果，生成每天的时间表和活动；
- **Reflection**：检查完整性、总结问题并提取记忆。

如果全部串行，总耗时接近所有模型延迟之和；中间阶段并行后，理论近似为：

```text
T_total ≈ T_planner + max(T_6个领域Agent) + T_activity + T_reflection + T_retry
```

这里不能直接声称“性能提升 6 倍”，因为 Planner、Activity、Reflection 仍然串行，模型限流、线程池大小、最慢 Agent 和重试都会影响总耗时。

### 4.3 技术收益

| 收益 | 体现 |
|---|---|
| 关注点分离 | 每个 Agent 有独立 Prompt、工具和输出职责 |
| 可观测 | 工作流步骤单独持久化，可以看到哪个 Agent 慢或失败 |
| 可降级 | 天气或餐饮失败时可以跳过，不必丢弃整份行程 |
| 可并行 | 只并行无依赖领域，降低等待时间 |
| 可迭代 | 可以单独调整某个 Agent 的模型、Prompt、超时和评测集 |

### 4.4 面试官追问

**问：为什么不使用一个强模型加一个长 Prompt？**

答：单模型方案实现简单、Token 复用更好，应该作为基线；多 Agent 的价值不是天然更准确，而是任务分解、局部重试、并行、工具权限隔离和步骤级观测。是否值得要通过硬约束满足率、冲突率、总延迟和 Token 成本与单 Agent 基线对比。如果质量没有明显提升，多 Agent 反而是不必要的复杂度。

**问：Agent 之间如何通信，为什么不用 MQ？**

答：同一个工作流内部通过独立的 `AgentContext` 和约定的 `sharedData` key 传递结果，因为这是一次进程内有向任务编排，使用 MQ 会引入序列化、顺序和更多状态一致性问题。RabbitMQ 用在工作流任务级别的异步调度，而不是每个 Agent 之间都发消息。

**问：并发执行会不会串用户数据？**

答：每个工作流创建独立 `AgentContext`。普通执行、超时线程池和 `CompletableFuture` 边界都会显式绑定 `AgentContextHolder`、用户上下文和执行上下文，并在 `finally` 清理。这个设计来自对早期单例共享上下文风险的修复：`volatile` 只能保证可见性，不能提供请求级隔离。

**问：不同 Agent 输出互相冲突怎么办？**

答：当前使用 Planner 的公共约束减少输入差异，Activity 负责汇总，Reflection 做最终复盘。这能降低冲突，但不能形式化保证没有冲突。更完整的方案是为各 Agent 定义结构化输出协议，Activity 前增加确定性约束校验器，例如时间重叠、跨城时间、营业时间和预算求和，不把所有正确性都交给 LLM。

**问：9 次模型调用是不是成本很高？**

答：是，因此多 Agent 是质量、延迟和成本的权衡。当前通过并行降低等待，但并不会减少 Token。下一步应增加模型路由：Planner/Activity 使用强模型，天气等结构化任务使用小模型或真实 API；对相同公共上下文做摘要；记录每个 Agent 的输入/输出 Token 和边际质量收益，对低价值 Agent 合并或按需启用。

**问：个人能力体现在哪里？**

答：不是“创建了 9 个类”，而是识别了任务依赖图，决定哪些阶段可以并行、哪些是关键节点、哪些允许降级；同时处理了异步线程上下文隔离、工具副作用幂等和工作流状态恢复。

## 5. 业务点二：Reflection 和跨会话记忆

### 5.1 业务背景

通用旅行推荐的问题是每次都从零开始。用户已经表达过“带老人少走路”“不吃辣”“偏好公共交通”，下一次规划仍重复询问，会产生明显割裂感。

但把所有历史对话原样塞入 Prompt 也不可行：历史越来越长，Token 成本增加，无关记忆会分散注意力，旧偏好还可能与当前需求冲突。

### 5.2 当前记忆闭环

```text
用户请求/行程结果
       ↓
Reflection 输出 MEMORY 标签
       ↓
解析并分类
  ├─ PREFERENCE_DISCOVERED → user_preferences
  └─ HIGHLIGHT/LOWLIGHT/LESSON_LEARNED/ADVICE → trip_memories
       ↓
写入后失效 Redis 摘要缓存 + 同步索引 pgvector
       ↓
下一次生成
  ├─ Redis/DB 获取结构化摘要
  └─ pgvector 按 userId + 当前请求检索 Top-K 相关记忆
       ↓
注入 Planner/Activity 等 Agent Prompt
```

记忆分为两条路径：

1. **结构化摘要路径**：数据库是事实来源，Redis 缓存 5 分钟；偏好新增、删除后主动失效；
2. **语义记忆路径**：偏好和旅行经验生成 Embedding，按 `user_id`、`doc_type` 过滤并返回 Top-5。

双路径的原因是：结构化摘要稳定、易解释，语义检索控制 Prompt 长度并提高当前请求相关性。当向量检索失败时，系统仍可回退到完整摘要，不阻塞主流程。

### 5.3 为什么用 MEMORY 协议

当前采用：

```text
MEMORY: PREFERENCE_DISCOVERED - 用户带父母出行时更偏好少步行路线
MEMORY: LESSON_LEARNED - 跨城当天不安排晚间高强度活动
```

它比从任意自然语言中猜测结构更稳定，也便于正则和枚举校验。解析或单条保存失败只影响记忆增强，不影响主行程交付，符合“核心功能与锦上添花功能分级”的原则。

### 5.4 面试官追问

**问：Reflection 算真正的用户反馈吗？**

答：严格来说不完全算。当前主要是模型根据用户请求和生成结果做自我复盘，属于 AI 推断记忆；真实的显式评分、用户修改行程、点击和成行反馈还没有全部进入学习闭环。因此简历应说“自动提取 AI 推断偏好”，不能说已经完成线上强化学习。

**问：模型错误地推断偏好怎么办？**

答：AI 推断偏好通过 `source=AI_DISCOVERED` 与用户手动偏好区分，记忆增强失败不会阻塞主流程。更完善的方案是增加置信度、证据来源、用户确认、负反馈和过期时间；冲突时优先当前请求和用户手动设置，而不是盲目相信历史推断。

**问：为什么同时用 Redis 和向量检索？**

答：Redis 缓存的是确定性的结构化摘要，优化重复查库；pgvector 解决的是语义相关性，避免把所有历史塞入 Prompt。两者解决的问题不同，Redis 不是向量库的替代品，向量检索也不应该成为唯一事实来源。

**问：缓存一致性如何保证？**

答：数据库是事实来源，采用 Cache-Aside：读时未命中回源并写入 5 分钟 TTL，写入或删除偏好/记忆后主动删除用户缓存。它提供最终一致性。极端并发下仍可能发生旧值回填，生产可增加版本号、延迟双删或事件驱动失效。

**问：向量索引和业务数据库是一个事务吗？**

答：当前不是。业务记录先落 PostgreSQL，随后调用向量索引；索引失败不会回滚主流程。这保证可用性，但可能形成“数据库有记忆、向量库暂时没有”的窗口。后续应通过 Outbox 发布 `memory.changed` 事件，由幂等索引消费者补偿，并提供重建索引任务。

**问：用户删除偏好后，向量数据是否同步删除？**

答：这是必须主动说明的边界。当前通用 RAG 服务支持按 metadata 删除，但业务删除与向量清理还需要形成完整的一致性链路。生产上应将删除事件化，并验证结构化数据、缓存和向量副本全部清理。

**问：“越用越懂你”如何证明？**

答：不能只展示两段看起来不同的文案。应设计同一用户的多轮固定评测：第一轮表达偏好，第二轮使用不同措辞规划，比较偏好召回率、硬约束满足率、无关记忆注入率和用户接受率；同时记录 Prompt Token，证明相关检索没有以无限增长上下文为代价。

## 6. 业务点三：RabbitMQ、实时反馈与任务取消

### 6.1 为什么不能只用同步 HTTP

一个完整工作流包含多个 LLM 和外部数据调用，可能持续数分钟。同步 HTTP 会带来：

- 网关、浏览器或代理先超时；
- HTTP 连接和服务线程长期占用；
- 用户刷新页面后无法恢复任务；
- 流量高峰直接冲击模型限额；
- 服务重启后进程内任务丢失。

所以提交接口只负责校验、幂等、创建工作流和可靠记录任务，随后立即返回 `sessionId`；RabbitMQ Worker 独立执行长任务。

### 6.2 可靠消息链路

```text
业务事务：WorkflowSession + Submission + Outbox
                         ↓
Outbox 短事务 claim（FOR UPDATE SKIP LOCKED + claim_token）
                         ↓
RabbitMQ Publisher Confirm
                         ↓
workflow.queue（durable）
                         ↓
Consumer Inbox claim + heartbeat + fencing token
                         ↓
工作流执行成功 / 失败 / 取消
                         ↓
结果事件 → Redis Pub/Sub 跨实例扇出 → WebSocket
                         ↓
数据库状态轮询最终兜底
```

关键点是系统只承诺“至少一次投递 + 业务幂等”，不宣称物理 exactly-once：Broker 已确认但进程还没把 Outbox 更新为 `PUBLISHED` 时宕机，恢复后仍可能再次发送，因此 Consumer 必须能够去重。

### 6.3 SSE、WebSocket 和轮询分别解决什么

| 通道 | 用途 | 优点 | 边界 |
|---|---|---|---|
| SSE | 直接流式接口中的 `agent_start/content/end` | 服务端单向流简单，适合 Token/事件流 | 连接断开后需要按状态恢复 |
| WebSocket | MQ 异步任务的完成结果通知 | 客户端无需频繁轮询，可双向扩展 | 连接是实例本地状态，多实例要做结果扇出 |
| 数据库轮询 | 查询持久化会话和步骤状态 | 可靠恢复，不依赖瞬时通知 | 实时性和查询成本较差 |

多实例下，RabbitMQ 的结果消息只会被一个实例消费，但 WebSocket 连接可能在另一个实例。当前先把结果发布到 Redis Pub/Sub，再由所有 core 实例尝试推送给本机持有的连接。Redis Pub/Sub 不保存离线消息，所以数据库轮询仍是最终可靠通道。

### 6.4 任务取消的真实语义

取消不是只改前端按钮：

1. 校验当前用户是否拥有该工作流；
2. 使用条件状态迁移将活跃会话更新为 `CANCELLED`；
3. 本机设置取消标志，Worker 在 Agent 边界检查数据库和本地标志；
4. 完成事务只允许从活跃状态进入 `COMPLETED`，避免完成覆盖取消；
5. MQ Consumer 将用户取消视为正常终态并 ACK，不进入 DLQ。

边界是：`Future.cancel(true)` 和线程中断不能保证底层 LLM HTTP 请求立刻停止。因此取消是**协作式取消**，主要阻止后续 Agent 和最终副作用；正在进行的模型请求仍可能消耗少量资源，工具幂等账本是最后防线。

### 6.5 面试官追问

**问：为什么用 RabbitMQ，不用 Kafka？**

答：当前核心是任务队列、单任务确认、有限消费者并发、失败进入 DLQ，而不是海量事件流和长期回放。RabbitMQ 的路由、Ack、TTL 和 DLQ 更直接。若未来要保留全量行为事件、多个消费组回放或达到更高吞吐，再评估 Kafka。选型来自业务语义，不是简单比较谁性能更高。

**问：RabbitMQ 能保证消息绝对不丢吗？**

答：不能只靠一个组件承诺。生产端用业务事务写 Outbox，Publisher Confirm 确认 Broker 接收，队列和消息持久化；消费端处理成功后才确认，失败进入 DLQ；业务结果另有数据库状态。还要考虑 Broker 集群、磁盘和备份。应用层明确处理每个故障窗口，比说“RabbitMQ 保证不丢”更准确。

**问：为什么 Consumer 失败不自动无限重试？**

答：LLM 调用昂贵且非确定，盲目重入会形成重试风暴和重复扣费。Agent 内部先做有限重试；工作流级失败记录原因并进入 DLQ，经过排查或受控重放后再执行。瞬时的 Inbox 租约竞争则进入 30 秒延迟队列，它与业务失败 DLQ 是两类场景。

**问：DLQ 中消息怎么处理？**

答：DLQ 不是“放进去就完成了”。运维流程应包含查询失败原因、关联 Request ID/sessionId、修复配置或数据、检查幂等状态、受控重放、记录重放人和次数、超过阈值告警。当前实现完成了 DLQ 拓扑，完整管理后台和审计仍可继续建设。

**问：结果通知发送失败会不会重新执行工作流？**

答：不会。工作流终态已经落库，结果通知属于可降级能力；发送失败记录日志，前端通过 sessionId 轮询恢复。不能因为通知失败而重跑昂贵 LLM。

**问：消息重复时，Inbox 去重是否已经足够？**

答：不够。Inbox 能拦截大部分重复消费，但租约过期、旧 Worker 未真正停止、超时模型请求继续运行时，仍可能出现并发副作用。因此写工具还有基于 `sessionId + agentName + toolName + canonicalArguments` 的事务幂等账本，最终完成也有 session 唯一约束。

## 7. 业务点四：LLM 不稳定时如何保证可用

### 7.1 先区分失败类型

| 失败类型 | 是否适合重试 | 处理思路 |
|---|---|---|
| 网络超时、连接重置、模型 5xx | 通常适合 | 有上限的退避重试 |
| 429 限流 | 适合，但应尊重 `Retry-After` | 降低并发、增加抖动 |
| Prompt/参数错误、认证失败 | 不适合 | 快速失败并修复配置 |
| 输出格式错误 | 可做一次修复重试 | 结构校验 + 修复 Prompt |
| 非关键领域不可用 | 可降级 | 标记 skipped，交给 Activity 使用占位信息 |
| Planner/Activity 等关键节点失败 | 不宜静默跳过 | 达到阈值后终止工作流 |

### 7.2 当前实现

- 每个 Agent 默认最多 **3 次执行机会**；
- 失败后等待 1 秒、2 秒再进行下一次尝试，属于线性退避；
- 单 Agent 默认 300 秒超时；
- Transport、Dining、Sightseeing、Accommodation、Budget、Weather 允许重试耗尽后跳过；
- 工作流连续失败阈值默认为 2；
- 超时、失败、跳过状态会持久化，前端可以展示；
- Outbox 发布失败使用的是另一套指数退避，最长 300 秒，两者不要混淆。

### 7.3 为什么非关键 Agent 可以跳过

用户真正需要的是一份可编辑的基础行程。天气建议暂时失败，不应该让已经生成的交通、住宿和景点全部作废；但 Planner 没有产生旅行骨架，或 Activity 无法形成每日安排，就没有可交付结果。

这体现的是“按业务价值定义降级”，而不是按代码异常类型统一处理。

### 7.4 面试官追问

**问：为什么用线性退避而不是指数退避？**

答：当前单 Agent 尝试次数很少，线性退避实现简单且总等待可控；但多个工作流同时遭遇供应商故障时，固定的 1 秒、2 秒容易同步重试。生产更合理的是带随机抖动的指数退避，并识别 429/5xx/网络异常，避免对参数错误和权限错误重试。

**问：这算熔断器吗？**

答：严格来说不是完整熔断器。当前是单次工作流内部的连续失败阈值，没有跨请求的 CLOSED/OPEN/HALF_OPEN 状态。服务级流控和熔断由 Sentinel 承担；简历中应把当前机制称为“工作流失败阈值”或“快速终止策略”。

**问：超时后线程取消了，为什么还需要幂等？**

答：Java 线程中断是协作式的，底层 HTTP 客户端或模型供应商未必立即终止请求；晚到的工具调用仍可能写数据，所以必须用数据库唯一键和事务账本保护副作用。

**问：如何避免重试造成 Token 成本失控？**

答：限制单 Agent 尝试次数和消费者并发；只重试瞬时错误；记录 Agent 级 Token、错误类型和重试次数；给单工作流设置 Token/时间预算；关键节点失败后停止后续调用；DLQ 不自动无限回灌。

**问：跳过一个 Agent 后 Activity 如何知道？**

答：编排器会写入显式 `[Skipped] + 原因` 占位输出，并产生 `agent_skipped` 事件。Activity 能区分“空结果”和“明确降级”，前端也能向用户说明哪部分信息需要手动补充。

## 8. 业务点五：RAG 为什么这样设计

### 8.1 业务背景

仅依赖模型参数中的知识存在三个问题：

1. 目的地信息可能过时或缺少长尾内容；
2. 用户私有记忆不在通用模型参数中；
3. 模型可能生成听起来合理但没有依据的景点、路线或营业信息。

RAG 的作用是为生成提供“当前请求相关、可过滤、可追溯”的外部上下文，但它不能保证答案一定真实。

### 8.2 当前检索链路

```text
文档/偏好/记忆
  → 语义切分
  → Embedding
  → PostgreSQL pgvector + metadata

当前用户请求
  → Embedding
  → user_id/doc_type/destination 条件过滤
  → cosine 相似度检索
  → threshold >= 0.5
  → Top-K（默认 5）
  → Redis 缓存检索结果（1 小时）
  → 以“不可信参考资料”边界注入 Prompt
```

全球知识库还提供关键词 + 向量 Hybrid 检索和 MMR 去重；Agent 轻量 RAG 与全球知识库目前仍是两套数据模型，这是已知技术债，不能描述成已经完全统一的检索平台。

### 8.3 为什么选择 pgvector

项目的业务数据本来就在 PostgreSQL，当前数据规模没有证明需要独立向量集群。pgvector 的优势是：

- 减少中间件和运维成本；
- 可以在向量检索时结合 userId、目的地、类型等关系型过滤；
- 数据备份、权限和事务体系复用 PostgreSQL；
- HNSW 索引能覆盖当前规模的近似最近邻检索。

如果数据达到千万级、需要多租户隔离、独立扩缩容或更复杂向量能力，再评估 Milvus、OpenSearch/Elasticsearch 等方案。

### 8.4 面试官追问

**问：Top-K 为什么是 5？相似度 0.5 怎么来的？**

答：这是当前配置起点，不是理论最优值。K 太小会漏召回，太大会增加 Token 和噪声；阈值太高可能没有上下文，太低会引入无关知识。应在固定问题集上对比 Recall@K、硬约束满足率、引用正确率、Prompt Token 和延迟，再按文档类型分别调参。

**问：只用向量检索有什么问题？**

答：向量适合语义相似，但对地名、车次、专有名词和精确数字不一定最好，因此全球知识库增加了关键词与向量 Hybrid 检索，并用 MMR降低结果重复。真正的旅行实时价格和营业信息还应调用可信 API，而不是只靠知识库。

**问：RAG 如何降低幻觉？**

答：它为模型提供相关证据并保留来源元数据，可以降低无依据生成的概率，但不能消除幻觉。还需要结构化约束校验、引用展示、来源时间戳、对高风险实时信息二次查询，以及基于评测集验证回答是否忠于检索内容。

**问：Embedding 模型换了怎么办？**

答：模型和维度属于索引 schema。当前默认 1536 维；更换维度不能直接混写旧表，应建立新索引版本，后台重建，双读或灰度切换，验证召回后下线旧版本。缓存键也应包含模型和索引版本。

**问：Redis 缓存 RAG 有什么风险？**

答：当前缓存键包含 query、Top-K 和 metadata filter 的 hash，但知识更新后存在最多一小时旧结果窗口。后续应加入知识库版本或写入时主动失效；用户记忆删除还要避免缓存继续返回已删除内容。

**问：外部知识中的 Prompt Injection 怎么办？**

答：检索内容被视为不可信数据，不允许覆盖 System Prompt 或要求调用工具；注入时限制长度、保留 source/category、转义边界标记，并明确禁止执行引用中的角色指令。还应增加内容扫描和针对间接 Prompt Injection 的红队评测。

## 9. 面试官跨模块拷打

### 9.1 “用了这么多组件，是不是为了堆技术栈？”

可以这样回答：

> 我先拆业务矛盾，再选择组件。Nacos解决实例发现和配置；Seata只处理配额预留与工作流提交这类必须同步判定的短事务；RabbitMQ处理分钟级长任务；Outbox/Inbox处理数据库与消息双写和重复投递；Redis分别承担摘要缓存和多实例通知扇出；pgvector处理语义相关性。对于单机限流、WebSocket通知等可降级能力，我也明确说明了边界，没有把所有组件都包装成强一致方案。

### 9.2 “为什么既有 Seata 又有 Outbox？”

Seata 和 Outbox解决的不是同一问题：

- Seata：身份服务扣减配额与 core 创建提交记录必须同步成功或失败；
- Outbox：业务提交后，分钟级工作流任务必须最终进入 RabbitMQ；
- LLM 不进入 Seata，因为长事务会长期占用连接和锁；
- 后续也可以用“额度预留—确认—释放”的 Saga 替换 Seata，降低 TC 依赖。

### 9.3 “你的系统能支持多少并发？”

不能只给一个 QPS 数字。应拆链路：

| 链路 | 主要瓶颈 | 关键指标 |
|---|---|---|
| AI 提交 | 数据库短事务、Feign/Seata | P95、错误率、幂等冲突、连接池 |
| MQ 排队 | 生产速率与消费速率差 | queue depth、queue wait |
| Agent 执行 | 模型限额、Token、消费者并发 | 执行时长、429、重试率、Token/任务 |
| RAG | Embedding API、HNSW、缓存 | P95、缓存命中、Recall@K |
| WebSocket | 活跃连接数、实例内存 | 连接数、推送失败率 |

当前 Consumer 并发配置为 `1-4`，这是保护模型成本和下游限额的起点，不是生产容量结论。应通过 k6 压测提交链路，并用可控 Mock LLM 单独压测消费链路；真实模型测试必须同时记录供应商限额和成本。

### 9.4 “如果让你继续优化，优先做什么？”

优先级建议：

1. 建立单 Agent 与 9-Agent 的离线评测对照，量化质量、延迟和 Token 成本；
2. 将 Agent 输出改为结构化 schema，并增加确定性行程约束校验器；
3. 将所有异常重试改为按错误分类、带 jitter 的指数退避；
4. 用 Outbox 驱动记忆向量索引，实现删除、更新和重建的一致性闭环；
5. 统一两套 RAG 数据模型，增加引用级评测和间接 Prompt Injection 用例；
6. 增加 DLQ 管理、审计和安全重放工具；
7. 按实际访问量再决定是否拆分 AI、知识、价格服务，而不是继续盲目增加微服务。

## 10. 展现个人能力的两个 STAR 故事

### 10.1 并发上下文隔离

**Situation**：WorkflowEngine 是 Spring 单例，多个用户会并发执行 Agent；工具调用需要知道当前 userId、sessionId 和 tripId。

**Task**：确保并行 Agent 和多用户请求不会串数据，同时兼容超时线程池和流式执行。

**Action**：我识别到共享 `volatile` 字段只能保证可见性，不能保证请求隔离；把状态收敛进每次工作流独立的 `AgentContext`，在普通调用、超时 Future、CompletableFuture 和工具调用边界显式设置 ThreadLocal，并在 `finally` 恢复或清理；同时增加并发回归测试，模拟两个工作流写入不同 tripId。

**Result**：上下文生命周期从“单例对象级”收敛到“工作流/执行线程级”，避免用户数据串扰；我也进一步认识到 ThreadLocal 在线程池中必须主动传播和清理，不能依赖 Web 请求线程自动继承。

### 10.2 消息双写与重复消费

**Situation**：AI 任务要异步执行，简单的“数据库提交后发 MQ”会在任一侧失败时留下不一致。

**Task**：保证请求可快速返回、业务提交后任务最终可达，同时避免重复消息再次消耗模型并重复写行程。

**Action**：业务事务写会话、提交记录和 Outbox；发布器用短事务 `SKIP LOCKED` claim，事务外等待 Publisher Confirm；Consumer 用 Inbox、心跳租约和 fencing token 去重；工具执行和最终完成再增加数据库唯一账本；失败消息进入 DLQ，不无限重试。

**Result**：系统明确实现“至少一次投递 + 业务等效一次执行”，覆盖 Broker Confirm 后宕机、Consumer 崩溃和旧 Worker 晚到等故障窗口，而不是把可靠性简单归功于 RabbitMQ。

## 11. 指标与收益：没有数据时怎么回答

不要编造“提升 80%”或“支持万级 QPS”。可以先给机制收益，再给验证方法。

| 简历主张 | 应采集指标 | 验证方式 |
|---|---|---|
| 并行缩短等待 | 串行/并行端到端 P50、P95、最慢 Agent | 相同模型、Prompt、数据集做 A/B |
| 个性化更准确 | 偏好召回率、硬约束满足率、用户接受率 | 固定多轮用户画像评测 |
| Redis 加速 | 缓存命中率、DB 查询数、P95 | 冷/热缓存对比 |
| MQ 改善体验 | 提交接口 P95、queue wait、完成率 | 分离提交和消费压测 |
| 重试提升可用性 | 首次失败率、重试恢复率、额外 Token | 故障注入 + 错误分类 |
| RAG 降低幻觉 | Recall@K、引用正确率、faithfulness、无依据事实率 | 带标准答案和来源的评测集 |

安全表达模板：

> 当前代码完成了机制和可观测指标，能够说明为什么理论上减少串行等待或重复查库；生产收益必须在固定模型、机器配置、数据量和并发条件下测量。仓库没有预填虚构数字，面试展示时我会给出实验配置和原始结果。

## 12. 高频快问快答

| 问题 | 回答主线 |
|---|---|
| 为什么是 9 个 Agent？ | 按业务职责和依赖图拆分，不是数字越多越好；需要用评测淘汰低价值 Agent |
| 为什么只有 6 个并行？ | Planner 是公共前置，Activity/Reflection 是汇总后置 |
| Agent 如何共享数据？ | 每次工作流独立 AgentContext，按约定 key 读写；线程池边界显式传播 |
| 如何防止重复创建行程？ | HTTP 幂等键 + Inbox + 工具执行唯一账本 + 完成唯一约束 |
| 为什么不用纯异步回调？ | 用户还需要持久化状态和断线恢复，通知只做优化，数据库是事实来源 |
| WebSocket 断开怎么办？ | 重连后按 sessionId 查询；轮询恢复终态和步骤 |
| Redis 挂了怎么办？ | 摘要回源数据库；结果扇出降级为本机推送，轮询仍可恢复 |
| pgvector 挂了怎么办？ | 当前与 PostgreSQL 同库，检索失败回退摘要或无 RAG 生成；主流程不因增强能力失败 |
| 为什么不保证 exactly-once？ | 分布式网络存在确认与状态更新窗口，用至少一次 + 幂等实现业务等效一次 |
| 非关键 Agent 如何定义？ | 缺失后仍能交付可编辑基础行程；Planner/Activity 等骨架节点不能静默跳过 |
| Reflection 会不会自己骗自己？ | 会有风险，因此标记 AI_DISCOVERED、允许用户管理，并需要置信度和真实反馈闭环 |
| RAG 是否能消除幻觉？ | 不能，只提供相关证据；仍需来源、校验器和评测 |
| 为什么不直接上 Milvus？ | 当前规模下 pgvector 减少运维并支持关系过滤；达到独立扩缩容需求再迁移 |
| 为什么用 RabbitMQ 不用线程池？ | 线程池任务随进程丢失，没有跨实例排队、Ack、DLQ 和削峰能力 |
| 为什么不无限重试？ | 避免重试风暴、重复 Token 消耗和不可恢复错误反复执行 |
| 取消是否立即生效？ | 是协作式取消；阻止后续步骤和完成提交，但在途 LLM 请求未必立刻终止 |
| 你的最大技术债是什么？ | 两套 RAG 模型未统一、记忆与向量索引非事务一致、结构化约束校验不足 |
| 项目最大的个人贡献是什么？ | 把 AI Demo 转成可恢复、可幂等、可降级、可观测的长任务系统，并处理并发隔离 |

## 13. 八分钟面试展开顺序

1. **第 0-1 分钟**：业务问题和一分钟介绍；
2. **第 1-2 分钟**：画出“提交 → Outbox → MQ → Workflow → 推送/轮询”主链路；
3. **第 2-4 分钟**：讲 9-Agent DAG，强调为什么只有中间 6 个并行；
4. **第 4-5 分钟**：讲 Reflection、Redis 摘要和 pgvector Top-K 记忆；
5. **第 5-6 分钟**：讲至少一次投递、Inbox 和工具幂等，不说 exactly-once；
6. **第 6-7 分钟**：讲超时、线性退避、非关键降级和取消边界；
7. **第 7-8 分钟**：主动讲一个技术债和下一步评测方案。

建议展示的代码证据：

- [WorkflowEngine](../services/trip-core-service/src/main/java/com/tripdesigner/ai/trip/agent/WorkflowEngine.java)：拓扑、并行、重试、取消和记忆提取；
- [WorkflowConsumer](../services/trip-core-service/src/main/java/com/tripdesigner/common/mq/WorkflowConsumer.java)：Inbox、租约心跳、DLQ 语义；
- [WorkflowOutboxPublisher](../services/trip-core-service/src/main/java/com/tripdesigner/common/mq/WorkflowOutboxPublisher.java)：Publisher Confirm 后更新状态；
- [MemoryAppService](../services/trip-core-service/src/main/java/com/tripdesigner/memory/application/MemoryAppService.java)：Redis Cache-Aside；
- [RagMemoryService](../services/trip-core-service/src/main/java/com/tripdesigner/ai/rag/RagMemoryService.java)：用户级 Top-K 检索；
- [RagService](../services/trip-core-service/src/main/java/com/tripdesigner/ai/rag/RagService.java)：pgvector、metadata 和检索缓存；
- [工作流文档](../docs/workflow.md)：状态、事件和完整执行流程；
- [AI 评测说明](evaluation/README.md)：质量、成本和约束评测口径。

## 14. 最后提醒：可以说什么，不能夸大什么

### 可以明确说“已经实现”

- 9-Agent DAG 和 6 个领域 Agent 并行；
- 工作流、步骤和终态持久化；
- SSE 流式事件、WebSocket 完成通知、Redis 跨实例扇出和轮询兜底；
- Outbox、Publisher Confirm、Inbox、心跳租约、fencing token 和 DLQ；
- 工具副作用幂等与最终完成幂等；
- Agent 超时、有限线性退避、非关键跳过和工作流失败阈值；
- Reflection MEMORY 解析、结构化记忆、Redis 摘要缓存和 pgvector Top-K；
- 目的地知识 RAG、Hybrid/MMR 管线以及来源元数据。

### 必须说明限制

- “8-Agent”是旧口径，当前代码是 9-Agent；
- SSE 才是逐内容流式通道，WebSocket 主要承担 MQ 异步完成通知；
- 连续失败阈值不是完整状态机熔断器；
- 没有真实生产流量时不能声称具体性能提升或用户转化率；
- Reflection 主要提取 AI 推断记忆，不等同于线上行为学习或模型训练；
- Redis 和向量索引都是派生数据，删除、重建和一致性链路仍需继续完善；
- RAG 不能消除幻觉，实时交通、价格和营业信息仍需要可信 API；
- 当前多 Agent 价值需要持续与单 Agent 基线比较，不能把 Agent 数量本身当成果。

主动说明这些边界，能够体现你理解“功能实现、故障验证、生产可用、业务收益”是四个不同层级。
