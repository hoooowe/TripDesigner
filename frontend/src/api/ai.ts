import request from '@/utils/request'
import type { TripGenerationResult, TripGenerationTask, WorkflowDetailsVO } from '@/types/api'
// AI 相关 API 调用封装。
// 包含单 Agent 生成、多 Agent 工作流生成和工作流详情查询。


export const aiApi = {
  smoke: (prompt: string) => request.get('/ai/smoke', { params: { prompt } }),
  toolSmoke: (prompt: string) => request.get('/ai/tool-smoke', { params: { prompt } }),

  // Single agent generation
  generateTrip: (prompt: string) => request.post<TripGenerationResult>('/ai/trip/generate', { prompt }, { timeout: 600000 }),
  generateTripAsync: (prompt: string) => request.post<TripGenerationTask>('/ai/trip/generate/async', { prompt }),
  getTaskStatus: (taskId: number) => request.get<TripGenerationTask>(`/ai/trip/tasks/${taskId}`),
  listTasks: () => request.get<TripGenerationTask[]>('/ai/trip/tasks'),
  chatWithTrip: (prompt: string, tripId?: number) => request.post('/ai/trip/chat', { prompt, tripId }, { timeout: 600000 }),

  // Multi-agent workflow - synchronous (blocking)
  generateWorkflow: (prompt: string) => request.post<TripGenerationResult>('/ai/workflow/generate', { prompt }, { timeout: 600000 }),
  // Multi-agent workflow - RabbitMQ async (recommended)
  generateWorkflowMq: (prompt: string) => request.post('/ai/workflow/generate/mq', { prompt }),
  workflowDetails: (sessionId: number) => request.get<WorkflowDetailsVO>(`/ai/workflow/${sessionId}`),
  activeWorkflow: () => request.get<WorkflowDetailsVO | null>('/ai/workflow/active'),
  cancelWorkflow: (sessionId: number) => request.post(`/ai/workflow/${sessionId}/cancel`),
}
