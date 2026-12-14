import { useState } from 'react'
import { citizen } from '../api.js'
import { clock } from './parts.jsx'

// 행사 전 미리 예약: 예약은 가게의 예약 페이지(네이버 예약·캐치테이블)나 전화로 하고,
// 손님이 "예약했어요"로 시각·인원을 남기면 행사 날 '내 자리'에서 QR로 방문을 확인한다.

/** 목록 한 줄 안의 예약 칸: 추천 시각 / 예약하기·전화 예약 / 예약했어요 */
export function ReserveBox({ s, eventId, booking, onChange }) {
  const [editing, setEditing] = useState(false)
  const has = s.reserveUrl || s.reservePhone
  // 예약 의향 기록(PoC 지표). 실패해도 예약 페이지는 열린다
  const click = (kind) => citizen.post(`/events/${eventId}/prebook/click`, { storeId: s.storeId, kind }).catch(() => {})

  if (editing) return <BookForm s={s} eventId={eventId} booking={booking} onDone={() => { setEditing(false); onChange() }} onCancel={() => setEditing(false)} />
  return (
    <span className="reservebox">
      {booking ? (
        <span className="row" style={{ gap: 8 }}>
          <span className="badge good">예약했어요 {clock(booking.bookAt)}, {booking.partySize}명</span>
          <span className="row" style={{ gap: 6 }}>
            <button className="mini soft" onClick={() => setEditing(true)}>고치기</button>
            <button className="mini soft" onClick={async () => { await citizen.del(`/events/${eventId}/prebook/${s.storeId}`); onChange() }}>지우기</button>
          </span>
        </span>
      ) : (
        <>
          <span className="small">추천 예약 <b>{clock(s.bookAt)}</b> <span className="sub">(행사 끝나고 가게까지 가는 시간을 더했어요)</span></span>
          {has ? (
            <span className="row" style={{ justifyContent: 'flex-start', gap: 6, flexWrap: 'wrap' }}>
              {s.reserveUrl && <a className="mini reserve" href={s.reserveUrl} target="_blank" rel="noopener noreferrer" onClick={() => click('link')}>예약하기</a>}
              {s.reservePhone && <a className="mini soft" href={`tel:${s.reservePhone}`} onClick={() => click('phone')}>전화 예약</a>}
              <button className="mini soft" onClick={() => setEditing(true)}>예약했어요</button>
            </span>
          ) : (
            <span className="small sub">미리 예약은 안 받아요. 행사 날 앱에서 자리를 맡을 수 있어요.</span>
          )}
        </>
      )}
    </span>
  )
}

/** 예약한 시각·인원 남기기(예약 페이지에서 정한 대로) */
function BookForm({ s, eventId, booking, onDone, onCancel }) {
  const [at, setAt] = useState(clock(booking?.bookAt ?? s.bookAt))
  const [n, setN] = useState(booking?.partySize ?? 2)
  const [error, setError] = useState(null)
  async function save() {
    try {
      await citizen.put(`/events/${eventId}/prebook/${s.storeId}`, { bookAt: at, partySize: n })
      onDone()
    } catch (e) {
      setError(e.message)
    }
  }
  return (
    <span className="reservebox stack" style={{ '--gap': '8px' }}>
      <span className="small">예약 페이지에서 정한 시각과 인원을 남겨 두면, 행사 날 '내 자리'에서 볼 수 있어요.</span>
      <span className="row" style={{ justifyContent: 'flex-start', gap: 8 }}>
        <input className="field" type="time" aria-label="예약 시각" value={at} onChange={(e) => setAt(e.target.value)} style={{ width: 130, height: 40 }} />
        <button className="mini soft" aria-label="한 명 빼기" onClick={() => setN(Math.max(1, n - 1))}>−</button>
        <b>{n}명</b>
        <button className="mini soft" aria-label="한 명 더하기" onClick={() => setN(Math.min(20, n + 1))}>+</button>
      </span>
      {error && <span className="small error" role="alert">{error}</span>}
      <span className="row" style={{ justifyContent: 'flex-start', gap: 6 }}>
        <button className="mini reserve" onClick={save}>남기기</button>
        <button className="mini soft" onClick={onCancel}>그만두기</button>
      </span>
    </span>
  )
}
