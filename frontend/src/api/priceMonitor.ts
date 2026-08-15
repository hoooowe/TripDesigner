import request from '@/utils/request'
import type { CreateMonitorRequest, PriceMonitorVO } from '@/types/api'

export const priceMonitorApi = {
  list: () => request.get<PriceMonitorVO[]>('/price-monitors'),
  get: (id: number) => request.get<PriceMonitorVO>(`/price-monitors/${id}`),
  create: (data: CreateMonitorRequest) => request.post<PriceMonitorVO>('/price-monitors', data),
  cancel: (id: number) => request.put(`/price-monitors/${id}/cancel`),
  delete: (id: number) => request.delete(`/price-monitors/${id}`),
}
