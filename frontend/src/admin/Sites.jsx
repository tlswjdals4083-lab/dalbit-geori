import { admin, adminToken, usePoll } from '../api.js'
import AdminLayout from './AdminLayout.jsx'

// A2 달빛야장 후보 (F-A08, F-A09). 밥집 매출이 크고 밤 인구가 있는데 밤 9시 이후 매출 비중이 낮은 동.
export default function Sites() {
  const [rows, error, setRows] = usePoll(() => admin.get('/sites?quarter=20253'), 60000)

  async function toggle(r) {
    await admin.post(`/sites/${r.dongCd}/check`, { checked: !r.checked })
    setRows(rows.map((x) => (x.dongCd === r.dongCd ? { ...x, checked: !r.checked } : x)))
  }

  return (
    <AdminLayout error={error}>
      <div className="stack" style={{ '--gap': '8px', maxWidth: 720 }}>
        <h1 style={{ fontSize: 28 }}>다음 달빛야장, 어디가 좋을까</h1>
        <p className="sub" style={{ lineHeight: 1.6 }}>밥집은 많고 밤에도 사람이 있는데, 밤 9시 이후 매출이 유독 적은 동네를 위에서부터 보여 줘요. 2025년 3분기 서울시 상권 매출과 생활인구로 골랐어요.</p>
      </div>
      <div className="tablewrap">
        <table style={{ minWidth: 640 }}>
          <thead><tr><th style={{ width: 48 }}>순위</th><th>행정동</th><th className="num">밥집 매출(분기)</th><th className="num">밤 9시 이후 비중</th><th className="num">밤 인구</th><th style={{ paddingLeft: 16 }}>현장 확인</th></tr></thead>
          <tbody>
            {(rows ?? []).map((r) => (
              <tr key={r.dongCd}>
                <td className="sign" style={{ fontSize: 20 }}>{r.rank}</td>
                <td style={{ fontWeight: 700 }}>{r.name} <span className="sub small">{r.gu}</span></td>
                <td className="num">{r.sales}</td>
                <td className="num tarp" style={{ fontWeight: 700 }}>{r.share}</td>
                <td className="num">{r.pop}</td>
                <td style={{ paddingLeft: 16 }}>
                  <input type="checkbox" aria-label={`${r.name} 현장 확인함`} checked={r.checked} disabled={!adminToken()} onChange={() => toggle(r)} style={{ width: 20, height: 20, accentColor: 'var(--tarp)' }} />
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <p className="small sub">서울 평균은 16.2%예요. 숫자로만 고른 후보라서, 주택가 비중과 상인회 의사는 직접 가서 확인해야 해요.</p>
    </AdminLayout>
  )
}
