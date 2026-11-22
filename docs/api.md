# API 文档

## 调用约定

- 客户端统一访问网关 `http://localhost:8080`，不得直接依赖 8081/8082 实例端口。
- 下表使用服务端原始路径；客户端请求时统一添加 `/api` 前缀。例如表中的 `POST /auth/login` 对应 `POST /api/auth/login`。
- `/auth/**`、`/user/**` 由 `trip-identity-service` 提供，其余接口当前由 `trip-core-service` 提供。
- `/internal/**` 仅供服务间调用，网关不对外暴露，且必须携带 `X-Internal-Token`。
- 除公开接口外，请求使用 `Authorization: Bearer <access-token>`；响应中的 `traceId` 可用于关联网关和下游日志。

## 认证模块

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/auth/register` | 用户注册 |
| POST | `/auth/login` | 用户登录 |
| POST | `/auth/refresh` | 刷新 Token |
| POST | `/auth/logout` | 用户登出 |

## 用户模块

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/user/me` | 获取当前用户信息 |
| PUT | `/user/me` | 更新用户信息 |

## 行程模块

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/trips` | 行程列表 |
| GET | `/trips/page?page=0&size=10` | 分页查询行程 |
| GET | `/trips/search?keyword=东京&page=0&size=10` | 关键词搜索行程 |
| POST | `/trips` | 创建行程 |
| GET | `/trips/{id}` | 行程详情（含 Days+Activities，Redis 缓存） |
| PUT | `/trips/{id}` | 更新行程 |
| DELETE | `/trips/{id}` | 删除行程 |
| PUT | `/trips/{id}/status` | 更新行程状态 |

### 行程日

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/trips/{tripId}/days` | 行程日列表 |
| POST | `/trips/{tripId}/days` | 添加行程日 |
| PUT | `/trips/{tripId}/days/{dayId}` | 更新行程日 |
| DELETE | `/trips/{tripId}/days/{dayId}` | 删除行程日 |

### 单日局部改程

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/trips/{tripId}/days/{dayId}/optimization/preview` | 提交 `instruction`（1–1000 字符）、本次锁定的 `lockedActivityIds` 和可选的 `timeWindow`，生成调整预览 |
| POST | `/trips/{tripId}/days/{dayId}/optimization/{previewId}/confirm` | 按服务端保存的预览一次性应用所有改动，无需请求体，可用同一 ID 重试 |

例如，只重排当天 12:00 至 18:00，同时保留已预约的活动 42，可以提交以下请求体。

```json
{
  "instruction": "下午下雨，改为室内活动",
  "lockedActivityIds": [42],
  "timeWindow": { "startTime": "12:00", "endTime": "18:00" }
}
```

时段使用行程当天的本地时间，精确到分钟，开始须早于结束。只有原起止时间完整、时长为正且完全落在时段内的未锁定活动可调整。调整后的活动也须完全落在该时段内，可以恰好在 12:00 开始或 18:00 结束。跨越边界、时间未定、已锁定及其他日期的活动保持原样。省略 `timeWindow` 或传 `null` 时沿用全天模式。

预览返回 `dayId`、`previewId`、本次 `timeWindow` 和 `changes`。每个变更包含 `activityId` 与 `before`、`after` 两套活动名称、起止时间和地点。没有可应用的调整时，`changes` 为空，跳过确认。确认只需要预览 ID，服务端按预览保存的时段核对变更。

每份预览有效期为 30 分钟。确认时若当天活动、行程日或目的地已变化，接口返回业务码 `409`，客户端应刷新并重新预览。

### 活动

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/trips/{tripId}/days/{dayId}/activities` | 行程日活动列表 |
| POST | `/trips/{tripId}/days/{dayId}/activities` | 添加活动 |
| PUT | `/trips/{tripId}/days/{dayId}/activities/{activityId}` | 更新活动 |
| DELETE | `/trips/{tripId}/days/{dayId}/activities/{activityId}` | 删除活动 |

## 对话模块

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/conversations` | 会话列表 |
| POST | `/conversations` | 创建会话 |
| GET | `/conversations/{id}` | 会话详情 |
| PUT | `/conversations/{id}` | 更新会话标题 |
| DELETE | `/conversations/{id}` | 删除会话 |
| GET | `/conversations/{id}/messages` | 会话消息列表 |
| POST | `/conversations/{id}/messages` | 添加消息 |

## 目的地模块

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/destinations` | 目的地列表 |
| POST | `/destinations` | 创建目的地 |
| GET | `/destinations/{id}` | 目的地详情 |
| PUT | `/destinations/{id}` | 更新目的地 |
| DELETE | `/destinations/{id}` | 删除目的地 |

## AI 行程生成

| 方法 | 路径 | 鉴权 | 说明 |
|------|------|------|------|
| POST | `/ai/trip/generate` | 是 | 单 Agent 生成行程 |
| POST | `/ai/trip/generate/async` | 是 | 异步生成行程 |
| POST | `/ai/trip/chat` | 是 | 与已有行程对话以优化 |
| GET | `/ai/trip/{tripId}` | 是 | 获取生成的行程详情 |
| GET | `/ai/smoke` | 是 | AI 模型冒烟测试 |

## 多 Agent 工作流

| 方法 | 路径 | 鉴权 | 说明 |
|------|------|------|------|
| POST | `/ai/workflow/generate` | 是 | 同步执行完整工作流，可能长时间阻塞 |
| POST | `/ai/workflow/generate/async` | 是 | JVM 内异步执行；服务器重启会丢失任务 |
| POST | `/ai/workflow/generate/mq` | 是 | 可靠异步生成；配额、幂等、Outbox、RabbitMQ |
| POST | `/ai/workflow/generate/stream` | 是 | 通过 SSE 实时返回 Agent 进度和内容 |
| GET | `/ai/workflow/active` | 是 | 返回当前用户最近一个 `PENDING/RUNNING` 工作流；没有时 `data` 为 `null` |
| GET | `/ai/workflow/{sessionId}` | 是 | 查看本人工作流的会话状态和步骤详情 |
| POST | `/ai/workflow/{sessionId}/cancel` | 是 | 取消本人的工作流；状态落库，执行实例会在步骤边界感知 |
| GET | `/ai/workflow/trip/{tripId}` | 是 | 查询本人由工作流生成的行程详情 |

### 工作流详情

`GET /ai/workflow/{sessionId}` 和 `GET /ai/workflow/active` 的非空数据结构如下：

```json
{
  "session": {
    "id": 101,
    "conversationId": 202,
    "userId": 1,
    "status": "RUNNING",
    "errorMessage": null,
    "createdAt": "2026-07-30T02:00:00Z",
    "updatedAt": "2026-07-30T02:01:00Z",
    "completedAt": null
  },
  "steps": [
    {
      "id": 301,
      "sessionId": 101,
      "agentName": "planner",
      "status": "COMPLETED",
      "outputResult": "...",
      "errorMessage": null,
      "iteration": 1,
      "startedAt": "2026-07-30T02:00:01Z",
      "completedAt": "2026-07-30T02:00:20Z"
    }
  ]
}
```

详情查询和取消操作都会校验工作流归属。工作流正常结束时状态写为 `COMPLETED`，用户取消时写为 `CANCELLED`。

### 可靠异步提交

`POST /ai/workflow/generate/mq` 是推荐的生成方式。请求可携带：

```http
X-Idempotency-Key: ai-plan-20260801-001
```

Key 允许 1–64 个字母、数字及 `.`、`_`、`:`、`-`。同一次用户操作的超时重试必须复用同一个 Key；相同 Key 会返回首次创建的工作流，不会重复扣减 AI 配额或重复投递消息。未提供时服务端生成 UUID，但客户端将无法跨请求主动去重。

成功响应的 `data` 示例：

```json
{
  "requestId": "ai-plan-20260801-001",
  "sessionId": 101,
  "conversationId": 202,
  "status": "RUNNING",
  "duplicate": false,
  "quotaRemaining": 19,
  "progressUrl": "/ai/workflow/101",
  "websocketUrl": "/ws/workflow/101"
}
```

`duplicate=true` 表示这是幂等重放。额度不足返回业务码 `5002`；identity-service 或 Seata 不可用时返回服务不可用/调用失败，不会创建一个缺少配额预留的工作流。

## 体验分享

| 方法 | 路径 | 鉴权 | 说明 |
|------|------|------|------|
| POST | `/experiences` | 是 | 创建旅行体验 |
| GET | `/experiences` | 是 | 获取所有体验 |
| GET | `/experiences/{id}` | 是 | 获取单条体验详情 |
| GET | `/experiences/trip/{tripId}` | 是 | 获取某行程的所有体验 |
| PUT | `/experiences/{id}` | 是 | 更新体验 |
| DELETE | `/experiences/{id}` | 是 | 删除体验 |

## 用户偏好 & 记忆

| 方法 | 路径 | 鉴权 | 说明 |
|------|------|------|------|
| POST | `/memory/preferences` | 是 | 保存用户偏好 |
| GET | `/memory/preferences` | 是 | 获取所有偏好 |
| GET | `/memory/preferences/{id}` | 是 | 获取单条偏好详情 |
| DELETE | `/memory/preferences/{id}` | 是 | 删除偏好 |
| POST | `/memory/trip-memories` | 是 | 保存旅行记忆 |
| GET | `/memory/trip-memories` | 是 | 获取所有旅行记忆 |
| GET | `/memory/summary` | 是 | 获取偏好+记忆摘要 |

## 旅行社区

| 方法 | 路径 | 鉴权 | 说明 |
|------|------|------|------|
| GET | `/community/posts` | 是 | 帖子列表 |
| POST | `/community/posts` | 是 | 创建帖子 |
| GET | `/community/posts/{id}` | 是 | 帖子详情 |
| PUT | `/community/posts/{id}` | 是 | 更新帖子 |
| DELETE | `/community/posts/{id}` | 是 | 删除帖子 |
| POST | `/community/posts/{id}/comments` | 是 | 添加评论 |
| POST | `/community/posts/{id}/like` | 是 | 点赞/取消点赞 |
| POST | `/community/posts/{id}/favorite` | 是 | 收藏/取消收藏 |

## 旅行组队

| 方法 | 路径 | 鉴权 | 说明 |
|------|------|------|------|
| GET | `/teams` | 是 | 队伍列表 |
| POST | `/teams` | 是 | 创建队伍 |
| GET | `/teams/{id}` | 是 | 队伍详情 |
| POST | `/teams/{id}/apply` | 是 | 申请加入队伍 |
| PUT | `/teams/{id}/applications/{applicationId}` | 是 | 审核申请 |
| GET | `/teams/{id}/members` | 是 | 队伍成员列表 |

## 价格监测

| 方法 | 路径 | 鉴权 | 说明 |
|------|------|------|------|
| POST | `/price-monitors` | 是 | 创建价格监测 |
| GET | `/price-monitors` | 是 | 监测列表 |
| GET | `/price-monitors/{id}` | 是 | 监测详情 |
| GET | `/price-monitors/alerts` | 是 | 当前用户最近 100 条持久化站内价格提醒 |
| PUT | `/price-monitors/{id}/cancel` | 是 | 停止监测 |
| DELETE | `/price-monitors/{id}` | 是 | 删除监测 |
| GET | `/price-monitors/trains` | 是 | 运维/调试时查询路线内的火车价格候选项，不绑定具体监测 |

创建机票或火车监测时传入路线和出行日期范围，不选择舱位/席别表示监测全部候选项：

```json
{
  "monitorType": "TRAIN",
  "departure": "北京",
  "destination": "上海",
  "travelStartDate": "2026-08-10",
  "travelEndDate": "2026-09-08",
  "ticketClass": null,
  "targetPrice": 500
}
```

日期范围最长 90 天，开始日期不能早于当天。系统每小时通过 `PriceQuoteProvider` 查询范围内的候选报价，并把最低可用价格写入 `currentPrice`；`ticketClass` 仅作为可选过滤条件。当前仓库已实现基于本地铁路库存的真实车次 Provider；航班、酒店等外部来源预留统一接入契约，在未配置供应商时只会使用可关闭的本地模拟 fallback，不能视为真实供应商报价。范围结束后监测自动转为 `EXPIRED`。

`GET /price-monitors/trains` 返回的候选项包含 `serviceDate`。铁路库存中的 `serviceDate` 为 `NULL` 时表示本地每日运行模板，否则只匹配实际开行日期。

达到目标价时，监测状态和 `price_alerts` 站内提醒在同一短事务落库；`GET /price-monitors/alerts` 可验证提醒生成。当前仍未接入邮件、短信或移动推送，也未实现已读状态更新与渠道失败重试。

## 多模态

| 方法 | 路径 | 鉴权 | 说明 |
|------|------|------|------|
| POST | `/multimodal/upload` | 是 | 上传图片识别 |

## 全球旅行知识库

| 方法 | 路径 | 鉴权 | 说明 |
|------|------|------|------|
| POST | `/knowledge/crawl` | JWT + 内部令牌 | 触发数据采集 |
| POST | `/knowledge/embed` | JWT + 内部令牌 | 手动嵌入内容 |
| POST | `/knowledge/reindex` | JWT + 内部令牌 | 重建索引 |
| GET | `/knowledge/search` | 是 | 知识检索（支持向量搜索、混合搜索、MMR） |
| GET | `/knowledge/poi/{id}` | 是 | 获取 POI 详情 |
| GET | `/knowledge/city/{id}` | 是 | 获取城市详情 |
| GET | `/knowledge/country/{id}` | 是 | 获取国家详情 |
| GET | `/knowledge/cities` | 是 | 城市列表（支持按国家筛选） |
| GET | `/knowledge/pois` | 是 | POI 列表（支持按城市、分类筛选） |
| GET | `/knowledge/stats` | 是 | 知识库统计信息 |
| GET | `/knowledge/relations/{entityType}/{entityId}` | 是 | 获取知识图谱关系 |

知识库管理写操作，以及 `/rag/knowledge` 下的添加、抓取、索引和清空操作，除 Bearer Token 外还必须携带 `X-Internal-Token`。`/rag/**`、`/knowledge/**`、`/xiaohongshu/**`、`/ai/smoke` 和 `/ai/tool-smoke` 均不再匿名开放。

### 搜索参数

| 参数 | 类型 | 必填 | 说明 |
|------|------|------|------|
| query | string | 是 | 搜索查询词 |
| entityType | string | 否 | 实体类型：COUNTRY/CITY/POI/RESTAURANT/HOTEL/TRAVEL_GUIDE/ROUTE |
| cityId | long | 否 | 城市 ID 筛选 |
| countryId | long | 否 | 国家 ID 筛选 |
| category | string | 否 | 分类筛选 |
| language | string | 否 | 语言筛选，默认 en |
| topK | int | 否 | 返回数量，默认 5 |
| similarityThreshold | double | 否 | 相似度阈值，默认 0.5 |
| useMmr | boolean | 否 | 是否使用 MMR，默认 false |
| useHybridSearch | boolean | 否 | 是否使用混合搜索，默认 false |

## 响应格式

所有 API 返回统一格式：

```json
{
  "code": 0,
  "message": "success",
  "data": {},
  "traceId": "abc-123"
}
```

| 字段 | 类型 | 说明 |
|------|------|------|
| code | int | 状态码，0 表示成功 |
| message | string | 提示信息 |
| data | any | 响应数据 |
| traceId | string | 请求追踪 ID |

## 错误码

| 错误码 | 说明 |
|--------|------|
| 1001 | 无效 Token |
| 1002 | Refresh Token 已撤销 |
| 1003 | 登录凭证无效 |
| 2001 | 邮箱已存在 |
| 2002 | 用户不存在 |
| 3001 | 行程不存在 |
| 3002 | 行程不属于当前用户 |
| 4001 | 对话不存在 |
| 4002 | 对话不属于当前用户 |
| 5001 | AI 生成失败 |
| 8001 | 权限不足 |
