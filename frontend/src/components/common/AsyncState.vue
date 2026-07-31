<script setup lang="ts">
import { RefreshRight, WarningFilled } from '@element-plus/icons-vue'

withDefaults(defineProps<{
  loading?: boolean
  error?: string
  empty?: boolean
  emptyTitle?: string
  emptyDescription?: string
  retryLabel?: string
}>(), {
  loading: false,
  error: '',
  empty: false,
  emptyTitle: '暂无数据',
  emptyDescription: '',
  retryLabel: '重新加载',
})

defineEmits<{ retry: [] }>()
</script>

<template>
  <div v-if="loading" class="async-state loading-state" role="status" aria-live="polite">
    <el-skeleton :rows="4" animated />
    <span class="sr-only">正在加载</span>
  </div>

  <div v-else-if="error" class="async-state error-state" role="alert">
    <div class="state-icon error-icon"><el-icon :size="30"><WarningFilled /></el-icon></div>
    <h3>内容加载失败</h3>
    <p>{{ error }}</p>
    <el-button type="primary" :icon="RefreshRight" @click="$emit('retry')">{{ retryLabel }}</el-button>
  </div>

  <div v-else-if="empty" class="async-state empty-state">
    <slot name="empty">
      <h3>{{ emptyTitle }}</h3>
      <p v-if="emptyDescription">{{ emptyDescription }}</p>
    </slot>
  </div>

  <slot v-else />
</template>

<style scoped>
.async-state {
  width: 100%;
}

.loading-state {
  min-height: 240px;
  padding: 36px;
  background: var(--bg-primary);
  border: 1px solid var(--border-color);
  border-radius: var(--radius-lg);
}

.error-state {
  min-height: 320px;
  padding: 56px 28px;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-direction: column;
  text-align: center;
  background: var(--bg-primary);
  border: 1px solid rgba(var(--error-rgb), 0.18);
  border-radius: var(--radius-lg);
}

.state-icon {
  width: 68px;
  height: 68px;
  margin-bottom: 18px;
  display: grid;
  place-items: center;
  border-radius: 22px;
}

.error-icon {
  color: var(--error-color);
  background: rgba(var(--error-rgb), 0.08);
}

.error-state h3 {
  margin-bottom: 8px;
}

.error-state p {
  max-width: 540px;
  margin-bottom: 22px;
  color: var(--text-secondary);
  line-height: 1.6;
}

.sr-only {
  position: absolute;
  width: 1px;
  height: 1px;
  padding: 0;
  margin: -1px;
  overflow: hidden;
  clip: rect(0, 0, 0, 0);
  white-space: nowrap;
  border: 0;
}
</style>
