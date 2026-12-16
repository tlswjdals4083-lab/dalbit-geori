// 앱 전체에서 쓰는 선 아이콘 (24x24, 두께 1.8). 색은 currentColor.
function Svg({ size = 24, children, ...rest }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden {...rest}>
      {children}
    </svg>
  )
}

export const IconAll = (p) => (
  <Svg {...p}><rect x="4" y="4" width="7" height="7" rx="2" /><rect x="13" y="4" width="7" height="7" rx="2" /><rect x="4" y="13" width="7" height="7" rx="2" /><rect x="13" y="13" width="7" height="7" rx="2" /></Svg>
)
export const IconMeat = (p) => (
  <Svg {...p}><path d="M4.5 14.5c0-5.2 4-9.5 9.3-9.5 3.2 0 5.7 2.3 5.7 5.4 0 5.3-5.1 9.1-10.3 9.1-2.8 0-4.7-2-4.7-5z" /><circle cx="14" cy="10" r="1.8" /><path d="M8 15c1.5.8 3.5.8 5-.3" /></Svg>
)
export const IconBeer = (p) => (
  <Svg {...p}><path d="M5.5 8h9.5v11a1.5 1.5 0 0 1-1.5 1.5H7A1.5 1.5 0 0 1 5.5 19z" /><path d="M15 10.5h2a2 2 0 0 1 2 2v2.5a2 2 0 0 1-2 2h-2" /><path d="M5 8c-.4-2 1-3.6 2.8-3.4.7-1.3 2.4-1.8 3.7-1 1.4-.6 3.3.4 3.6 2 1 .2 1.6 1.2 1.3 2.4" /><path d="M9 11.5v6M12 11.5v6" /></Svg>
)
export const IconFish = (p) => (
  <Svg {...p}><path d="M6.5 12c2.5-3.6 6-5.5 9-5.5 2.6 0 4.5 2 5.5 5.5-1 3.5-2.9 5.5-5.5 5.5-3 0-6.5-1.9-9-5.5z" /><path d="M6.5 12 3 8.5v7z" /><circle cx="16.8" cy="11" r=".9" fill="currentColor" /><path d="M11 9.5c.8 1.5.8 3.5 0 5" /></Svg>
)
export const IconBowl = (p) => (
  <Svg {...p}><path d="M3.5 11.5h17a8.5 8.5 0 0 1-17 0z" /><path d="M8 20.5h8" /><path d="M9.5 3.5c-1 1 1 2 0 3.5M14.5 3.5c-1 1 1 2 0 3.5" /></Svg>
)
export const IconSnack = (p) => (
  <Svg {...p}><path d="M4 20 20 4" /><rect x="5.6" y="13.1" width="5" height="3.6" rx="1.8" transform="rotate(-45 8.1 14.9)" /><rect x="9.6" y="9.1" width="5" height="3.6" rx="1.8" transform="rotate(-45 12.1 10.9)" /><rect x="13.6" y="5.1" width="5" height="3.6" rx="1.8" transform="rotate(-45 16.1 6.9)" /></Svg>
)
export const IconHome = (p) => (
  <Svg {...p}><path d="M3.5 11 12 4l8.5 7v8.5a1 1 0 0 1-1 1H15v-6H9v6H4.5a1 1 0 0 1-1-1z" /></Svg>
)
export const IconSeat = (p) => (
  <Svg {...p}><path d="M7 4h10v8H7z" /><path d="M5 12h14v3H5z" /><path d="M7 15v5M17 15v5" /></Svg>
)
export const IconTrain = (p) => (
  <Svg {...p}><rect x="5.5" y="3.5" width="13" height="14" rx="3" /><path d="M5.5 11h13" /><circle cx="9" cy="14.3" r=".9" fill="currentColor" /><circle cx="15" cy="14.3" r=".9" fill="currentColor" /><path d="m8 17.5-2 3M16 17.5l2 3" /></Svg>
)
export const IconPin = (p) => (
  <Svg {...p}><path d="M12 21s-6.5-5.6-6.5-11a6.5 6.5 0 0 1 13 0c0 5.4-6.5 11-6.5 11z" /><circle cx="12" cy="10" r="2.3" /></Svg>
)
export const IconWon = (p) => (
  <Svg {...p}><circle cx="12" cy="12" r="8.5" /><path d="m7.5 9 1.6 6 1.6-4.5h2.6l1.6 4.5 1.6-6M7 12h10" /></Svg>
)
export const IconClock = (p) => (
  <Svg {...p}><circle cx="12" cy="12" r="8.5" /><path d="M12 7.5V12l3 2" /></Svg>
)
export const IconBack = (p) => (
  <Svg {...p}><path d="M15 5 8 12l7 7" /></Svg>
)
export const IconPeople = (p) => (
  <Svg {...p}><circle cx="9" cy="8.5" r="3" /><path d="M3.5 19c.6-3.2 2.8-5 5.5-5s4.9 1.8 5.5 5" /><circle cx="16.5" cy="9.5" r="2.4" /><path d="M15.5 14.2c2.4-.3 4.4 1.2 5 4.3" /></Svg>
)

export const GROUP_ICON = { all: IconAll, meat: IconMeat, bar: IconBeer, fish: IconFish, korean: IconBowl, snack: IconSnack }
export const GROUP_TINT = { all: '#F4F5F7', meat: '#F9E3D6', bar: '#FBEFD0', fish: '#DDEBF3', korean: '#EFE6DA', snack: '#F8DEDE', etc: '#F4F5F7' }
export const GROUP_INK = { all: '#1B2140', meat: '#B4441A', bar: '#9A6A06', fish: '#2F6B8F', korean: '#7A5A35', snack: '#B23A48', etc: '#5B5F6B' }

/** 음식 사진. 상인이 사진을 올리기 전에는 업종 그림으로 채운다. */
export function Thumb({ src, group = 'etc', size = 72, radius = 12, style }) {
  const Icon = GROUP_ICON[group] ?? IconBowl
  const box = { width: size, height: size, borderRadius: radius, flex: 'none', overflow: 'hidden', ...style }
  if (src) return <img src={src} alt="" style={{ ...box, objectFit: 'cover' }} />
  return (
    <div style={{ ...box, background: GROUP_TINT[group], color: GROUP_INK[group], display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
      <Icon size={Math.round((typeof size === 'number' ? size : 160) * 0.42)} strokeWidth={1.4} />
    </div>
  )
}

export const IconShop = (p) => (
  <Svg {...p}><path d="M4 9.5 5.5 4h13L20 9.5" /><path d="M4 9.5a2.7 2.7 0 0 0 5.3 0 2.7 2.7 0 0 0 5.4 0 2.7 2.7 0 0 0 5.3 0" /><path d="M5.5 12v8h13v-8" /><path d="M10 20v-4.5h4V20" /></Svg>
)
export const IconChart = (p) => (
  <Svg {...p}><path d="M4 20h16" /><path d="M7 16v-5M12 16V6M17 16v-8" /></Svg>
)
export const IconPerson = (p) => (
  <Svg {...p}><circle cx="12" cy="8" r="3.5" /><path d="M5 20c.8-4 3.6-6 7-6s6.2 2 7 6" /></Svg>
)

export const IconGift = (p) => (
  <Svg {...p}><rect x="4" y="9" width="16" height="11" rx="1.5" /><path d="M3 9h18M12 9v11" /><path d="M12 9c-1.5-3.5-5-4-5.5-2S9 9 12 9zM12 9c1.5-3.5 5-4 5.5-2S15 9 12 9z" /></Svg>
)

export const IconTicket = (p) => (
  <Svg {...p}><path d="M4 7.5h16v3a1.8 1.8 0 0 0 0 3.6v2.4H4v-2.4a1.8 1.8 0 0 0 0-3.6z" /><path d="M14.5 7.5v9" strokeDasharray="1.6 2" /></Svg>
)
export const IconSun = (p) => (
  <Svg {...p}><circle cx="12" cy="12" r="4" /><path d="M12 3v2M12 19v2M3 12h2M19 12h2M5.6 5.6 7 7M17 17l1.4 1.4M5.6 18.4 7 17M17 7l1.4-1.4" /></Svg>
)
export const IconAlert = (p) => (
  <Svg {...p}><path d="M12 4 3 19.5h18z" /><path d="M12 10v4.5M12 17.2v.3" /></Svg>
)
