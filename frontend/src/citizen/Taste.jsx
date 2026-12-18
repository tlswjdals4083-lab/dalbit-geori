import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { joinedStore } from '../api.js'
import { Phone } from '../event.jsx'
import { IconBack } from '../icons.jsx'
import { BUDGETS, GENRES, MOODS, SLOTS, SLOT_HINT, tasteStore } from './taste.js'

// 처음 선호도 조사: 좋아하는 행사, 평일·주말에 갈 수 있는 시간, 끝나고 갈 가게 분위기, 1인 예산.
// 답은 휴대폰에만 저장한다. 행사 목록과 가게 목록에서 "내 취향"으로 먼저 보여 준다.

function Chips({ items, value, onChange, one, label }) {
  const on = (k) => (one ? value === k : value.includes(k))
  const toggle = (k) => onChange(one ? (value === k ? null : k) : on(k) ? value.filter((x) => x !== k) : [...value, k])
  return (
    <div className="row" role="group" aria-label={label} style={{ justifyContent: 'flex-start', flexWrap: 'wrap', gap: 8 }}>
      {items.map(({ k, label: l, hint }) => (
        <button key={k} type="button" className={'chiptab' + (on(k) ? ' on' : '')} aria-pressed={on(k)} onClick={() => toggle(k)}>
          {l}{hint && <span style={{ fontSize: 12, opacity: 0.7, marginLeft: 4 }}>{hint}</span>}
        </button>
      ))}
    </div>
  )
}

export default function Taste() {
  const nav = useNavigate()
  const old = tasteStore.get()
  const [genres, setGenres] = useState(old?.genres ?? [])
  const [weekday, setWeekday] = useState(old?.weekday ?? [])
  const [weekend, setWeekend] = useState(old?.weekend ?? [])
  const [moods, setMoods] = useState(old?.moods ?? [])
  const [budget, setBudget] = useState(old?.budget ?? null)
  const next = () => nav(joinedStore.get() ? '/home' : '/events', { replace: true })
  const slots = SLOTS.map((k) => ({ k, label: k, hint: SLOT_HINT[k] }))

  function save() {
    tasteStore.set({ genres, weekday, weekend, moods, budget: budget || null })
    next()
  }

  return (
    <Phone>
      <header className="homebar" style={{ paddingBottom: 6 }}>
        {old && <button className="iconbtn barback" aria-label="뒤로" onClick={() => nav(-1)}><IconBack /></button>}
        <span className="stack" style={{ '--gap': '2px', flex: 1 }}>
          <h1 style={{ fontSize: 22 }}>내 취향 알려 주기</h1>
          <span className="small sub">맞는 서울 행사와 끝나고 갈 가게를 먼저 보여 드려요. 답은 이 휴대폰에만 저장돼요</span>
        </span>
      </header>
      <main className="pad stack" style={{ '--gap': '22px' }}>
        <section className="stack" style={{ '--gap': '10px' }}>
          <h2 className="listhead" style={{ padding: 0 }}>1. 어떤 행사를 좋아해요? <span className="small sub">여러 개</span></h2>
          <Chips label="좋아하는 행사" items={GENRES} value={genres} onChange={setGenres} />
        </section>
        <section className="stack" style={{ '--gap': '10px' }}>
          <h2 className="listhead" style={{ padding: 0 }}>2. 평일엔 언제 갈 수 있어요?</h2>
          <Chips label="평일 시간" items={slots} value={weekday} onChange={setWeekday} />
        </section>
        <section className="stack" style={{ '--gap': '10px' }}>
          <h2 className="listhead" style={{ padding: 0 }}>3. 주말엔 언제 갈 수 있어요?</h2>
          <Chips label="주말 시간" items={slots} value={weekend} onChange={setWeekend} />
        </section>
        <section className="stack" style={{ '--gap': '10px' }}>
          <h2 className="listhead" style={{ padding: 0 }}>4. 끝나고 어떤 가게가 좋아요? <span className="small sub">여러 개</span></h2>
          <Chips label="가게 분위기" items={MOODS.map((k) => ({ k, label: k === '야장' ? '야장(야외 테이블)' : k }))} value={moods} onChange={setMoods} />
        </section>
        <section className="stack" style={{ '--gap': '10px' }}>
          <h2 className="listhead" style={{ padding: 0 }}>5. 끝나고 1인 예산은요?</h2>
          <Chips label="1인 예산" one items={BUDGETS} value={budget} onChange={setBudget} />
        </section>
      </main>
      <footer className="foot">
        <button className="btn" disabled={!genres.length} onClick={save}>{genres.length ? '저장하고 행사 보기' : '좋아하는 행사를 하나 이상 골라 주세요'}</button>
        <button className="btn ghost small" style={{ width: '100%' }} onClick={() => { if (!old) tasteStore.set({ skipped: true, genres: [], weekday: [], weekend: [], moods: [] }); next() }}>다음에 할게요</button>
      </footer>
    </Phone>
  )
}
