<script setup lang="ts">
import { ref } from 'vue'
import AppSidebar from '@/components/layout/AppSidebar.vue'
import { Menu, MagicStick } from '@element-plus/icons-vue'

const mobileNavigationOpen = ref(false)
</script>

<template>
  <div class="app-layout">
    <AppSidebar class="desktop-sidebar" />
    <div class="app-main">
      <header class="mobile-header">
        <button class="mobile-menu-button" type="button" aria-label="打开导航菜单" @click="mobileNavigationOpen = true">
          <el-icon :size="22"><Menu /></el-icon>
        </button>
        <div class="mobile-brand">
          <span class="mobile-brand-icon"><el-icon><MagicStick /></el-icon></span>
          <span>Trip Designer</span>
        </div>
      </header>
      <router-view v-slot="{ Component }">
        <transition name="fade" mode="out-in">
          <component :is="Component" />
        </transition>
      </router-view>
    </div>

    <el-drawer
      v-model="mobileNavigationOpen"
      direction="ltr"
      size="min(86vw, 320px)"
      :with-header="false"
      class="mobile-navigation-drawer"
    >
      <AppSidebar embedded @navigated="mobileNavigationOpen = false" />
    </el-drawer>
  </div>
</template>

<style scoped>
.app-layout {
  display: flex;
  height: 100%;
  background: var(--bg-secondary);
}

.app-main {
  flex: 1;
  overflow: hidden;
  position: relative;
  background: var(--bg-secondary);
}

.mobile-header {
  display: none;
}

.fade-enter-active,
.fade-leave-active {
  transition: opacity 0.15s ease;
}
.fade-enter-from,
.fade-leave-to {
  opacity: 0;
}

:deep(.mobile-navigation-drawer .el-drawer__body) {
  padding: 0;
}

@media (max-width: 768px) {
  .desktop-sidebar {
    display: none;
  }

  .app-main {
    display: flex;
    flex-direction: column;
    min-width: 0;
  }

  .mobile-header {
    height: 58px;
    padding: 0 16px;
    display: flex;
    align-items: center;
    gap: 12px;
    flex-shrink: 0;
    background: var(--bg-primary);
    border-bottom: 1px solid var(--border-color);
    z-index: 20;
  }

  .mobile-menu-button {
    width: 40px;
    height: 40px;
    display: grid;
    place-items: center;
    border: 0;
    border-radius: var(--radius-md);
    color: var(--text-secondary);
    background: transparent;
    cursor: pointer;
  }

  .mobile-menu-button:hover,
  .mobile-menu-button:focus-visible {
    color: var(--primary-color);
    background: var(--primary-bg);
    outline: 2px solid rgba(var(--primary-rgb), 0.25);
  }

  .mobile-brand {
    display: flex;
    align-items: center;
    gap: 9px;
    font-weight: 700;
  }

  .mobile-brand-icon {
    width: 30px;
    height: 30px;
    display: grid;
    place-items: center;
    color: white;
    background: linear-gradient(135deg, var(--primary-color), var(--primary-light));
    border-radius: 9px;
  }

  :deep(.page-container) {
    flex: 1;
    min-height: 0;
  }
}
</style>
