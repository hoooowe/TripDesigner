import assert from 'node:assert/strict'
import { before, after, test } from 'node:test'
import { fileURLToPath } from 'node:url'
import { createServer } from 'vite'

let server, useDayOptimization, tripApi, request
before(async () => {
  server = await createServer({
    configFile: false, resolve: { alias: { '@': fileURLToPath(new URL('../src', import.meta.url)) } },
    server: { middlewareMode: true, watch: null, hmr: false, ws: false },
    optimizeDeps: { noDiscovery: true, include: [] }, appType: 'custom',
  })
  ;({ useDayOptimization } = await server.ssrLoadModule('/src/composables/useDayOptimization.ts'))
  ;({ tripApi } = await server.ssrLoadModule('/src/api/trip.ts'))
  ;({ default: request } = await server.ssrLoadModule('/src/utils/request.ts'))
})
after(async () => { await server?.close() })

const preview = {
  previewId: '38b53e3e-52fa-42cb-8008-f1bf65321bc1', dayId: 77,
  changes: [{ activityId: 8, name: '公园',
    before: { name: '公园', startTime: '10:00', endTime: '12:00', place: '公园' },
    after: { name: '美术馆', startTime: '14:00', endTime: '16:00', place: '市美术馆' } }],
}
function dialog(overrides = {}, activities = [
  { id: 3, name: '已有预约', startTime: '13:00', endTime: '14:00' },
  { id: 8, ...preview.changes[0].before },
]) {
  const state = useDayOptimization(77, { preview: async () => preview, confirm: async () => {}, reload: async () => {}, ...overrides }, () => activities)
  state.instruction.value = ' 下雨改为室内活动 '
  state.lockedActivityIds.value = [3]
  return state
}

test('preview and confirm hit separate trip/day endpoints, with only the reviewed ID sent on confirm', async () => {
  const urls = [], previous = request.defaults.adapter
  const originalStorage = Object.getOwnPropertyDescriptor(globalThis, 'localStorage')
  Object.defineProperty(globalThis, 'localStorage', { configurable: true, value: { getItem: () => null } })
  try {
    request.defaults.adapter = async config => {
      urls.push(config.baseURL + config.url)
      assert.equal(config.method, 'post')
      if (urls.length === 1) assert.deepEqual(JSON.parse(config.data), { instruction: '下雨改为室内活动', lockedActivityIds: [3] })
      else assert.equal(config.data, undefined)
      return { config, status: 200, statusText: 'OK', headers: {}, data: { code: 0, data: urls.length === 1 ? preview : null } }
    }
    let refreshed = 0
    const state = dialog({
      preview: async (day, form) => (await tripApi.previewOptimization(4, day, form)).data,
      confirm: (day, id) => tripApi.confirmOptimization(4, day, id),
      reload: async () => { refreshed++ },
    })
    await state.requestPreview()
    assert.deepEqual(state.preview.value, preview)
    assert.deepEqual(urls, ['/api/trips/4/days/77/optimization/preview'])
    assert.equal(refreshed, 0)
    assert.equal(await state.confirm(), true)
    assert.equal(urls[1], '/api/trips/4/days/77/optimization/' + preview.previewId + '/confirm')
    assert.equal(refreshed, 1)
  } finally {
    request.defaults.adapter = previous
    if (originalStorage) Object.defineProperty(globalThis, 'localStorage', originalStorage)
    else delete globalThis.localStorage
  }
})

test('changing dates clears locks, drops a late preview and prevents confirming it', async () => {
  let finish
  const state = dialog({
    preview: () => new Promise(resolve => { finish = resolve }),
    confirm: () => assert.fail('cannot apply a preview to a different day'),
  })
  const pending = state.requestPreview()
  state.dayId.value = 78
  assert.deepEqual(state.lockedActivityIds.value, [])
  finish(preview)
  await pending
  assert.equal(state.preview.value, null)
  assert.equal(await state.confirm(), false)
})

test('changing instructions or locks invalidates an existing proposal', async () => {
  const state = dialog()
  await state.requestPreview()
  state.instruction.value = '下午晚一点开始'
  assert.equal(state.preview.value, null)
  await state.requestPreview()
  state.lockedActivityIds.value.push(7)
  assert.equal(state.preview.value, null)
})

test('a stale preview reloads the day, preserves intent and cannot be confirmed again', async () => {
  let reloads = 0, confirms = 0
  const state = dialog({
    confirm: async () => { confirms++; throw Object.assign(new Error('stale'), { response: { status: 200, data: { code: 409 } } }) },
    reload: async () => { reloads++ },
  })
  await state.requestPreview()
  assert.equal(await state.confirm(), false)
  assert.match(state.error.value, /重新预览/)
  assert.equal(state.preview.value, null)
  assert.deepEqual(state.lockedActivityIds.value, [3])
  assert.equal(reloads, 1)
  assert.equal(await state.confirm(), false)
  assert.equal(confirms, 1)
})

test('losing a confirm response allows retry only with the same preview ID', async () => {
  const ids = []
  const state = dialog({
    confirm: async (_, id) => { ids.push(id); if (ids.length === 1) throw new Error('offline') },
  })
  await state.requestPreview()
  assert.equal(await state.confirm(), false)
  assert.equal(await state.confirm(), true)
  assert.deepEqual(ids, [preview.previewId, preview.previewId])
})

test('a failed refresh after successful save retries only the detail request', async () => {
  let confirms = 0, reloads = 0
  const state = dialog({
    confirm: async () => { confirms++ },
    reload: async () => { if (++reloads === 1) throw new Error('offline') },
  })
  await state.requestPreview()
  assert.equal(await state.confirm(), false)
  assert.equal(state.applied.value, true)
  assert.equal(await state.confirm(), false)
  assert.equal(await state.reloadApplied(), true)
  assert.equal(confirms, 1)
  assert.equal(reloads, 2)
})

test('empty changes need no confirm operation', async () => {
  const state = dialog({
    preview: async () => ({ previewId: null, dayId: 77, changes: [] }),
    confirm: () => assert.fail('no changes'),
  })
  await state.requestPreview()
  assert.deepEqual(state.preview.value.changes, [])
  assert.equal(await state.confirm(), false)
})

test('the afternoon filter protects partial, invalid and just-outside activities and admits both exact boundaries', async () => {
  const activity = (id, startTime, endTime) => ({ id, name: '活动' + id, startTime, endTime })
  const activities = [
    activity(1, '12:00:00', '18:00:00.000000000'), activity(2, '13:20:10', '13:22:10.12345'),
    activity(3, '12:30', '14:00'), activity(4, '11:59:59.999999999', '13:00'),
    activity(5, '17:00', '18:00:00.000000001'), activity(6, '18:00', '18:00'),
    activity(7, '14:00', '13:00'), activity(8, null, '16:00'), activity(9, '15:00', null),
    activity(10, '12:15', '25:00'), activity(11, '23:00', '01:00'),
  ]
  const requests = []
  const state = dialog({
    preview: async (day, request) => {
      requests.push(request)
      return { dayId: day, previewId: 'reviewed-window', timeWindow: { startTime: '12:00:00', endTime: '18:00:00' }, changes: [] }
    },
  }, activities)
  state.scope.value = 'afternoon'
  assert.deepEqual([...state.editableIds.value], [1, 2])
  assert.deepEqual(state.choices.value.filter(x => !!x.protectedReason).map(x => x.activity.id), [4,5,6,7,8,9,10,11])
  await state.requestPreview()
  assert.deepEqual(requests, [{ instruction: '下雨改为室内活动', lockedActivityIds: [3], timeWindow: { startTime: '12:00', endTime: '18:00' } }])
  assert.deepEqual(state.preview.value.timeWindow, { startTime: '12:00:00', endTime: '18:00:00' })
  state.scope.value = 'all'
  assert.equal(state.preview.value, null)
  assert.deepEqual(state.lockedActivityIds.value, [3])
  assert(state.editableIds.value.has(8), 'legacy all-day mode keeps activities with unknown times editable')
})

test('a custom window requires valid whole minutes, positive duration and at least one unlocked eligible activity', async () => {
  const requests = []
  const state = dialog({
    preview: async (day, request) => { requests.push(request); return { dayId: day, changes: [], timeWindow: request.timeWindow } },
  })
  state.scope.value = 'custom'
  for (const [start, end] of [['','15:00'], ['12:00',''], ['15:00','15:00'], ['22:00','02:00'], ['10:00:01','14:00'], ['10:00','24:00']]) {
    state.customStart.value = start
    state.customEnd.value = end
    assert(state.windowError.value)
    await state.requestPreview()
  }
  state.customStart.value = '12:00'
  state.customEnd.value = '15:00'
  assert.equal(state.windowError.value, '')
  assert.equal(state.canPreview.value, false, 'only eligible activity is locked')
  await state.requestPreview()
  assert.equal(requests.length, 0)
  state.lockedActivityIds.value = []
  await state.requestPreview()
  assert.deepEqual(requests[0].timeWindow, { startTime: '12:00', endTime: '15:00' })
  state.customEnd.value = '14:59'
  assert.equal(state.preview.value, null)
  assert.equal(await state.confirm(), false)
})

test('changing a scoped request drops the old response, and a matching scoped preview confirms only its preview ID', async () => {
  const activities = [{ id: 8, name: '公园', startTime: '12:00', endTime: '13:00' }]
  let finish
  const pending = new Promise(resolve => { finish = resolve })
  const changes = [{ ...preview.changes[0], before: { ...preview.changes[0].before, startTime: '12:00', endTime: '13:00' } }]
  let calls = 0
  const confirmed = []
  const state = dialog({
    preview: async (day, req) => ++calls === 1 ? pending : {
      dayId: day, previewId: 'chosen', timeWindow: req.timeWindow, changes,
    },
    confirm: async (day, id) => { confirmed.push([day,id]) },
  }, activities)
  state.scope.value = 'afternoon'
  const first = state.requestPreview()
  state.scope.value = 'custom'
  state.customEnd.value = '17:59'
  finish({ dayId: 77, previewId: 'stale', timeWindow: {startTime: '12:00', endTime: '18:00'}, changes })
  await first
  assert.equal(state.preview.value, null)
  await state.requestPreview()
  assert.equal(await state.confirm(), true)
  assert.deepEqual(confirmed, [[77,'chosen']])
})

test('a mismatched response window or changes outside the requested scope cannot be confirmed', async () => {
  const slot = { name:'午餐', startTime:'12:00', endTime:'13:00', place:'餐厅' }
  const window = { startTime:'12:00', endTime:'18:00' }
  for (const [received, id, before, after] of [
    [null, 8, slot, slot],
    [{startTime:'12:00',endTime:'17:00'}, 8, slot, slot],
    [window, 3, slot, slot],
    [window, 8, {...slot, startTime:'11:59:59'}, slot],
    [window, 8, slot, {...slot, endTime:'18:00:01'}],
  ]) {
    const state = dialog({
      preview: async () => ({ dayId:77, previewId:'invalid', timeWindow:received, changes:[{activityId:id,before,after}] }),
      confirm: () => assert.fail('out-of-scope confirmation'),
    }, [{id:8,...slot},{id:3,...slot}])
    state.scope.value = 'afternoon'
    await state.requestPreview()
    assert.match(state.error.value, /超出本次调整范围/)
    assert.equal(await state.confirm(), false)
  }
})
