<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import AppLayout from '@/layouts/AppLayout.vue'

const route = useRoute()
const usesPublicLayout = computed(() => route.matched.length === 0 || route.meta.layout === 'public')
</script>

<template>
  <router-view v-if="usesPublicLayout" />
  <AppLayout v-else />
</template>
