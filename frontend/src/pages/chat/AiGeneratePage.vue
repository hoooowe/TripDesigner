<script setup lang="ts">
import { ref, computed, onMounted, onUnmounted, nextTick, watch } from 'vue'
import { useRouter } from 'vue-router'
import { aiApi } from '@/api/ai'
import { tripApi } from '@/api/trip'
import { conversationApi } from '@/api/conversation'
import { communityApi } from '@/api/community'
import type { CommunityPostVO } from '@/types/api'
import { ElMessage, ElDialog } from 'element-plus'
import type { TripVO, TripDayVO, TripDetailVO, TripGenerationTask, WorkflowDetailsVO } from '@/types/api'
import { marked } from 'marked'
import DOMPurify from 'dompurify'
import dayjs from 'dayjs'
import { MagicStick, Check, Loading, Close, Minus, View, ArrowDown, ArrowUp, Plus, MapLocation, Star, ChatDotRound, Picture } from '@element-plus/icons-vue'

const router = useRouter()
const AI_DRAFT_KEY = 'trip_designer_ai_draft'
const prompt = ref('')
const loading = ref(false)
const startDate = ref('')
const endDate = ref('')
const destinations = ref<string[]>([])
const destinationInput = ref('')
const budget = ref<number | null>(null)
const travelStyles = ref<string[]>([])
const interests = ref<string[]>([])
const travelCount = ref<number | null>(null)
const travelType = ref('')

onMounted(() => {
  try {
    const savedDraft = JSON.parse(localStorage.getItem(AI_DRAFT_KEY) || 'null')
    if (!savedDraft) return
    destinations.value = Array.isArray(savedDraft.destinations) ? savedDraft.destinations : []
    startDate.value = savedDraft.startDate || ''
    endDate.value = savedDraft.endDate || ''
    budget.value = savedDraft.budget ?? null
    travelStyles.value = Array.isArray(savedDraft.travelStyles) ? savedDraft.travelStyles : []
    interests.value = Array.isArray(savedDraft.interests) ? savedDraft.interests : []
    travelCount.value = savedDraft.travelCount ?? null
    travelType.value = savedDraft.travelType || ''
    prompt.value = savedDraft.prompt || ''
  } catch {
    localStorage.removeItem(AI_DRAFT_KEY)
  }
})

watch(
  [destinations, startDate, endDate, budget, travelStyles, interests, travelCount, travelType, prompt],
  () => {
    localStorage.setItem(AI_DRAFT_KEY, JSON.stringify({
      destinations: destinations.value,
      startDate: startDate.value,
      endDate: endDate.value,
      budget: budget.value,
      travelStyles: travelStyles.value,
      interests: interests.value,
      travelCount: travelCount.value,
      travelType: travelType.value,
      prompt: prompt.value,
    }))
  },
  { deep: true },
)

const resultTrip = ref<TripVO | null>(null)
const resultDays = ref<TripDayVO[]>([])
const generatedConversationId = ref<number | null>(null)
const workflowSessionId = ref<number | null>(null)
const workflowStatus = ref('')
const workflowSteps = ref<any[]>([])

const aiResponse = ref('')

const agentOutputs = ref<Record<string, string>>({})
const currentAgent = ref<string | null>(null)
const agentStatuses = ref<Record<string, 'pending' | 'running' | 'completed' | 'failed' | 'skipped'>>({})

const xhsNotes = ref<any[]>([])
const xhsLoading = ref(false)

const recommendPosts = ref<CommunityPostVO[]>([])
const recommendLoading = ref(false)
const recommendSectionRef = ref<HTMLElement | null>(null)

const workflowStartTime = ref<number | null>(null)
const agentErrorMessages = ref<Record<string, string>>({})
const resumedWorkflow = ref(false)
const showAdvancedOptions = ref(false)
const generatedAt = ref('')

const promptExamples = [
  '带父母轻松出行，少走路，多安排当地美食',
  '预算优先，住宿交通方便，避开热门排队景点',
  '适合情侣的慢节奏路线，包含日落和夜景',
]

function applyPromptExample(example: string) {
  prompt.value = example
}

const generationTask = ref<TripGenerationTask | null>(null)

const showAgentDialog = ref(false)
const selectedAgentKey = ref<string>('')
const expandedAgents = ref<Set<string>>(new Set())

const totalAgents = computed(() => Object.keys(agentNames).length)
const completedAgents = computed(() =>
  Object.keys(agentNames).filter((name) => {
    const status = agentStatuses.value[name]
    return status === 'completed' || status === 'skipped'
  }).length
)
const progressPercent = computed(() => {
  if (generationTask.value) {
    return Math.min(100, Math.max(0, generationTask.value.progress))
  }
  if (!loading.value) return 0
  if (totalAgents.value === 0) return 0
  return Math.min(100, Math.max(0,
    Math.round((completedAgents.value / totalAgents.value) * 100),
  ))
})
const estimatedRemaining = computed(() => {
  if (!workflowStartTime.value
      || completedAgents.value === 0
      || completedAgents.value >= totalAgents.value) {
    return null
  }
  const elapsed = Math.max(0, (Date.now() - workflowStartTime.value) / 1000)
  const avgPerAgent = elapsed / completedAgents.value
  const remainingAgents = Math.max(0, totalAgents.value - completedAgents.value)
  const remaining = Math.max(0, remainingAgents * avgPerAgent)
  if (remaining < 60) return `${Math.ceil(remaining)}秒`
  return `${Math.ceil(remaining / 60)}分钟`
})

const agentNames: Record<string, string> = {
  planner: '规划师',
  transport: '交通专家',
  dining: '美食专家',
  sightseeing: '景点专家',
  accommodation: '住宿专家',
  budget: '预算专家',
  weather: '天气专家',
  activity: '活动专家',
  reflection: '复盘专家'
}

const styleOptions = [
  { value: 'relaxed', label: '休闲放松', icon: '☕' },
  { value: 'adventure', label: '探险刺激', icon: '⛰️' },
  { value: 'culture', label: '文化探索', icon: '🏛️' },
  { value: 'shopping', label: '购物血拼', icon: '🛍️' },
  { value: 'nature', label: '自然风光', icon: '🌿' },
  { value: 'luxury', label: '奢华享受', icon: '✨' },
  { value: 'budget', label: '经济实惠', icon: '💰' },
  { value: 'family', label: '家庭亲子', icon: '👨‍👩‍👧' }
]

const interestOptions = [
  { value: 'food', label: '美食', icon: '🍜' },
  { value: 'history', label: '历史古迹', icon: '🏯' },
  { value: 'art', label: '艺术展览', icon: '🎨' },
  { value: 'nature', label: '自然景观', icon: '🌄' },
  { value: 'shopping', label: '购物', icon: '🛒' },
  { value: 'nightlife', label: '夜生活', icon: '🌙' },
  { value: 'sports', label: '运动体验', icon: '⚽' },
  { value: 'photography', label: '摄影', icon: '📸' },
  { value: 'adventure', label: '户外探险', icon: '🧗' },
  { value: 'spa', label: '养生SPA', icon: '🧖' },
  { value: 'festival', label: '节庆活动', icon: '🎉' },
  { value: 'theme-park', label: '主题乐园', icon: '🎡' }
]

const travelTypeOptions = [
  { value: 'family', label: '家庭出游' },
  { value: 'couple', label: '情侣约会' },
  { value: 'solo', label: '独自旅行' },
  { value: 'friends', label: '朋友结伴' },
  { value: 'business', label: '商务出差' },
  { value: 'group', label: '团队旅行' }
]

let streamAbortController: AbortController | null = null
let pollInterval: ReturnType<typeof setInterval> | null = null

function hydrateWorkflow(details: WorkflowDetailsVO) {
  workflowSessionId.value = details.session.id
  generatedConversationId.value = details.session.conversationId
  workflowStatus.value = details.session.status
  workflowStartTime.value = new Date(details.session.createdAt).getTime()

  Object.keys(agentNames).forEach((name) => {
    agentStatuses.value[name] = 'pending'
    agentOutputs.value[name] = ''
  })

  const latestSteps = [...details.steps].sort((a, b) => a.iteration - b.iteration)
  for (const step of latestSteps) {
    const status = step.status.toLowerCase()
    if (status === 'pending' || status === 'running' || status === 'completed' || status === 'failed') {
      agentStatuses.value[step.agentName] = status
    }
    if (step.outputResult) agentOutputs.value[step.agentName] = step.outputResult
    if (step.errorMessage) agentErrorMessages.value[step.agentName] = step.errorMessage
  }

  currentAgent.value = latestSteps.find(step => step.status === 'RUNNING')?.agentName || null
}

function stopWorkflowPolling() {
  if (pollInterval) {
    clearInterval(pollInterval)
    pollInterval = null
  }
}

function startWorkflowPolling(sessionId: number) {
  stopWorkflowPolling()
  pollInterval = setInterval(async () => {
    try {
      const res = await aiApi.workflowDetails(sessionId)
      hydrateWorkflow(res.data)
      const status = res.data.session.status
      if (status === 'COMPLETED') {
        stopWorkflowPolling()
        loading.value = false
        resumedWorkflow.value = false
        localStorage.removeItem(AI_DRAFT_KEY)
        await fetchGeneratedTrip()
      } else if (status === 'FAILED' || status === 'CANCELLED') {
        stopWorkflowPolling()
        loading.value = false
        resumedWorkflow.value = false
        ElMessage.error(res.data.session.errorMessage || (status === 'CANCELLED' ? '生成任务已取消' : '生成任务失败'))
      }
    } catch {
      stopWorkflowPolling()
      loading.value = false
      resumedWorkflow.value = false
    }
  }, 2000)
}

async function resumeActiveWorkflow() {
  try {
    const res = await aiApi.activeWorkflow()
    if (!res.data) return
    hydrateWorkflow(res.data)
    loading.value = true
    resumedWorkflow.value = true
    expandedAgents.value = new Set(Object.keys(agentNames))
    startWorkflowPolling(res.data.session.id)
  } catch {
    // 全局请求层负责错误提示；表单草稿仍可继续使用。
  }
}

onMounted(resumeActiveWorkflow)

function addDestination() {
  const val = destinationInput.value.trim()
  if (val && !destinations.value.includes(val)) {
    destinations.value.push(val)
    destinationInput.value = ''
  }
}

function removeDestination(index: number) {
  destinations.value.splice(index, 1)
}

function toggleStyle(style: string) {
  const index = travelStyles.value.indexOf(style)
  if (index > -1) {
    travelStyles.value.splice(index, 1)
  } else {
    travelStyles.value.push(style)
  }
}

function toggleInterest(interest: string) {
  const index = interests.value.indexOf(interest)
  if (index > -1) {
    interests.value.splice(index, 1)
  } else {
    interests.value.push(interest)
  }
}

function buildUserPrompt(): string {
  const parts: string[] = []
  
  if (destinations.value.length > 0) {
    parts.push(`目的地：${destinations.value.join('、')}`)
  }
  
  if (startDate.value && endDate.value) {
    parts.push(`日期：${startDate.value} ~ ${endDate.value}`)
  } else if (startDate.value) {
    parts.push(`出发日期：${startDate.value}`)
  }
  
  if (budget.value) {
    parts.push(`预算：¥${budget.value.toLocaleString()}`)
  }
  
  if (travelCount.value) {
    parts.push(`人数：${travelCount.value}人`)
  }
  
  if (travelType.value) {
    const typeLabel = travelTypeOptions.find(t => t.value === travelType.value)?.label || travelType.value
    parts.push(`出行类型：${typeLabel}`)
  }
  
  if (travelStyles.value.length > 0) {
    const styleLabels = travelStyles.value.map(s => styleOptions.find(o => o.value === s)?.label || s)
    parts.push(`旅行风格：${styleLabels.join('、')}`)
  }
  
  if (interests.value.length > 0) {
    const interestLabels = interests.value.map(i => interestOptions.find(o => o.value === i)?.label || i)
    parts.push(`兴趣爱好：${interestLabels.join('、')}`)
  }
  
  if (prompt.value.trim()) {
    parts.push(`其他需求：${prompt.value.trim()}`)
  }
  
  return parts.join('，')
}

async function handleGenerate() {
  if (destinations.value.length === 0) {
    ElMessage.warning('请至少添加一个目的地')
    return
  }
  if (!startDate.value || !endDate.value) {
    ElMessage.warning('请选择出发日期和返回日期')
    return
  }

  loading.value = true
  aiResponse.value = ''
  resultTrip.value = null
  resultDays.value = []
  generatedConversationId.value = null
  workflowSessionId.value = null
  workflowStatus.value = ''
  workflowSteps.value = []
  agentOutputs.value = {}
  currentAgent.value = null
  agentStatuses.value = {}
  agentErrorMessages.value = {}
  workflowStartTime.value = Date.now()
  generationTask.value = null

  ;['planner', 'transport', 'dining', 'sightseeing', 'accommodation', 'budget', 'activity', 'reflection'].forEach(name => {
    agentOutputs.value[name] = ''
    agentStatuses.value[name] = 'pending'
  })
  expandedAgents.value = new Set(['planner', 'transport', 'dining', 'sightseeing', 'accommodation', 'budget', 'activity', 'reflection'])

  recommendPosts.value = []
  recommendLoading.value = true

  try {
    const userPrompt = buildUserPrompt()
    const convRes = await conversationApi.create({ title: userPrompt.slice(0, 80) })
    generatedConversationId.value = convRes.data.id

    await conversationApi.addMessage(generatedConversationId.value, 'USER', userPrompt)

    searchRecommendPosts(destinations.value)

    startSSEStream(userPrompt, generatedConversationId.value)
  } catch {
    ElMessage.error('生成失败，请重试')
    loading.value = false
  }
}

async function searchRecommendPosts(keywords: string[]) {
  recommendLoading.value = true
  recommendPosts.value = []
  
  try {
    const results: CommunityPostVO[] = []
    
    for (const keyword of keywords) {
      const res = await communityApi.listByDestination(keyword, 0, 3)
      if (res.data) {
        results.push(...res.data)
      }
    }
    
    if (results.length === 0) {
      const hotRes = await communityApi.listHot(5)
      if (hotRes.data) {
        results.push(...hotRes.data)
      }
    }
    
    recommendPosts.value = results.slice(0, 6)
  } catch {
    const hotRes = await communityApi.listHot(5)
    if (hotRes.data) {
      recommendPosts.value = hotRes.data
    }
  } finally {
    recommendLoading.value = false
    
    await nextTick()
    scrollToRecommendSection()
  }
}

function scrollToRecommendSection() {
  if (recommendSectionRef.value) {
    recommendSectionRef.value.scrollIntoView({
      behavior: 'smooth',
      block: 'start'
    })
  }
}

function startSSEStream(userPrompt: string, conversationId?: number) {
  const token = localStorage.getItem('trip_designer_token')
  const url = '/api/ai/workflow/generate/stream'
  streamAbortController?.abort()
  const controller = new AbortController()
  streamAbortController = controller

  const requestBody = {
    prompt: userPrompt,
    conversationId,
    startDate: startDate.value,
    endDate: endDate.value,
    destinations: destinations.value,
    budget: budget.value,
    travelStyles: travelStyles.value,
    interests: interests.value,
    travelCount: travelCount.value,
    travelType: travelType.value
  }

  fetch(url, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      'Accept': 'text/event-stream',
      ...(token ? { 'Authorization': `Bearer ${token}` } : {})
    },
    signal: controller.signal,
    body: JSON.stringify(requestBody)
  })
  .then(response => {
    if (!response.ok) {
      throw new Error('HTTP error ' + response.status)
    }
    const reader = response.body?.getReader()
    if (!reader) {
      throw new Error('No response body')
    }
    const decoder = new TextDecoder()
    let buffer = ''

    const readChunk = (): Promise<void> => {
      return reader.read().then(({ done, value }) => {
        if (done) {
          if (buffer) {
            processSSEBuffer(buffer)
          }
          return
        }

        buffer += decoder.decode(value, { stream: true })
        buffer = processSSEBuffer(buffer)
        return readChunk()
      })
    }

    return readChunk()
  })
  .catch(error => {
    if (error?.name === 'AbortError') return
    try {
      const errorText = error.message
      if (errorText) {
        const errorMatch = errorText.match(/"error":"([^"]+)"/)
        if (errorMatch) {
          ElMessage.error('生成失败：' + errorMatch[1])
        } else {
          ElMessage.error('生成失败，请重试')
        }
      }
    } catch {
      ElMessage.error('生成失败，请重试')
    }
    loading.value = false
  })
  .finally(() => {
    if (streamAbortController === controller) {
      streamAbortController = null
    }
  })
}

async function startAsyncGeneration(userPrompt: string) {
  try {
    const res = await aiApi.generateTripAsync(userPrompt)
    generationTask.value = res.data
    workflowStatus.value = 'RUNNING'

    pollInterval = setInterval(async () => {
      if (!generationTask.value) return
      try {
        const statusRes = await aiApi.getTaskStatus(generationTask.value.id)
        generationTask.value = statusRes.data

        if (generationTask.value.status === 'COMPLETED') {
          if (pollInterval) clearInterval(pollInterval)
          loading.value = false
          workflowStatus.value = 'COMPLETED'
          fetchGeneratedTrip()
        } else if (generationTask.value.status === 'FAILED') {
          if (pollInterval) clearInterval(pollInterval)
          loading.value = false
          ElMessage.error('生成失败：' + (generationTask.value.errorMessage || '未知错误'))
        }
      } catch {
      }
    }, 2000)
  } catch {
    ElMessage.error('启动生成失败，请重试')
    loading.value = false
  }
}

function processSSEBuffer(buffer: string) {
  const lines = buffer.split('\n')
  let remaining = ''

  for (let i = 0; i < lines.length; i++) {
    const line = lines[i]
    if (line.startsWith('event:')) {
      continue
    } else if (line.startsWith('data:')) {
      const jsonStr = line.substring(5).trim()
      if (jsonStr) {
        try {
          const data = JSON.parse(jsonStr)
          handleSseMessage(data)
        } catch {
          remaining += line + '\n'
        }
      }
    } else if (line.trim() === '') {
      if (remaining) {
        try {
          const data = JSON.parse(remaining)
          handleSseMessage(data)
        } catch {
        }
        remaining = ''
      }
    } else {
      remaining += line + '\n'
    }
  }

  return remaining
}

function handleSseMessage(data: any) {
  const { type, sessionId, agentName, content, error } = data

  if (type === 'start') {
    workflowSessionId.value = sessionId
    workflowStatus.value = 'RUNNING'
  } else if (type === 'agent_start') {
    currentAgent.value = agentName
    agentStatuses.value[agentName] = 'running'
  } else if (type === 'agent_content') {
    if (!agentOutputs.value[agentName]) {
      agentOutputs.value[agentName] = ''
    }
    agentOutputs.value[agentName] += content
  } else if (type === 'agent_end') {
    agentStatuses.value[agentName] = 'completed'
    currentAgent.value = null
  } else if (type === 'agent_failed') {
    agentStatuses.value[agentName] = 'failed'
    agentErrorMessages.value[agentName] = error || '执行失败，将使用通用推荐'
    currentAgent.value = null
  } else if (type === 'agent_skipped') {
    agentStatuses.value[agentName] = 'skipped'
    agentErrorMessages.value[agentName] = error || '已跳过，不影响整体行程'
    currentAgent.value = null
  } else if (type === 'summary') {
    aiResponse.value = content
  } else if (type === 'complete') {
    loading.value = false
    workflowStatus.value = 'COMPLETED'
    localStorage.removeItem(AI_DRAFT_KEY)
    fetchGeneratedTrip()
  } else if (type === 'error') {
    loading.value = false
    ElMessage.error('生成失败：' + error)
  }
}

function stopSSE() {
  if (streamAbortController) {
    streamAbortController.abort()
    streamAbortController = null
  }
  stopWorkflowPolling()
}

async function fetchGeneratedTrip() {
  try {
    const tripsRes = await tripApi.list()
    const recentTrips = tripsRes.data?.sort((a: any, b: any) => 
      new Date(b.createdAt).getTime() - new Date(a.createdAt).getTime()
    )
    
    if (recentTrips && recentTrips.length > 0) {
      const detailRes = await tripApi.detail(recentTrips[0].id)
      const detail = detailRes.data as TripDetailVO
      if (detail) {
        resultTrip.value = detail
        resultDays.value = detail.days || []
      }
    }
    generatedAt.value = dayjs().format('YYYY-MM-DD HH:mm')
    ElMessage.success('行程生成完成！')
  } catch {
    ElMessage.error('获取行程详情失败')
  }
}

function buildSummary(trip: TripVO, days: TripDayVO[]) {
  let lines = [`## 已为你生成行程：${trip.title}`, ``]

  if (trip.destinationName) {
    lines.push(`**目的地**：${trip.destinationName}`)
    lines.push(`**日期**：${trip.startDate} ~ ${trip.endDate}`)
    if (trip.budget) lines.push(`**预算**：¥${trip.budget.toLocaleString()}`)
    lines.push('')
  }

  for (const day of days) {
    lines.push(`### Day ${day.dayNumber} - ${day.title || day.date}`)
    if (day.activities && day.activities.length > 0) {
      for (const a of day.activities) {
        const time = `${a.startTime || '--:--'} - ${a.endTime || '--:--'}`
        lines.push(`- ${time} | ${a.name}${a.place ? `（${a.place}）` : ''}`)
      }
    }
    lines.push('')
  }

  return lines.join('\n')
}

function goToChat() {
  if (generatedConversationId.value) {
    router.push(`/chat/${generatedConversationId.value}`)
  }
}

function goToTrip() {
  if (resultTrip.value) {
    router.push(`/trips/${resultTrip.value.id}`)
  }
}

async function handleCancel() {
  if (workflowSessionId.value) {
    try {
      await aiApi.cancelWorkflow(workflowSessionId.value)
      stopSSE()
      loading.value = false
      workflowStatus.value = 'CANCELLED'
      ElMessage.info('生成任务已取消')
    } catch {
      // 全局请求层展示失败原因，保持当前进度流继续运行。
    }
  }
}

onUnmounted(() => {
  stopSSE()
  if (pollInterval) {
    clearInterval(pollInterval)
  }
})

function renderMarkdown(text: string): string {
  if (!text) return ''
  const raw = marked.parse(text, { async: false }) as string
  return DOMPurify.sanitize(raw)
}

function toggleAgentExpand(key: string) {
  const newSet = new Set(expandedAgents.value)
  if (newSet.has(key)) {
    newSet.delete(key)
  } else {
    newSet.add(key)
  }
  expandedAgents.value = newSet
}

function openAgentDetail(key: string) {
  selectedAgentKey.value = key
  showAgentDialog.value = true
}

function closeAgentDialog() {
  showAgentDialog.value = false
  selectedAgentKey.value = ''
}

function openNoteUrl(url: string) {
  if (url) window.open(url, '_blank')
}

function disabledDate(date: Date) {
  return date < new Date(new Date().toDateString())
}

function disabledEndDate(date: Date) {
  if (!startDate.value) return date < new Date(new Date().toDateString())
  return date < new Date(startDate.value)
}
</script>

<template>
  <div class="page-container">
    <div class="main-card">
      <div class="card-header">
        <div class="header-icon-wrapper">
          <el-icon :size="28" color="var(--primary-color)"><MagicStick /></el-icon>
          <div class="icon-glow"></div>
        </div>
        <div class="header-text">
          <h1 class="page-title">AI 生成行程</h1>
          <p class="page-subtitle">填写旅行需求，AI 将为你设计完美行程</p>
        </div>
        <el-button class="image-planning-button" :icon="Picture" @click="router.push('/multimodal')">
          从图片获取灵感
        </el-button>
      </div>

      <div class="input-section">
        <el-alert
          v-if="resumedWorkflow"
          class="resume-alert"
          title="已恢复正在生成的行程"
          description="你可以继续查看规划进度，任务完成后结果会自动出现在本页。"
          type="success"
          show-icon
          :closable="false"
        />
        <div class="section-title">
          <span>📍</span>
          <span>目的地</span>
        </div>
        <div class="destinations-container">
          <div class="destinations-input-wrapper">
            <el-input
              v-model="destinationInput"
              placeholder="输入目的地城市，如：东京"
              class="destination-input"
              @keyup.enter="addDestination"
            />
            <el-button type="primary" size="small" @click="addDestination" class="add-destination-btn">
              <el-icon><Plus /></el-icon>
              添加目的地
            </el-button>
          </div>
          <div v-if="destinations.length > 0" class="destinations-tags">
            <el-tag
                v-for="(dest, index) in destinations"
                :key="index"
                closable
                @close="removeDestination(index)"
                class="destination-tag"
              >
                <el-icon :size="12"><MapLocation /></el-icon>
                {{ dest }}
              </el-tag>
          </div>
          <p v-if="destinations.length === 0" class="field-hint">支持添加多个目的地，AI 将规划合理路线</p>
        </div>

        <div class="date-section">
          <div class="date-item">
            <span class="date-label">出发日期</span>
            <el-date-picker
              v-model="startDate"
              type="date"
              value-format="YYYY-MM-DD"
              placeholder="选择出发日期"
              :disabled-date="disabledDate"
              class="date-picker"
            />
          </div>
          <div class="date-item">
            <span class="date-label">返回日期</span>
            <el-date-picker
              v-model="endDate"
              type="date"
              value-format="YYYY-MM-DD"
              placeholder="选择返回日期"
              :disabled-date="disabledEndDate"
              class="date-picker"
            />
          </div>
        </div>

        <button
          type="button"
          class="advanced-toggle"
          :aria-expanded="showAdvancedOptions"
          @click="showAdvancedOptions = !showAdvancedOptions"
        >
          <span>更多偏好设置</span>
          <span>{{ showAdvancedOptions ? '收起' : '预算、人数、风格与兴趣' }}</span>
        </button>

        <div v-show="showAdvancedOptions" class="advanced-options">
        <div class="info-row">
          <div class="info-item">
            <span class="info-label">预算（元）</span>
            <el-input-number
              v-model="budget"
              :min="100"
              :max="1000000"
              class="budget-input"
              placeholder="输入预算"
            />
          </div>
          <div class="info-item">
            <span class="info-label">出行人数</span>
            <el-input-number
              v-model="travelCount"
              :min="1"
              :max="100"
              class="count-input"
              placeholder="人数"
            />
          </div>
          <div class="info-item">
            <span class="info-label">出行类型</span>
            <el-select
              v-model="travelType"
              class="type-select"
              placeholder="选择类型"
            >
              <el-option
                v-for="option in travelTypeOptions"
                :key="option.value"
                :label="option.label"
                :value="option.value"
              />
            </el-select>
          </div>
        </div>

        <div class="section-title">
          <span>🎭</span>
          <span>旅行风格</span>
        </div>
        <div class="tags-grid">
          <button
            v-for="style in styleOptions"
            :key="style.value"
            type="button"
            class="tag-item"
            :class="{ active: travelStyles.includes(style.value) }"
            :aria-pressed="travelStyles.includes(style.value)"
            @click="toggleStyle(style.value)"
          >
            <span class="tag-icon">{{ style.icon }}</span>
            <span class="tag-label">{{ style.label }}</span>
          </button>
        </div>

        <div class="section-title">
          <span>🎯</span>
          <span>兴趣爱好</span>
        </div>
        <div class="tags-grid">
          <button
            v-for="interest in interestOptions"
            :key="interest.value"
            type="button"
            class="tag-item"
            :class="{ active: interests.includes(interest.value) }"
            :aria-pressed="interests.includes(interest.value)"
            @click="toggleInterest(interest.value)"
          >
            <span class="tag-icon">{{ interest.icon }}</span>
            <span class="tag-label">{{ interest.label }}</span>
          </button>
        </div>
        </div>

        <div class="section-title">
          <span>📝</span>
          <span>其他需求（可选）</span>
        </div>
        <div class="prompt-wrapper">
          <el-input
            v-model="prompt"
            type="textarea"
            :rows="2"
            placeholder="如有其他特殊需求，请在此描述..."
            class="prompt-input"
          />
          <div class="prompt-border-glow"></div>
        </div>
        <div class="prompt-examples" aria-label="需求示例">
          <span>试试：</span>
          <button v-for="example in promptExamples" :key="example" type="button" @click="applyPromptExample(example)">
            {{ example }}
          </button>
        </div>

        <div class="action-row">
          <el-button
            type="primary"
            size="large"
            :loading="loading"
            class="generate-btn"
            @click="handleGenerate"
          >
            {{ loading ? 'AI 正在规划中...' : '开始生成行程' }}
          </el-button>
          <el-button
            size="large"
            :disabled="!loading || !workflowSessionId"
            class="cancel-btn"
            @click="handleCancel"
          >
            取消
          </el-button>
        </div>
      </div>

      <div ref="recommendSectionRef" id="recommend-section" v-if="(recommendLoading || recommendPosts.length > 0)" class="recommend-section">
        <div class="section-title">
          <span class="recommend-icon">✨</span>
          <span>旅行推荐</span>
          <span v-if="recommendLoading" class="recommend-loading">搜索中...</span>
        </div>
        <div class="recommend-cards">
          <div v-if="recommendLoading" class="recommend-skeleton">
            <el-skeleton :rows="1" animated style="width: 80%" />
            <el-skeleton :rows="2" animated style="width: 60%" />
          </div>
          <div
            v-for="post in recommendPosts"
            :key="post.id"
            class="recommend-card"
            @click="router.push({ name: 'CommunityPostDetail', params: { id: post.id } })"
          >
            <div class="recommend-card-image">
              <img v-if="post.mediaUrls && post.mediaUrls.length > 0" :src="post.mediaUrls[0]" :alt="post.title" />
              <div v-else class="recommend-card-image-placeholder">
                <span class="placeholder-icon">🌍</span>
              </div>
              <div class="recommend-image-overlay"></div>
            </div>
            <div class="recommend-card-content">
              <div class="recommend-card-title">{{ post.title }}</div>
              <div class="recommend-card-desc">{{ post.content?.substring(0, 80) }}...</div>
              <div class="recommend-card-meta">
                <div class="recommend-author">
                  <div class="recommend-avatar">👤</div>
                  <span>{{ post.authorEmail?.split('@')[0] }}</span>
                </div>
                <div class="recommend-stats">
                  <span class="recommend-stat"><el-icon :size="12"><Star /></el-icon> {{ post.likeCount }}</span>
                  <span class="recommend-stat"><el-icon :size="12"><ChatDotRound /></el-icon> {{ post.commentCount }}</span>
                </div>
              </div>
              <div v-if="post.destination" class="recommend-card-tags">
                <span class="recommend-tag"><el-icon :size="10"><MapLocation /></el-icon> {{ post.destination }}</span>
              </div>
            </div>
          </div>
        </div>
      </div>

      <div v-if="(loading && workflowStatus === 'RUNNING') || (workflowStatus === 'COMPLETED' && Object.keys(agentOutputs).some(k => agentOutputs[k]))" class="agents-section">
        <div class="progress-bar-wrapper" v-if="loading && workflowStatus === 'RUNNING'">
          <div class="progress-info">
            <span class="progress-text">{{ completedAgents }}/{{ totalAgents }} Agent 执行中</span>
            <span v-if="estimatedRemaining" class="progress-eta">预计剩余 {{ estimatedRemaining }}</span>
          </div>
          <div class="progress-bar-track">
            <div class="progress-bar-fill" :style="{ width: progressPercent + '%' }"></div>
            <div class="progress-bar-glow" :style="{ width: progressPercent + '%' }"></div>
          </div>
        </div>
        <div class="agents-container">
          <div
            v-for="(name, key) in agentNames"
            :key="key"
            class="agent-card"
            :class="{ 'agent-active': currentAgent === key, 'agent-completed': agentStatuses[key] === 'completed' }"
          >
            <div class="agent-header" @click="toggleAgentExpand(key)">
              <div class="agent-status">
                <el-icon v-if="agentStatuses[key] === 'completed'" color="#10b981"><Check /></el-icon>
                <el-icon v-else-if="agentStatuses[key] === 'running'" class="step-running" color="var(--primary-color)"><Loading /></el-icon>
                <el-icon v-else-if="agentStatuses[key] === 'failed'" color="var(--error-color)"><Close /></el-icon>
                <el-icon v-else-if="agentStatuses[key] === 'skipped'" color="#f59e0b"><Minus /></el-icon>
                <span v-else class="step-pending">{{ Object.keys(agentNames).indexOf(key) + 1 }}</span>
              </div>
              <div class="agent-name">{{ name }}</div>
              <div class="agent-badge" :class="agentStatuses[key]">
                {{ agentStatuses[key] === 'completed' ? '完成' : agentStatuses[key] === 'running' ? '处理中' : agentStatuses[key] === 'failed' ? '失败' : agentStatuses[key] === 'skipped' ? '跳过' : '等待' }}
              </div>
              <div class="agent-header-actions">
                <el-button 
                  text 
                  size="small" 
                  class="view-detail-btn"
                  @click.stop="openAgentDetail(key)"
                  :disabled="!agentOutputs[key]"
                >
                  <el-icon><View /></el-icon>
                  查看完整内容
                </el-button>
                <el-icon 
                  class="agent-toggle" 
                  color="var(--text-muted)" 
                  :class="{ rotated: expandedAgents.has(key) }"
                >
                  <ArrowDown />
                </el-icon>
              </div>
            </div>
            <div v-if="(expandedAgents.has(key) || currentAgent === key) || (!agentOutputs[key] && agentStatuses[key] !== 'pending')" class="agent-output-wrapper">
              <div v-if="agentStatuses[key] === 'running' && !agentOutputs[key]" class="typing-indicator">
                <span class="typing-dot"></span>
                <span class="typing-dot"></span>
                <span class="typing-dot"></span>
              </div>
              <div v-else-if="agentOutputs[key]" class="agent-output" v-html="renderMarkdown(agentOutputs[key])"></div>
              <div v-if="agentErrorMessages[key]" class="agent-error-msg">
                {{ agentErrorMessages[key] }}
              </div>
            </div>
          </div>
        </div>
      </div>

      <div v-if="loading && workflowStatus !== 'RUNNING'" class="loading-placeholder">
        <el-skeleton :rows="4" animated />
      </div>

      <div v-if="aiResponse && resultTrip" class="result-section">
        <div class="result-header">
          <div class="result-title">
            <span class="success-icon">✨</span>
            <span>行程已生成</span>
          </div>
          <div class="result-actions">
            <el-button size="small" class="result-btn" @click="goToChat">在对话中继续优化</el-button>
            <el-button type="primary" size="small" class="result-btn primary" @click="goToTrip">查看行程详情</el-button>
          </div>
        </div>

        <el-alert
          class="result-trust-alert"
          title="出发前请再次核验实时信息"
          :description="`AI 推荐可能随票价、班次、天气和营业时间变化。生成时间：${generatedAt || '刚刚'}`"
          type="warning"
          show-icon
          :closable="false"
        />

        <div class="result-summary">
          <div class="summary-item">
            <span class="summary-key">目的地</span>
            <span class="summary-val">{{ resultTrip.destinationName }}</span>
          </div>
          <div class="summary-item">
            <span class="summary-key">日期</span>
            <span class="summary-val">{{ resultTrip.startDate }} ~ {{ resultTrip.endDate }}</span>
          </div>
          <div v-if="resultTrip.budget" class="summary-item">
            <span class="summary-key">预算</span>
            <span class="summary-val">¥{{ resultTrip.budget.toLocaleString() }}</span>
          </div>
        </div>

        <div class="result-days">
          <div
            v-for="day in resultDays"
            :key="day.id"
            class="result-day"
          >
            <div class="day-header">
              <span class="day-number">Day {{ day.dayNumber }}</span>
              <span class="day-title">{{ day.title || '每日行程' }}</span>
            </div>
            <div v-if="day.activities && day.activities.length > 0">
              <div
                v-for="a in day.activities"
                :key="a.id"
                class="activity-row"
              >
                <span class="activity-time">
                  {{ a.startTime || '--:--' }} - {{ a.endTime || '--:--' }}
                </span>
                <span class="activity-name">{{ a.name }}</span>
                <span v-if="a.place" class="activity-place">({{ a.place }})</span>
                <el-tag v-if="a.category" size="small" effect="plain" class="activity-tag">
                  {{ a.category }}
                </el-tag>
              </div>
            </div>
          </div>
        </div>
      </div>

      <div v-if="!loading && !resultTrip && !aiResponse" class="empty-state">
        <div class="empty-icon">🌍</div>
        <div class="empty-title">开始规划你的旅行</div>
        <div class="empty-desc">填写上方表单，AI 将为你设计完整行程</div>
      </div>
    </div>

    <ElDialog
      v-model="showAgentDialog"
      :title="agentNames[selectedAgentKey] + ' - 完整输出'"
      width="700px"
      class="agent-detail-dialog"
      :close-on-click-modal="true"
    >
      <div class="agent-detail-content" v-html="renderMarkdown(agentOutputs[selectedAgentKey])"></div>
    </ElDialog>
  </div>
</template>

<style scoped>
.page-container {
  min-height: 100vh;
  background: var(--bg-secondary);
  padding: 24px;
  display: flex;
  justify-content: center;
  align-items: flex-start;
}

.main-card {
  width: 100%;
  max-width: 900px;
  background: var(--input-bg);
  backdrop-filter: blur(12px);
  border-radius: 24px;
  border: 1px solid var(--hover-bg);
  padding: 32px;
  position: relative;
  overflow: hidden;
}

.main-card::before {
  content: '';
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  height: 2px;
  background: linear-gradient(90deg, transparent, rgba(var(--primary-rgb), 0.5), transparent);
}

.card-header {
  display: flex;
  align-items: center;
  gap: 16px;
  margin-bottom: 24px;
}

.header-icon-wrapper {
  position: relative;
}

.icon-glow {
  position: absolute;
  top: 50%;
  left: 50%;
  transform: translate(-50%, -50%);
  width: 48px;
  height: 48px;
  background: radial-gradient(circle, rgba(var(--primary-rgb), 0.3), transparent);
  border-radius: 50%;
  animation: pulse-glow 2s ease-in-out infinite;
}

@keyframes pulse-glow {
  0%, 100% { transform: translate(-50%, -50%) scale(1); opacity: 0.6; }
  50% { transform: translate(-50%, -50%) scale(1.2); opacity: 0.3; }
}

.header-text {
  display: flex;
  flex-direction: column;
}

.image-planning-button {
  margin-left: auto;
}

.page-title {
  margin: 0;
  font-size: 28px;
  font-weight: 700;
  color: var(--text-primary);
  letter-spacing: -1px;
}

.page-subtitle {
  margin: 4px 0 0;
  font-size: 14px;
  color: var(--text-muted);
}

@media (max-width: 640px) {
  .card-header {
    align-items: flex-start;
    flex-wrap: wrap;
  }

  .image-planning-button {
    width: 100%;
    margin-left: 0;
  }
}

.input-section {
  background: var(--input-bg);
  border-radius: 16px;
  padding: 20px 24px;
  margin-bottom: 24px;
  border: 1px solid var(--hover-bg);
}

.resume-alert {
  margin-bottom: 20px;
}

.section-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 14px;
  font-weight: 600;
  color: var(--text-primary);
  margin-bottom: 12px;
}

.destinations-container {
  margin-bottom: 20px;
}

.destinations-input-wrapper {
  display: flex;
  gap: 8px;
  margin-bottom: 10px;
}

:deep(.destination-input .el-input__wrapper) {
  flex: 1;
  background: var(--overlay-bg-dark);
  border: 1px solid var(--border-color);
  border-radius: 10px;
}

:deep(.destination-input .el-input__inner) {
  color: var(--text-primary);
  font-size: 14px;
}

.destinations-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.destination-tag {
  background: rgba(var(--primary-rgb), 0.15);
  border-color: rgba(var(--primary-rgb), 0.3);
  color: var(--primary-light);
}

.field-hint {
  margin: 6px 0 0;
  font-size: 12px;
  color: var(--text-muted);
}

.date-section {
  display: flex;
  gap: 16px;
  margin-bottom: 20px;
}

.date-item {
  display: flex;
  flex-direction: column;
  gap: 6px;
  flex: 1;
}

.date-label {
  font-size: 12px;
  color: var(--text-muted);
  font-weight: 500;
}

:deep(.date-picker .el-input__wrapper) {
  background: var(--overlay-bg-dark);
  border: 1px solid var(--border-color);
  border-radius: 10px;
}

:deep(.date-picker .el-input__inner) {
  color: var(--text-primary);
  font-size: 14px;
}

.info-row {
  display: flex;
  gap: 16px;
  margin-bottom: 20px;
}

.advanced-toggle {
  width: 100%;
  margin-bottom: 18px;
  padding: 12px 14px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  border: 1px solid var(--border-color);
  border-radius: 10px;
  color: var(--text-primary);
  font: inherit;
  font-size: 13px;
  font-weight: 600;
  background: var(--bg-primary);
  cursor: pointer;
}

.advanced-toggle span:last-child {
  color: var(--text-muted);
  font-size: 12px;
  font-weight: 400;
}

.advanced-toggle:hover,
.advanced-toggle:focus-visible {
  border-color: var(--primary-color);
  outline: 2px solid rgba(var(--primary-rgb), 0.12);
}

.advanced-options {
  padding-top: 2px;
}

.info-item {
  display: flex;
  flex-direction: column;
  gap: 6px;
  flex: 1;
}

.info-label {
  font-size: 12px;
  color: var(--text-muted);
  font-weight: 500;
}

:deep(.budget-input .el-input__wrapper),
:deep(.count-input .el-input__wrapper),
:deep(.type-select .el-input__wrapper) {
  background: var(--overlay-bg-dark);
  border: 1px solid var(--border-color);
  border-radius: 10px;
}

:deep(.budget-input .el-input__inner),
:deep(.count-input .el-input__inner),
:deep(.type-select .el-input__inner) {
  color: var(--text-primary);
  font-size: 14px;
}

.tags-grid {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 20px;
}

.tag-item {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 10px 16px;
  background: var(--hover-bg);
  border-radius: 20px;
  border: 1px solid var(--border-color);
  cursor: pointer;
  transition: all 0.2s;
  color: inherit;
  font: inherit;
}

.tag-item:hover {
  border-color: rgba(var(--primary-rgb), 0.3);
}

.tag-item.active {
  background: rgba(var(--primary-rgb), 0.15);
  border-color: rgba(var(--primary-rgb), 0.4);
}

.tag-icon {
  font-size: 16px;
}

.tag-label {
  font-size: 13px;
  color: var(--text-secondary);
}

.tag-item.active .tag-label {
  color: var(--primary-light);
}

.prompt-wrapper {
  position: relative;
  border-radius: 12px;
  overflow: hidden;
  margin-bottom: 16px;
}

.prompt-examples {
  margin: -6px 0 18px;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 7px;
  color: var(--text-muted);
  font-size: 12px;
}

.prompt-examples button {
  padding: 5px 9px;
  border: 1px solid var(--border-color);
  border-radius: 999px;
  color: var(--text-secondary);
  font: inherit;
  background: var(--bg-primary);
  cursor: pointer;
}

.prompt-examples button:hover,
.prompt-examples button:focus-visible {
  color: var(--primary-color);
  border-color: var(--primary-color);
  outline: none;
}

.prompt-border-glow {
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  bottom: 0;
  border: 1px solid rgba(var(--primary-rgb), 0.2);
  border-radius: 12px;
  pointer-events: none;
  transition: all 0.3s;
}

.prompt-wrapper:focus-within .prompt-border-glow {
  border-color: rgba(var(--primary-rgb), 0.5);
  box-shadow: 0 0 20px var(--hover-bg);
}

:deep(.prompt-input .el-input__wrapper) {
  background: var(--overlay-bg-dark);
  border: none;
  box-shadow: none;
  border-radius: 12px;
}

:deep(.prompt-input .el-input__inner) {
  background: transparent;
  color: var(--text-primary);
  font-size: 15px;
  line-height: 1.6;
}

:deep(.prompt-input .el-input__placeholder) {
  color: var(--text-secondary);
}

.action-row {
  display: flex;
  gap: 12px;
}

.generate-btn {
  flex: 1;
  height: 48px;
  border-radius: 12px;
  font-size: 15px;
  font-weight: 600;
  background: linear-gradient(135deg, var(--primary-color), var(--primary-dark));
  border: none;
  transition: all 0.3s;
}

.generate-btn:hover:not(:disabled) {
  transform: translateY(-2px);
  box-shadow: 0 8px 25px rgba(var(--primary-rgb), 0.4);
}

.cancel-btn {
  height: 48px;
  border-radius: 12px;
  font-size: 15px;
  font-weight: 500;
  background: var(--border-color);
  border: 1px solid var(--border-color-light);
  color: var(--text-secondary);
  transition: all 0.2s;
}

.cancel-btn:hover:not(:disabled) {
  background: var(--border-color-light);
}

.agents-section {
  margin-bottom: 24px;
}

.progress-bar-wrapper {
  margin-bottom: 20px;
  padding: 16px 20px;
  background: rgba(var(--primary-rgb), 0.08);
  border-radius: 14px;
  border: 1px solid rgba(var(--primary-rgb), 0.15);
}

.progress-info {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 10px;
}

.progress-text {
  font-size: 14px;
  font-weight: 600;
  color: var(--primary-light);
}

.progress-eta {
  font-size: 12px;
  color: var(--text-muted);
}

.progress-bar-track {
  height: 10px;
  background: var(--hover-bg);
  border-radius: 5px;
  overflow: hidden;
  position: relative;
}

.progress-bar-fill {
  height: 100%;
  background: linear-gradient(90deg, var(--primary-color), var(--primary-light));
  border-radius: 5px;
  transition: width 0.5s ease;
  position: relative;
  z-index: 1;
}

.progress-bar-glow {
  position: absolute;
  top: 0;
  left: 0;
  height: 100%;
  background: linear-gradient(90deg, rgba(var(--primary-rgb), 0.5), transparent);
  border-radius: 5px;
  transition: width 0.5s ease;
  opacity: 0.5;
}

.agents-container {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 16px;
}

.agent-card {
  background: var(--input-bg);
  border-radius: 14px;
  padding: 16px;
  border: 1px solid var(--border-color);
  transition: all 0.2s;
  position: relative;
  overflow: hidden;
}

.agent-card:hover {
  border-color: rgba(var(--primary-rgb), 0.2);
  box-shadow: 0 2px 12px rgba(0, 0, 0, 0.03);
}

.agent-active {
  border-color: rgba(var(--primary-rgb), 0.5);
  background: rgba(var(--primary-rgb), 0.05);
  box-shadow: 0 0 15px rgba(var(--primary-rgb), 0.08);
}

.agent-completed {
  border-color: rgba(var(--success-rgb), 0.3);
}

.agent-header {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
  cursor: pointer;
}

.agent-status {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  font-weight: 700;
  flex-shrink: 0;
}

.step-pending {
  background: var(--border-color-light);
  color: var(--text-muted);
}

.step-running {
  animation: spin 1s linear infinite;
}

@keyframes spin {
  from { transform: rotate(0deg); }
  to { transform: rotate(360deg); }
}

.agent-status:has(.Check) {
  background: rgba(var(--success-rgb), 0.2);
}

.agent-status:has(.Close) {
  background: rgba(var(--error-rgb), 0.2);
}

.agent-status:has(.Minus) {
  background: rgba(var(--warning-rgb), 0.2);
}

.agent-name {
  flex: 1;
  font-size: 14px;
  font-weight: 600;
  color: var(--text-primary);
}

.agent-badge {
  font-size: 9px;
  padding: 3px 8px;
  border-radius: 10px;
  font-weight: 500;
}

.agent-badge.pending {
  background: var(--border-color-light);
  color: var(--text-muted);
}

.agent-badge.running {
  background: rgba(var(--primary-rgb), 0.2);
  color: var(--primary-light);
}

.agent-badge.completed {
  background: rgba(var(--success-rgb), 0.2);
  color: #10b981;
}

.agent-badge.failed {
  background: rgba(var(--error-rgb), 0.2);
  color: var(--error-color);
}

.agent-badge.skipped {
  background: rgba(var(--warning-rgb), 0.2);
  color: #f59e0b;
}

.agent-header-actions {
  display: flex;
  align-items: center;
  gap: 6px;
}

.view-detail-btn {
  font-size: 11px;
  color: var(--primary-color);
  padding: 4px 10px;
  border-radius: 6px;
  transition: all 0.2s;
}

.view-detail-btn:hover:not(:disabled) {
  background: rgba(var(--primary-rgb), 0.1);
}

.view-detail-btn:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}

.agent-toggle {
  width: 20px;
  height: 20px;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: transform 0.2s;
  opacity: 0.6;
}

.agent-toggle.rotated {
  transform: rotate(180deg);
}

.agent-card:hover .agent-toggle {
  opacity: 1;
}

.agent-output-wrapper {
  margin-top: 0;
  padding-top: 12px;
  border-top: 1px dashed var(--border-color);
  animation: slideDown 0.2s ease;
}

@keyframes slideDown {
  from { opacity: 0; transform: translateY(-4px); }
  to { opacity: 1; transform: translateY(0); }
}

.agent-output {
  font-size: 12px;
  line-height: 1.6;
  color: var(--text-secondary);
  max-height: 200px;
  overflow-y: auto;
  white-space: pre-wrap;
  word-break: break-word;
}

.agent-output::-webkit-scrollbar {
  width: 4px;
}

.agent-output::-webkit-scrollbar-track {
  background: transparent;
}

.agent-output::-webkit-scrollbar-thumb {
  background: rgba(var(--primary-rgb), 0.3);
  border-radius: 2px;
}

.agent-output h1,
.agent-output h2,
.agent-output h3 {
  font-size: 13px;
  font-weight: 600;
  margin: 6px 0 4px;
  color: var(--text-primary);
}

.agent-output h1 { font-size: 1.3em; color: var(--primary-color); }
.agent-output h2 { font-size: 1.2em; color: var(--primary-color); }
.agent-output h3 { font-size: 1.1em; }

.agent-output p {
  margin: 4px 0;
}

.agent-output ul,
.agent-output ol {
  margin: 4px 0;
  padding-left: 18px;
}

.agent-output li {
  margin: 3px 0;
}

.agent-output li::marker {
  color: var(--primary-color);
}

.agent-output strong {
  font-weight: 600;
  color: var(--text-primary);
}

.agent-output code {
  background: rgba(var(--primary-rgb), 0.15);
  padding: 2px 5px;
  border-radius: 3px;
  font-size: 11px;
  font-family: 'SF Mono', Monaco, monospace;
  color: var(--primary-color);
}

.agent-output pre {
  background: var(--bg-primary);
  border: 1px solid var(--border-color);
  border-radius: 8px;
  padding: 10px;
  margin: 6px 0;
  overflow-x: auto;
}

.agent-output pre code {
  background: transparent;
  padding: 0;
  color: var(--text-primary);
}

.typing-indicator {
  display: flex;
  gap: 6px;
  padding: 10px 0;
  justify-content: flex-start;
}

.typing-dot {
  width: 6px;
  height: 6px;
  background: var(--primary-color);
  border-radius: 50%;
  animation: typing 1.4s infinite ease-in-out;
}

.typing-dot:nth-child(2) {
  animation-delay: 0.2s;
}

.typing-dot:nth-child(3) {
  animation-delay: 0.4s;
}

@keyframes typing {
  0%, 80%, 100% { transform: scale(0.6); opacity: 0.5; }
  40% { transform: scale(1); opacity: 1; }
}

.agent-error-msg {
  margin-top: 10px;
  padding: 10px;
  background: rgba(var(--error-rgb), 0.1);
  border-radius: 8px;
  font-size: 11px;
  color: #f87171;
  line-height: 1.5;
}

:deep(.agent-detail-dialog .el-dialog__header) {
  background: var(--modal-bg);
  border-bottom: 1px solid var(--border-color);
}

:deep(.agent-detail-dialog .el-dialog__title) {
  font-size: 16px;
  font-weight: 600;
  color: var(--text-primary);
}

:deep(.agent-detail-dialog .el-dialog__body) {
  background: var(--input-bg);
  padding: 24px;
  max-height: 60vh;
  overflow-y: auto;
}

.agent-detail-content {
  font-size: 14px;
  line-height: 1.8;
  color: var(--text-secondary);
}

.agent-detail-content h1,
.agent-detail-content h2,
.agent-detail-content h3,
.agent-detail-content h4 {
  font-weight: 600;
  margin: 16px 0 10px;
  color: var(--text-primary);
}

.agent-detail-content h1 { font-size: 1.5em; }
.agent-detail-content h2 { font-size: 1.3em; }
.agent-detail-content h3 { font-size: 1.15em; }
.agent-detail-content h4 { font-size: 1em; }

.agent-detail-content p {
  margin: 10px 0;
}

.agent-detail-content ul,
.agent-detail-content ol {
  margin: 10px 0;
  padding-left: 24px;
}

.agent-detail-content li {
  margin: 6px 0;
}

.agent-detail-content strong {
  font-weight: 600;
  color: var(--primary-color);
}

.agent-detail-content code {
  background: rgba(var(--primary-rgb), 0.15);
  padding: 2px 8px;
  border-radius: 4px;
  font-size: 0.9em;
  font-family: 'SF Mono', Monaco, monospace;
  color: var(--primary-color);
}

.agent-detail-content pre {
  background: var(--bg-primary);
  border: 1px solid var(--border-color);
  border-radius: 10px;
  padding: 16px;
  margin: 12px 0;
  overflow-x: auto;
}

.agent-detail-content pre code {
  background: transparent;
  padding: 0;
  color: var(--text-primary);
}

.agent-detail-content blockquote {
  border-left: 3px solid var(--primary-color);
  padding: 10px 16px;
  margin: 12px 0;
  background: rgba(var(--primary-rgb), 0.08);
  border-radius: 0 8px 8px 0;
  color: var(--text-secondary);
  font-style: italic;
}

.agent-detail-content table {
  width: 100%;
  border-collapse: collapse;
  margin: 12px 0;
  font-size: 0.9em;
}

.agent-detail-content th,
.agent-detail-content td {
  border: 1px solid var(--border-color);
  padding: 10px 14px;
  text-align: left;
}

.agent-detail-content th {
  background: rgba(var(--primary-rgb), 0.1);
  font-weight: 600;
  color: var(--text-primary);
}

.agent-detail-content tr:nth-child(even) {
  background: rgba(var(--primary-rgb), 0.03);
}

.agent-detail-content a {
  color: var(--primary-color);
  text-decoration: none;
  border-bottom: 1px dashed rgba(var(--primary-rgb), 0.4);
}

.agent-detail-content a:hover {
  border-bottom-style: solid;
}

.agent-detail-content hr {
  border: none;
  border-top: 1px solid var(--border-color);
  margin: 20px 0;
}

.loading-placeholder {
  padding: 24px;
  background: var(--input-bg);
  border-radius: 16px;
  margin-bottom: 24px;
}

.result-section {
  margin-top: 24px;
}

.result-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 20px;
}

.result-title {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 20px;
  font-weight: 600;
  color: var(--text-primary);
}

.success-icon {
  font-size: 24px;
}

.result-actions {
  display: flex;
  gap: 10px;
}

.result-btn {
  padding: 10px 20px;
  border-radius: 10px;
  font-size: 13px;
  font-weight: 500;
  background: var(--border-color);
  border: 1px solid var(--border-color-light);
  color: var(--text-secondary);
  transition: all 0.2s;
}

.result-btn:hover {
  background: var(--border-color-light);
}

.result-btn.primary {
  background: linear-gradient(135deg, var(--primary-color), var(--primary-dark));
  border: none;
  color: #fff;
}

.result-btn.primary:hover {
  box-shadow: 0 4px 15px rgba(var(--primary-rgb), 0.3);
}

.result-summary {
  display: flex;
  flex-wrap: wrap;
  gap: 20px;
  padding: 20px;
  background: rgba(var(--success-rgb), 0.08);
  border-radius: 14px;
  margin-bottom: 20px;
  border: 1px solid rgba(var(--success-rgb), 0.15);
}

.result-trust-alert {
  margin-bottom: 16px;
}

.summary-item {
  display: flex;
  align-items: center;
  gap: 8px;
}

.summary-key {
  font-size: 13px;
  color: var(--text-muted);
  font-weight: 500;
}

.summary-val {
  font-size: 15px;
  font-weight: 600;
  color: var(--text-primary);
}

.result-days {
  background: var(--input-bg);
  border-radius: 16px;
  padding: 24px;
  border: 1px solid var(--border-color);
}

.result-day {
  padding: 16px 0;
  border-bottom: 1px solid var(--border-color);
}

.result-day:last-child {
  border-bottom: none;
}

.day-header {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 14px;
}

.day-number {
  font-size: 12px;
  font-weight: 700;
  color: var(--primary-color);
  background: rgba(var(--primary-rgb), 0.15);
  padding: 4px 12px;
  border-radius: 8px;
}

.day-title {
  font-size: 15px;
  font-weight: 600;
  color: var(--text-primary);
}

.activity-row {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 0;
  font-size: 13px;
}

.activity-time {
  font-family: 'SF Mono', Monaco, monospace;
  color: var(--text-muted);
  min-width: 90px;
}

.activity-name {
  color: var(--text-primary);
  font-weight: 500;
}

.activity-place {
  color: var(--text-secondary);
  font-size: 12px;
}

.activity-tag {
  margin-left: auto;
  font-size: 11px;
  background: rgba(var(--primary-rgb), 0.15);
  color: var(--primary-light);
  border-color: rgba(var(--primary-rgb), 0.3);
}

.empty-state {
  text-align: center;
  padding: 60px 20px;
}

.empty-icon {
  font-size: 48px;
  margin-bottom: 16px;
}

.empty-title {
  font-size: 18px;
  font-weight: 600;
  color: var(--text-primary);
  margin-bottom: 8px;
}

.empty-desc {
  font-size: 14px;
  color: var(--text-muted);
}

.add-destination-btn {
  border-radius: 10px;
  font-size: 13px;
  font-weight: 500;
  padding: 0 16px;
}

.recommend-section {
  margin-bottom: 24px;
}

.recommend-cards {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 16px;
}

.recommend-card {
  cursor: pointer;
  border-radius: 14px;
  overflow: hidden;
  border: 1px solid var(--border-color);
  transition: all 0.2s;
}

.recommend-card:hover {
  transform: translateY(-4px);
  box-shadow: 0 8px 24px rgba(0, 0, 0, 0.12);
  border-color: rgba(var(--primary-rgb), 0.4);
}

.recommend-card-image {
  position: relative;
  width: 100%;
  padding-top: 65%;
}

.recommend-card-image img {
  position: absolute;
  top: 0;
  left: 0;
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.recommend-card-image-placeholder {
  position: absolute;
  top: 0;
  left: 0;
  width: 100%;
  height: 100%;
  background: linear-gradient(135deg, rgba(var(--primary-rgb), 0.1), rgba(var(--primary-rgb), 0.05));
  display: flex;
  align-items: center;
  justify-content: center;
}

.placeholder-icon {
  font-size: 32px;
}

.recommend-image-overlay {
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  bottom: 0;
  background: linear-gradient(to bottom, transparent, rgba(0, 0, 0, 0.3));
}

.recommend-card-content {
  padding: 14px;
}

.recommend-card-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--text-primary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  margin-bottom: 6px;
}

.recommend-card-desc {
  font-size: 12px;
  color: var(--text-secondary);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  margin-bottom: 10px;
}

.recommend-card-meta {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 8px;
}

.recommend-author {
  display: flex;
  align-items: center;
  gap: 6px;
}

.recommend-avatar {
  width: 18px;
  height: 18px;
  border-radius: 50%;
  background: rgba(var(--primary-rgb), 0.15);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 10px;
}

.recommend-author span {
  font-size: 11px;
  color: var(--text-muted);
}

.recommend-stats {
  display: flex;
  gap: 10px;
}

.recommend-stat {
  font-size: 11px;
  color: var(--text-muted);
  display: flex;
  align-items: center;
  gap: 3px;
}

.recommend-card-tags {
  display: flex;
  gap: 6px;
}

.recommend-tag {
  font-size: 11px;
  color: var(--primary-color);
  background: rgba(var(--primary-rgb), 0.1);
  padding: 2px 8px;
  border-radius: 10px;
  display: flex;
  align-items: center;
  gap: 3px;
}

.recommend-skeleton {
  padding: 14px;
}

.recommend-loading {
  font-size: 12px;
  color: var(--text-muted);
  margin-left: 8px;
}

html {
  scroll-behavior: smooth;
}

#recommend-section {
  scroll-margin-top: 80px;
}

@media (max-width: 768px) {
  .page-container {
    padding: 16px;
  }
  
  .main-card {
    padding: 20px;
  }
  
  .page-title {
    font-size: 22px;
  }
  
  .date-section {
    flex-direction: column;
  }
  
  .info-row {
    flex-direction: column;
  }
  
  .agents-container {
    grid-template-columns: 1fr;
  }
  
  .recommend-cards {
    grid-template-columns: repeat(2, 1fr);
  }
  
  .action-row {
    flex-direction: column;
  }
  
  .generate-btn {
    flex: none;
  }
}
</style>
