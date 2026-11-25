import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { CircleMarker, MapContainer, TileLayer, Tooltip } from 'react-leaflet'
import { citizen, usePoll } from '../api.js'
import { Phone } from '../event.jsx'
import { IconBack, IconPin, IconTicket } from '../icons.jsx'

const FILTERS = [['all', '전체'], ['big', '대형'], ['festival', '축제'], ['show', '공연']]

function dateLabel(e) {
  const s = e.start.slice(5).replace('-', '.'), en = e.end.slice(5).replace('-', '.')
  return s === en ? s : `${s} ~ ${en}`
}

// 서울 행사 한눈에: 진행 중이거나 60일 안에 시작하는 축제·공연. 예매는 각 예매처 페이지로 넘어간다.
export default function SeoulEvents() {
  const nav = useNavigate()
  const [type, setType] = useState('all')
  const [data, error] = usePoll(() => citizen.get(`/seoul-events?type=${type}`), 600000, [type])
  const events = data?.events ?? []
  const pins = events.filter((e) => e.lat && e.lng).slice(0, 60)

  return (
    <Phone tabs>
      <header className="homebar" style={{ paddingBottom: 6, justifyContent: 'flex-start', gap: 6, paddingLeft: 8 }}>
        <button className="iconbtn" aria-label="뒤로" onClick={() => nav('/home')} style={{ alignSelf: 'flex-start' }}><IconBack /></button>
        <span className="stack" style={{ '--gap': '2px' }}>
          <h1 style={{ fontSize: 22 }}>서울 행사</h1>
          <span className="small sub">오늘 날짜 기준, 진행 중이거나 60일 안에 시작하는 축제·공연</span>
        </span>
      </header>
      <div className="chips" style={{ borderBottom: 0, paddingTop: 4 }}>
        {FILTERS.map(([k, v]) => (
          <button key={k} className={'chiptab' + (type === k ? ' on' : '')} onClick={() => setType(k)}>{v}</button>
        ))}
      </div>
      <div style={{ height: 200, margin: '0 20px', borderRadius: 12, overflow: 'hidden' }}>
        <MapContainer center={[37.555, 126.99]} zoom={10.5} zoomSnap={0.5} style={{ height: '100%' }} attributionControl={false}>
          <TileLayer url="https://tile.openstreetmap.org/{z}/{x}/{y}.png" />
          {pins.map((e, i) => (
            <CircleMarker key={i} center={[e.lat, e.lng]} radius={e.big ? 8 : 5}
              pathOptions={{ color: '#fff', weight: 2, fillColor: e.big ? '#C2410C' : '#1B2140', fillOpacity: 0.9 }}>
              <Tooltip>{e.title}</Tooltip>
            </CircleMarker>
          ))}
        </MapContainer>
      </div>
      <main style={{ paddingTop: 8 }}>
        {error && <p className="pad error">행사 정보를 불러오지 못했어요. 잠시 뒤 다시 열어 주세요.</p>}
        {data && events.length === 0 && <p className="pad sub">조건에 맞는 행사가 없어요.</p>}
        {events.map((e, i) => (
          <article key={i} className="eventrow">
            {e.image ? <img src={e.image} alt="" className="eventimg" loading="lazy" /> : <span className="eventimg" />}
            <span className="stack" style={{ '--gap': '5px', flex: 1, minWidth: 0 }}>
              <span className="row" style={{ justifyContent: 'flex-start', gap: 6, flexWrap: 'wrap' }}>
                {e.big && <span className="badge sig">대형</span>}
                {e.ongoing && <span className="badge open">진행 중</span>}
                <span className="small sub">{e.category}</span>
              </span>
              <b className="clamp2" style={{ fontSize: 16 }}>{e.title}</b>
              <span className="meta"><IconPin size={14} />{e.place}{e.gu ? `, ${e.gu}` : ''}</span>
              <span className="small">{dateLabel(e)}{e.free ? ', 무료' : ''}</span>
              <span className="row" style={{ justifyContent: 'flex-start', gap: 8, marginTop: 2 }}>
                {e.ticketUrl && (
                  <a className="mini ticket" href={e.ticketUrl} target="_blank" rel="noopener noreferrer"><IconTicket size={15} />{e.free ? '신청·안내' : '예매하기'}</a>
                )}
                {e.infoUrl && <a className="mini soft" href={e.infoUrl} target="_blank" rel="noopener noreferrer">행사 정보</a>}
              </span>
            </span>
          </article>
        ))}
        {data && <p className="pad small sub">출처: {data.source}. 예매와 결제는 각 예매처 페이지에서 진행돼요.</p>}
      </main>
    </Phone>
  )
}
