# 性能验证

AI 提交接口只测试“鉴权、配额预留、幂等记录、Outbox 落库”的短链路，不把耗时且按量计费的 LLM 消费阶段混入 HTTP 吞吐指标。

```bash
BASE_URL=http://localhost:8080 \
ACCESS_TOKEN=<access-token> \
k6 run infra/loadtest/k6-ai-submission.js
```

默认门槛：错误率低于 1%，提交接口 P95 小于 1 秒。测试时同时观察：

- `trip_workflow_queue_wait_seconds`
- `trip_workflow_execution_seconds`
- RabbitMQ `messages_ready` / `messages_unacknowledged`
- PostgreSQL 连接池使用率
- JVM CPU、堆内存和 GC 暂停

仓库不预填虚构压测结果；每次面试演示前应记录机器规格、并发模型、数据量和实际结果。
