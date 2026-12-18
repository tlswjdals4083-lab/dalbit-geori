import { useState } from 'react'
import { ask } from '../ask.js'
import { usePoll } from '../api.js'
import { clock } from '../citizen/parts.jsx'
import { Phone } from '../event.jsx'
import { IconBack } from '../icons.jsx'
import { Stepper } from './Merchant.jsx'

// 새벽 0~4시는 전날 밤의 연장이라 뒤로 보낸다
const svc = (t) => { const [h, m] = t.split(':').map(Number); return (h < 5 ? h + 24 : h) * 60 + m }
const day = (d) => new Date(d + 'T00:00').toLocaleDateString('ko-KR', { month: 'long', day: 'numeric', weekday: 'short' })

// 사장님 예약 관리: 하루에 받을 예약 팀 수를 정하고, 앱으로 들어온 예약을 날짜별로 본다(행사 날 미리 예약 + 평소 날 예약).
export default function Bookings({ api, onBack }) {
  const [tick, setTick] = useState(0)
  const [me, meError, setMe] = usePoll(() => api.get('/me'), 60000, [api])
  const [list, listError] = usePoll(() => api.get('/prebook'), 5000, [api, tick])
  const [dayList, dayError] = usePoll(() => api.get('/daybook'), 5000, [api, tick])
  const [error, setError] = useState(null)
  const teams = me?.preBookTeams ?? 0

  async function run(fn) {
    try {
      await fn()
      setError(null)
    } catch (e) {
      setError(e.message)
    }
    setTick((t) => t + 1)
  }
  const setTeams = (n) => run(async () => setMe(await api.put('/store', { preBookTeams: n })))
  const cancel = async (b) => {
    if (!await ask(`${day(b.date)} ${clock(b.bookAt)} ${b.partySize}명 예약을 취소할까요? 손님 화면에 "가게 사정으로 취소됐어요"로 보여요.`)) return
    run(() => api.del(b.day ? `/daybook/${b.bookingId}` : `/prebook/${b.bookingId}`))
  }

  // 서버가 날짜·시각 순으로 준다. 행사별로 묶는다
  // 날짜별로 묶고, 그날 행사가 있으면 이름을 붙인다
  const all = [...(list ?? []), ...(dayList ?? []).map((b) => ({ ...b, day: true }))]
    .sort((a, b) => a.date.localeCompare(b.date) || svc(a.bookAt) - svc(b.bookAt))
  const groups = []
  for (const b of all) {
    const g = groups.find((x) => x.date === b.date)
    if (g) { g.items.push(b); g.name ??= b.eventName }
    else groups.push({ date: b.date, name: b.eventName, items: [b] })
  }
  const message = error ?? meError?.message ?? listError?.message ?? dayError?.message

  return (
    <Phone clock={false} className="with-tabs">
      <header className="pad stack divider" style={{ '--gap': '14px' }}>
        <div className="row" style={{ justifyContent: 'flex-start', gap: 0 }}>
          <button className="iconbtn barback" aria-label="뒤로" onClick={onBack}><IconBack /></button>
          <h1 style={{ fontSize: 24 }}>예약 관리</h1>
        </div>
        {me && (
          <div className="row">
            <span className="stack" style={{ '--gap': '4px' }}>
              <span style={{ fontSize: 16, fontWeight: 700 }}>하루에 받을 예약</span>
              <span className="small sub">{teams > 0 ? `하루 ${teams}팀까지 바로 확정돼요(행사 없는 날 포함)` : '지금은 앱 예약을 안 받아요'}</span>
            </span>
            <Stepper value={teams} min={0} max={Math.max(teams, me.tableCount)} onChange={setTeams} label="예약 팀" />
          </div>
        )}
      </header>
      <main className="pad stack" style={{ '--gap': '22px' }}>
        {message && <p className="error" role="alert">{message}</p>}
        {list && dayList && all.length === 0 && (
          <p className="note">{teams > 0 ? '아직 예약이 없어요. 손님이 앱에서 예약하면 여기에 바로 떠요.' : '위에서 받을 팀 수를 정하면, 손님이 가게 화면에서 날짜를 골라 예약할 수 있어요. 행사 없는 날도 돼요.'}</p>
        )}
        {groups.map((g) => (
          <section key={g.date}>
            <h2 style={{ fontSize: 17 }}>{day(g.date)}</h2>
            <p className="small sub" style={{ margin: '2px 0 4px' }}>{g.name ?? '행사 없는 날'}, {g.items.length}팀 {g.items.reduce((n, b) => n + b.partySize, 0)}명</p>
            {g.items.map((b) => (
              <div key={(b.day ? 'd' : 'p') + b.bookingId} className="row divider" style={{ padding: '12px 0', gap: 8 }}>
                <span className="stack" style={{ '--gap': '2px' }}>
                  <b style={{ fontSize: 18 }}>{clock(b.bookAt)}, {b.partySize}명</b>
                  <span className="small sub">예약 번호 {b.day ? 'D' : ''}{b.bookingId}{b.day ? ' · 날짜 예약' : ' · 행사 미리 예약'}</span>
                </span>
                {b.visited ? <span className="badge good">다녀감</span> : <button className="mini soft" onClick={() => cancel(b)}>예약 취소</button>}
              </div>
            ))}
          </section>
        ))}
        {groups.length > 0 && <p className="small sub">행사 미리 예약은 행사 날 예약한 만큼 빈 테이블에서 자동으로 빼 두고, 예약 시각에서 20분이 지나면 풀어요. 손님이 도착해 가게 QR을 찍으면 "다녀감"으로 바뀌어요.</p>}
      </main>
    </Phone>
  )
}
