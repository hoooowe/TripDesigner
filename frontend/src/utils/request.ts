import axios from 'axios'
import { ElMessage, ElMessageBox } from 'element-plus'

const TOKEN_KEY = 'trip_designer_token'

const request = axios.create({
  baseURL: '/api',
  timeout: 30000,
})

request.interceptors.request.use((config) => {
  const token = localStorage.getItem(TOKEN_KEY)
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

const errorMessages: Record<number, string> = {
  400: '请求参数错误，请检查输入内容',
  401: '登录已过期，请重新登录',
  403: '没有权限访问此资源',
  404: '请求的资源不存在',
  408: '请求超时，请稍后重试',
  429: '请求过于频繁，请稍后再试',
  500: '服务器内部错误，请稍后重试',
  502: '服务暂时不可用，请稍后重试',
  503: '服务暂时不可用，请稍后重试',
  504: '网关超时，请稍后重试',
}

const bizErrorMessages: Record<number, string> = {
  1001: '登录已过期，请重新登录',
  1002: '登录凭证已失效，请重新登录',
  1003: '邮箱或密码错误，请重试',
  2001: '该邮箱已注册',
  2002: '用户不存在，请重新登录',
  2003: '用户已被禁用，请联系管理员',
  3001: '行程不存在或已被删除',
  3002: '无权访问此行程',
  3003: '行程日期不存在或已被删除',
  3004: '无权访问此行程日期',
  3005: '行程活动不存在或已被删除',
  3006: '目的地不存在',
  4001: '对话不存在或已被删除',
  4002: '无权访问此对话',
  5001: 'AI 生成失败，请稍后重试',
  6001: '旅行体验不存在或已被删除',
  7001: '偏好不存在或已被删除',
  8001: '没有权限执行此操作',
}

function getErrorMessage(error: any): string {
  const response = error.response
  if (!response) {
    if (error.message?.includes('timeout')) {
      return '请求超时，请稍后重试'
    }
    if (error.message?.includes('Network Error')) {
      return '网络连接失败，请检查网络设置'
    }
    return error.message || '未知错误'
  }

  const status = response.status
  const data = response.data

  if (data?.code && bizErrorMessages[data.code]) {
    return bizErrorMessages[data.code]
  }

  if (data?.message) {
    return data.message
  }

  if (errorMessages[status]) {
    return errorMessages[status]
  }

  return `请求失败 (${status})`
}

request.interceptors.response.use(
  (response) => {
    const resData = response.data
    if (resData && typeof resData.code === 'number' && resData.code !== 0) {
      const error: any = new Error(resData.message || '请求失败')
      error.response = response
      error.status = response.status
      error.code = resData.code
      return Promise.reject(error)
    }
    const hasDataEnvelope = resData !== null
      && typeof resData === 'object'
      && Object.prototype.hasOwnProperty.call(resData, 'data')
    return {
      ...response,
      data: hasDataEnvelope ? resData.data : resData,
    }
  },
  (error) => {
    const status = error.response?.status

    if (status === 401) {
      localStorage.removeItem(TOKEN_KEY)
      localStorage.removeItem('trip_designer_refresh')
      ElMessageBox.confirm('登录已过期，是否重新登录？', '提示', {
        confirmButtonText: '重新登录',
        cancelButtonText: '取消',
        type: 'warning',
      }).then(() => {
        window.location.href = '/login'
      }).catch(() => {
        ElMessage.info('请在需要时手动登录')
      })
    } else {
      const msg = getErrorMessage(error)
      ElMessage.error(msg)
    }

    return Promise.reject(error)
  }
)

export default request
