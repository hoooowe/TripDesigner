# Trip Designer

> **AI 旅行设计师 —— Design Experience, Not Search Information.**

一个基于 AI 多智能体协作的旅行规划系统，通过大语言模型（LLM）和多 Agent 工作流，自动为用户生成个性化旅行计划。

***

## 目录

- [项目概述](#项目概述)
- [技术栈](#技术栈)
- [技术架构](#技术架构)
- [模块说明](#模块说明)
- [快速开始](#快速开始)
- [详细文档](#详细文档)

***

## 项目概述

Trip Designer 是一款 AI 驱动的旅行规划工具，核心能力包括：

| 功能               | 说明                                                                        |
| ---------------- | ------------------------------------------------------------------------- |
| 🧠 **AI 多智能体协作** | 9 个专业 Agent 协同工作，涵盖规划、交通、餐饮、景点、住宿、预算、天气、活动、复盘                             |
| ⚡ **并行执行**       | Transport/Dining/Sightseeing/Accommodation/Budget/Weather 6 个 Agent 并行执行 |
| 📝 **智能行程生成**    | 用户输入自然语言需求，AI 自动生成完整行程（含每日活动和预算分配）                                        |
| 🔄 **任务恢复**       | AI 生成进度持久化，刷新或离开页面后可恢复仍在运行的工作流                                               |
| 🔍 **RAG 语义检索**  | PostgreSQL pgvector 语义检索，保留来源元数据，并将外部知识作为不可信参考数据隔离                         |
| 💬 **对话式优化**     | 通过与 AI 多轮对话不断优化和完善行程                                                      |
| **局部改程** | 在行程详情选择「AI 优化」，指定全天或一天内的时段，锁定预约活动，预览时间和地点的变化后确认保存。 |
| 📋 **行程管理**      | 完整 CRUD + 分页查询 + 关键词搜索                                                    |
| 🧠 **偏好记忆**      | AI 自动学习用户偏好，用于后续个性化推荐                                                     |
| 🏘️ **旅行社区**     | 帖子发布与评论系统，支持点赞/收藏                                                         |
| 👥 **旅行组队**      | 队伍创建与申请流程，目的地匹配推荐                                                         |
| 💰 **智能价格监测**    | 按路线和日期范围聚合候选报价，以分布式任务租约扫描并生成可查询的持久化站内价格提醒                               |
| 💬 **AI 旅行顾问**   | 基于 RAG 的旅行顾问对话，支持流式输出                                                     |
| 🎨 **多模态行程生成**   | 图片上传识别目的地，AI 自动生成相关行程                                                     |
| 🌍 **全球旅行知识库**   | RAG 语义检索 + 知识图谱，支持 OSM/Wikivoyage/Wikipedia/OpenTripMap 多数据源自动采集与更新             |

面向用户的 Web 界面采用任务型首页和分组导航，区分登录后工作台与公开分享页面；支持移动端导航、行程搜索筛选、AI 表单草稿、加载失败重试，以及从行程详情继续创建价格监测、组队、打卡和旅行体验。

***

## 技术栈

### 后端

| 技术              | 版本     | 用途                     |
| --------------- | ------ | ---------------------- |
| Java            | 21     | 主语言                    |
| Spring Boot     | 3.3.5  | Web 框架                 |
| Spring Cloud    | 2023.0.3 | 网关、负载均衡、服务治理         |
| Spring Cloud Alibaba | 2023.0.3.4 | Nacos、Sentinel、Seata |
| Spring Cloud OpenFeign | 4.1.3 | 声明式服务间调用与负载均衡 |
| Seata | 2.1.0 | AI 配额与工作流创建的 AT 全局事务 |
| RabbitMQ | 3.13 | AI 工作流异步削峰、Outbox/Inbox、死信 |
| Spring AI       | 1.0.0  | AI/LLM 集成              |
| Spring Security | 6.x    | 认证授权                   |
| MyBatis Plus    | 3.5.9  | ORM 框架                 |
| PostgreSQL      | 16     | 主数据库（JSONB + pgvector） |
| Redis           | 7.x    | 缓存、令牌存储、跨实例 WebSocket 结果扇出 |
| Flyway          | 10.x   | 数据库迁移                  |
| Prometheus / Grafana | 2.54 / 11.2 | JVM、服务与业务指标监控 |
| JJWT            | 0.12.6 | JWT 令牌                 |
| Lombok          | 1.18+  | 简化代码                   |

### 前端

| 技术           | 版本  | 用途       |
| ------------ | --- | -------- |
| Vue 3        | 3.x | 前端框架     |
| TypeScript   | 5.x | 类型安全     |
| Vite         | 6.x | 构建工具     |
| Element Plus | 2.x | UI 组件库   |
| Pinia        | 2.x | 状态管理     |
| Vue Router   | 4.x | 路由管理     |
| Axios        | 1.x | HTTP 客户端 |

***

## 技术架构

### 整体架构

项目已切换为 Spring Cloud Alibaba 多模块架构，并采用绞杀者模式渐进拆分：

![Trip Designer 当前微服务架构](docs/架构图.png)

架构图的可编辑源文件见 [docs/架构图.drawio](docs/架构图.drawio)，历史版本保留在 [docs/架构图v1.png](docs/架构图v1.png)。

```text
Vue / 外部调用方
       │ /api/**
       ▼
trip-gateway :8080
       ├── /api/auth/**、/api/user/** ──► trip-identity-service :8082
       └── 其余 /api/** ───────────────► trip-core-service :8081
                                     │
                  OpenFeign + Seata AT
                                     │
                 trip-identity-service

 Nacos（注册 + 配置）/ Sentinel（流控降级）/ Seata Server
 PostgreSQL / Redis（缓存 + Pub/Sub）/ RabbitMQ（Outbox + Inbox + DLQ）/ pgvector / LLM
```

所有客户端只访问网关。Docker/cloud 模式通过 Nacos 使用 `lb://` 发现服务；local 模式使用固定地址，Nacos 不可用也能开发。完整设计、边界和后续拆分顺序见 [微服务架构文档](docs/microservices-architecture.md)。

### 分层架构（DDD）

项目以领域模块和 API / Application / Domain / Infrastructure 四层组织核心代码；部分迁移期模块仍有直接 JDBC 与共享依赖，边界现状见微服务架构文档：

```
┌───────────────────────────────────────────────┐
│                 API 层（Controller）              │
│  职责：HTTP 请求/响应处理、参数校验、结果封装       │
├───────────────────────────────────────────────┤
│            Application 层（Service）             │
│  职责：用例编排、事务管理、调用领域对象             │
├───────────────────────────────────────────────┤
│             Domain 层（核心）                    │
│  职责：核心业务逻辑、领域实体、值对象、仓储接口     │
├───────────────────────────────────────────────┤
│          Infrastructure 层（Repository Impl）    │
│  职责：持久化实现、缓存、安全、外部服务             │
└───────────────────────────────────────────────┘
```

### 工程结构

```
TripDesigner/
├── pom.xml                          # Maven 聚合父工程与统一 BOM
├── services/
│   ├── trip-gateway/                # API 网关、路由、CORS、请求 ID
│   ├── trip-identity-service/       # 注册、登录、Token、用户资料
│   └── trip-core-service/           # 行程、AI、知识库、社区等领域
│       └── src/main/java/com/tripdesigner/
│           ├── ai/                  # 多 Agent 与 RAG
│           ├── trip/                # 行程核心
│           ├── community/           # 社区
│           ├── knowledge/           # 全球旅行知识库
│           └── ...                  # 其余待渐进拆分领域
├── frontend/                        # Vue 3 客户端
└── docs/                            # 架构、API、数据库与开发文档
```

***

## 模块说明

| 模块               | 说明                                          |
| ---------------- | ------------------------------------------- |
| **auth**         | JWT + Refresh Token 双令牌认证，Redis 存储刷新令牌      |
| **trip**         | 行程核心模块，Trip → TripDay → TripActivity 三层数据结构 |
| **conversation** | AI 对话管理，支持多轮对话和消息记录                         |
| **ai**           | 项目核心亮点，9 个专业 Agent 协作生成行程                   |
| **memory**       | 用户偏好和旅行记忆，支持 RAG 语义检索                       |
| **experience**   | 旅行体验分享，关联行程/日活动，支持评分和标签                     |
| **community**    | 旅行社区，帖子发布、评论、点赞、收藏                          |
| **team**         | 旅行组队，队伍创建、申请审核、目的地匹配                        |
| **price**        | 价格监测，航班/酒店/火车价格追踪和提醒                        |
| **multimodal**   | 多模态行程生成，图片上传识别目的地                           |
| **knowledge**    | 全球旅行知识库，RAG 语义检索 + 知识图谱，自动数据采集与更新              |

***

## 快速开始

### 前置条件

- Java 21+
- Docker & Docker Compose
- Node.js 20+

### 启动步骤（完整微服务模式）

```bash
# 1. 克隆项目
git clone <repo-url> && cd TripDesigner

# 2. 配置环境变量
cp .env.example .env
# 编辑 .env，填入 AI_API_KEY

# 3. 构建并启动 Nacos、网关、身份服务、核心服务及中间件
docker compose --profile microservices up -d --build

# 可选：同时启动 Prometheus :9090 与 Grafana :3001
docker compose --profile microservices --profile observability up -d --build

# 4. 启动前端
cd frontend
npm install
npm run dev
# 访问 http://localhost:3000
```

网关入口为 `http://localhost:8080`，Nacos 控制台为 `http://localhost:8848/nacos`，Seata 控制台为 `http://localhost:7091`，RabbitMQ 控制台为 `http://localhost:15672`。数据库迁移只由 `trip-core-service` 执行，避免多个服务争抢 Flyway 锁。

只调试 Java 代码时可使用轻量 local 模式：

```bash
docker compose up -d postgres-trip redis-trip rabbitmq-trip
./mvnw -pl services/trip-core-service spring-boot:run
# 另一个终端
./mvnw -pl services/trip-gateway spring-boot:run
```

local 模式下身份路由暂时回落到 core-service，因此无需同时启动 identity-service；cloud 模式会自动切换到 Nacos 中的独立身份服务。

推荐的 AI 生成接口为 `POST /api/ai/workflow/generate/mq`。客户端应为一次用户操作生成一个 `X-Idempotency-Key`，网络重试时复用同一个值；服务会返回首次创建的工作流，不重复扣减额度或投递任务。

可靠异步链路还包含：Outbox 短事务 claim（Rabbit Confirm 不占数据库事务）、Inbox 租约与 fencing token、Agent 写工具事务幂等账本、工作流完成幂等，以及 cloud/prod 模式下 Redis Pub/Sub 跨实例结果扇出。知识库与 RAG 接口要求登录，抓取、写入、重建和清空还必须携带 `X-Internal-Token`。

***

## 详细文档

| 文档     | 路径                                         | 说明                       |
| ------ | ------------------------------------------ | ------------------------ |
| API 文档 | [docs/api.md](docs/api.md)                 | 完整的 RESTful API 接口列表     |
| 数据库设计  | [docs/database.md](docs/database.md)       | 表结构、字段说明、设计决策            |
| AI 工作流 | [docs/workflow.md](docs/workflow.md)       | 多智能体工作流设计、Agent 职责、个性化机制 |
| 开发指南   | [docs/development.md](docs/development.md) | 开发规范、命名约定、测试、部署          |
| 微服务架构 | [docs/microservices-architecture.md](docs/microservices-architecture.md) | 服务边界、流量、配置、数据与迁移策略 |
| 基础设施组件说明 | [docs/infrastructure-components.md](docs/infrastructure-components.md) | Outbox、Inbox、JaCoCo、Seata、RabbitMQ、Flyway 等机制的作用与边界 |
| 架构图 | [docs/架构图.png](docs/架构图.png) / [可编辑源文件](docs/架构图.drawio) | 当前微服务运行时拓扑与组件关系 |
| 后续体验优化 | [docs/user-experience-review.md](docs/user-experience-review.md) | 仅保留尚未完成的用户体验优化项与验收标准 |
| 后端面试业务深挖 | [inter/backend-business-deep-dive.md](inter/backend-business-deep-dive.md) | 业务矛盾、可靠消息、Agent 并发、价格 Provider、故障矩阵与面试讲解 |
| AI 质量评测 | [inter/evaluation/README.md](inter/evaluation/README.md) | 固定回归集、结果格式与可执行评分脚本 |

***
