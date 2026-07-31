<script setup lang="ts">
import { useRouter } from 'vue-router'
import { ArrowLeft, House, MapLocation } from '@element-plus/icons-vue'

const router = useRouter()
</script>

<template>
  <main class="not-found-page">
    <section class="not-found-card">
      <div class="illustration" aria-hidden="true">
        <el-icon :size="46"><MapLocation /></el-icon>
      </div>
      <p class="eyebrow">404 · 路线走偏了</p>
      <h1>没有找到这个页面</h1>
      <p class="description">链接可能已失效，或页面已经被移动。你可以返回上一页，或回到我的行程继续规划。</p>
      <div class="actions">
        <el-button :icon="ArrowLeft" @click="router.back()">返回上一页</el-button>
        <el-button type="primary" :icon="House" @click="router.push('/')">回到我的行程</el-button>
      </div>
    </section>
  </main>
</template>

<style scoped>
.not-found-page {
  min-height: 100%;
  display: grid;
  place-items: center;
  padding: 32px;
  background:
    radial-gradient(circle at 15% 20%, rgba(var(--primary-rgb), 0.12), transparent 35%),
    radial-gradient(circle at 85% 80%, rgba(var(--secondary-rgb), 0.1), transparent 35%),
    var(--bg-secondary);
}

.not-found-card {
  width: min(520px, 100%);
  padding: 48px;
  text-align: center;
  background: var(--bg-primary);
  border: 1px solid var(--border-color);
  border-radius: var(--radius-xl);
  box-shadow: var(--shadow-xl);
}

.illustration {
  width: 88px;
  height: 88px;
  margin: 0 auto 24px;
  display: grid;
  place-items: center;
  color: var(--primary-color);
  background: var(--primary-bg);
  border-radius: 28px;
}

.eyebrow {
  color: var(--primary-color);
  font-weight: 700;
  margin-bottom: 8px;
}

h1 {
  font-size: 30px;
  margin-bottom: 12px;
}

.description {
  color: var(--text-secondary);
  line-height: 1.7;
}

.actions {
  display: flex;
  justify-content: center;
  gap: 12px;
  margin-top: 28px;
}

@media (max-width: 600px) {
  .not-found-page { padding: 20px; }
  .not-found-card { padding: 36px 24px; }
  .actions { flex-direction: column-reverse; }
  .actions .el-button { width: 100%; margin-left: 0; }
}
</style>
