<script setup lang="ts">
import { computed, onBeforeUnmount, watch } from 'vue'
import { tripApi } from '@/api/trip'
import { useDayOptimization } from '@/composables/useDayOptimization'
import type { ActivityPlan, TripDayVO } from '@/types/api'

const props = defineProps<{
  tripId: number
  days: TripDayVO[]
  reload: (tripId: number) => Promise<void>
}>()
const emit = defineEmits<{ close: []; saved: [dayId: number] }>()
const firstDay = () => props.days.find(day => day.activities?.length)?.id ?? props.days[0]?.id ?? null
const {
  dayId, instruction, lockedActivityIds, scope, customStart, customEnd, windowError, choices, editableIds, canPreview,
  preview, busy, applied, error, requestPreview, confirm, reloadApplied, invalidate,
} = useDayOptimization(firstDay(), {
  preview: async (day, request) => (await tripApi.previewOptimization(props.tripId, day, request)).data,
  confirm: async (day, id) => { await tripApi.confirmOptimization(props.tripId, day, id) },
  reload: () => props.reload(props.tripId),
}, day => props.days.find(item => item.id === day)?.activities ?? [])
const selectedDay = computed(() => props.days.find(day => day.id === dayId.value))
const activities = computed(() => selectedDay.value?.activities ?? [])
const saving = computed(() => busy.value === 'confirm' || busy.value === 'reload')

watch(() => props.days, () => {
  if (!selectedDay.value) dayId.value = firstDay()
  const validLocks = lockedActivityIds.value.filter(id => activities.value.some(a => a.id === id))
  if (validLocks.length !== lockedActivityIds.value.length) lockedActivityIds.value = validLocks
})
onBeforeUnmount(invalidate)

function timeRange(activity: Pick<ActivityPlan, 'startTime' | 'endTime'>) {
  return [activity.startTime, activity.endTime]
    .map(time => time?.replace(/^(\d\d:\d\d):00$/, '$1') || '未定')
    .join(' – ')
}

async function save() {
  const day = dayId.value
  const refreshed = applied.value ? await reloadApplied() : await confirm()
  if (refreshed && day != null) emit('saved', day)
}
</script>

<template>
  <el-dialog
    :model-value="true" title="AI 优化当天行程" width="min(640px, 94vw)" top="5vh" class="dark-dialog day-optimization-dialog"
    :close-on-click-modal="false" :close-on-press-escape="!saving" :show-close="!saving" @close="emit('close')"
  >
    <el-form label-position="top" :disabled="saving || applied">
      <el-form-item label="行程日期">
        <el-select v-model="dayId" placeholder="选择日期">
          <el-option v-for="day in days" :key="day.id" :value="day.id"
            :label="`第 ${day.dayNumber} 天 · ${day.date}${day.title ? ' · ' + day.title : ''}`" />
        </el-select>
      </el-form-item>
      <el-form-item label="可调整时段" :error="windowError || undefined">
        <div class="scope-controls">
          <el-radio-group v-model="scope" aria-label="可调整时段">
            <el-radio-button value="all">全天</el-radio-button>
            <el-radio-button value="afternoon">下午</el-radio-button>
            <el-radio-button value="custom">自定义</el-radio-button>
          </el-radio-group>
          <span v-if="scope === 'afternoon'">12:00 – 18:00</span>
          <div v-if="scope === 'custom'" class="custom-window">
            <label>开始 <input v-model="customStart" type="time" step="60" required :disabled="saving || applied" /></label>
            <label>结束 <input v-model="customEnd" type="time" step="60" required :disabled="saving || applied" /></label>
          </div>
        </div>
      </el-form-item>
      <el-form-item label="希望怎样调整">
        <el-input v-model="instruction" type="textarea" :rows="2" maxlength="1000" show-word-limit
          placeholder="例如，下午可能下雨，希望把户外活动换成室内活动。" />
      </el-form-item>
      <el-form-item v-if="!windowError" label="勾选要保持不变的活动">
        <el-checkbox-group v-if="choices.length" v-model="lockedActivityIds" class="activity-locks">
          <template v-for="item in choices" :key="item.activity.id">
            <div v-if="item.protectedReason" class="protected-activity">
              <span>{{ item.activity.name }} · {{ timeRange(item.activity) }}</span>
              <small>{{ item.protectedReason }}，保持原样</small>
            </div>
            <el-checkbox v-else :value="item.activity.id">
              {{ item.activity.name }} · {{ timeRange(item.activity) }}
            </el-checkbox>
          </template>
        </el-checkbox-group>
        <span v-else>当天没有可调整的活动。</span>
        <span v-if="choices.length && !editableIds.size">当前没有可调整的活动，请更换时段或解除锁定。</span>
      </el-form-item>
    </el-form>

    <el-alert v-if="error" type="warning" show-icon :closable="false" :title="error" role="alert" />
    <section v-if="preview" class="preview" aria-live="polite">
      <h3>调整预览</h3>
      <p class="preview-scope">{{ selectedDay?.date }} · {{ preview.timeWindow ? timeRange(preview.timeWindow) : '全天' }}</p>
      <p v-if="!preview.changes.length">在当前限制下没有可应用的调整。</p>
      <article v-for="change in preview.changes" :key="change.activityId" class="change">
        <h4>{{ change.before.name }}</h4>
        <dl>
          <template v-if="change.before.name !== change.after.name">
            <dt>活动</dt>
            <dd><del>{{ change.before.name }}</del><span aria-label="调整为"> → </span><strong>{{ change.after.name }}</strong></dd>
          </template>
          <dt>时间</dt>
          <dd v-if="change.before.startTime !== change.after.startTime || change.before.endTime !== change.after.endTime">
            <del>{{ timeRange(change.before) }}</del><span aria-label="调整为"> → </span><strong>{{ timeRange(change.after) }}</strong>
          </dd>
          <dd v-else>{{ timeRange(change.before) }}</dd>
          <dt>地点</dt>
          <dd v-if="change.before.place !== change.after.place">
            <del>{{ change.before.place || '未指定' }}</del><span aria-label="调整为"> → </span><strong>{{ change.after.place || '未指定' }}</strong>
          </dd>
          <dd v-else>{{ change.before.place || '未指定' }}</dd>
        </dl>
      </article>
    </section>
    <template #footer>
      <el-button :disabled="saving" @click="emit('close')">关闭</el-button>
      <el-button v-if="applied" type="primary" :loading="saving" @click="save">重新加载行程</el-button>
      <el-button v-else-if="preview?.changes.length && preview.previewId" type="primary" :loading="saving" @click="save">
        确认应用 {{ preview.changes.length }} 项调整
      </el-button>
      <el-button v-else type="primary" :disabled="!canPreview" :loading="busy === 'preview'" @click="requestPreview">
        生成调整预览
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
:global(.el-dialog.day-optimization-dialog) {
  display: flex;
  flex-direction: column;
  max-height: 90vh;
  max-height: 90dvh;
}
:global(.day-optimization-dialog .el-dialog__body) { overflow-y: auto; }
:global(.day-optimization-dialog .el-dialog__header),
:global(.day-optimization-dialog .el-dialog__footer) { flex-shrink: 0; }
.scope-controls, .custom-window { display: flex; align-items: center; flex-wrap: wrap; gap: 8px 12px; }
.custom-window input { font: inherit; color: inherit; border: 1px solid var(--border-color); padding: 4px; border-radius: 4px; }
.protected-activity { display: grid; padding: 4px 0; font-size: 14px; line-height: 1.5; }
.protected-activity small, .preview-scope { color: var(--text-secondary); }
.preview-scope { margin: 0 0 8px; }
.activity-locks { display: grid; width: 100%; }
.activity-locks :deep(.el-checkbox) { height: auto; padding: 4px 0; white-space: normal; }
.preview { margin-top: 20px; }
.preview h3, .change h4 { margin: 0 0 8px; }
.change { padding: 12px 0; border-top: 1px solid var(--border-color); }
.change dl { display: grid; grid-template-columns: auto 1fr; gap: 4px 12px; margin: 0; }
.change dt, .change del { color: var(--text-secondary); }
.change dd { margin: 0; overflow-wrap: anywhere; }
</style>
