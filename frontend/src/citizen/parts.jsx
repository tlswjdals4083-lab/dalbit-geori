import { Link } from 'react-router-dom'
import { storeFits, tasteStore } from './taste.js'
import { IconGift, IconPin, Thumb } from '../icons.jsx'
import { ReserveBox } from './PreBook.jsx'

export const won = (n) => n.toLocaleString('ko-KR') + '원'
/** 서비스일 기준 "24:28" → "00:28" (사람이 읽는 시각) */
export const clock = (t) => {
  if (!t) return t
  const [h, m] = t.split(':').map(Number)
  return `${String(h % 24).padStart(2, '0')}:${String(m).padStart(2, '0')}`
}
export const dist = (m) => (m >= 1000 ? (m / 1000).toFixed(1) + 'km' : m + 'm')

export function WaitBadge({ s }) {
  if (s.status === 'reserve') return null // 행사 전: 자리 대신 미리 예약 칸
  if (s.status === 'info') return <span className="badge closed">달빛거리 등록 가게</span>
  if (s.status === 'open' && s.crowded) return <span className="badge queue">바로 입장 {s.availableTables}팀, 지금 보는 사람이 많아요</span>
  if (s.status === 'open') return <span className="badge open">바로 입장 {s.availableTables}팀</span>
  if (s.status === 'queue') return <span className="badge queue">{s.waitingTeams > 0 ? `대기 ${s.waitingTeams}팀 ${s.waitMin}분` : '꽉 참'}</span>
  return <span className="badge closed">오늘 쉼</span>
}

export function Stars({ rating, count }) {
  if (!count) return null
  return <span className="stars">★ {rating.toFixed(1)}</span>
}

/** 행사 전용 혜택 띠 */
export function BenefitLine({ text, when = '오늘만' }) {
  if (!text) return null
  return (
    <span className="benefitline">
      <IconGift size={15} />
      <b>{when}</b>
      <span>{text}</span>
    </span>
  )
}

/** 줄 서는 시간 대신 가게에서: "끝나고 바로 역으로 가면 대기 약 25분 / 여기서 먹고 22:30에 나서면 약 3분" */
export function WaitTipLine({ t, big }) {
  if (!t) return null
  return (
    <span className={big ? 'waittip big' : 'waittip'}>
      <span>{t.base} 역 대기 약 <b>{t.baseWait}분</b></span>
      <span>여기서 먹고 <b>{clock(t.leaveAt)}</b>에 나서면 약 <b className="good">{t.leaveWait}분</b></span>
    </span>
  )
}

/** 분산 혜택(행사장 앞이 붐빌 때 1~2정거장 가게에서 더 주는 혜택, 상인이 빈 테이블로 냄) */
export function PerkLine({ text }) {
  if (!text) return null
  return <span className="perkline"><b>분산 혜택</b><span>{text}</span></span>
}

/** 가게 취향 키워드(분위기·음악)와 대표 메뉴 */
export function Keywords({ list, sig }) {
  if (!list?.length && !sig) return null
  return (
    <span className="kwline">
      {sig && <span className="kw sig">대표 {sig}</span>}
      {list?.map((k) => <span key={k} className="kw">{k}</span>)}
    </span>
  )
}

/** 식당 목록 한 줄: 이름·별점 / 출구에서 몇 분 / 웨이팅·1인 금액 / (있으면) 오늘만 혜택 */
export function StoreRow({ s, pre }) {
  // 서울 행사(등록 안 됨)는 앱 가게가 아니라 상세가 없다. 행사 전(미리 예약)은 상세에서 가게 정보·날짜 예약을 본다
  const still = s.status === 'info'
  const Tag = still ? 'div' : Link
  return (
    <Tag {...(still ? {} : { to: `/store/${s.storeId}` })} className="listrow">
      <span style={{ position: 'relative', flex: 'none' }}>
        <Thumb src={s.photo} group={s.group} size={76} />
        {s.benefit && <span className="thumbtag">혜택</span>}
      </span>
      <span className="stack" style={{ '--gap': '6px', flex: 1, minWidth: 0 }}>
        <span className="row" style={{ justifyContent: 'flex-start', gap: 8, alignItems: 'baseline' }}>
          <b style={{ fontSize: 17 }}>{s.name}</b>
          <Stars rating={s.rating} count={s.reviewCount} />
          {s.goodPrice && <span className="badge good">착한가격</span>}
          {s.moonMarket && <span className="badge moon">달빛상품권</span>}
          {storeFits(s, tasteStore.get()) && <span className="badge taste">내 취향</span>}
        </span>
        <span className="meta"><IconPin size={15} />{s.where.replace('내리는 역 ', '')}에서 {s.walkMin}분</span>
        <Keywords list={s.keywords} sig={s.signatureMenu} />
        <span className="row">
          <WaitBadge s={s} />
          <span style={{ fontSize: 14, fontWeight: 700 }}>1인 {won(s.avgPrice)}</span>
        </span>
        <BenefitLine text={s.benefit} when={s.status === 'reserve' ? '행사 날' : undefined} />
        {s.status === 'reserve' && pre && <span onClick={(e) => e.preventDefault()}><ReserveBox s={s} eventId={pre.eventId} booking={pre.bookings?.find((b) => b.storeId === s.storeId)} onChange={pre.reload} /></span>}
        <PerkLine text={s.perk} />
        <WaitTipLine t={s.waitTip} />
      </span>
    </Tag>
  )
}
