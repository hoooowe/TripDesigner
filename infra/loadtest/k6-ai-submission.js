import http from 'k6/http'
import { check } from 'k6'

export const options = {
  scenarios: {
    ai_submission: {
      executor: 'ramping-arrival-rate',
      startRate: 1,
      timeUnit: '1s',
      preAllocatedVUs: 10,
      maxVUs: 50,
      stages: [
        { target: 5, duration: '30s' },
        { target: 10, duration: '60s' },
        { target: 0, duration: '15s' },
      ],
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<1000'],
  },
}

const baseUrl = __ENV.BASE_URL || 'http://localhost:8080'
const accessToken = __ENV.ACCESS_TOKEN || ''

export default function () {
  const requestId = `k6-${__VU}-${__ITER}-${Date.now()}`
  const response = http.post(
    `${baseUrl}/api/ai/workflow/generate/mq`,
    JSON.stringify({ prompt: '广州三日游，预算3000元，偏好本地美食和公共交通' }),
    {
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${accessToken}`,
        'X-Idempotency-Key': requestId,
      },
    },
  )

  check(response, {
    'submission accepted': r => r.status === 200,
    'returns session id': r => {
      try {
        return Boolean(r.json('data.sessionId'))
      } catch (_) {
        return false
      }
    },
  })
}
