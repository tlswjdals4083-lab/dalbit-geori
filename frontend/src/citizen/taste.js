// 내 취향(처음 선호도 조사). 휴대폰 안에만 저장한다. 알림을 켠 경우에만 장르·시간대를 서버로 보낸다.
// 서버 쪽 같은 규칙: TasteService.matches

const KEY = 'dalbit.taste'

export const GENRES = [
  { k: 'kpop', label: '콘서트·K-pop', cats: ['콘서트'], words: ['K-pop', '케이팝', 'K-POP'], music: '요즘 K-pop' },
  { k: 'jazz', label: '재즈·클래식', cats: ['클래식', '독주/독창회', '국악'], words: ['재즈'], music: '재즈' },
  { k: 'musical', label: '뮤지컬·연극', cats: ['뮤지컬/오페라', '연극', '무용'] },
  { k: 'festival', label: '축제·야시장', cats: ['축제'] },
  { k: 'exhibit', label: '전시', cats: ['전시/미술'] },
  { k: 'sports', label: '스포츠', cats: [], words: ['야구', '축구', '농구', '배구', '마라톤', 'e스포츠'] },
]
export const SLOTS = ['낮', '저녁', '밤']
export const SLOT_HINT = { 낮: '~오후 5시', 저녁: '5~9시', 밤: '9시 이후' }
export const MOODS = ['조용한', '활기찬', '야장']
export const BUDGETS = [{ k: 10000, label: '1만 원까지' }, { k: 20000, label: '2만 원까지' }, { k: 0, label: '상관없어요' }]

export const tasteStore = {
  get: () => { try { return JSON.parse(localStorage.getItem(KEY)) } catch { return null } },
  set: (t) => localStorage.setItem(KEY, JSON.stringify(t)),
}

/** 서버로 보내는 모양: "장르들|평일 시간대|주말 시간대" */
export const tasteString = (t) => `${t.genres.join(',')}|${t.weekday.join(',')}|${t.weekend.join(',')}`

function slotOf(time) {
  const m = /(\d{1,2})\s*(?::|시)/.exec(time || '')
  if (!m) return null
  let h = +m[1]
  if (time.includes('오후') && h < 12) h += 12
  return h < 17 ? '낮' : h < 21 ? '저녁' : '밤'
}

/** 서울 행사가 내 취향(장르 + 평일/주말 시간대)에 맞는지 */
export function eventFits(e, t, today = new Date()) {
  if (!t?.genres?.length) return false
  const genre = GENRES.filter((g) => t.genres.includes(g.k))
    .some((g) => g.cats.some((c) => e.category?.startsWith(c)) || (g.words ?? []).some((w) => e.title?.includes(w)))
  if (!genre) return false
  if (!t.weekday.length && !t.weekend.length) return true
  const slot = slotOf(e.time)
  const day0 = new Date(today.getFullYear(), today.getMonth(), today.getDate())
  let from = new Date(e.start + 'T00:00:00'), wd = false, we = false
  if (from < day0) from = day0
  const to = new Date(e.end + 'T00:00:00')
  for (let d = new Date(from), i = 0; d <= to && i < 7; d.setDate(d.getDate() + 1), i++) {
    if (d.getDay() === 0 || d.getDay() === 6) we = true
    else wd = true
  }
  const ok = (list) => (slot ? list.includes(slot) : list.length > 0)
  return (wd && ok(t.weekday)) || (we && ok(t.weekend))
}

/** 가게가 내 취향(분위기·음악·1인 예산)에 맞는지. 고른 게 없으면 표시하지 않는다 */
export function storeFits(s, t) {
  if (!t || (!t.moods?.length && !t.budget)) return false
  const kw = s.keywords ?? []
  const has = (k) => (Array.isArray(kw) ? kw.includes(k) : String(kw).includes(k))
  if (t.budget && s.avgPrice > t.budget) return false
  if (t.moods?.length && !t.moods.some(has)) return false
  return true
}

export function tasteSummary(t) {
  const g = GENRES.filter((x) => t.genres.includes(x.k)).map((x) => x.label).join(', ')
  const w = [t.weekday.length && `평일 ${t.weekday.join('·')}`, t.weekend.length && `주말 ${t.weekend.join('·')}`].filter(Boolean).join(', ')
  return [g, w].filter(Boolean).join(' / ')
}
