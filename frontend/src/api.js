import { useEffect, useRef, useState } from 'react'

// crypto.randomUUID는 https·localhost에서만 있어서, 같은 Wi-Fi의 http://PC-IP 로 열면 없다.
// getRandomValues는 http에서도 되므로 그걸로 UUID v4를 만든다.
function uuid() {
  if (globalThis.crypto?.randomUUID) {
    try { return crypto.randomUUID() } catch { /* 아래로 */ }
  }
  const b = new Uint8Array(16)
  if (globalThis.crypto?.getRandomValues) crypto.getRandomValues(b)
  else for (let i = 0; i < 16; i++) b[i] = Math.floor(Math.random() * 256)
  b[6] = (b[6] & 0x0f) | 0x40
  b[8] = (b[8] & 0x3f) | 0x80
  const h = [...b].map((x) => x.toString(16).padStart(2, '0')).join('')
  return `${h.slice(0, 8)}-${h.slice(8, 12)}-${h.slice(12, 16)}-${h.slice(16, 20)}-${h.slice(20)}`
}

// 회원가입 없이 이 휴대폰에만 무작위 기기 번호를 붙인다
export function deviceId() {
  let id = null
  try { id = localStorage.getItem('deviceId') } catch { /* 저장소를 못 쓰면 매번 새로 */ }
  if (!id) {
    id = uuid()
    try { localStorage.setItem('deviceId', id) } catch { /* 무시 */ }
  }
  return id
}

export class ApiError extends Error {
  constructor(status, code, message) {
    super(message)
    this.status = status
    this.code = code
  }
}

async function request(method, path, body, headers = {}) {
  const offline = () => new ApiError(0, 'NETWORK', '서버에 연결하지 못했어요. 인터넷 연결을 확인하고 다시 시도해 주세요')
  let res
  try {
    res = await fetch('/api/v1' + path, {
      method,
      headers: { 'Content-Type': 'application/json', ...headers },
      body: body === undefined ? undefined : JSON.stringify(body),
    })
  } catch {
    throw offline()
  }
  const text = await res.text()
  let data = null
  try { data = text ? JSON.parse(text) : null } catch { if (!res.ok) throw offline() }
  if (!res.ok) {
    if (res.status >= 500 && !data?.code) throw offline()
    throw new ApiError(res.status, data?.code ?? 'ERROR', data?.message ?? `잠시 뒤 다시 시도해 주세요 (오류 ${res.status})`)
  }
  return data
}

const citizenHeaders = () => ({ 'X-Device-Id': deviceId() })

export const citizen = {
  get: (p) => request('GET', p, undefined, citizenHeaders()),
  post: (p, b = {}) => request('POST', p, b, citizenHeaders()),
  put: (p, b = {}) => request('PUT', p, b, citizenHeaders()),
  del: (p) => request('DELETE', p, undefined, citizenHeaders()),
}

export const merchant = (token) => {
  const h = { 'X-Merchant-Token': token }
  return {
    get: (p) => request('GET', '/merchant' + p, undefined, h),
    post: (p, b = {}) => request('POST', '/merchant' + p, b, h),
    put: (p, b = {}) => request('PUT', '/merchant' + p, b, h),
    del: (p) => request('DELETE', '/merchant' + p, undefined, h),
  }
}

export function adminToken() {
  try { return sessionStorage.getItem('adminToken') } catch { return null }
}

// 로그인 전이면 헤더를 안 보낸다: 서버가 보기 전용(둘러보기)으로 답한다
const adminHeaders = () => (adminToken() ? { Authorization: 'Bearer ' + adminToken() } : {})

export const admin = {
  login: async (loginId, password) => {
    const r = await request('POST', '/admin/auth/login', { loginId, password })
    try { sessionStorage.setItem('adminToken', r.accessToken); sessionStorage.setItem('adminName', r.name) } catch { /* 무시 */ }
    return r
  },
  get: (p) => request('GET', '/admin' + p, undefined, adminHeaders()),
  post: (p, b = {}) => request('POST', '/admin' + p, b, adminHeaders()),
  patch: (p, b = {}) => request('PATCH', '/admin' + p, b, adminHeaders()),
  put: (p, b = {}) => request('PUT', '/admin' + p, b, adminHeaders()),
  csv: async (p) => {
    const res = await fetch('/api/v1/admin' + p, { headers: adminHeaders() })
    return res.blob()
  },
}

/**
 * fn을 바로 한 번, 그 뒤 ms마다 다시 부른다.
 * - ms <= 0이면 폴링하지 않는다.
 * - 이전 요청이 끝나기 전에 중복 호출하지 않고, 탭이 백그라운드에 있으면 멈췄다가 돌아올 때 즉시 1회 갱신한다.
 */
export function usePoll(fn, ms, deps = []) {
  const [data, setData] = useState(null)
  const [error, setError] = useState(null)
  const fnRef = useRef(fn)
  fnRef.current = fn
  useEffect(() => {
    if (!ms || ms <= 0) return
    let alive = true
    let inFlight = false
    const run = () => {
      if (!alive || inFlight) return
      inFlight = true
      fnRef.current().then(
        (d) => { if (alive) { setData(d); setError(null) } },
        (e) => { if (alive) setError(e) },
      ).finally(() => { inFlight = false })
    }
    const tick = () => {
      if (typeof document !== 'undefined' && document.visibilityState === 'hidden') return
      run()
    }
    const onVisible = () => {
      if (document.visibilityState === 'visible') run()
    }
    run()
    const t = setInterval(tick, ms)
    if (typeof document !== 'undefined') document.addEventListener('visibilitychange', onVisible)
    return () => {
      alive = false
      clearInterval(t)
      if (typeof document !== 'undefined') document.removeEventListener('visibilitychange', onVisible)
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [ms, ...deps])
  return [data, error, setData]
}

export function mmss(sec) {
  const s = Math.max(0, Math.round(sec))
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`
}

// 손님/사장님 중 처음에 고른 역할과 사장님 가게 코드를 이 휴대폰에 기억한다
function store(key, value) {
  try {
    if (value === undefined) return localStorage.getItem(key)
    if (value === null) localStorage.removeItem(key)
    else localStorage.setItem(key, value)
  } catch { /* 저장소를 못 쓰면 매번 고른다 */ }
  return null
}
/**
 * 참가 중인 행사(손님이 직접 고름, 이 휴대폰에만 기억).
 * 등록 행사: {type: 'registered', eventId, name}, 서울 행사: {type: 'seoul', title, place, lat, lng}
 */
export const joinedStore = {
  get: () => {
    try { return JSON.parse(store('joinedEvent') ?? 'null') } catch { return null }
  },
  set: (j) => store('joinedEvent', j ? JSON.stringify(j) : null),
}

export const role = {
  get: () => store('role'),
  set: (r) => store('role', r),
  token: () => store('merchantToken'),
  setToken: (t) => store('merchantToken', t),
}
