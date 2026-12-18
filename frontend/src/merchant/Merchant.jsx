import { useCallback, useEffect, useId, useMemo, useState } from 'react'
import { useNavigate, useParams } from 'react-router-dom'
import { merchant, role, usePoll } from '../api.js'
import OwnerPush from './OwnerPush.jsx'
import QRCode from 'qrcode'
import { Phone } from '../event.jsx'
import { IconBack, IconChart, IconSeat, IconShop } from '../icons.jsx'
import Bookings from './Bookings.jsx'
import AiHelper from './AiHelper.jsx'
import AddressSearch from './AddressSearch.jsx'
import StoreInfo, { infoFrom, saveInfo } from './StoreInfo.jsx'

// 상인 화면 (M0~M3). 가게 전용 링크(/m/토큰) 하나로 들어온다. 하루 많아야 두 번 누르게.
export default function Merchant() {
  const { token } = useParams()
  const api = useMemo(() => merchant(token), [token])
  const [me, setMe] = useState(null)
  const [error, setError] = useState(null)
  const [view, setView] = useState(null)
  const [version, setVersion] = useState(0)
  const [tab, setTab] = useState('today') // 영업 화면 아래 탭: today(오늘 손님) | bookings(예약 관리) | ai(AI 도우미)
  const goTab = (t) => { setTab(t); window.scrollTo(0, 0) }

  const nav = useNavigate()
  const load = useCallback(() => api.get('/me').then((m) => {
    // 문자 링크로 바로 들어와도 사장님으로 기억해서, 다음에 앱을 열면 이 화면으로
    role.set('merchant')
    role.setToken(token)
    setMe(m)
    return m
  }, (e) => {
    if (e.code === 'LINK_EXPIRED' && role.token() === token) role.setToken(null)
    setError(e)
  }), [api, token])
  useEffect(() => { load() }, [load])

  if (error) {
    return (
      <Phone clock={false}>
        <main className="pad stack" style={{ '--gap': '12px' }}>
          <span className="sign tarp" style={{ fontSize: 18 }}>달빛거리 사장님</span>
          <h1 style={{ fontSize: 22 }}>{error.message}</h1>
          {error.code !== 'LINK_EXPIRED' && <button className="btn" onClick={() => { setError(null); load() }}>다시 시도</button>}
          <button className={error.code === 'LINK_EXPIRED' ? 'btn' : 'btn ghost'} onClick={() => nav('/owner')}>가게 코드 다시 넣기</button>
          <button className="btn ghost" onClick={() => { role.set(null); nav('/') }}>처음 화면으로</button>
        </main>
      </Phone>
    )
  }
  if (!me) return <Phone clock={false}><main className="pad sub">불러오는 중이에요</main></Phone>
  if (!me.consentDone) return <Agree api={api} me={me} onDone={load} />
  if (me.verifyStatus !== 'verified') {
    if (view === 'setup') return <Setup api={api} me={me} first={!me.tableCount} onCancel={() => setView(null)} onDone={() => { load(); setView(null) }} />
    return <Verify api={api} me={me} onDone={load} onSetup={() => setView('setup')} />
  }
  if (!me.tableCount) return <Setup api={api} me={me} first onDone={load} />
  return (
    <>
      {view === 'setup' && <Setup api={api} me={me} onCancel={() => setView(null)} onDone={() => { load(); setVersion((v) => v + 1); setView(null) }} />}
      <div style={{ display: view === 'setup' ? 'none' : 'contents' }}>
        {tab === 'ai' ? <AiHelper api={api} onBack={() => goTab('today')} /> : tab === 'bookings' ? <Bookings api={api} onBack={() => goTab('today')} /> : <Today api={api} version={version} onSetup={() => setView('setup')} onBookings={() => setTab('bookings')} />}
        <OwnerTabs tab={tab} onTab={goTab} />
      </div>
    </>
  )
}

function OwnerTabs({ tab, onTab }) {
  const item = (id, icon, label) => (
    <button className={'tab' + (tab === id ? ' on' : '')} aria-current={tab === id ? 'page' : undefined} onClick={() => onTab(id)}>{icon}<span>{label}</span></button>
  )
  return (
    <nav className="tabbar" aria-label="사장님 메뉴">
      {item('today', <IconShop />, '오늘 손님')}
      {item('bookings', <IconSeat />, '예약 관리')}
      {item('ai', <IconChart />, 'AI 도우미')}
    </nav>
  )
}

function Brand({ onBack, backLabel = '뒤로' }) {
  return (
    <div className="row">
      <span className="row" style={{ gap: 2, justifyContent: 'flex-start' }}>
        {onBack && <button className="iconbtn" style={{ marginLeft: -10 }} aria-label={backLabel} onClick={onBack}><IconBack /></button>}
        <span className="sign tarp" style={{ fontSize: 18 }}>달빛거리 사장님</span>
      </span>
      <SwitchRole />
    </div>
  )
}

/** 처음 단계(동의·인증)에서 뒤로: 다른 가게 코드를 넣거나 역할을 다시 고른다. */
function useLeave() {
  const nav = useNavigate()
  return () => { role.setToken(null); role.set(null); nav('/owner', { replace: true }) }
}

/** 영업 중 화면에서 뒤로: 가게 코드는 기억해 둬서 코드 화면에서 바로 돌아올 수 있다. */
function useExit() {
  const nav = useNavigate()
  return () => { role.set(null); nav('/owner') }
}

/** 사장님 → 손님 화면으로 바꾸기 */
function SwitchRole() {
  const nav = useNavigate()
  return <button className="linkbtn sub" style={{ fontSize: 13, color: 'var(--sub)' }} onClick={() => { role.set('citizen'); nav('/') }}>손님 화면으로</button>
}

// M0 상인 첫 동의
function Agree({ api, me, onDone }) {
  const leave = useLeave()
  const [terms, setTerms] = useState(false)
  const [showTerms, setShowTerms] = useState(false)
  const [info, setInfo] = useState(false)
  const [contact, setContact] = useState(false)
  const [phone, setPhone] = useState('')
  const [error, setError] = useState(null)

  async function submit() {
    try {
      await api.post('/consents', {
        items: [
          { docType: 'merchant_terms', agreed: terms },
          { docType: 'merchant_info', agreed: info },
          { docType: 'merchant_contact', agreed: contact },
        ],
        contactPhone: contact ? phone : null,
      })
      onDone()
    } catch (e) {
      setError(e.message)
    }
  }

  return (
    <Phone clock={false}>
      <header className="pad stack divider" style={{ '--gap': '8px' }}>
        <Brand onBack={leave} backLabel="가게 코드 다시 넣기" />
        <h1 style={{ fontSize: 22, lineHeight: 1.4 }}>{me.name} 사장님,<br />처음 오셨네요</h1>
        <p className="small sub" style={{ fontSize: 14 }}>손님을 보내 드리기 전에 약관과 정보 이용에 동의해 주세요. 한 번만 하면 돼요.</p>
      </header>
      <main className="pad stack" style={{ '--gap': '16px' }}>
        <FeePromise />
        <label className="check" style={{ paddingBottom: 14, borderBottom: '1.5px solid var(--ink)', fontSize: 17, fontWeight: 700 }}>
          <input type="checkbox" checked={terms && info} onChange={(e) => { setTerms(e.target.checked); setInfo(e.target.checked) }} />모두 동의
        </label>
        <div className="stack" style={{ '--gap': '6px' }}>
          <div className="row">
            <label className="check"><input type="checkbox" checked={terms} onChange={(e) => setTerms(e.target.checked)} /><span><span className="tarp">[필수]</span> 이용약관</span></label>
            <button type="button" className="linkbtn sub" style={{ fontSize: 13 }} onClick={() => setShowTerms((v) => !v)}>{showTerms ? '접기' : '보기'}</button>
          </div>
          {showTerms && (
            <ol className="small sub terms">
              <li>달빛거리는 행사가 끝난 뒤 빈자리가 있는 가게를 손님께 알려 주는 서비스예요. 수수료는 손님이 처음 다녀간 행사는 무료, 그다음 행사부터 QR로 방문이 확인된 손님 1팀당 1,000원이에요. 손님이 안 오면 0원이에요. 월 이용료·기기값·위약금은 없고, 요금을 바꿀 때는 30일 전에 알리며 동의하지 않으면 위약금 없이 그만둘 수 있어요.</li>
              <li>사장님이 정한 빈 테이블 수와 미리 맡기 수까지만 손님을 보내요. 꽉 차면 "지금 꽉 찼어요"로 언제든 멈출 수 있어요.</li>
              <li>혜택은 사장님이 직접 정하고, 손님이 앱 화면을 보여 주면 제공해 주세요. 술을 무제한·무료로 주는 혜택은 올릴 수 없어요.</li>
              <li>사실과 다른 혜택이나 가게 정보는 구청이 숨기거나 참여를 멈출 수 있어요.</li>
              <li>가게 전용 링크는 다른 사람에게 넘기지 말아 주세요. 잃어버리면 상인회가 새 링크를 만들어 드려요.</li>
              <li>참여는 언제든 그만둘 수 있고, 그만두면 가게 정보는 1년 뒤 지워요.</li>
            </ol>
          )}
        </div>
        <div className="stack" style={{ '--gap': '6px' }}>
          <label className="check"><input type="checkbox" checked={info} onChange={(e) => setInfo(e.target.checked)} /><span><span className="tarp">[필수]</span> 가게 정보 수집·이용</span></label>
          <p className="small sub" style={{ marginLeft: 32 }}>상호·주소·테이블 수·혜택, 행사 날 응답과 손님 방문 수. 손님께 가게를 안내하고 구청에 성과를 알리는 데 써요. 참여를 그만두면 1년 뒤 지워요.</p>
        </div>
        <div className="stack" style={{ '--gap': '8px', paddingTop: 12, borderTop: '1px solid var(--line)' }}>
          <label className="check"><input type="checkbox" checked={contact} onChange={(e) => setContact(e.target.checked)} /><span><span className="sub">[선택]</span> 담당자 연락처로 행사 안내 받기</span></label>
          {contact && <input className="field" style={{ marginLeft: 32, width: 'calc(100% - 32px)' }} type="tel" placeholder="010-0000-0000" aria-label="담당자 휴대폰 번호" value={phone} onChange={(e) => setPhone(e.target.value)} />}
        </div>
        <p className="note warm">이 링크는 사장님 가게 전용이에요. 다른 사람에게 보내지 마시고, 잃어버리면 상인회에 새 링크를 요청하세요.</p>
        {error && <p className="error" role="alert">{error}</p>}
      </main>
      <footer className="foot"><button className="btn" disabled={!terms || !info} onClick={submit}>동의하고 계속</button></footer>
    </Phone>
  )
}

// 가게 인증: 사업자등록번호·대표자·개업일. 구청·상인회가 확인하기 전에는 손님에게 가게가 보이지 않는다.
function Verify({ api, me, onDone, onSetup }) {
  const leave = useLeave()
  const [no, setNo] = useState('')
  const [owner, setOwner] = useState('')
  const [open, setOpen] = useState('')
  const [addr, setAddr] = useState('')
  const [storeName, setStoreName] = useState(me.name ?? '')
  const [error, setError] = useState(null)

  async function submit() {
    try {
      await api.post('/verification', { bizRegNo: no, ownerName: owner, openDate: open, address: addr, storeName })
      onDone()
    } catch (e) {
      setError(e.message)
    }
  }

  if (me.verifyStatus === 'pending') {
    return (
      <Phone clock={false}>
        <main className="pad stack" style={{ '--gap': '14px' }}>
          <Brand onBack={leave} backLabel="가게 코드 다시 넣기" />
          <h1 style={{ fontSize: 22, lineHeight: 1.4 }}>구청에서 가게를<br />확인하고 있어요</h1>
          <p className="sub">사업자 정보와 영업 신고 자료를 맞춰 본 뒤 승인해요. 승인되면 손님에게 가게가 보이기 시작해요.</p>
          {!me.tableCount
            ? <p className="note">기다리는 동안 테이블 수와 라스트오더를 넣어 두면, 승인되자마자 손님을 받을 수 있어요.</p>
            : <p className="note">가게 정보는 넣어 뒀어요. 승인되면 바로 오늘 손님 받기로 넘어가요.</p>}
          <button className="btn" onClick={onSetup}>{me.tableCount ? '가게 정보 고치기' : '가게 정보 넣기'}</button>
          <button className="btn ghost" onClick={onDone}>승인됐는지 다시 확인</button>
        </main>
      </Phone>
    )
  }

  return (
    <Phone clock={false}>
      <header className="pad stack divider" style={{ '--gap': '8px' }}>
        <Brand onBack={leave} backLabel="가게 코드 다시 넣기" />
        <h1 style={{ fontSize: 22, lineHeight: 1.4 }}>가게와 사장님 정보를<br />확인할게요</h1>
        <p className="small sub" style={{ fontSize: 14 }}>사업자등록증에 적힌 대로 써 주세요.</p>
      </header>
      <main className="pad stack" style={{ '--gap': '14px' }}>
        {me.verifyStatus === 'rejected' && <p className="note warm">확인이 안 됐어요: {me.verifyNote}. 다시 적어 주세요.</p>}
        <label className="stack small" style={{ '--gap': '6px' }}>가게 이름(간판 그대로)<input className="field" maxLength={30} placeholder="예: 달빛포차" value={storeName} onChange={(e) => setStoreName(e.target.value)} /></label>
        <label className="stack small" style={{ '--gap': '6px' }}>사업자등록번호<input className="field" inputMode="numeric" placeholder="000-00-00000" value={no} onChange={(e) => setNo(e.target.value)} /></label>
        <label className="stack small" style={{ '--gap': '6px' }}>대표자 이름<input className="field" value={owner} onChange={(e) => setOwner(e.target.value)} /></label>
        <label className="stack small" style={{ '--gap': '6px' }}>개업일<input className="field" type="date" value={open} onChange={(e) => setOpen(e.target.value)} /></label>
        <AddressSearch onChange={setAddr} />
        <p className="small sub">영업 신고 자료와 자동으로 맞춰 본 뒤 구청이 확인해요.</p>
        {error && <p className="error" role="alert">{error}</p>}
      </main>
      <footer className="foot"><button className="btn" disabled={!storeName.trim() || !no || !owner || !open || !addr} onClick={submit}>확인 요청</button></footer>
    </Phone>
  )
}

const PRESETS = ['행사 끝나고 1시간 동안 10% 할인', '라스트오더 1시간 전부터 15% 할인', '']
const PRESET_LABELS = [PRESETS[0], PRESETS[1], '할인 없이 빈자리만 알리기']

/** 혜택 고르기: 보기 셋 + 직접 쓰기. onChange로 저장될 문구를 넘긴다('' = 혜택 없음). */
function BenefitPicker({ value, onChange, title = '행사 날 손님께 드릴 혜택' }) {
  const name = useId()
  const [mode, setMode] = useState(PRESETS.includes(value) ? PRESETS.indexOf(value) : 3)
  const [custom, setCustom] = useState(PRESETS.includes(value) ? '' : value)
  const pick = (i) => { setMode(i); onChange(i === 3 ? custom : PRESETS[i]) }
  return (
    <fieldset style={{ border: 0, padding: 0, margin: 0 }} className="stack">
      <legend style={{ fontSize: 16, fontWeight: 700, marginBottom: 10 }}>{title}</legend>
      {PRESET_LABELS.map((l, i) => (
        <label key={i} className={'option' + (mode === i ? ' on' : '')}>
          <input type="radio" name={name} checked={mode === i} onChange={() => pick(i)} />{l}
        </label>
      ))}
      <div className={'option' + (mode === 3 ? ' on' : '')} style={{ flexDirection: 'column', alignItems: 'stretch', gap: 8 }}>
        <label className="check" style={{ fontWeight: 400 }}><input type="radio" name={name} checked={mode === 3} onChange={() => pick(3)} />직접 쓰기</label>
        <input className="field" maxLength={40} aria-label="혜택 직접 쓰기" placeholder="예: 2인 이상 된장찌개 서비스" value={custom}
          onFocus={() => pick(3)} onChange={(e) => { setCustom(e.target.value); setMode(3); onChange(e.target.value) }} />
        <span className="sub" style={{ fontSize: 12 }}>{custom.length}/40자. 술을 무제한·무료로 준다는 내용은 올릴 수 없어요</span>
      </div>
    </fieldset>
  )
}

/** 숫자 올리고 내리기. 끝에 닿으면 버튼이 꺼진다. */
export function Stepper({ value, min, max, onChange, label }) {
  return (
    <div className="stepper">
      <button aria-label={`${label} 하나 빼기`} disabled={value <= min} onClick={() => onChange(Math.max(min, value - 1))}>−</button>
      <span>{value}</span>
      <button aria-label={`${label} 하나 더하기`} disabled={value >= max} onClick={() => onChange(Math.min(max, value + 1))}>+</button>
    </div>
  )
}

/** 요금 약속: 처음 동의할 때와 행사 날 화면에서 늘 같은 문장으로 보여 준다 */
function FeePromise({ compact = false }) {
  const items = [
    ['월 이용료·기기값·설치비·위약금', '0원'],
    ['QR로 방문이 확인된 손님', '1팀당 1,000원'],
    ['손님이 안 오면', '0원'],
    ['손님이 처음 다녀간 행사', '무료'],
  ]
  return (
    <section className="note stack" style={{ '--gap': '6px', marginTop: compact ? 12 : 0 }} aria-label="요금 약속">
      <b style={{ fontSize: 15 }}>달빛거리 요금 약속</b>
      {items.map(([k, v]) => (
        <span key={k} className="row small" style={{ gap: 8 }}><span>{k}</span><b>{v}</b></span>
      ))}
      <span className="small sub">요금을 바꿀 때는 30일 전에 먼저 알려 드리고, 바뀐 요금에 동의하지 않으면 위약금 없이 그만둘 수 있어요.</span>
    </section>
  )
}

function Setup({ api, me, first = false, onDone, onCancel }) {
  const leave = useLeave()
  const [tables, setTables] = useState(me.tableCount || 4)
  const [lastOrder, setLastOrder] = useState(me.lastOrder?.replace(/^2([4-9]):/, (_, d) => `0${d - 4}:`) ?? '23:30')
  const [info, setInfo] = useState(() => infoFrom(me))
  const [preBook, setPreBook] = useState(me.preBookTeams ?? 0)
  const toInput = (t) => t?.replace(/^2([4-9]):/, (_, d) => `0${d - 4}:`) ?? ''
  const [bookFrom, setBookFrom] = useState(toInput(me.preBookFrom))
  const [bookUntil, setBookUntil] = useState(toInput(me.preBookUntil))
  const [error, setError] = useState(null)

  async function save() {
    try {
      await api.put('/store', { tableCount: tables, lastOrder, preBookTeams: Math.min(preBook, tables), preBookFrom: bookFrom, preBookUntil: bookUntil })
      await saveInfo(api, info)
      onDone()
    } catch (e) {
      setError(e.message)
    }
  }

  return (
    <Phone clock={false}>
      <header className="pad stack divider" style={{ '--gap': '8px' }}>
        <Brand onBack={onCancel ?? leave} backLabel={onCancel ? '뒤로' : '가게 코드 다시 넣기'} />
        <h1 style={{ fontSize: 22 }}>{first ? '가게 정보를 알려 주세요' : '가게 정보 고치기'}</h1>
        <p className="small sub" style={{ fontSize: 14 }}>{first ? '한 번만 하면 돼요. 나중에 언제든 고칠 수 있어요.' : '틀린 곳만 고치면 돼요.'}</p>
      </header>
      <main className="pad stack" style={{ '--gap': '14px' }}>
        <span style={{ fontSize: 18, fontWeight: 700 }}>{me.name} <span className="sub small">{me.category}</span></span>
        <div className="row">
          <span style={{ fontSize: 16, fontWeight: 700 }}>전체 테이블 수</span>
          <Stepper value={tables} min={1} max={60} onChange={setTables} label="테이블" />
        </div>
        <div className="row">
          <label htmlFor="lo" style={{ fontSize: 16, fontWeight: 700 }}>라스트오더</label>
          <input id="lo" type="time" className="field strong" style={{ width: 140, textAlign: 'center' }} value={lastOrder} onChange={(e) => setLastOrder(e.target.value)} />
        </div>
        <div className="stack" style={{ '--gap': '8px' }}>
          <span style={{ fontSize: 16, fontWeight: 700 }}>앱 예약 받기(행사 날·평소 날)</span>
          <div className="chips" style={{ border: 0, padding: 0 }} aria-label="미리 예약 받기">
            <button type="button" className={'chiptab' + (preBook === 0 ? ' on' : '')} aria-pressed={preBook === 0} onClick={() => setPreBook(0)}>받지 않아요</button>
            <button type="button" className={'chiptab' + (preBook > 0 ? ' on' : '')} aria-pressed={preBook > 0} onClick={() => setPreBook((n) => n || Math.min(2, tables))}>받아요</button>
          </div>
          {preBook > 0 && (
            <div className="row">
              <span className="small sub">하루에 몇 팀까지 받을까요?</span>
              <Stepper value={Math.min(preBook, tables)} min={1} max={tables} onChange={setPreBook} label="미리 예약 팀" />
            </div>
          )}
          {preBook > 0 && (
            <div className="stack" style={{ '--gap': '6px' }}>
              <span className="small sub">받을 시간</span>
              <span className="row" style={{ gap: 6, justifyContent: 'flex-start' }}>
                <input type="time" aria-label="미리 예약 받기 시작" className="field strong" style={{ width: 150, textAlign: 'center' }} value={bookFrom} onChange={(e) => setBookFrom(e.target.value)} />
                <span>~</span>
                <input type="time" aria-label="미리 예약 받기 끝" className="field strong" style={{ width: 150, textAlign: 'center' }} value={bookUntil} onChange={(e) => setBookUntil(e.target.value)} />
              </span>
              <span className="small sub">비워 두면 행사 날은 행사가 끝난 뒤부터, 평소 날은 저녁 6시부터 라스트오더 30분 전까지 받아요. 손님은 이 시간 안에서만 예약 시각을 골라요.</span>
            </div>
          )}
          <p className="small sub" style={{ margin: 0 }}>받으면 손님이 '다가오는 행사'에서 귀갓길 시각에 맞춰 미리 예약하고, 행사 없는 날에도 가게 화면의 '날짜 예약'에서 2주 안의 날짜를 골라 예약해요. 들어온 예약은 '예약 관리'에서 보고 취소할 수 있어요.</p>
        </div>
        <p className="small sub">손님께 드릴 혜택은 행사 날 "오늘 손님 받으세요?" 화면에서 골라요.</p>
        <StoreInfo api={api} me={me} info={info} onChange={setInfo} />
        {error && <p className="error" role="alert">{error}</p>}
      </main>
      <footer className="foot">
        <button className="btn" onClick={save}>{first ? '저장하고 계속' : '이대로 저장'}</button>
        {onCancel && <button className="btn ghost" onClick={onCancel}>돌아가기</button>}
      </footer>
    </Phone>
  )
}

// M2 행사 당일 1탭 + M3 영업 중
function Today({ api, onSetup, onBookings, version = 0 }) {
  const exit = useExit()
  const [today, , setToday] = usePoll(() => api.get('/today'), 30000, [api, version])
  const [free, setFree] = useState(null)
  const [pre, setPre] = useState(null)
  const [benefit, setBenefit] = useState(null)
  const [error, setError] = useState(null)
  const [editing, setEditing] = useState(false)

  if (!today) return <Phone clock={false}><main className="pad sub">불러오는 중이에요</main></Phone>
  if (today.reply === 'accept' && !editing) return <Live api={api} onChangeReply={() => setEditing(true)} onSetup={onSetup} onBookings={onBookings} />

  const total = Math.max(1, today.tableCount)
  const tables = Math.min(total, Math.max(1, free ?? (today.freeTables || Math.ceil(total / 2))))
  const preMax = Math.min(tables, Math.max(0, pre ?? (today.freeTables ? today.preHoldMax : Math.max(1, Math.floor(tables / 2)))))
  const savedBenefit = today.benefitText ?? ''
  const shownBenefit = today.benefitText ?? (today.reply ? '' : PRESETS[0]) // 처음이면 10% 할인을 골라 둔다
  async function reply(accept) {
    try {
      const chosen = (benefit ?? shownBenefit).trim()
      if (accept && chosen !== savedBenefit) await api.put('/store', { benefitText: chosen })
      setToday(await api.post('/today/reply', { accept, freeTables: tables, preHoldMax: preMax }))
      setEditing(false)
      setError(null)
    } catch (e) {
      setError(e.message)
    }
  }

  return (
    <Phone clock={today.sim} className="with-tabs">
      <header className="pad stack divider" style={{ '--gap': '8px' }}>
        <Brand onBack={editing ? () => setEditing(false) : exit} backLabel={editing ? '영업 화면으로' : '뒤로'} />
        <p className="small sub">{today.eventName}, {today.ended ? '행사 끝남' : `${today.scheduledEnd} 종료 예정`}</p>
        <h1 style={{ fontSize: 24, lineHeight: 1.4 }}>{today.ended ? <>행사가 끝났어요<br />지금 손님 받으세요?</> : <>오늘 행사 끝나고<br />손님 받으세요?</>}</h1>
      </header>
      <main className="pad stack" style={{ '--gap': '18px' }}>
        {today.benefitHidden && <p className="note warm">구청이 혜택 문구를 숨겼어요. 상인회에 물어보세요.</p>}
        <div className="row">
          <span className="stack" style={{ '--gap': '4px' }}>
            <span style={{ fontSize: 16, fontWeight: 700 }}>비워 둘 테이블</span>
            <span className="small sub">전체 {today.tableCount}개 중 <button className="linkbtn" onClick={onSetup}>고치기</button></span>
          </span>
          <Stepper value={tables} min={1} max={total} onChange={(v) => { setFree(v); if (preMax > v) setPre(v) }} label="비워 둘 테이블" />
        </div>
        <div className="row">
          <span className="stack" style={{ '--gap': '4px' }}>
            <span style={{ fontSize: 16, fontWeight: 700 }}>그중 미리 맡기</span>
            <span className="small sub">행사 중 예약, 노쇼는 자동 해제</span>
          </span>
          <Stepper value={preMax} min={0} max={tables} onChange={setPre} label="미리 맡기" />
        </div>
        <BenefitPicker value={shownBenefit} onChange={setBenefit} title="오늘 손님께 드릴 혜택" />
        {today.reply === 'decline' && <p className="note">오늘은 쉰다고 알렸어요.</p>}
        {error && <p className="error" role="alert">{error}</p>}
      </main>
      <footer className="foot">
        <button className="btn" style={{ height: 72, fontSize: 22 }} onClick={() => reply(true)}>받을게요</button>
        {today.reply !== 'decline' && <button className="btn ghost" onClick={() => reply(false)}>오늘은 쉬어요</button>}
        {editing && <button className="linkbtn" style={{ alignSelf: 'center' }} onClick={() => setEditing(false)}>바꾸지 않고 돌아가기</button>}
      </footer>
    </Phone>
  )
}

function Live({ api, onChangeReply, onSetup, onBookings }) {
  const exit = useExit()
  const [live, , setLive] = usePoll(() => api.get('/live'), 5000, [api])
  const update = async (body) => setLive(await api.post('/live', body))
  if (!live) return <Phone clock={false}><main className="pad sub">불러오는 중이에요</main></Phone>

  return (
    <Phone clock={live.sim} className="with-tabs">
      <header className="pad stack divider" style={{ '--gap': '8px', paddingTop: 16 }}>
        <div className="row" style={{ justifyContent: 'flex-start', gap: 0 }}>
          <button className="iconbtn barback" aria-label="뒤로" onClick={exit}><IconBack /></button>
          <span className="stack" style={{ '--gap': '2px' }}>
            <span className="sub" style={{ fontSize: 14 }}>{live.storeName}, {live.paused ? `${live.pausedUntil}까지 웨이팅만 받는 중` : '지금 손님 안내 중'}</span>
            {live.eventName && <span className="small sub">{live.eventName} 손님</span>}
          </span>
        </div>
        <div className="row">
          {live.paused ? (
            <span className="stack" style={{ '--gap': '2px' }}>
              <p className="sign" style={{ fontSize: 34, lineHeight: 1.15 }}>지금 <span className="tarp">꽉 참</span></p>
              <span className="small sub">다시 받으면 빈 테이블 {live.freeTables}개로 안내해요</span>
            </span>
          ) : (
            <p className="sign" style={{ fontSize: 34, lineHeight: 1.15 }}>빈 테이블 <span className="tarp">{live.freeTables}</span></p>
          )}
          <div className="stepper">
            <button aria-label="빈 테이블 하나 빼기" disabled={live.freeTables <= 0} onClick={() => update({ tablesDelta: -1 })}>−</button>
            <button aria-label="빈 테이블 하나 더하기" disabled={live.freeTables >= live.tableCount} onClick={() => update({ tablesDelta: 1 })}>+</button>
          </div>
        </div>
        <div className="stats">
          <div><b>{live.comingTeams}</b><span>오는 중</span></div>
          <div><b>{live.waitingTeams}</b><span>줄 선 팀</span></div>
          <div><b>{live.visitedTeams}</b><span>다녀간 팀</span></div>
        </div>
      </header>
      <main className="pad stack" style={{ '--gap': '0', paddingTop: 0 }}>
        <h2 style={{ margin: '20px 0 6px', fontSize: 16 }}>자리 맡은 손님{live.guests.length > 0 ? ` ${live.guests.length}팀` : ''}</h2>
        {live.guests.length === 0 && <p className="small sub" style={{ padding: '10px 0' }}>아직 없어요. 손님이 앱에서 자리를 맡으면 여기에 떠요.</p>}
        {live.guests.map((g) => (
          <div key={g.id} className="row divider" style={{ padding: '12px 0', alignItems: 'flex-start' }}>
            <b style={{ fontSize: 17 }}>{g.who}</b>
            <span className="stack" style={{ '--gap': '2px', alignItems: 'flex-end', textAlign: 'right' }}>
              <span style={{ fontSize: 15, fontWeight: 600, color: g.coming ? 'var(--tarp)' : 'var(--sub)' }}>{g.state}</span>
              {g.sub && <span className="small sub">{g.sub}</span>}
              {!g.coming && <button className="mini" style={{ marginTop: 4 }} onClick={async () => setLive(await api.post(`/guests/${g.id}/left`, {}))}>나갔어요, 테이블 비움</button>}
            </span>
          </div>
        ))}
        {live.guests.some((g) => !g.coming) && <p className="small sub" style={{ marginTop: 8 }}>손님이 나가면 눌러 주세요. 빈 테이블이 하나 늘고, 줄 선 손님을 앱이 불러요. 깜빡해도 도착 {live.stayMin}분 뒤엔 자동으로 비워요.</p>}
        <div className="row" style={{ margin: '18px 0 4px' }}>
          <h2 style={{ fontSize: 16 }}>줄 선 손님</h2>
          <button className="mini soft" style={{ borderRadius: 18 }} onClick={() => update({ queueOpen: !live.queueOpen })}>{live.queueOpen ? '대기 받지 않기' : '대기 다시 받기'}</button>
        </div>
        {live.queue.length === 0 && <p className="small sub" style={{ padding: '10px 0' }}>{live.queueOpen ? '기다리는 팀이 없어요' : '지금은 대기를 받지 않아요'}</p>}
        {live.queue.map((q, i) => (
          <div key={i} className="row divider" style={{ padding: '12px 0', fontSize: 15 }}>
            <span>{q.who}</span><span className="sub" style={{ fontSize: 14 }}>{q.state}</span>
          </div>
        ))}
        {live.queue.length > 0 && <p className="small sub" style={{ marginTop: 10 }}>테이블이 비면 1번 손님을 앱이 불러요.</p>}
        {live.bookedTeams > 0 && <p className="note" style={{ marginTop: 12 }}>빈 테이블 중 {live.bookedTeams}개는 미리 예약한 손님 몫이에요. 예약 시각에서 20분이 지나면 자동으로 풀려요. <button className="linkbtn" onClick={onBookings}>예약 보기</button></p>}
        <StoreQr code={live.qrCode} name={live.storeName} />
        <OwnerPush api={api} count={live.pushCount} />
        {live.settlement && (
          <p className="small sub" style={{ marginTop: 12 }}>
            이번 행사 방문 확인 {live.settlement.visits}팀, 수수료 {live.settlement.charged.toLocaleString('ko-KR')}원
            {live.settlement.charged < live.settlement.fee ? `(첫 행사라 무료, 정상 요금 ${live.settlement.fee.toLocaleString('ko-KR')}원)` : ''}
          </p>
        )}
        <FeePromise compact />
        <div className="linkrow" style={{ marginTop: 12 }}>
          <button className="linkbtn" onClick={onChangeReply}>오늘 받기 설정 바꾸기</button>
          <button className="linkbtn" onClick={onSetup}>가게 정보 고치기(사진·메뉴·위치)</button>
          <SwitchRole />
        </div>
      </main>
      <footer className="foot">
        {live.paused ? (
          <button className="btn dark" style={{ height: 80, fontFamily: 'var(--sign)', fontSize: 30 }} onClick={() => update({ full: false })}>다시 손님 받기</button>
        ) : (
          <button className="btn dark" style={{ height: 80, fontFamily: 'var(--sign)', fontSize: 34 }} onClick={() => update({ full: true })}>지금 꽉 찼어요</button>
        )}
        <p className="small sub" style={{ textAlign: 'center' }}>{live.paused ? '누르면 바로 빈자리 안내를 다시 시작해요' : live.queueOpen ? '30분 동안 자리 맡기는 멈추고 웨이팅만 받아요' : '30분 동안 자리 맡기를 멈춰요(지금은 대기도 안 받아요)'}</p>
      </footer>
    </Phone>
  )
}

/** 가게 QR: 손님이 도착하면 앱으로 찍어 자리를 확정한다. 계산대에 띄워 두거나 인쇄해 붙인다. */
function StoreQr({ code, name }) {
  const [open, setOpen] = useState(false)
  const [src, setSrc] = useState(null)
  useEffect(() => {
    if (open && code && !src) QRCode.toDataURL(`${location.origin}/visit/${encodeURIComponent(code)}`, { width: 480, margin: 1 }).then(setSrc, () => setSrc(null))
  }, [open, code, src])
  if (!code) return null
  return (
    <div className="stack" style={{ '--gap': '8px', marginTop: 18 }}>
      <button className="btn ghost" onClick={() => setOpen((v) => !v)}>{open ? '가게 QR 닫기' : '가게 QR 보여 주기'}</button>
      {open && (
        <div className="qrbox">
          {src ? <img src={src} alt={`${name} 방문 확인 QR`} width={220} height={220} /> : <span className="sub small">QR을 만드는 중이에요</span>}
          <b>{name}</b>
          <span className="small sub">손님이 도착하면 달빛거리 앱의 '내 자리'에서 이 QR을 찍어요. 찍으면 방문이 확인돼요.</span>
        </div>
      )}
    </div>
  )
}
