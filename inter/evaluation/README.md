# AI 行程质量评测

`ai-trip-eval-dataset.jsonl` 是固定回归集，覆盖预算、亲子、老人、多城市、饮食过敏、无障碍、雨天备选和时间冲突等业务约束；`evaluate_ai_trip.py` 负责计算可确定复现的结构化指标。

每次修改 Prompt、模型或 Agent 拓扑后，至少评估以下指标：

| 指标 | 计算方式 | 目标 |
|---|---|---:|
| 日期完整率 | 生成天数与请求天数一致的样本占比 | ≥ 95% |
| 硬约束满足率 | 预算、过敏、无障碍等明确约束满足数/约束总数 | ≥ 90% |
| 时间冲突率 | 同一天活动时间重叠数/活动总数 | ≤ 2% |
| 预算偏差率 | `max(0, 生成预算-用户预算)/用户预算` | ≤ 5% |
| 分类完整率 | 交通、餐饮、景点、住宿等必要类别覆盖率 | ≥ 90% |
| RAG 可追溯率 | 含知识来源标识的事实性推荐占比 | ≥ 80% |
| 单方案 Token 成本 | 所有 Agent 输入输出 Token 之和 | 持续记录，不伪造目标 |

自动规则适合检查日期、金额、分类和时间重叠；“路线是否合理”“推荐是否有吸引力”使用 1～5 分人工盲评。

## 执行方式

先用待评估模型生成 JSONL 结果（每行一个样本，`id` 必须与数据集一致），再运行：

```bash
python3 inter/evaluation/evaluate_ai_trip.py \
  --results /path/to/model-results.jsonl \
  --output /path/to/evaluation-report.json \
  --strict
```

结果最小结构如下。`days` 必须给出完整天数；活动时间采用 `HH:mm`；约束字段使用数据集中的原始标识。

```json
{
  "id": "cn-budget-3d",
  "days": [{"activities": [{"startTime": "09:00", "endTime": "11:00", "category": "sightseeing"}]}],
  "totalBudget": 2800,
  "constraintsSatisfied": ["family-friendly"],
  "factualRecommendations": 3,
  "citations": [{"source": "WIKIVOYAGE"}],
  "tokenUsage": 12345
}
```

`--strict` 在任一门槛未通过时返回非零退出码，可接入 CI。仓库不附带伪造的模型结果；展示报告时应同时保存模型名、Prompt/Agent 版本和运行日期。
