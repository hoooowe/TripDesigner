# Spring Cloud Alibaba 微服务架构

![Trip Designer 当前微服务架构](架构图.png)

可编辑源文件：[架构图.drawio](架构图.drawio)。本页描述当前已经落地的边界与运行方式；图中的虚线表示治理或事务协调关系，不代表业务数据流。

## 1. 目标与迁移原则

Trip Designer 从单体 Spring Boot 应用迁移到 Spring Cloud Alibaba。改造采用绞杀者模式：先建立统一入口、服务治理和第一个可独立部署的领域服务，再按业务边界逐步迁出，避免一次性拆分导致接口中断、分布式事务泛滥和数据不一致。

当前阶段已经完成：

- Maven 聚合父工程与统一依赖版本管理；
- `trip-gateway` 统一 API 入口；
- `trip-identity-service` 独立承载注册、登录、令牌和用户资料；
- `trip-core-service` 承载尚未迁出的业务领域；
- Nacos 服务注册、发现和配置导入；
- Sentinel 客户端接入，并通过 Nacos 动态加载网关/API 流控与慢调用规则；
- OpenFeign 服务间调用、LoadBalancer 与 Sentinel fallback；
- Seata AT 全局事务；
- RabbitMQ Transactional Outbox、Consumer Inbox、Publisher Confirm 与 DLQ；
- Outbox 短事务 claim、Inbox 可续租 fencing token、Agent 工具与工作流完成幂等；
- Redis Pub/Sub 跨实例 WebSocket 结果扇出，以及数据库租约保护的价格扫描；
- local/cloud 双运行模式；
- Docker Compose 微服务编排；
- 网关请求 ID 生成与端到端透传。

## 2. 运行时拓扑

```mermaid
flowchart LR
    U["Vue / API Client"] -->|"/api/**"| G["trip-gateway :8080"]
    G -->|"重写 /api/auth/** /api/user/**"| I["trip-identity-service :8082"]
    G -->|"重写其他 /api/** / 静态资源"| C["trip-core-service :8081"]
    G -. "注册发现 / 动态配置" .-> N["Nacos :8848"]
    I -. "注册发现 / 动态配置" .-> N
    C -. "注册发现 / 动态配置" .-> N
    G -. "流控降级" .-> S["Sentinel"]
    C -->|"OpenFeign：用户资料 / AI 配额"| I
    C -. "XID" .-> T["Seata Server :8091"]
    I -. "XID" .-> T
    I --> P[("PostgreSQL 16")]
    I --> R[("Redis 7")]
    C --> P
    C --> R
    C --> O[("Outbox / Inbox")]
    O --> Q["RabbitMQ + DLQ"]
    Q -->|"结果事件"| C
    C -->|"Redis Pub/Sub 广播"| R
    C --> L["LLM / Embedding"]
```

客户端只依赖网关，不感知服务实例地址。cloud profile 使用 Nacos 和 `lb://service-name` 路由；local profile 使用固定地址，便于在不启动完整治理组件时调试。

## 3. 服务边界

| 服务 | 端口 | 当前职责 | 数据写入 |
|---|---:|---|---|
| `trip-gateway` | 8080 | 路由、CORS、请求 ID、统一流量入口、Sentinel 网关保护 | 无 |
| `trip-identity-service` | 8082 | 注册、登录、Refresh Token、登出、用户资料、AI 生成配额 | `users`、`user_ai_quotas`、`ai_quota_reservations`；Refresh Token 写 Redis |
| `trip-core-service` | 8081 | 行程、AI 工作流、知识库、社区、组队、价格、记忆等待迁移领域 | 除身份外的现有业务表、幂等提交、MQ Outbox/Inbox |

cloud 模式下 core-service 通过 `trip.api.identity.enabled=false` 关闭身份 Controller，防止同一路由由两个服务同时暴露；社区和组队查询用户资料时，通过 OpenFeign 调用 identity-service。local 模式使用同一 `UserDirectory` 契约的本地仓储实现，支持不启动治理组件的轻量开发。

当前 identity-service 为可独立部署模块，但仍通过 core-service 的迁移期 library classifier
复用 auth/user 源码。它解决了运行时路由和数据写入边界，不等于已经完成源码物理隔离。
最终目标是将稳定契约抽入 common/contracts，并把 auth/user 源码与 Flyway 所有权迁入 identity。

## 4. 请求与路由

| 外部路径 | 下游服务 | 下游路径 |
|---|---|---|
| `/api/auth/**` | identity-service | `/auth/**` |
| `/api/user/**` | identity-service | `/user/**` |
| `/api/**` | core-service | 去掉 `/api` 前缀 |
| `/**` | core-service | 原路径，用于生产静态前端 |

网关保留调用方传入的 `X-Request-Id` 或 `X-Trace-Id`；没有时生成 UUID，并把同一个值写入两个下游请求头和响应头，与现有服务 MDC 日志关联。JWT 仍由下游服务验证，网关不解析业务身份，避免把安全规则复制成第二套。

## 5. 配置与服务治理

版本基线：Spring Boot `3.3.5`、Spring Cloud `2023.0.3`、Spring Cloud Alibaba `2023.0.3.4`、Nacos Client/Server `2.4.3`。Spring Cloud 2023.0.x 从 2023.0.2 起支持 Spring Boot 3.3.x；Spring Cloud Alibaba 2023.0.3.4 是该发布线的维护版本。

配置优先级由低到高：

1. 服务内 `application.yml`；
2. profile 配置，如 `application-cloud.yml`；
3. Nacos `TRIP_DESIGNER` Group 下的 `<spring.application.name>.yml`；
4. 环境变量与命令行参数。

Nacos 导入使用 `optional:nacos:`。因此配置中心短暂不可用不会阻止 local 模式启动；生产环境仍应通过容器健康检查和告警监控 Nacos 可用性。

建议在 Nacos 分别创建：

- `trip-gateway.yml`：路由、CORS、Sentinel 网关规则；
- `trip-identity-service.yml`：JWT TTL、限流、Redis 参数；
- `trip-core-service.yml`：AI 模型、Agent 超时、知识库与消息参数。

密码、JWT Secret、AI Key 不写入 Git 或公共 Nacos配置；应由部署平台 Secret 注入。

Sentinel 规则样例位于 `infra/nacos-config/`：网关按 route ID 控制总体流量，
core-service 对 AI 提交和知识检索采用不同阈值，并为 AI 慢调用设置熔断规则。
这些值是本地安全起点，生产阈值必须由压测和实际 P95/错误率校准。

## 5.1 可观测性

三个服务均暴露 `/actuator/prometheus`。core-service 额外记录工作流队列等待、执行结果、
Inbox 重复消息、价格扫描耗时和提醒触发数等有限基数业务指标。使用以下命令启动本地面板：

```bash
docker compose --profile microservices --profile observability up -d --build
```

Prometheus 地址为 `http://localhost:9090`，Grafana 地址为 `http://localhost:3001`。
Grafana 数据源会自动指向 Prometheus。请求级定位使用结构化日志中的 Request ID，
不把 userId/sessionId 放入指标标签，以避免时序数据库高基数问题。

## 6. 服务调用与降级

core-service 通过 OpenFeign 使用以下内部契约：

| 调用 | 用途 | 超时 |
|---|---|---:|
| `GET /internal/users/{userId}` | 社区、组队展示用户昵称与头像 | 连接 2 秒、读取 5 秒 |
| `POST /internal/ai-quotas/{userId}/reservations` | 幂等预留一次 AI 生成额度 | 连接 2 秒、读取 5 秒 |

内部接口不经网关公开，调用方必须携带共享的 `X-Internal-Token`。cloud profile 启用 LoadBalancer 和 Sentinel。用户资料查询失败时，Feign fallback 返回 `SERVICE_UNAVAILABLE`，`UserDirectory` 适配器将其映射为“无用户摘要”，由展示层使用缺省文案；不会伪造一次成功的用户查询。配额预留是强一致写操作，不做“假成功”降级，调用失败会中止生成提交。

共享 Token 仅用于当前阶段的服务身份校验。生产环境应由 Secret 管理系统注入高熵 `INTERNAL_SERVICE_TOKEN`，并进一步演进为 mTLS 或工作负载身份。

## 7. AI 生成事务与消息流程

```mermaid
sequenceDiagram
    participant U as Client
    participant C as core-service
    participant I as identity-service
    participant DB as PostgreSQL
    participant O as Outbox Publisher
    participant MQ as RabbitMQ
    participant W as Workflow Consumer

    U->>C: POST /api/ai/workflow/generate/mq<br/>X-Idempotency-Key
    C->>C: 开启 Seata 全局事务
    C->>I: OpenFeign 预留 AI 配额（传播 XID）
    I->>DB: 配额 -1 + reservation
    C->>DB: 创建 conversation/session
    C->>DB: submission + outbox
    C-->>U: requestId/sessionId/quotaRemaining
    O->>MQ: 发布任务并等待 Publisher Confirm
    MQ->>W: 至少一次投递
    W->>DB: Inbox 租约 claim + fencing token
    W->>W: 执行多 Agent 工作流
    W->>DB: 工具幂等写入 + 完成事务
    W->>DB: Inbox COMPLETED（token 条件更新）
    W-->>MQ: ACK
```

事务边界只覆盖短时数据库操作：额度预留、会话创建、幂等记录和 Outbox 写入。LLM 推理由 RabbitMQ 异步执行，不占用 Seata 全局事务。任一同步步骤失败时，core 与 identity 的 AT 分支共同回滚。

可靠性语义：

1. `X-Idempotency-Key` 在用户、配额预留、提交记录和消息之间保持一致；
2. 业务数据与 Outbox 在同一本地事务提交，避免“会话已创建但消息未发送”；
3. Publisher Confirm 成功后才标记 `PUBLISHED`，失败按指数退避重试，超过上限标记 `DEAD`；
4. Broker 确认后、Outbox 状态提交前宕机会形成重复投递，Consumer Inbox 负责去重；
5. 消费失败使用 reject/no-requeue 进入 `workflow.dlq`，排查后可人工或运维程序重放；
6. Publisher claim 在短事务提交后才发送网络请求；claim token 防止超时后的旧 Publisher 覆盖新状态；
7. Inbox 使用心跳续租和 fencing token，Worker 崩溃后可恢复，旧 Worker 的回写会被拒绝；
8. Agent 写工具和最终完成阶段分别由唯一账本保证业务副作用幂等；
9. cloud/prod 中 Rabbit 结果由一个实例消费后经 Redis Pub/Sub 广播到所有实例，轮询仍是可靠兜底；
10. 系统提供的是至少一次投递加业务幂等，不承诺物理上的“恰好一次”消息。

取消是持久化的协作式取消：任何 core 实例都能以条件状态迁移把活跃会话标为 `CANCELLED`，Worker 在 Agent 边界读取数据库状态，完成事务也只允许活跃态提交，因此并发取消与完成不会互相覆盖。MQ Consumer 将用户取消作为正常终态确认并发布 `CANCELLED`，不进入失败 DLQ。已经发出的 LLM HTTP 请求未必能被底层强制终止，因此工具幂等账本仍是超时与取消场景的最后防线。

## 8. 数据与事务策略

数据库迁移只允许 core-service 执行 Flyway，identity-service 设置 `spring.flyway.enabled=false`，防止多实例同时迁移。

当前为迁移期共享 PostgreSQL 实例，但服务写入边界已经限定。后续按以下顺序演进：

1. 为身份表建立独立 schema 或数据库，并将其 Flyway 脚本迁入 identity-service；
2. 当前跨服务用户读取已使用 OpenFeign；高流量展示场景再改为本地用户快照和用户变更事件；
3. 禁止跨服务数据库外键和跨库 JOIN；
4. 单服务内使用本地事务；跨服务流程优先使用消息、Outbox 和幂等消费；
5. Seata 仅用于“额度 + 提交”这类必须同步判定的短事务，不包裹 LLM、爬虫或外部供应商调用；
6. 每个参与 Seata AT 的独立数据库都必须建立 `undo_log`。

Compose 中的 Seata Server 使用 file store，仅供本地开发。生产环境必须改为 DB store、部署多副本，并为 TC、Nacos 和数据库配置监控、备份与告警。

## 9. 后续拆分顺序

现有代码的 `trip` 与 `ai` 存在双向编排依赖，社区和组队又直接读取用户仓储，所以不能按包名机械切开。建议按以下顺序继续：

1. `trip-community-service`：社区、组队、体验；复用现有 `UserDirectory` 契约并按流量引入用户快照；
2. `trip-knowledge-service`：知识采集、索引、向量检索；对 AI 暴露检索契约；
3. `trip-ai-service`：AI 工作流、顾问、会话、记忆；通过 API/事件写回行程结果；
4. `trip-planning-service`：行程、行程日、活动、分享、导出；成为行程数据唯一写入方；
5. `trip-support-service`：价格、天气、预订、语音、多模态等低耦合能力，按流量再决定是否继续细分。

每迁出一个服务必须同时满足：独立启动、独立健康检查、明确数据所有权、无源码级反向依赖、契约测试通过、网关路由切换可回滚。

## 10. 启动与验证

完整微服务模式：

```bash
cp .env.example .env
docker compose --profile microservices up -d --build
curl http://localhost:8080/actuator/health
curl http://localhost:7091/health
```

轻量开发模式：

```bash
docker compose up -d postgres-trip redis-trip rabbitmq-trip
./mvnw -pl services/trip-core-service spring-boot:run
./mvnw -pl services/trip-gateway spring-boot:run
```

构建与测试：

```bash
./mvnw -B -ntp verify
cd frontend && npm run build
```

版本选择参考：[Spring Cloud 兼容表](https://spring.io/projects/spring-cloud/) 与 [Spring Cloud Alibaba Releases](https://github.com/alibaba/spring-cloud-alibaba/releases)。
