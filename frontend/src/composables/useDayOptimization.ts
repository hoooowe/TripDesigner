import { computed, ref, shallowRef, watch } from 'vue'
import type { ActivityPlan, DayOptimizationPreview, DayOptimizationRequest, OptimizationTimeWindow } from '@/types/api'

interface OptimizationApi {
  preview(dayId: number, request: DayOptimizationRequest): Promise<DayOptimizationPreview>
  confirm(dayId: number, previewId: string): Promise<void>
  reload(): Promise<void>
}

type ActivityTimes = Pick<ActivityPlan, 'startTime' | 'endTime'>
type ActivityChoice = ActivityTimes & { id: number; name: string }

const minuteTime = /^([01]\d|2[0-3]):[0-5]\d$/
const activityTime = /^([01]\d|2[0-3]):[0-5]\d(?::[0-5]\d(?:\.\d{1,9})?)?$/

function secondsSinceMidnight(value: string | null) {
  if (!value || !activityTime.test(value)) return NaN
  const [hour, minute, second = '0'] = value.split(':')
  return Number(hour) * 3600 + Number(minute) * 60 + Number(second)
}

function protectedReason(activity: ActivityTimes, window?: OptimizationTimeWindow) {
  if (!window) return ''
  if (!activity.startTime || !activity.endTime) return '时间不完整'
  const start = secondsSinceMidnight(activity.startTime)
  const end = secondsSinceMidnight(activity.endTime)
  if (!(start < end)) return '时间无效或跨日'
  if (start < secondsSinceMidnight(window.startTime) || end > secondsSinceMidnight(window.endTime)) return '未完整落在时段内'
  return ''
}

function sameWindow(requested?: OptimizationTimeWindow, received?: OptimizationTimeWindow | null) {
  if (!requested || !received) return !requested && !received
  return secondsSinceMidnight(requested.startTime) === secondsSinceMidnight(received.startTime)
    && secondsSinceMidnight(requested.endTime) === secondsSinceMidnight(received.endTime)
}

export function useDayOptimization(
  firstDayId: number | null,
  api: OptimizationApi,
  activitiesForDay: (day: number) => ActivityChoice[],
) {
  const dayId = ref(firstDayId)
  const instruction = ref('')
  const lockedActivityIds = ref<number[]>([])
  const scope = ref<'all' | 'afternoon' | 'custom'>('all')
  const customStart = ref('12:00')
  const customEnd = ref('18:00')
  const timeWindow = computed<OptimizationTimeWindow | undefined>(() => {
    if (scope.value === 'all') return undefined
    if (scope.value === 'afternoon') return { startTime: '12:00', endTime: '18:00' }
    return { startTime: customStart.value, endTime: customEnd.value }
  })
  const windowError = computed(() => {
    const window = timeWindow.value
    if (!window) return ''
    if (!minuteTime.test(window.startTime) || !minuteTime.test(window.endTime)) return '请按小时和分钟填写开始、结束时间。'
    return window.startTime < window.endTime ? '' : '结束时间必须晚于同一天的开始时间。'
  })
  const choices = computed(() => {
    const activities = dayId.value == null ? [] : activitiesForDay(dayId.value)
    return activities.map(activity => ({ activity, protectedReason: protectedReason(activity, timeWindow.value) }))
  })
  const editableIds = computed(() => new Set(choices.value
    .filter(item => !item.protectedReason && !lockedActivityIds.value.includes(item.activity.id))
    .map(item => item.activity.id)))

  const preview = shallowRef<DayOptimizationPreview | null>(null)
  const busy = ref<'preview' | 'confirm' | 'reload' | null>(null)
  const applied = ref(false)
  const error = ref('')
  const canPreview = computed(() => !!instruction.value.trim() && instruction.value.trim().length <= 1000
    && !busy.value && !applied.value && !windowError.value && editableIds.value.size > 0)
  let revision = 0

  function invalidate() {
    revision++
    preview.value = null
    error.value = ''
    if (busy.value === 'preview') busy.value = null
  }

  watch(dayId, () => { lockedActivityIds.value = [] }, { flush: 'sync' })
  watch([dayId, instruction, lockedActivityIds, scope, timeWindow], invalidate, { deep: true, flush: 'sync' })

  async function requestPreview() {
    const day = dayId.value
    const text = instruction.value.trim()
    if (day == null || !canPreview.value) return
    invalidate()
    const version = revision
    busy.value = 'preview'
    try {
      const window = timeWindow.value
      const result = await api.preview(day, {
        instruction: text,
        lockedActivityIds: [...lockedActivityIds.value],
        ...(window && { timeWindow: window }),
      })
      if (version !== revision) return
      if (result.dayId !== day || !sameWindow(window, result.timeWindow)
          || result.changes.some(change => !editableIds.value.has(change.activityId)
            || protectedReason(change.before, window) || protectedReason(change.after, window))) {
        error.value = '返回的建议超出本次调整范围，请重新预览。'
        return
      }
      preview.value = result
    } catch (err) {
      if (version === revision) error.value = err instanceof Error ? err.message : '生成预览失败，请重试。'
    } finally {
      if (version === revision) busy.value = null
    }
  }

  async function reloadApplied() {
    if (!applied.value || busy.value) return false
    busy.value = 'reload'
    try {
      await api.reload()
      return true
    } catch {
      error.value = '调整已保存，但行程详情尚未刷新。请重新加载。'
      return false
    } finally {
      busy.value = null
    }
  }

  async function confirm() {
    const proposal = preview.value
    if (!proposal?.previewId || !proposal.changes.length || busy.value || applied.value) return false
    busy.value = 'confirm'
    error.value = ''
    try {
      await api.confirm(proposal.dayId, proposal.previewId)
      applied.value = true
      preview.value = null
    } catch (err) {
      const failure = err as { response?: { status?: number; data?: { code?: number } }; code?: number }
      if (failure?.response?.status === 409 || failure?.response?.data?.code === 409 || failure?.code === 409) {
        preview.value = null
        try {
          await api.reload()
          error.value = '预览已过期或当天行程已变更。请重新预览。'
        } catch {
          error.value = '预览已失效，最新行程加载失败。请刷新页面后重新预览。'
        }
      } else {
        error.value = err instanceof Error ? `确认失败：${err.message}。可重试同一份预览。` : '确认结果未知，请重试同一份预览。'
      }
      return false
    } finally {
      busy.value = null
    }
    return reloadApplied()
  }

  return {
    dayId, instruction, lockedActivityIds, scope, customStart, customEnd, windowError, choices, editableIds, canPreview,
    preview, busy, applied, error, requestPreview, confirm, reloadApplied, invalidate,
  }
}
