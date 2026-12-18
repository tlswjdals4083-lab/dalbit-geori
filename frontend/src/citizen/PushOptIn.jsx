import { useEffect, useState } from 'react'
import { citizen } from '../api.js'

// 웹 푸시 알림 받기(F-C04). 행사가 끝나거나 대기 줄 내 차례가 되면 화면이 닫혀 있어도 알림이 온다.
// 서버 DB가 비면(무료 서버 재시작) 서버 키가 바뀌므로, 열 때마다 키를 맞춰 보고 구독을 다시 보낸다.

const supported = () => typeof window !== 'undefined' && 'serviceWorker' in navigator && 'PushManager' in window && 'Notification' in window
const ios = () => /iPhone|iPad|iPod/.test(navigator.userAgent)
const standalone = () => window.matchMedia?.('(display-mode: standalone)').matches || navigator.standalone === true

function keyBytes(b64) {
  const s = (b64 + '='.repeat((4 - (b64.length % 4)) % 4)).replace(/-/g, '+').replace(/_/g, '/')
  return Uint8Array.from(atob(s), (c) => c.charCodeAt(0))
}
const sameKey = (buf, bytes) => !!buf && buf.byteLength === bytes.length && new Uint8Array(buf).every((v, i) => v === bytes[i])

async function subscribe(eventId) {
  await citizen.put(`/events/${eventId}/push`, await pushKeys())
}

/** 이 브라우저의 푸시 구독(서버 키가 바뀌었으면 다시 만든다) */
async function pushKeys() {
  const reg = await navigator.serviceWorker.ready
  const { publicKey } = await citizen.get('/push/key')
  const key = keyBytes(publicKey)
  let sub = await reg.pushManager.getSubscription()
  if (sub && !sameKey(sub.options?.applicationServerKey, key)) {
    await sub.unsubscribe()
    sub = null
  }
  if (!sub) sub = await reg.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: key })
  const j = sub.toJSON()
  return { endpoint: j.endpoint, keys: j.keys }
}

const TASTE_ON = 'dalbit.tastePush'

/** 취향 행사 알림: 고른 장르·시간대에 맞는 서울 행사가 새로 올라오면 알린다. 장르·시간대만 서버로 보낸다 */
export function TastePush({ taste }) {
  const [on, setOn] = useState(() => localStorage.getItem(TASTE_ON) === taste)
  const [busy, setBusy] = useState(false)
  const [msg, setMsg] = useState(null)
  useEffect(() => setOn(localStorage.getItem(TASTE_ON) === taste), [taste])
  if (!supported()) return ios() && !standalone() ? <p className="small sub">홈 화면에 추가해서 열면 취향 행사 알림을 받을 수 있어요</p> : null
  async function turnOn() {
    setBusy(true)
    setMsg(null)
    try {
      if ((await Notification.requestPermission()) !== 'granted') return setMsg('브라우저 설정에서 이 사이트의 알림을 켜 주세요')
      await citizen.put('/taste/push', { ...(await pushKeys()), taste })
      localStorage.setItem(TASTE_ON, taste)
      setOn(true)
    } catch {
      setMsg('알림을 켜지 못했어요. 잠시 뒤 다시 눌러 주세요')
    } finally {
      setBusy(false)
    }
  }
  async function turnOff() {
    await citizen.del('/taste/push').catch(() => {})
    localStorage.removeItem(TASTE_ON)
    setOn(false)
  }
  if (on) return <p className="small sub">취향에 맞는 서울 행사가 올라오면 알려 드려요. <button className="linkbtn" onClick={turnOff}>알림 끄기</button></p>
  return (
    <div className="stack" style={{ '--gap': '4px' }}>
      <button className="btn ghost small" style={{ width: '100%' }} onClick={turnOn} disabled={busy}>{busy ? '알림 켜는 중' : '취향 맞는 행사가 올라오면 알림 받기'}</button>
      {msg && <p className="small sub">{msg}</p>}
    </div>
  )
}

/** text: 무엇을 알려 주는지(버튼 문구) */
export default function PushOptIn({ eventId, text = '행사가 끝나면 알림 받기' }) {
  const [state, setState] = useState(() => (!supported() ? 'none' : Notification.permission === 'granted' ? 'checking' : Notification.permission))
  const [busy, setBusy] = useState(false)

  // 참가 행사를 바꾸면 그 행사로 다시 구독한다(구독은 행사마다 따로라, 안 그러면 새 행사의 종료 알림이 안 온다)
  useEffect(() => {
    if (supported() && Notification.permission === 'granted') setState('checking')
  }, [eventId])

  useEffect(() => {
    if (!eventId || state !== 'checking') return
    subscribe(eventId).then(() => setState('on'), () => setState('default'))
  }, [eventId, state])

  async function turnOn() {
    setBusy(true)
    try {
      const p = await Notification.requestPermission()
      if (p !== 'granted') return setState(p)
      await subscribe(eventId)
      setState('on')
    } catch {
      setState('failed')
    } finally {
      setBusy(false)
    }
  }

  if (state === 'none') {
    if (ios() && !standalone()) return <p className="small sub">홈 화면에 추가해서 열면 행사가 끝날 때 알림을 받을 수 있어요</p>
    return null
  }
  if (state === 'on') return <p className="small sub">알림을 켰어요. 행사가 끝나거나 내 차례가 되면 알려 드려요</p>
  if (state === 'checking') return null
  if (state === 'denied') return <p className="small sub">알림이 꺼져 있어요. 브라우저 설정에서 이 사이트의 알림을 켜 주세요</p>
  return (
    <div className="stack" style={{ '--gap': '4px' }}>
      <button className="btn ghost small" style={{ width: '100%' }} onClick={turnOn} disabled={busy}>{busy ? '알림 켜는 중' : text}</button>
      {state === 'failed' && <p className="small sub">알림을 켜지 못했어요. 잠시 뒤 다시 눌러 주세요</p>}
    </div>
  )
}
