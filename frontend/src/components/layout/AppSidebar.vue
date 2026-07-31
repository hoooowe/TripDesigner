<script setup lang="ts">
import { computed } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import {
  House,
  MagicStick,
  Notebook,
  User,
  ArrowRight,
  TrendCharts,
  Headset,
  ChatLineSquare,
  UserFilled,
  Location,
  DataLine,
} from '@element-plus/icons-vue'

const router = useRouter()
const route = useRoute()
const auth = useAuthStore()

const props = withDefaults(defineProps<{ embedded?: boolean }>(), {
  embedded: false,
})
const emit = defineEmits<{ navigated: [] }>()

const menuGroups = [
  {
    label: '规划',
    items: [
      { name: '我的行程', path: '/', icon: House },
      { name: 'AI 规划', path: '/ai/generate', icon: MagicStick },
      { name: '旅行顾问', path: '/advisor', icon: Headset },
    ],
  },
  {
    label: '发现',
    items: [
      { name: '旅行社区', path: '/community', icon: ChatLineSquare },
      { name: '找旅伴', path: '/teams', icon: UserFilled },
    ],
  },
  {
    label: '出行服务',
    items: [
      { name: '价格提醒', path: '/price-monitors', icon: TrendCharts },
      { name: '旅行打卡', path: '/checkins', icon: Location },
    ],
  },
  {
    label: '我的',
    items: [
      { name: '偏好与记忆', path: '/memory/preferences', icon: User },
      { name: '旅行体验', path: '/experiences', icon: Notebook },
      { name: '旅行统计', path: '/statistics', icon: DataLine },
    ],
  },
]

const activeMenu = computed(() => (route.meta.activeMenu as string) || route.path)

function navigate(path: string) {
  router.push(path)
  emit('navigated')
}

function handleLogout() {
  auth.logout()
  router.push({ name: 'Login' })
}
</script>

<template>
  <aside class="sidebar" :class="{ embedded: props.embedded }">
    <div class="sidebar-header">
      <div class="logo-container">
        <div class="logo-icon">
          <el-icon :size="22" color="#fff"><MagicStick /></el-icon>
        </div>
        <div class="brand-text">
          <span class="brand-title">Trip Designer</span>
          <span class="brand-subtitle">AI 旅行设计师</span>
        </div>
      </div>
    </div>

    <nav class="sidebar-nav" aria-label="主要导航">
      <section v-for="group in menuGroups" :key="group.label" class="nav-group">
        <div class="nav-group-label">{{ group.label }}</div>
        <button
          v-for="item in group.items"
          :key="item.path"
          type="button"
          class="nav-item"
          :class="{ active: activeMenu === item.path }"
          :aria-current="activeMenu === item.path ? 'page' : undefined"
          @click="navigate(item.path)"
        >
          <div class="nav-icon-wrapper">
            <el-icon :size="18"><component :is="item.icon" /></el-icon>
          </div>
          <span class="nav-text">{{ item.name }}</span>
        </button>
      </section>
    </nav>

    <div class="sidebar-footer">
      <div class="user-info" v-if="auth.user">
        <el-avatar :size="38" class="user-avatar">
          {{ auth.user.email[0].toUpperCase() }}
        </el-avatar>
        <div class="user-detail">
          <div class="user-name">{{ auth.user.email.split('@')[0] }}</div>
          <div class="user-email">{{ auth.user.email }}</div>
        </div>
        <el-tooltip content="退出登录" placement="top">
          <el-button :icon="ArrowRight" class="logout-btn" circle @click="handleLogout"></el-button>
        </el-tooltip>
      </div>
    </div>
  </aside>
</template>

<style scoped>
.sidebar {
  width: 240px;
  background: var(--sidebar-bg);
  border-right: 1px solid var(--border-color);
  display: flex;
  flex-direction: column;
  height: 100%;
  flex-shrink: 0;
  position: relative;
}

.sidebar.embedded {
  width: 100%;
  border-right: 0;
}

.sidebar-header {
  padding: 20px 20px;
  border-bottom: 1px solid var(--border-color-light);
}

.logo-container {
  display: flex;
  align-items: center;
  gap: 12px;
}

.logo-icon {
  width: 38px;
  height: 38px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: var(--radius-md);
  background: linear-gradient(135deg, var(--primary-color), var(--primary-light));
  box-shadow: 0 4px 12px rgba(var(--primary-rgb), 0.3);
}

.brand-text {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.brand-title {
  font-size: 16px;
  font-weight: 700;
  color: var(--text-primary);
  letter-spacing: -0.3px;
  line-height: 1.2;
}

.brand-subtitle {
  font-size: 11px;
  color: var(--text-muted);
  font-weight: 500;
}

.sidebar-nav {
  flex: 1;
  padding: 16px 12px;
  display: flex;
  flex-direction: column;
  gap: 14px;
  overflow-y: auto;
}

.nav-group {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.nav-group-label {
  padding: 0 12px 5px;
  color: var(--text-muted);
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.08em;
}

.nav-item {
  width: 100%;
  border: 0;
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 12px;
  border-radius: var(--radius-md);
  cursor: pointer;
  color: var(--text-secondary);
  font-size: 14px;
  font-weight: 500;
  transition: all var(--transition-fast);
  position: relative;
  text-align: left;
  background: transparent;
}

.nav-item:hover {
  background: var(--primary-bg);
  color: var(--primary-color);
}

.nav-item.active {
  background: var(--primary-color);
  color: white;
  box-shadow: 0 4px 12px rgba(var(--primary-rgb), 0.25);
}

.nav-icon-wrapper {
  width: 28px;
  height: 28px;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: var(--radius-sm);
  transition: all var(--transition-fast);
}

.nav-item.active .nav-icon-wrapper {
  background: rgba(255, 255, 255, 0.2);
}

.nav-text {
  flex: 1;
  white-space: nowrap;
}

.sidebar-footer {
  padding: 16px;
  border-top: 1px solid var(--border-color-light);
}

.user-info {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px;
  border-radius: var(--radius-md);
  transition: all var(--transition-fast);
}

.user-info:hover {
  background: var(--bg-tertiary);
}

.user-avatar {
  background: linear-gradient(135deg, var(--primary-color), var(--primary-light));
  font-size: 14px;
  font-weight: 600;
  color: white;
  flex-shrink: 0;
}

.user-detail {
  flex: 1;
  min-width: 0;
}

.user-name {
  font-size: 13px;
  font-weight: 600;
  color: var(--text-primary);
  line-height: 1.3;
}

.user-email {
  font-size: 11px;
  color: var(--text-muted);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  margin-top: 2px;
}

.logout-btn {
  color: var(--text-muted);
  border: none;
  background: transparent;
  flex-shrink: 0;
}

.logout-btn:hover {
  color: var(--error-color);
  background: rgba(var(--error-rgb), 0.1);
}
</style>
