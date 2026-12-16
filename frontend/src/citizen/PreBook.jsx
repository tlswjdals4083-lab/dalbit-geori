import { useState } from 'react'
import { ask } from '../ask.js'
import { citizen } from '../api.js'
import { clock } from './parts.jsx'

// 행사 전 미리 예약: 앱에서 시각·인원을 고르면 바로 확정된다. 행사 날 '내 자리'에서 가게 QR로 방문을 확인한다.

/** 목록 한 줄 안의 예약 칸: 추천 시각과 남은 팀 수 → 시각·인원 고르기 → 확정 */
export function ReserveBox({ s, eventId, booking, onChange }) {
  const [editing, setEditing] = useState(false)
  const [error, setError] = useState(null)

  async function cancel() {
    if (!await ask(`${s.name} 예약을 취소할까요?`)) return
    try {
      await citizen.del(`/events/${eventId}/prebook/${s.storeId}`)
      setError(null)
      onChange()
    } catch (e) {
      setError(e.message)
    }
  }

  if (booking?.cancelled) return <span className="reservebox"><span className="small">가게 사정으로 예약이 취소됐어요. 다른 가게를 골라 주세요.</span></span>
  if (editing) return <BookForm s={s} eventId={eventId} booking={booking} onDone={() => { setEditing(false); onChange() }} onCancel={() => { setEditing(false); onChange() }} />
  if (booking) {
    return (
      <span className="reservebox">
        <span className="row" style={{ gap: 8, flexWrap: 'wrap' }}>
          <span className="badge good">예약 확정 {clock(booking.bookAt)}, {booking.partySize}명</span>
          <span className="row" style={{ gap: 6 }}>
            <button className="mini soft" onClick={() => setEditing(true)}>바꾸기</button>
            <button className="mini soft" onClick={cancel}>취소</button>
          </span>
        </span>
        {error && <span className="small error" role="alert">{error}</span>}
      </span>
    )
  }
  if (!s.preBook) return <span className="reservebox"><span className="small sub">미리 예약은 안 받아요. 행사 날 자리를 맡을 수 있어요.</span></span>
  if (!s.bookSlots.length) return <span className="reservebox"><span className="small sub">행사가 끝나고 가면 라스트오더가 지나서 예약할 수 없어요.</span></span>
  return (
    <span className="reservebox">
      <span className="small">추천 시각 <b>{clock(s.bookAt)}</b> <span className="sub">(행사 끝나고 가게까지 가는 시간을 더했어요)</span></span>
      <span className="row" style={{ gap: 8 }}>
        <span className="small">{s.bookLeft > 0 ? <>예약 <b>{s.bookLeft}팀</b> 남음</> : '예약이 다 찼어요'}</span>
        {s.bookLeft > 0 && <button className="mini reserve" onClick={() => setEditing(true)}>예약하기</button>}
      </span>
    </span>
  )
}

/** 시각·인원을 고르고 확정 */
function BookForm({ s, eventId, booking, onDone, onCancel }) {
  // 집 방향을 바꾸면 추천 시각이 달라져서, 전에 예약한 시각도 고를 수 있게 남겨 둔다
  const slots = booking && !s.bookSlots.includes(booking.bookAt) ? [booking.bookAt, ...s.bookSlots] : s.bookSlots
  const [at, setAt] = useState(booking?.bookAt ?? s.bookAt)
  const [n, setN] = useState(booking?.partySize ?? 2)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState(null)
  async function save() {
    setBusy(true)
    try {
      await citizen.put(`/events/${eventId}/prebook/${s.storeId}`, { bookAt: clock(at), partySize: n })
      onDone()
    } catch (e) {
      setError(e.message)
      setBusy(false)
    }
  }
  return (
    <span className="reservebox stack" style={{ '--gap': '10px' }}>
      <span className="row" role="group" aria-label="예약 시각" style={{ justifyContent: 'flex-start', gap: 6, flexWrap: 'wrap' }}>
        {slots.map((t) => <button key={t} type="button" className={'chiptab' + (t === at ? ' on' : '')} aria-pressed={t === at} onClick={() => setAt(t)}>{clock(t)}</button>)}
      </span>
      <span className="row" style={{ justifyContent: 'flex-start', gap: 8 }}>
        <button className="mini soft" aria-label="한 명 빼기" disabled={n <= 1} onClick={() => setN(n - 1)}>−</button>
        <b>{n}명</b>
        <button className="mini soft" aria-label="한 명 더하기" disabled={n >= 8} onClick={() => setN(n + 1)}>+</button>
      </span>
      {error && <span className="small error" role="alert">{error}</span>}
      <span className="row" style={{ justifyContent: 'flex-start', gap: 6 }}>
        <button className="mini reserve" disabled={busy} onClick={save}>{booking ? '이대로 바꾸기' : '예약 확정'}</button>
        <button className="mini soft" onClick={onCancel}>그만두기</button>
      </span>
    </span>
  )
}
