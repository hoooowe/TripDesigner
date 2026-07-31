<script setup lang="ts">
import { ref, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { useTripStore } from '@/stores/trip'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { CreateTripRequest } from '@/types/api'
import { Plus, Delete, Edit, ArrowRight, Calendar, MapLocation, Wallet, Star, MagicStick, Search, RefreshRight } from '@element-plus/icons-vue'
import dayjs from 'dayjs'

const router = useRouter()
const trip = useTripStore()

const showCreateDialog = ref(false)
const searchQuery = ref('')
const statusFilter = ref('ALL')
const sortMode = ref('UPDATED')
const newTrip = ref<CreateTripRequest>({
  title: '',
  destinationName: '',
  startDate: '',
  endDate: '',
  description: '',
  budget: undefined,
})

onMounted(async () => {
  await trip.fetchTrips()
})

const visibleTrips = computed(() => {
  const keyword = searchQuery.value.trim().toLowerCase()
  const result = trip.trips.filter((item) => {
    const matchesKeyword = !keyword
      || item.title.toLowerCase().includes(keyword)
      || item.destinationName.toLowerCase().includes(keyword)
    const matchesStatus = statusFilter.value === 'ALL' || item.status === statusFilter.value
    return matchesKeyword && matchesStatus
  })

  return [...result].sort((a, b) => {
    if (sortMode.value === 'START_DATE') {
      return dayjs(a.startDate).valueOf() - dayjs(b.startDate).valueOf()
    }
    return dayjs(b.createdAt).valueOf() - dayjs(a.createdAt).valueOf()
  })
})

const isFiltered = computed(() => Boolean(searchQuery.value.trim()) || statusFilter.value !== 'ALL')

async function handleCreateTrip() {
  if (!newTrip.value.title || !newTrip.value.destinationName) {
    ElMessage.warning('请填写行程名称和目的地')
    return
  }
  if (!newTrip.value.startDate || !newTrip.value.endDate) {
    ElMessage.warning('请选择开始和结束日期')
    return
  }
  if (dayjs(newTrip.value.endDate).isBefore(dayjs(newTrip.value.startDate), 'day')) {
    ElMessage.warning('结束日期不能早于开始日期')
    return
  }

  try {
    await trip.createTrip(newTrip.value)
    ElMessage.success('行程创建成功')
    showCreateDialog.value = false
    resetNewTrip()
  } catch {
    ElMessage.error('创建失败')
  }
}

function disabledStartDate(date: Date) {
  return dayjs(date).isBefore(dayjs().startOf('day'))
}

function disabledEndDate(date: Date) {
  if (dayjs(date).isBefore(dayjs().startOf('day'))) return true
  return Boolean(newTrip.value.startDate)
    && dayjs(date).isBefore(dayjs(newTrip.value.startDate), 'day')
}

function resetNewTrip() {
  newTrip.value = {
    title: '',
    destinationName: '',
    startDate: '',
    endDate: '',
    description: '',
    budget: undefined,
  }
}

async function handleDelete(id: number) {
  try {
    await ElMessageBox.confirm('确定删除该行程吗？', '确认删除', { 
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      confirmButtonClass: 'delete-confirm-btn'
    })
    await trip.deleteTrip(id)
    ElMessage.success('已删除')
  } catch (error: any) {
    if (error !== 'cancel') {
      ElMessage.error(error?.message || '删除失败')
    }
  }
}

function formatDate(date: string) {
  return dayjs(date).format('YYYY-MM-DD')
}

function getStatusType(status: string) {
  const map: Record<string, string> = {
    DRAFT: 'info',
    PLANNING: 'warning',
    CONFIRMED: 'success',
    COMPLETED: '',
    CANCELLED: 'danger',
  }
  return map[status] || 'info'
}

function getStatusLabel(status: string) {
  const map: Record<string, string> = {
    DRAFT: '草稿',
    PLANNING: '规划中',
    CONFIRMED: '已确认',
    COMPLETED: '已完成',
    CANCELLED: '已取消',
  }
  return map[status] || status
}
</script>

<template>
  <div class="page-container">
    <section class="planning-hero">
      <div>
        <p class="hero-eyebrow">AI 旅行设计师</p>
        <h1>下一段旅程，从一句想法开始</h1>
        <p>告诉 AI 你想去哪里、和谁出发，它会帮你整合交通、住宿、景点、餐饮与预算。</p>
      </div>
      <div class="hero-actions">
        <el-button type="primary" size="large" :icon="MagicStick" @click="router.push('/ai/generate')">
          用 AI 规划新行程
        </el-button>
        <el-button size="large" :icon="Plus" @click="showCreateDialog = true">手动创建</el-button>
      </div>
    </section>

    <div class="page-header">
      <div class="header-text">
        <h2 class="section-heading">我的行程</h2>
        <p class="page-subtitle">查找、整理并继续完善你的旅行计划</p>
      </div>
      <div class="list-controls">
        <el-input v-model="searchQuery" :prefix-icon="Search" clearable placeholder="搜索标题或目的地" />
        <el-select v-model="statusFilter" aria-label="按状态筛选">
          <el-option label="全部状态" value="ALL" />
          <el-option label="草稿" value="DRAFT" />
          <el-option label="规划中" value="PLANNING" />
          <el-option label="已确认" value="CONFIRMED" />
          <el-option label="已完成" value="COMPLETED" />
          <el-option label="已取消" value="CANCELLED" />
        </el-select>
        <el-select v-model="sortMode" aria-label="行程排序">
          <el-option label="最近创建" value="UPDATED" />
          <el-option label="出发日期" value="START_DATE" />
        </el-select>
      </div>
    </div>

    <el-row :gutter="16" class="stats-row">
      <el-col :xs="12" :sm="6" v-for="(stat, index) in [
        { label: '总行程数', value: trip.trips.length, color: 'var(--primary-color)', icon: Star },
        { label: '规划中', value: trip.trips.filter((t: any) => t.status === 'PLANNING').length, color: '#f59e0b', icon: Calendar },
        { label: '已完成', value: trip.trips.filter((t: any) => t.status === 'COMPLETED').length, color: '#10b981', icon: ArrowRight },
        { label: '草稿', value: trip.trips.filter((t: any) => t.status === 'DRAFT').length, color: 'var(--text-muted)', icon: Edit },
      ]" :key="stat.label">
        <el-card :body-style="{ padding: '20px' }" class="stat-card" :style="{ animationDelay: `${index * 80}ms` }">
          <div class="stat-content">
            <div class="stat-icon" :style="{ background: `${stat.color}15` }">
              <el-icon :color="stat.color"><component :is="stat.icon" /></el-icon>
            </div>
            <div>
              <div class="stat-value" :style="{ color: stat.color }">{{ stat.value }}</div>
              <div class="stat-label">{{ stat.label }}</div>
            </div>
          </div>
        </el-card>
      </el-col>
    </el-row>

    <div v-loading="trip.loading" class="content-card" style="padding: 0;">
      <div v-if="trip.listError && !trip.loading" class="error-state">
        <div class="error-icon"><el-icon :size="30"><RefreshRight /></el-icon></div>
        <h3>行程暂时加载失败</h3>
        <p>{{ trip.listError }}</p>
        <el-button type="primary" :icon="RefreshRight" @click="trip.fetchTrips()">重新加载</el-button>
      </div>

      <div v-else-if="trip.trips.length === 0 && !trip.loading" class="empty-state">
        <div class="empty-icon">
          <MagicStick :size="60" color="var(--primary-color)" />
        </div>
        <h3 class="empty-title">开始规划你的第一次旅行</h3>
        <p class="empty-desc">只需描述旅行想法，AI 会为你生成完整可编辑的行程。</p>
        <el-button type="primary" :icon="MagicStick" class="empty-btn" @click="router.push('/ai/generate')">试试 AI 规划</el-button>
      </div>

      <div v-else-if="visibleTrips.length > 0" class="trip-list">
        <div
          v-for="(tripItem, index) in visibleTrips"
          :key="tripItem.id"
          class="trip-card"
          :style="{ animationDelay: `${index * 80}ms` }"
          @click="router.push(`/trips/${tripItem.id}`)"
        >
          <div class="trip-left">
            <div class="trip-icon">
              <MapLocation :size="20" color="var(--primary-color)" />
            </div>
            <div class="trip-info">
              <div class="trip-header">
                <h3 class="trip-title">{{ tripItem.title }}</h3>
                <el-tag
                  :type="getStatusType(tripItem.status)"
                  effect="light"
                  class="status-tag"
                >
                  {{ getStatusLabel(tripItem.status) }}
                </el-tag>
              </div>
              <div class="trip-meta">
                <span class="meta-item">
                  <MapLocation :size="14" color="var(--text-muted)" />
                  {{ tripItem.destinationName }}
                </span>
                <span class="meta-item">
                  <Calendar :size="14" color="var(--text-muted)" />
                  {{ formatDate(tripItem.startDate) }} - {{ formatDate(tripItem.endDate) }}
                </span>
                <span v-if="tripItem.budget" class="meta-item budget-item">
                  <Wallet :size="14" color="#f59e0b" />
                  ¥{{ tripItem.budget.toLocaleString() }}
                </span>
              </div>
            </div>
          </div>
          <div class="trip-actions" @click.stop>
            <el-button :icon="Edit" class="action-btn" @click="router.push(`/trips/${tripItem.id}/edit`)">编辑</el-button>
            <el-button :icon="Delete" class="action-btn delete-btn" @click="handleDelete(tripItem.id)">删除</el-button>
            <el-button :icon="ArrowRight" class="action-btn primary-btn" @click="router.push(`/trips/${tripItem.id}`)">查看</el-button>
          </div>
        </div>
      </div>

      <div v-else-if="isFiltered" class="empty-state compact">
        <div class="empty-icon"><Search :size="46" color="var(--text-muted)" /></div>
        <h3 class="empty-title">没有找到匹配的行程</h3>
        <p class="empty-desc">换一个关键词或清除状态筛选后再试。</p>
        <el-button @click="searchQuery = ''; statusFilter = 'ALL'">清除筛选</el-button>
      </div>
    </div>

    <el-dialog v-model="showCreateDialog" title="新建行程" width="520px" class="create-dialog">
      <el-form :model="newTrip" label-width="80px" class="create-form">
        <el-form-item label="行程名称" required>
          <el-input v-model="newTrip.title" placeholder="例如：东京5日游" class="form-input" />
        </el-form-item>
        <el-form-item label="目的地" required>
          <el-input v-model="newTrip.destinationName" placeholder="例如：东京" class="form-input" />
        </el-form-item>
        <el-form-item label="开始日期" required>
          <el-date-picker
            v-model="newTrip.startDate"
            type="date"
            value-format="YYYY-MM-DD"
            :disabled-date="disabledStartDate"
            placeholder="选择开始日期"
            style="width: 100%;"
            class="form-picker"
          />
        </el-form-item>
        <el-form-item label="结束日期" required>
          <el-date-picker
            v-model="newTrip.endDate"
            type="date"
            value-format="YYYY-MM-DD"
            :disabled-date="disabledEndDate"
            placeholder="选择结束日期"
            style="width: 100%;"
            class="form-picker"
          />
        </el-form-item>
        <el-form-item label="预算">
          <el-input-number v-model="newTrip.budget" :min="0" style="width: 100%;" class="form-input" />
        </el-form-item>
        <el-form-item label="描述">
          <el-input v-model="newTrip.description" type="textarea" :rows="3" class="form-input" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button class="dialog-btn" @click="showCreateDialog = false">取消</el-button>
        <el-button type="primary" class="dialog-btn primary" @click="handleCreateTrip">创建</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.planning-hero {
  margin-bottom: 32px;
  padding: 32px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 28px;
  color: white;
  background:
    radial-gradient(circle at 85% 15%, rgba(255, 255, 255, 0.18), transparent 28%),
    linear-gradient(135deg, #4f46e5, #7c3aed 62%, #db2777);
  border-radius: 22px;
  box-shadow: 0 18px 40px rgba(var(--primary-rgb), 0.22);
}

.planning-hero h1 {
  max-width: 650px;
  margin: 4px 0 10px;
  font-size: clamp(26px, 3vw, 38px);
  line-height: 1.2;
}

.planning-hero p {
  max-width: 650px;
  line-height: 1.7;
  color: rgba(255, 255, 255, 0.82);
}

.planning-hero .hero-eyebrow {
  color: rgba(255, 255, 255, 0.72);
  font-size: 12px;
  font-weight: 700;
  letter-spacing: 0.12em;
}

.hero-actions {
  display: flex;
  flex-shrink: 0;
  gap: 10px;
}

.hero-actions :deep(.el-button--primary) {
  color: var(--primary-dark);
  background: white;
  border-color: white;
}

.hero-actions :deep(.el-button--default) {
  color: white;
  background: rgba(255, 255, 255, 0.12);
  border-color: rgba(255, 255, 255, 0.3);
}

.page-header {
  margin-bottom: 18px;
  align-items: center;
}

.list-controls {
  display: flex;
  gap: 10px;
}

.list-controls .el-input {
  width: 240px;
}

.list-controls .el-select {
  width: 132px;
}

.section-heading {
  font-size: 24px;
  font-weight: 700;
  color: var(--text-primary);
  letter-spacing: -0.5px;
  margin-bottom: 4px;
}

.page-subtitle {
  font-size: 14px;
  color: var(--text-muted);
}

.stats-row {
  margin-bottom: 24px;
}

.stat-card {
  background: var(--input-bg);
  backdrop-filter: blur(12px);
  border: 1px solid var(--border-color);
  border-radius: 16px;
  cursor: default;
  animation: fadeInUp 0.5s ease-out forwards;
  opacity: 0;
}

.stat-content {
  display: flex;
  align-items: center;
  gap: 14px;
}

.stat-icon {
  width: 48px;
  height: 48px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 14px;
  flex-shrink: 0;
}

.stat-value {
  font-size: 28px;
  font-weight: 700;
  line-height: 1;
}

.stat-label {
  font-size: 13px;
  color: var(--text-muted);
  margin-top: 8px;
}

@keyframes fadeInUp {
  from {
    opacity: 0;
    transform: translateY(20px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

.content-card {
  background: var(--bg-tertiary);
  backdrop-filter: blur(12px);
  border: 1px solid var(--border-color);
  border-radius: 16px;
}

.empty-state {
  text-align: center;
  padding: 80px 40px;
}

.empty-state.compact {
  padding: 56px 32px;
}

.empty-icon {
  width: 100px;
  height: 100px;
  margin: 0 auto 24px;
  background: var(--primary-bg);
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
}

.error-state {
  padding: 72px 32px;
  text-align: center;
}

.error-state .error-icon {
  width: 72px;
  height: 72px;
  margin: 0 auto 18px;
  display: grid;
  place-items: center;
  color: var(--error-color);
  background: rgba(var(--error-rgb), 0.08);
  border-radius: 24px;
}

.error-state h3 {
  margin-bottom: 8px;
}

.error-state p {
  margin-bottom: 22px;
  color: var(--text-secondary);
}

.empty-title {
  font-size: 20px;
  font-weight: 600;
  color: var(--text-primary);
  margin-bottom: 8px;
}

.empty-desc {
  font-size: 14px;
  color: var(--text-muted);
  margin-bottom: 24px;
}

.empty-btn {
  background: linear-gradient(135deg, var(--primary-color), var(--primary-dark));
  border: none;
  border-radius: 12px;
  padding: 12px 32px;
  font-weight: 600;
}

.trip-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 16px;
}

.trip-card {
  background: var(--input-bg);
  border-radius: 14px;
  padding: 20px 24px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  cursor: pointer;
  border: 1px solid var(--border-color);
  transition: all 0.3s ease;
  animation: fadeInUp 0.5s ease-out forwards;
  opacity: 0;
}

.trip-card:hover {
  background: var(--input-bg);
  border-color: rgba(var(--primary-rgb), 0.3);
  transform: translateY(-2px);
  box-shadow: 0 8px 25px var(--shadow-sm);
}

.trip-left {
  display: flex;
  align-items: flex-start;
  gap: 16px;
  min-width: 0;
}

.trip-icon {
  width: 44px;
  height: 44px;
  background: rgba(var(--primary-rgb), 0.15);
  border-radius: 12px;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.trip-info {
  flex: 1;
  min-width: 0;
}

.trip-header {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 8px;
}

.trip-title {
  font-size: 16px;
  font-weight: 600;
  color: var(--text-primary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.status-tag {
  font-size: 12px;
  padding: 2px 10px;
  border-radius: 20px;
}

.trip-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
}

.meta-item {
  display: flex;
  align-items: center;
  gap: 4px;
  font-size: 13px;
  color: var(--text-muted);
}

.budget-item {
  color: #f59e0b;
}

.trip-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
}

.action-btn {
  padding: 8px 16px;
  border-radius: 10px;
  font-size: 13px;
  font-weight: 500;
  transition: all 0.2s;
}

.action-btn:hover {
  transform: translateY(-1px);
}

.primary-btn {
  background: rgba(var(--primary-rgb), 0.15);
  color: var(--primary-light);
  border: 1px solid rgba(var(--primary-rgb), 0.3);
}

.primary-btn:hover {
  background: rgba(var(--primary-rgb), 0.25);
}

.delete-btn {
  color: var(--error-color);
  border-color: rgba(var(--error-rgb), 0.2);
}

.delete-btn:hover {
  background: rgba(var(--error-rgb), 0.1);
}

:deep(.el-card__body) {
  padding: 24px;
}

:deep(.create-dialog .el-dialog) {
  background: var(--input-bg);
  backdrop-filter: blur(20px);
  border: 1px solid rgba(var(--primary-rgb), 0.2);
  border-radius: 20px;
}

:deep(.create-dialog .el-dialog__header) {
  border-bottom: 1px solid var(--border-color);
}

:deep(.create-dialog .el-dialog__title) {
  color: var(--text-primary);
  font-size: 18px;
  font-weight: 600;
}

:deep(.create-dialog .el-dialog__body) {
  padding: 24px;
}

:deep(.create-dialog .el-dialog__footer) {
  border-top: 1px solid var(--border-color);
}

.form-input {
  :deep(.el-input__wrapper) {
    background: var(--input-bg);
    border-color: var(--border-color-light);
    box-shadow: none;
  }
  :deep(.el-input__inner) {
    color: var(--text-primary);
  }
  :deep(.el-input__placeholder) {
    color: var(--text-secondary);
  }
}

.form-picker {
  :deep(.el-input__wrapper) {
    background: var(--input-bg);
    border-color: var(--border-color-light);
    box-shadow: none;
  }
  :deep(.el-input__inner) {
    color: var(--text-primary);
  }
}

.dialog-btn {
  padding: 10px 24px;
  border-radius: 10px;
  font-weight: 500;
}

.dialog-btn.primary {
  background: linear-gradient(135deg, var(--primary-color), var(--primary-dark));
  border: none;
}

:deep(.delete-confirm-btn) {
  background: var(--error-color);
}

@media (max-width: 980px) {
  .planning-hero {
    align-items: flex-start;
    flex-direction: column;
  }

  .page-header {
    align-items: stretch;
    flex-direction: column;
  }
}

@media (max-width: 768px) {
  .planning-hero {
    padding: 24px 20px;
    border-radius: 16px;
  }

  .hero-actions {
    width: 100%;
    flex-direction: column;
  }

  .hero-actions .el-button {
    width: 100%;
    margin-left: 0;
  }

  .list-controls {
    flex-wrap: wrap;
  }

  .list-controls .el-input {
    width: 100%;
  }

  .list-controls .el-select {
    flex: 1;
    min-width: 130px;
  }

  .stats-row .el-col {
    margin-bottom: 12px;
  }

  .trip-card {
    align-items: stretch;
    flex-direction: column;
    gap: 16px;
    padding: 18px;
  }

  .trip-actions {
    display: grid;
    grid-template-columns: 1fr 1fr 1fr;
  }

  .trip-actions .el-button {
    margin-left: 0;
    padding: 8px;
  }

  :deep(.create-dialog) {
    width: calc(100vw - 24px) !important;
  }
}
</style>
