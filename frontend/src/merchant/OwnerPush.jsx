import { useState } from 'react'
import { citizen } from '../api.js'

// 사장님 알림 받기: 손님이 자리를 맡거나 줄을 서면 화면을 닫아 둬도 이 휴대폰에 알림이 온다(직원 휴대폰도 각자 켤 수 있다).

const supported = () => typeof window !== 'undefined' && 'serviceWorker' in navigator && 'PushManager' in window && 'Notification' in window

function keyBytes(b64) {
  const s = (b64 + '='.repeat((4 - (b64.length % 4)) % 4)).replace(/-/g, '+').replace(/_/g, '/')
  return Uint8Array.from(atob(s), (c) => c.charCodeAt(0))
}

export default function OwnerPush({ api, count }) {
  const [state, setState] = useState(() => (!supported() ? 'none' : Notification.permission === 'denied' ? 'denied' : 'idle'))
  const [busy, setBusy] = useState(false)

  async function turnOn() {
    setBusy(true)
    try {
      if ((await Notification.requestPermission()) !== 'granted') return setState('denied')
      const reg = await navigator.serviceWorker.ready
      const { publicKey } = await citizen.get('/push/key')
      let sub = await reg.pushManager.getSubscription()
      if (!sub) sub = await reg.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: keyBytes(publicKey) })
      const j = sub.toJSON()
      await api.put('/push', { endpoint: j.endpoint, keys: j.keys })
      setState('on')
    } catch {
      setState('failed')
    } finally {
      setBusy(false)
    }
  }

  if (state === 'none') return <p className="small sub" style={{ marginTop: 12 }}>이 브라우저는 알림을 받을 수 없어요. 홈 화면에 추가해서 열면 받을 수 있어요</p>
  if (state === 'denied') return <p className="small sub" style={{ marginTop: 12 }}>알림이 꺼져 있어요. 브라우저 설정에서 이 사이트의 알림을 켜 주세요</p>
  if (state === 'on') return <p className="small sub" style={{ marginTop: 12 }}>알림을 켰어요. 손님이 자리를 맡거나 줄을 서면 알려 드려요</p>
  return (
    <div className="stack" style={{ '--gap': '4px', marginTop: 12 }}>
      <button className="btn ghost small" style={{ width: '100%' }} onClick={turnOn} disabled={busy}>
        {busy ? '알림 켜는 중' : '손님이 자리를 맡으면 알림 받기'}
      </button>
      <p className="small sub">{count > 0 ? `지금 ${count}대의 휴대폰이 알림을 받고 있어요` : '화면을 닫아 둬도 알림이 와요'}</p>
      {state === 'failed' && <p className="small sub">알림을 켜지 못했어요. 잠시 뒤 다시 눌러 주세요</p>}
    </div>
  )
}
