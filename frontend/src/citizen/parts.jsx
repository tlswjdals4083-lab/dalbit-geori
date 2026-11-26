import { Link } from 'react-router-dom'
import { IconGift, IconPin, Thumb } from '../icons.jsx'

export const won = (n) => n.toLocaleString('ko-KR') + '원'
/** 서비스일 기준 "24:28" → "00:28" (사람이 읽는 시각) */
export const clock = (t) => {
  if (!t) return t
  const [h, m] = t.split(':').map(Number)
  return `${String(h % 24).padStart(2, '0')}:${String(m).padStart(2, '0')}`
}
export const dist = (m) => (m >= 1000 ? (m / 1000).toFixed(1) + 'km' : m + 'm')

export function WaitBadge({ s }) {
  if (s.status === 'info') return <span className="badge closed">앵콜골목 등록 가게</span>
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
export function BenefitLine({ text }) {
  if (!text) return null
  return (
    <span className="benefitline">
      <IconGift size={15} />
      <b>오늘만</b>
      <span>{text}</span>
    </span>
  )
}

/** 식당 목록 한 줄: 이름·별점 / 출구에서 몇 분 / 웨이팅·1인 금액 / (있으면) 오늘만 혜택 */
export function StoreRow({ s }) {
  // 서울 행사(등록 안 됨)에서는 자리 맡기가 안 돼서 상세로 가지 않는다
  const Tag = s.status === 'info' ? 'div' : Link
  return (
    <Tag {...(s.status === 'info' ? {} : { to: `/store/${s.storeId}` })} className="listrow">
      <span style={{ position: 'relative', flex: 'none' }}>
        <Thumb src={s.photo} group={s.group} size={76} />
        {s.benefit && <span className="thumbtag">혜택</span>}
      </span>
      <span className="stack" style={{ '--gap': '6px', flex: 1, minWidth: 0 }}>
        <span className="row" style={{ justifyContent: 'flex-start', gap: 8, alignItems: 'baseline' }}>
          <b style={{ fontSize: 17 }}>{s.name}</b>
          <Stars rating={s.rating} count={s.reviewCount} />
          {s.goodPrice && <span className="badge good">착한가격</span>}
        </span>
        <span className="meta"><IconPin size={15} />{s.where.replace('내리는 역 ', '')}에서 {s.walkMin}분</span>
        <span className="row">
          <WaitBadge s={s} />
          <span style={{ fontSize: 14, fontWeight: 700 }}>1인 {won(s.avgPrice)}</span>
        </span>
        <BenefitLine text={s.benefit} />
      </span>
    </Tag>
  )
}
