import { useState } from 'react'
import { CircleMarker, MapContainer, TileLayer, useMapEvents } from 'react-leaflet'
import AddressSearch from './AddressSearch.jsx'

// 사장님 가게 정보: 소개·업종·1인 금액, 대표 사진, 메뉴, 위치. 손님 화면(목록·상세)에 그대로 보인다.

export const CATEGORIES = ['한식', '고깃집', '닭갈비', '술집', '호프', '포차', '횟집', '분식']
// 손님 취향 키워드. 서버 MerchantApi.KEYWORDS와 같게. 분위기는 하나만
export const KEYWORD_GROUPS = [
  { title: '분위기', one: true, items: ['조용한', '활기찬'] },
  { title: '음악', items: ['7080 음악', '재즈', '요즘 K-pop'] },
]
export const KEYWORDS = KEYWORD_GROUPS.flatMap((g) => g.items)

/** 사진을 긴 쪽 1024px JPEG로 줄여 data URL로(서버는 500KB까지 받는다, base64라 글자 수는 약 4/3배) */
async function shrink(file) {
  const url = URL.createObjectURL(file)
  try {
    const img = await new Promise((ok, fail) => {
      const i = new Image()
      i.onload = () => ok(i)
      i.onerror = () => fail(new Error('사진을 열지 못했어요'))
      i.src = url
    })
    const k = Math.min(1, 1024 / Math.max(img.width, img.height))
    const c = document.createElement('canvas')
    c.width = Math.round(img.width * k)
    c.height = Math.round(img.height * k)
    c.getContext('2d').drawImage(img, 0, 0, c.width, c.height)
    let q = 0.82, out = c.toDataURL('image/jpeg', q)
    while (out.length > 640_000 && q > 0.3) out = c.toDataURL('image/jpeg', (q -= 0.15))
    return out
  } finally {
    URL.revokeObjectURL(url)
  }
}

/** 처음 값: 서버의 me에서 */
export function infoFrom(me) {
  return {
    intro: me.intro ?? '',
    category: me.category ?? '한식',
    avgPrice: me.avgPrice || 15000,
    exitName: me.exitName ?? '',
    photoUrls: me.photoUrls ?? [],
    keywords: me.keywords ?? [],
    reserveUrl: me.reserveUrl ?? '',
    contactPhone: me.contactPhone ?? '',
    menus: (me.menus ?? []).map((m) => ({ ...m, description: m.description ?? '' })),
    lat: me.lat || null,
    lng: me.lng || null,
    address: me.address ?? '',
    moved: false,
  }
}

/** 저장: 가게 정보 → 메뉴 순서로 */
export async function saveInfo(api, info) {
  await api.put('/store', {
    intro: info.intro,
    category: info.category,
    avgPrice: Number(info.avgPrice) || 0,
    exitName: info.exitName,
    photoUrls: info.photoUrls,
    keywords: info.keywords,
    reserveUrl: info.reserveUrl,
    contactPhone: info.contactPhone,
    ...(info.moved && info.lat ? { lat: info.lat, lng: info.lng } : {}),
    ...(info.address ? { address: info.address } : {}),
  })
  await api.put('/menus', info.menus.filter((m) => m.name.trim()).map((m, i) => ({
    name: m.name, description: m.description, price: Number(m.price) || 0, signature: i === 0, photoUrl: m.photoUrl || null,
  })))
}

function PinPicker({ onPick }) {
  useMapEvents({ click: (e) => onPick(e.latlng) })
  return null
}

export default function StoreInfo({ api, me, info, onChange }) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState(null)
  const set = (patch) => onChange({ ...info, ...patch })

  async function upload(file) {
    setError(null)
    setBusy(true)
    try {
      const r = await api.post('/photos', { dataUrl: await shrink(file) })
      return r.url
    } catch (e) {
      setError(e.message)
      return null
    } finally {
      setBusy(false)
    }
  }

  const setMenu = (i, patch) => set({ menus: info.menus.map((m, j) => (j === i ? { ...m, ...patch } : m)) })
  const center = info.lat ? [info.lat, info.lng] : [37.5216, 126.9244]

  return (
    <div className="stack" style={{ '--gap': '22px' }}>
      <section className="stack" style={{ '--gap': '10px' }}>
        <b style={{ fontSize: 17 }}>가게 소개</b>
        <label className="stack small" style={{ '--gap': '6px' }}>업종
          <select className="field" value={info.category} onChange={(e) => set({ category: e.target.value })}>
            {CATEGORIES.map((c) => <option key={c}>{c}</option>)}
          </select>
        </label>
        <label className="stack small" style={{ '--gap': '6px' }}>한 줄 소개 <span className="sub">({info.intro.length}/100)</span>
          <input className="field" maxLength={100} placeholder="예: 1986년부터 한자리, 순댓국과 수육" value={info.intro} onChange={(e) => set({ intro: e.target.value })} />
        </label>
        <label className="stack small" style={{ '--gap': '6px' }}>1인 평균 금액(원)
          <input className="field" type="number" inputMode="numeric" min={0} step={1000} value={info.avgPrice} onChange={(e) => set({ avgPrice: e.target.value })} />
        </label>
      </section>

      <section className="stack" style={{ '--gap': '10px' }}>
        <b style={{ fontSize: 17 }}>가게 분위기 <span className="sub small">(손님이 취향대로 고를 때 써요, 없으면 비워 두세요)</span></b>
        {KEYWORD_GROUPS.map((g) => (
          <div key={g.title} className="stack small" style={{ '--gap': '6px' }}>
            <span>{g.title}{g.one ? ' (하나만)' : ''}</span>
            <div className="row" style={{ justifyContent: 'flex-start', gap: 8, flexWrap: 'wrap' }}>
              {g.items.map((k) => {
                const on = info.keywords.includes(k)
                const rest = info.keywords.filter((x) => x !== k && !(g.one && g.items.includes(x)))
                return (
                  <button key={k} type="button" className={'chiptab' + (on ? ' on' : '')} aria-pressed={on}
                    onClick={() => set({ keywords: on ? rest : [...rest, k] })}>{k}</button>
                )
              })}
            </div>
          </div>
        ))}
      </section>

      <section className="stack" style={{ '--gap': '10px' }}>
        <b style={{ fontSize: 17 }}>미리 예약 받는 방법 <span className="sub small">(행사 전에 손님이 미리 예약할 때 써요)</span></b>
        <label className="stack small" style={{ '--gap': '6px' }}>예약 링크 (네이버 예약·캐치테이블)
          <input className="field" type="url" inputMode="url" maxLength={300} placeholder="https://booking.naver.com/..." value={info.reserveUrl} onChange={(e) => set({ reserveUrl: e.target.value })} />
        </label>
        <label className="stack small" style={{ '--gap': '6px' }}>예약 전화
          <input className="field" type="tel" inputMode="tel" maxLength={13} placeholder="02-123-4567" value={info.contactPhone} onChange={(e) => set({ contactPhone: e.target.value })} />
        </label>
        <span className="small sub">둘 다 비워 두면 손님 화면에 "미리 예약은 안 받아요, 행사 날 자리를 맡을 수 있어요"로 보여요.</span>
      </section>

      <section className="stack" style={{ '--gap': '10px' }}>
        <b style={{ fontSize: 17 }}>대표 사진 <span className="sub small">({info.photoUrls.length}/5, 첫 장이 목록에 보여요)</span></b>
        <div className="row" style={{ justifyContent: 'flex-start', gap: 8, flexWrap: 'wrap' }}>
          {info.photoUrls.map((u, i) => (
            <span key={u} style={{ position: 'relative' }}>
              <img src={u} alt={`대표 사진 ${i + 1}`} style={{ width: 84, height: 84, objectFit: 'cover', borderRadius: 8, display: 'block' }} />
              <button type="button" className="mini" aria-label={`사진 ${i + 1} 빼기`} style={{ position: 'absolute', top: 2, right: 2, height: 26, padding: '0 8px' }}
                onClick={() => set({ photoUrls: info.photoUrls.filter((x) => x !== u) })}>빼기</button>
            </span>
          ))}
          {info.photoUrls.length < 5 && (
            <label className="mini soft" style={{ width: 84, height: 84, display: 'grid', placeItems: 'center', cursor: 'pointer' }}>
              {busy ? '올리는 중' : '사진 추가'}
              <input type="file" accept="image/*" hidden disabled={busy}
                onChange={async (e) => { const f = e.target.files?.[0]; e.target.value = ''; if (f) { const u = await upload(f); if (u) set({ photoUrls: [...info.photoUrls, u] }) } }} />
            </label>
          )}
        </div>
      </section>

      <section className="stack" style={{ '--gap': '10px' }}>
        <b style={{ fontSize: 17 }}>메뉴 <span className="sub small">(첫 메뉴가 대표 메뉴예요)</span></b>
        {info.menus.map((m, i) => (
          <div key={i} className="stack" style={{ '--gap': '6px', border: '1px solid #E2E4E9', borderRadius: 10, padding: 10 }}>
            <div className="row" style={{ gap: 6 }}>
              {i === 0 && <span className="badge sig">대표</span>}
              <input className="field" aria-label="메뉴 이름" placeholder="메뉴 이름" maxLength={40} value={m.name} onChange={(e) => setMenu(i, { name: e.target.value })} style={{ flex: 2 }} />
              <input className="field" aria-label="가격(원)" type="number" inputMode="numeric" placeholder="가격" min={0} step={500} value={m.price} onChange={(e) => setMenu(i, { price: e.target.value })} style={{ flex: 1 }} />
            </div>
            <input className="field" aria-label="메뉴 설명" placeholder="한 줄 설명(없어도 돼요)" maxLength={100} value={m.description} onChange={(e) => setMenu(i, { description: e.target.value })} />
            <div className="row" style={{ justifyContent: 'flex-start', gap: 8 }}>
              {m.photoUrl && <img src={m.photoUrl} alt="" style={{ width: 44, height: 44, objectFit: 'cover', borderRadius: 6 }} />}
              <label className="mini soft" style={{ display: 'inline-flex', alignItems: 'center', cursor: 'pointer' }}>
                {m.photoUrl ? '사진 바꾸기' : '사진 넣기'}
                <input type="file" accept="image/*" hidden disabled={busy}
                  onChange={async (e) => { const f = e.target.files?.[0]; e.target.value = ''; if (f) { const u = await upload(f); if (u) setMenu(i, { photoUrl: u }) } }} />
              </label>
              {i > 0 && <button type="button" className="mini soft" onClick={() => set({ menus: [info.menus[i], ...info.menus.filter((_, j) => j !== i)] })}>대표로</button>}
              <button type="button" className="mini soft" style={{ marginLeft: 'auto' }} onClick={() => set({ menus: info.menus.filter((_, j) => j !== i) })}>지우기</button>
            </div>
          </div>
        ))}
        {info.menus.length < 20 && (
          <button type="button" className="btn ghost small" style={{ width: '100%' }}
            onClick={() => set({ menus: [...info.menus, { name: '', price: '', description: '', photoUrl: null }] })}>메뉴 추가</button>
        )}
      </section>

      <section className="stack" style={{ '--gap': '10px' }}>
        <b style={{ fontSize: 17 }}>가게 위치</b>
        {info.address && <p className="small" style={{ margin: 0 }}>지금 주소: {info.address}</p>}
        <AddressSearch onChange={(a) => { if (a) set({ address: a }) }} />
        <p className="small sub" style={{ margin: 0 }}>아래 지도에서 가게 입구를 눌러 주세요. 가장 가까운 역과 걸어서 몇 분인지는 저장할 때 정해져요.</p>
        <div style={{ height: 220, borderRadius: 12, overflow: 'hidden' }}>
          <MapContainer center={center} zoom={16} style={{ height: '100%' }} attributionControl={false}>
            <TileLayer url="https://tile.openstreetmap.org/{z}/{x}/{y}.png" />
            <PinPicker onPick={(p) => set({ lat: p.lat, lng: p.lng, moved: true })} />
            {info.lat && <CircleMarker center={[info.lat, info.lng]} radius={9} pathOptions={{ color: '#fff', weight: 3, fillColor: '#C2410C', fillOpacity: 1 }} />}
          </MapContainer>
        </div>
        {me.stationName && !info.moved && <p className="small sub" style={{ margin: 0 }}>{me.stationName}역에서 걸어서 {me.walkMin}분</p>}
        <label className="stack small" style={{ '--gap': '6px' }}>가까운 출구
          <input className="field" maxLength={20} placeholder="예: 3번 출구" value={info.exitName} onChange={(e) => set({ exitName: e.target.value })} />
        </label>
      </section>
      {error && <p className="error" role="alert">{error}</p>}
    </div>
  )
}
