# 数据库设计

## 设计原则

1. **乐观锁**: 所有表使用 `version` 字段 + MyBatis Plus `@Version` 注解管理并发
2. **审计字段**: `created_at` / `updated_at` 通过 MyBatis Plus 自动填充
3. **JSON 字段**: PostgreSQL 的 JSON/JSONB 类型存储偏好数据、标签数组等
4. **软删除**: 采用状态控制，不使用物理删除

## 微服务数据所有权

- `trip-identity-service` 是 `users`、`user_ai_quotas`、`ai_quota_reservations` 及 Redis Refresh Token 的业务所有者。
- `trip-core-service` 是其余现有业务表、`ai_generation_submissions`、`mq_outbox`、`mq_inbox` 的所有者，并且是当前唯一执行 Flyway 的服务。
- 当前迁移阶段复用同一个 PostgreSQL 实例；新代码不得跨服务直接写入对方拥有的表。
- core-service 对用户资料的读取已改为 OpenFeign；下一阶段将身份数据迁入独立 schema/数据库，高流量展示场景可再引入用户快照。
- 跨服务一致性默认使用本地事务、Outbox、幂等消费者和补偿流程，不新增跨库外键；AI 配额预留和工作流提交使用 Seata AT 短事务。
- 每个参与 Seata AT 的业务数据库都必须有官方结构的 `undo_log`。

## Flyway 迁移

数据库迁移脚本位于 `services/trip-core-service/src/main/resources/db/migration/`，目前由 core-service 单点执行：

| 版本 | 作用 |
|------|------|
| V1 | 创建核心业务表与 pgvector 扩展 |
| V2 | 创建全球旅行知识库相关表与索引 |
| V3 | 扩展 `users.password_hash` 长度 |
| V4 | 增加运行中工作流恢复索引 |
| V5 | 修复历史工作流完成状态 |
| V6 | 增加 Seata、AI 配额、幂等提交和 MQ Outbox/Inbox 表 |
| V7 | 为配额预留补充剩余额度快照 |
| V8 | 将价格监测从固定时刻改为路线与出行日期范围 |
| V9 | 修正车次库存字段映射，增加开行日期、耗时、车型及路线日期价格索引 |
| V10 | 增加 Outbox claim token、Inbox 处理租约及陈旧任务恢复索引 |
| V11 | 增加 Agent 写工具事务幂等账本 `ai_tool_executions` |
| V12 | 增加分布式定时任务租约和持久化价格提醒 |
| V13 | 为 Inbox 增加 fencing token，并增加工作流完成幂等表 |

已经在任何环境执行过的迁移文件不得修改，否则 Flyway 会因 checksum mismatch 拒绝启动。结构变更必须新增更高版本迁移；只有确认数据库结构与本地脚本完全一致时，才可对目标环境执行 `flyway repair`。

## 表结构

### users — 用户表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| email | VARCHAR(255) | 邮箱（登录名，唯一） |
| password_hash | VARCHAR(255) | 密码哈希 |
| nickname | VARCHAR(100) | 昵称 |
| status | VARCHAR(20) | ACTIVE/DISABLED |
| created_at | TIMESTAMPTZ | 创建时间 |
| updated_at | TIMESTAMPTZ | 更新时间 |
| version | INT | 乐观锁 |

### trips — 行程表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| user_id | BIGINT | 所属用户 ID |
| title | VARCHAR(255) | 标题 |
| description | TEXT | 描述 |
| destination_name | VARCHAR(100) | 目的地 |
| status | VARCHAR(20) | DRAFT/PLANNING/CONFIRMED/COMPLETED/CANCELLED |
| start_date | DATE | 开始日期 |
| end_date | DATE | 结束日期 |
| budget | DECIMAL(12,2) | 预算 |
| version | INT | 乐观锁 |

### trip_days — 行程日表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| trip_id | BIGINT | 所属行程 ID |
| day_number | INT | 第几天 |
| date | DATE | 日期 |
| title | VARCHAR(255) | 主题 |
| description | TEXT | 描述 |
| version | INT | 乐观锁 |

### trip_activities — 活动表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| trip_day_id | BIGINT | 所属行程日 ID |
| name | VARCHAR(255) | 活动名称 |
| description | TEXT | 描述 |
| start_time | TIME | 开始时间 |
| end_time | TIME | 结束时间 |
| category | VARCHAR(50) | sightseeing/dining/transport/accommodation/shopping/other |
| place | VARCHAR(255) | 地点 |
| notes | TEXT | 备注 |
| sort_order | INT | 排序 |
| version | INT | 乐观锁 |

### destinations — 目的地表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| name | VARCHAR(255) | 名称 |
| description | TEXT | 描述 |
| country | VARCHAR(100) | 国家 |
| city | VARCHAR(100) | 城市 |
| latitude | DECIMAL(9,6) | 纬度 |
| longitude | DECIMAL(9,6) | 经度 |
| image_url | VARCHAR(500) | 图片 URL |
| status | VARCHAR(20) | ACTIVE/INACTIVE |
| version | INT | 乐观锁 |

### conversations — 对话表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| user_id | BIGINT | 用户 ID |
| title | VARCHAR(255) | 标题 |
| status | VARCHAR(20) | ACTIVE/ARCHIVED |
| last_message_at | TIMESTAMPTZ | 最后消息时间 |
| version | INT | 乐观锁 |

### conversation_messages — 对话消息表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| conversation_id | BIGINT | 对话 ID |
| user_id | BIGINT | 用户 ID |
| role | VARCHAR(20) | USER/ASSISTANT |
| content | TEXT | 消息内容 |
| metadata | JSONB | JSON 元数据 |
| version | INT | 乐观锁 |

### workflow_sessions — 工作流会话表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| conversation_id | BIGINT | 对话 ID |
| user_id | BIGINT | 用户 ID |
| status | VARCHAR(20) | PENDING/RUNNING/COMPLETED/FAILED/CANCELLED |
| error_message | TEXT | 错误信息 |
| created_at | TIMESTAMPTZ | 创建时间 |
| updated_at | TIMESTAMPTZ | 更新时间 |
| completed_at | TIMESTAMPTZ | 完成时间 |

运行中任务恢复通过部分索引 `idx_workflow_sessions_user_active_created` 查询当前用户最近的 `PENDING/RUNNING` 会话。

### workflow_steps — 工作流步骤表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| session_id | BIGINT | 会话 ID |
| agent_name | VARCHAR(50) | Agent 名称 |
| status | VARCHAR(20) | PENDING/RUNNING/COMPLETED/FAILED |
| input_context | TEXT | 输入上下文 |
| output_result | TEXT | 输出结果 |
| error_message | TEXT | 错误信息 |
| iteration | INT | 重试次数 |
| started_at | TIMESTAMPTZ | 开始时间 |
| completed_at | TIMESTAMPTZ | 完成时间 |
| created_at | TIMESTAMPTZ | 创建时间 |
| updated_at | TIMESTAMPTZ | 更新时间 |

### user_ai_quotas / ai_quota_reservations — AI 配额

`user_ai_quotas` 保存用户剩余生成次数和乐观版本；首次使用时按 `AI_INITIAL_QUOTA` 惰性初始化。`ai_quota_reservations` 以请求 ID 为主键记录一次额度预留，使 OpenFeign 超时重试和全局事务重试不会重复扣减。

### ai_generation_submissions — AI 幂等提交

以 `request_id` 为主键，记录用户、会话、对话和首次提交后的剩余额度。重复的 `X-Idempotency-Key` 直接返回该记录，不创建第二个工作流。

### mq_outbox — 待发布事件

业务事务内写入序列化后的工作流任务。发布器只在短事务内使用 `FOR UPDATE SKIP LOCKED` claim 事件并写入 `claim_token`，事务提交后才执行 RabbitMQ 网络发送；Confirm 成功或失败通过 token 条件更新，陈旧 Worker 不能覆盖新 claim。失败事件按退避策略重试，最终转为 `DEAD`。

### mq_inbox — 消费幂等

以消息 ID 为主键记录 `PROCESSING/COMPLETED/FAILED` 状态。`processing_deadline` 与 `claim_token` 组成可续租且有 fencing 的处理权：进程崩溃后租约到期可重领，旧 Worker 的心跳、完成或失败回写会被拒绝。正在租用的重复消息进入延迟队列，已完成消息直接跳过。

### ai_tool_executions / workflow_completions — AI 副作用幂等

`ai_tool_executions` 以工作流、Agent、工具名和规范化参数的 SHA-256 为唯一键，工具账本与行程业务写入在同一本地事务完成。`workflow_completions` 以 `session_id` 为主键，保证最终对话消息和完成状态只提交一次；会话终态更新只接受 `PENDING/RUNNING`，避免取消、失败和完成并发互相覆盖。

### distributed_job_locks / price_alerts — 调度与提醒

`distributed_job_locks` 使用数据库时间维护任务租约，避免多个 core 实例同时执行价格扫描。`price_alerts` 按 `monitor_id` 唯一，和触发后的监测状态在单条短事务内落库；用户可通过价格提醒 API 查询最近记录。

### undo_log — Seata AT 回滚日志

由 Seata Resource Manager 管理，业务代码不得直接写入。服务拆分为独立数据库后，各参与 AT 事务的数据库都需要创建此表并独立清理历史回滚记录。

### experiences — 旅行体验表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| user_id | BIGINT | 用户 ID |
| trip_id | BIGINT | 行程 ID（可选） |
| trip_day_id | BIGINT | 行程日 ID（可选） |
| trip_activity_id | BIGINT | 活动 ID（可选） |
| title | VARCHAR(255) | 标题 |
| content | TEXT | 内容 |
| rating | INT | 1-5 评分 |
| tags | JSONB | 标签数组 |
| media_urls | JSONB | 媒体链接数组 |
| status | VARCHAR(20) | PUBLISHED/DRAFT |
| version | INT | 乐观锁 |

### user_preferences — 用户偏好表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| user_id | BIGINT | 用户 ID |
| category | VARCHAR(50) | 偏好类别 |
| data | JSONB | 偏好数据 |
| source | VARCHAR(20) | MANUAL/AI_DISCOVERED |
| version | INT | 乐观锁 |

### trip_memories — 旅行记忆表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| user_id | BIGINT | 用户 ID |
| trip_id | BIGINT | 行程 ID |
| memory_type | VARCHAR(50) | PREFERENCE_DISCOVERED/HIGHLIGHT/LESSON_LEARNED/LOWLIGHT/ADVICE |
| content | TEXT | 内容 |
| tags | JSONB | 标签数组 |
| version | INT | 乐观锁 |

### community_posts — 社区帖子表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| user_id | BIGINT | 用户 ID |
| title | VARCHAR(255) | 标题 |
| content | TEXT | 内容 |
| category | VARCHAR(50) | 分类 |
| tags | JSONB | 标签数组 |
| status | VARCHAR(20) | PUBLISHED/DRAFT |
| like_count | INT | 点赞数 |
| comment_count | INT | 评论数 |
| version | INT | 乐观锁 |

### community_comments — 社区评论表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| post_id | BIGINT | 帖子 ID |
| user_id | BIGINT | 用户 ID |
| content | TEXT | 评论内容 |
| parent_id | BIGINT | 父评论 ID（支持回复） |
| version | INT | 乐观锁 |

### travel_teams — 旅行队伍表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| user_id | BIGINT | 创建者 ID |
| name | VARCHAR(100) | 队伍名称 |
| description | TEXT | 描述 |
| destination | VARCHAR(100) | 目的地 |
| start_date | DATE | 出发日期 |
| end_date | DATE | 返回日期 |
| max_members | INT | 最大人数 |
| status | VARCHAR(20) | OPEN/CLOSED/COMPLETED |
| version | INT | 乐观锁 |

### team_members — 队伍成员表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| team_id | BIGINT | 队伍 ID |
| user_id | BIGINT | 用户 ID |
| role | VARCHAR(20) | LEADER/MEMBER |
| joined_at | TIMESTAMPTZ | 加入时间 |

### team_applications — 队伍申请表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| team_id | BIGINT | 队伍 ID |
| user_id | BIGINT | 申请人 ID |
| message | TEXT | 申请理由 |
| status | VARCHAR(20) | PENDING/APPROVED/REJECTED |
| version | INT | 乐观锁 |

### price_monitors — 价格监测表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| user_id | BIGINT | 用户 ID |
| monitor_type | VARCHAR(20) | FLIGHT/TRAIN/HOTEL |
| departure | VARCHAR(100) | 出发地 |
| destination | VARCHAR(100) | 目的地 |
| travel_start_date | DATE | 监测的出行日期范围起点 |
| travel_end_date | DATE | 监测的出行日期范围终点（不早于起点） |
| target_price | DECIMAL(10,2) | 目标价格 |
| current_price | DECIMAL(10,2) | 当前检查周期内全部候选项的最低价 |
| ticket_class | VARCHAR(20) | 座位等级 |
| price_history | JSONB | 价格历史记录 |
| status | VARCHAR(20) | ACTIVE/TRIGGERED/EXPIRED/CANCELLED |
| version | INT | 乐观锁 |

机票和火车监测以 `departure + destination + travel_start_date + travel_end_date` 定义范围；`ticket_class` 为空时覆盖全部舱位或席别。固定的 `departure_time`、`arrival_time` 已在 V8 移除。

### train_ticket_info — 火车票信息表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| train_number | VARCHAR(50) | 车次 |
| departure_station | VARCHAR(100) | 出发站 |
| arrival_station | VARCHAR(100) | 到达站 |
| service_date | DATE | 开行日期；NULL 表示每日时刻模板 |
| departure_time | TIME | 出发时间 |
| arrival_time | TIME | 到达时间 |
| ticket_class | VARCHAR(20) | 座位等级 |
| price | DECIMAL(10,2) | 价格 |
| duration_minutes | INT | 预计耗时（分钟） |
| train_type | VARCHAR(32) | 车型 |
| updated_at | TIMESTAMPTZ | 更新时间 |

V9 修复了早期实体使用 `departure/destination` 而数据库实际使用
`departure_station/arrival_station` 的映射差异。路线价格查询使用
`departure_station + arrival_station + service_date + ticket_class + price` 联合索引；
真实供应商数据应写入明确的 `service_date`，NULL 仅用于本地每日时刻模板。

### multimodal_uploads — 多模态上传表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| user_id | BIGINT | 用户 ID |
| file_name | VARCHAR(255) | 文件名 |
| file_path | VARCHAR(500) | 文件路径 |
| file_type | VARCHAR(50) | 文件类型 |
| file_size | BIGINT | 文件大小 |
| recognition_result | JSONB | AI 识别结果 |
| status | VARCHAR(20) | UPLOADED/RECOGNIZING/COMPLETED/FAILED |
| version | INT | 乐观锁 |

## 全球旅行知识库

### kb_countries — 国家表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| name | VARCHAR(255) | 名称 |
| iso_code2 | VARCHAR(2) | ISO 2位代码 |
| iso_code3 | VARCHAR(3) | ISO 3位代码 |
| continent | VARCHAR(100) | 大洲 |
| capital | VARCHAR(100) | 首都 |
| currency_code | VARCHAR(3) | 货币代码 |
| languages | JSONB | 语言列表 |
| latitude | DECIMAL(9,6) | 纬度 |
| longitude | DECIMAL(9,6) | 经度 |
| metadata | JSONB | 元数据 |
| source | VARCHAR(50) | 数据源 |
| source_id | VARCHAR(255) | 源 ID |
| content_hash | VARCHAR(64) | 内容哈希 |
| last_synced_at | TIMESTAMPTZ | 最后同步时间 |
| version | INT | 乐观锁 |

### kb_cities — 城市表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| country_id | BIGINT | 国家 ID |
| name | VARCHAR(255) | 名称 |
| name_local | VARCHAR(255) | 本地名称 |
| timezone | VARCHAR(50) | 时区 |
| population | INT | 人口 |
| latitude | DECIMAL(9,6) | 纬度 |
| longitude | DECIMAL(9,6) | 经度 |
| metadata | JSONB | 元数据 |
| source | VARCHAR(50) | 数据源 |
| source_id | VARCHAR(255) | 源 ID |
| content_hash | VARCHAR(64) | 内容哈希 |
| last_synced_at | TIMESTAMPTZ | 最后同步时间 |
| version | INT | 乐观锁 |

### kb_pois — 兴趣点表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| city_id | BIGINT | 城市 ID |
| name | VARCHAR(255) | 名称 |
| name_local | VARCHAR(255) | 本地名称 |
| category | VARCHAR(50) | 分类 |
| subcategory | VARCHAR(50) | 子分类 |
| description | TEXT | 描述 |
| latitude | DECIMAL(9,6) | 纬度 |
| longitude | DECIMAL(9,6) | 经度 |
| address | VARCHAR(500) | 地址 |
| opening_hours | JSONB | 营业时间 |
| price_info | JSONB | 价格信息 |
| contact_info | JSONB | 联系方式 |
| rating | DECIMAL(3,2) | 评分 |
| review_count | INT | 评论数 |
| metadata | JSONB | 元数据 |
| source | VARCHAR(50) | 数据源 |
| source_id | VARCHAR(255) | 源 ID |
| content_hash | VARCHAR(64) | 内容哈希 |
| last_synced_at | TIMESTAMPTZ | 最后同步时间 |
| version | INT | 乐观锁 |

### kb_travel_guides — 旅行指南表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| city_id | BIGINT | 城市 ID |
| country_id | BIGINT | 国家 ID |
| title | VARCHAR(255) | 标题 |
| language | VARCHAR(10) | 语言 |
| content | TEXT | 内容 |
| summary | TEXT | 摘要 |
| sections | JSONB | 章节列表 |
| metadata | JSONB | 元数据 |
| source | VARCHAR(50) | 数据源 |
| source_id | VARCHAR(255) | 源 ID |
| content_hash | VARCHAR(64) | 内容哈希 |
| last_synced_at | TIMESTAMPTZ | 最后同步时间 |
| version | INT | 乐观锁 |

### kb_restaurants — 餐厅表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| city_id | BIGINT | 城市 ID |
| name | VARCHAR(255) | 名称 |
| name_local | VARCHAR(255) | 本地名称 |
| cuisine_type | VARCHAR(100) | 菜系 |
| price_range | VARCHAR(10) | 价格范围 |
| address | VARCHAR(500) | 地址 |
| latitude | DECIMAL(9,6) | 纬度 |
| longitude | DECIMAL(9,6) | 经度 |
| opening_hours | JSONB | 营业时间 |
| contact_info | JSONB | 联系方式 |
| rating | DECIMAL(3,2) | 评分 |
| review_count | INT | 评论数 |
| metadata | JSONB | 元数据 |
| source | VARCHAR(50) | 数据源 |
| source_id | VARCHAR(255) | 源 ID |
| content_hash | VARCHAR(64) | 内容哈希 |
| last_synced_at | TIMESTAMPTZ | 最后同步时间 |
| version | INT | 乐观锁 |

### kb_hotels — 酒店表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| city_id | BIGINT | 城市 ID |
| name | VARCHAR(255) | 名称 |
| name_local | VARCHAR(255) | 本地名称 |
| category | VARCHAR(50) | 分类 |
| star_rating | INT | 星级 |
| address | VARCHAR(500) | 地址 |
| latitude | DECIMAL(9,6) | 纬度 |
| longitude | DECIMAL(9,6) | 经度 |
| amenities | JSONB | 设施列表 |
| room_info | JSONB | 房间信息 |
| contact_info | JSONB | 联系方式 |
| rating | DECIMAL(3,2) | 评分 |
| review_count | INT | 评论数 |
| price_from | DECIMAL(10,2) | 最低价格 |
| currency_code | VARCHAR(3) | 货币代码 |
| metadata | JSONB | 元数据 |
| source | VARCHAR(50) | 数据源 |
| source_id | VARCHAR(255) | 源 ID |
| content_hash | VARCHAR(64) | 内容哈希 |
| last_synced_at | TIMESTAMPTZ | 最后同步时间 |
| version | INT | 乐观锁 |

### kb_routes — 路线表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| from_city_id | BIGINT | 出发城市 ID |
| to_city_id | BIGINT | 到达城市 ID |
| route_type | VARCHAR(50) | 路线类型 |
| distance_km | DECIMAL(10,2) | 距离(公里) |
| estimated_duration | JSONB | 预计时长 |
| transportation_methods | JSONB | 交通方式 |
| description | TEXT | 描述 |
| metadata | JSONB | 元数据 |
| source | VARCHAR(50) | 数据源 |
| source_id | VARCHAR(255) | 源 ID |
| content_hash | VARCHAR(64) | 内容哈希 |
| last_synced_at | TIMESTAMPTZ | 最后同步时间 |
| version | INT | 乐观锁 |

### kb_knowledge_chunks — 知识块表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| entity_type | VARCHAR(50) | 实体类型 |
| entity_id | BIGINT | 实体 ID |
| chunk_type | VARCHAR(50) | 块类型 |
| chunk_index | INT | 块索引 |
| title | VARCHAR(255) | 标题 |
| content | TEXT | 内容 |
| content_hash | VARCHAR(64) | 内容哈希 |
| embedding | vector(1536) | 向量嵌入 |
| metadata | JSONB | 元数据 |
| language | VARCHAR(10) | 语言 |
| token_count | INT | 令牌数 |
| source | VARCHAR(50) | 数据源 |
| source_id | VARCHAR(255) | 源 ID |
| version | INT | 乐观锁 |

### kb_knowledge_sources — 知识源表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| source_type | VARCHAR(50) | 源类型 |
| source_url | VARCHAR(500) | 源 URL |
| source_id | VARCHAR(255) | 源 ID |
| entity_type | VARCHAR(50) | 实体类型 |
| entity_id | BIGINT | 实体 ID |
| raw_content | TEXT | 原始内容 |
| content_hash | VARCHAR(64) | 内容哈希 |
| fetched_at | TIMESTAMPTZ | 获取时间 |
| etag | VARCHAR(255) | ETag |
| last_modified | VARCHAR(100) | 最后修改时间 |
| status | VARCHAR(20) | 状态 |
| error_message | TEXT | 错误信息 |
| retry_count | INT | 重试次数 |
| version | INT | 乐观锁 |

### kb_knowledge_relations — 知识关系表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| from_entity_type | VARCHAR(50) | 源实体类型 |
| from_entity_id | BIGINT | 源实体 ID |
| to_entity_type | VARCHAR(50) | 目标实体类型 |
| to_entity_id | BIGINT | 目标实体 ID |
| relation_type | VARCHAR(50) | 关系类型 |
| weight | DECIMAL(3,2) | 权重 |
| metadata | JSONB | 元数据 |
| source | VARCHAR(50) | 数据源 |
| version | INT | 乐观锁 |

### kb_knowledge_tags — 知识标签表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| entity_type | VARCHAR(50) | 实体类型 |
| entity_id | BIGINT | 实体 ID |
| tag | VARCHAR(100) | 标签 |
| tag_type | VARCHAR(50) | 标签类型 |
| language | VARCHAR(10) | 语言 |
| version | INT | 乐观锁 |

### kb_images — 图片表

| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键 |
| entity_type | VARCHAR(50) | 实体类型 |
| entity_id | BIGINT | 实体 ID |
| url | VARCHAR(500) | URL |
| url_thumb | VARCHAR(500) | 缩略图 URL |
| caption | VARCHAR(255) | 标题 |
| alt_text | VARCHAR(255) | 替代文本 |
| width | INT | 宽度 |
| height | INT | 高度 |
| metadata | JSONB | 元数据 |
| source | VARCHAR(50) | 数据源 |
| source_id | VARCHAR(255) | 源 ID |
| version | INT | 乐观锁 |

## ER 图

```
users ─── 1:N ─── trips ─── 1:N ─── trip_days ─── 1:N ─── trip_activities
users ─── 1:N ─── conversations ─── 1:N ─── conversation_messages
users ─── 1:N ─── experiences
users ─── 1:N ─── user_preferences
users ─── 1:N ─── trip_memories
users ─── 1:N ─── community_posts ─── 1:N ─── community_comments
users ─── 1:N ─── travel_teams ─── 1:N ─── team_members
users ─── 1:N ─── team_applications
users ─── 1:N ─── price_monitors
users ─── 1:N ─── multimodal_uploads
workflow_sessions ─── 1:N ─── workflow_steps
```

## 知识库 ER 图

```
kb_countries ─── 1:N ─── kb_cities ─── 1:N ─── kb_pois
kb_countries ─── 1:N ─── kb_travel_guides
kb_cities ─── 1:N ─── kb_travel_guides
kb_cities ─── 1:N ─── kb_restaurants
kb_cities ─── 1:N ─── kb_hotels
kb_cities ─── 1:N ─── kb_routes (from_city_id, to_city_id)
kb_pois ─── 1:N ─── kb_knowledge_chunks
kb_travel_guides ─── 1:N ─── kb_knowledge_chunks
kb_restaurants ─── 1:N ─── kb_knowledge_chunks
kb_hotels ─── 1:N ─── kb_knowledge_chunks
kb_routes ─── 1:N ─── kb_knowledge_chunks
kb_knowledge_sources ─── 1:N ─── kb_knowledge_chunks
kb_knowledge_tags ─── N:N ─── (all entities via entity_type/entity_id)
kb_knowledge_relations ─── 1:N ─── (all entities via from/to entity_type/id)
kb_images ─── N:N ─── (all entities via entity_type/entity_id)
```

## 索引策略

| 表 | 索引 | 说明 |
|------|------|------|
| users | email (UNIQUE) | 登录查询 |
| trips | user_id, status | 列表查询 |
| trips | destination_name | 搜索 |
| conversations | user_id | 列表查询 |
| conversation_messages | conversation_id | 消息列表 |
| workflow_sessions | status | 按状态查询 |
| workflow_sessions | user_id, created_at DESC（仅 PENDING/RUNNING） | 当前用户运行中任务恢复 |
| workflow_steps | session_id, agent_name | 步骤查询 |
| community_posts | user_id, status, category | 帖子列表 |
| community_comments | post_id | 评论列表 |
| travel_teams | user_id, status | 队伍列表 |
| price_monitors | user_id, status | 监测列表 |

## 知识库索引策略

| 表 | 索引 | 说明 |
|------|------|------|
| kb_countries | iso_code2 (UNIQUE) | 快速查询 |
| kb_countries | name | 名称搜索 |
| kb_cities | country_id, name | 城市列表 |
| kb_cities | name | 名称搜索 |
| kb_pois | city_id, category | POI 列表 |
| kb_pois | city_id | 城市 POI |
| kb_pois | rating | 评分排序 |
| kb_restaurants | city_id, cuisine_type | 餐厅搜索 |
| kb_restaurants | rating | 评分排序 |
| kb_hotels | city_id, category | 酒店搜索 |
| kb_hotels | star_rating | 星级排序 |
| kb_knowledge_chunks | entity_type, entity_id | 实体块查询 |
| kb_knowledge_chunks | embedding (HNSW) | 向量检索 |
| kb_knowledge_chunks | content (GIN) | 全文检索 |
| kb_knowledge_sources | source_type, source_id | 源追踪 |
| kb_knowledge_relations | from_entity_type, from_entity_id | 关系查询 |
| kb_knowledge_relations | to_entity_type, to_entity_id | 反向关系 |
