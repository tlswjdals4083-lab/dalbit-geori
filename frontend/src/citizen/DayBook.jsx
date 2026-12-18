import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { ask } from '../ask.js'
import { citizen, usePoll } from '../api.js'
import { clock } from './parts.jsx'

export const dayLabel = (d) => new Date(d + 'T00:00').toLocaleDateString('ko-KR', { month: 'numeric', day: 'numeric', weekday: 'short' })

/** 가게 화면의 '날짜 예약': 행사가 없는 날에도 2주 안에서 날짜·시각·인원을 골라 바로 확정 */
export default function DayBook({ storeId, name }) {
  const nav = useNavigate()
  const [tick, setTick] = useState(0)
  const [cal, calError] = usePoll(() => citizen.get(`/stores/${storeId}/daybook`), 30000, [storeId, tick])
  const [pick, setPick] = useState(null)
  const [at, setAt] = useState(null)
  const [n, setN] = useState(2)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState(null)

  if (!cal) return <p className="pad sub">{calError ? calError.message : '불러오는 중이에요'}</p>
  if (!cal.open) return <p className="pad note">이 가게는 아직 앱 예약을 받지 않아요. 행사 날에는 자리를 맡을 수 있어요.</p>
  const day = cal.days.find((x) => x.date === pick) ?? cal.days.find((x) => x.mine) ?? cal.days.find((x) => x.left > 0 && x.slots.length) ?? cal.days[0]
  const mine = day.mine && !day.mine.cancelled ? day.mine : null
  const time = at && day.slots.includes(at) ? at : mine?.bookAt ?? day.slots[0]

  async function save() {
    setBusy(true)
    setError(null)
    try {
      await citizen.put(`/stores/${storeId}/daybook`, { date: day.date, bookAt: clock(time), partySize: n })
      setTick((t) => t + 1)
    } catch (e) {
      if (e.code === 'AGREEMENT_REQUIRED') return nav('/consent')
      setError(e.message)
    }
    setBusy(false)
  }
  async function cancel() {
    if (!await ask(`${dayLabel(day.date)} ${name} 예약을 취소할까요?`)) return
    try {
      await citizen.del(`/stores/${storeId}/daybook?date=${day.date}`)
      setTick((t) => t + 1)
    } catch (e) {
      setError(e.message)
    }
  }

  return (
    <section className="pad stack" style={{ '--gap': '14px' }}>
      <p className="small sub" style={{ margin: 0 }}>행사가 없는 날에도 예약할 수 있어요. 고르면 바로 확정돼요.</p>
      <div className="daystrip" role="group" aria-label="예약 날짜">
        {cal.days.map((x) => (
          <button key={x.date} type="button" className={'daychip' + (x.date === day.date ? ' on' : '')} aria-pressed={x.date === day.date}
            disabled={!x.mine && (x.left <= 0 || !x.slots.length)} onClick={() => { setPick(x.date); setAt(null) }}>
            <b>{dayLabel(x.date)}</b>
            <span className="small">{x.mine && !x.mine.cancelled ? '내 예약' : !x.slots.length ? '마감' : x.left > 0 ? `${x.left}팀 남음` : '다 참'}</span>
            {x.event && <span className="small evdot">행사</span>}
          </button>
        ))}
      </div>
      {day.event && <p className="small note" style={{ margin: 0 }}>이날은 {day.event} 날이에요. 행사 손님 예약과 같은 자리를 나눠 써요.</p>}
      {day.mine?.cancelled && <p className="small error">가게 사정으로 이날 예약이 취소됐어요. 다른 날을 골라 주세요.</p>}
      {mine && <span className="badge good" style={{ alignSelf: 'flex-start' }}>예약 확정 {dayLabel(day.date)} {clock(mine.bookAt)}, {mine.partySize}명</span>}
      {!day.mine?.cancelled && day.slots.length > 0 && (
        <>
          <div className="row" role="group" aria-label="예약 시각" style={{ justifyContent: 'flex-start', gap: 6, flexWrap: 'wrap' }}>
            {day.slots.map((t) => <button key={t} type="button" className={'chiptab' + (t === time ? ' on' : '')} aria-pressed={t === time} onClick={() => setAt(t)}>{clock(t)}</button>)}
          </div>
          <div className="row" style={{ justifyContent: 'flex-start', gap: 8 }}>
            <button className="mini soft" aria-label="예약 인원 한 명 빼기" disabled={n <= 1} onClick={() => setN(n - 1)}>−</button>
            <b>{n}명</b>
            <button className="mini soft" aria-label="예약 인원 한 명 더하기" disabled={n >= 8} onClick={() => setN(n + 1)}>+</button>
          </div>
          {error && <p className="small error" role="alert" style={{ margin: 0 }}>{error}</p>}
          <div className="row" style={{ justifyContent: 'flex-start', gap: 8 }}>
            <button className="mini reserve" disabled={busy || (!mine && day.left <= 0)} onClick={save}>{mine ? '이대로 바꾸기' : `${dayLabel(day.date)} ${clock(time)} 예약`}</button>
            {mine && <button className="mini soft" onClick={cancel}>예약 취소</button>}
          </div>
        </>
      )}
      <p className="small sub" style={{ margin: 0 }}>가게 사정으로 취소되면 이 화면과 '내 자리'에 보여요. 하루에 한 가게만 예약할 수 있어요.</p>
    </section>
  )
}
