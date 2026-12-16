// 행정 화면 확인(CI). 실제 크롬으로 로그인해 대시보드가 비어 있지 않은지, 행사를 바꿔도 나오는지 본다.
//   APP=http://127.0.0.1:4173 ADMIN_ID=... ADMIN_PW=... node tests/e2e/admin-screen.mjs   (playwright-core와 크롬 필요)
import assert from 'node:assert/strict'
import { createRequire } from 'node:module'
// playwright-core는 CI에서만 frontend에 잠깐 설치한다
const { chromium } = createRequire(new URL('../../frontend/package.json', import.meta.url))('playwright-core')

const APP = process.env.APP ?? 'http://127.0.0.1:4173'
const browser = await chromium.launch({ channel: 'chrome' })
const page = await browser.newPage({ viewport: { width: 1440, height: 900 }, locale: 'ko-KR' })
page.setDefaultTimeout(20_000)
const errors = []
page.on('pageerror', (e) => errors.push(String(e)))

async function dashboard(name) {
  await page.getByRole('heading', { level: 1, name, exact: true }).waitFor()
  await page.locator('.mapbox .leaflet-container').waitFor()
  assert.ok(!(await page.locator('body').innerText()).includes('undefined'), '화면에 undefined가 보임')
  console.log('✓ 행정 대시보드:', name)
}

try {
  // 로그인 없이 둘러보기: 집계는 보이고 조작 버튼은 없다
  await page.goto(APP + '/admin')
  await page.getByText('둘러보기예요').waitFor()
  await page.locator('.kpis b').first().waitFor()
  assert.equal(await page.getByRole('button', { name: /행사 끝남|보고서 받기|시간 저장|정산표 받기/ }).count(), 0)
  await page.goto(APP + '/admin/stores')
  await page.getByRole('heading', { name: /참여 가게 \d+곳/ }).waitFor()
  assert.equal(await page.getByRole('button', { name: /승인|새 링크|문구 숨기기/ }).count(), 0)
  console.log('✓ 로그인 없이 둘러보기')

  await page.goto(APP + '/admin/login')
  await page.getByLabel('아이디').fill(process.env.ADMIN_ID)
  await page.getByLabel('비밀번호').fill(process.env.ADMIN_PW)
  await page.getByRole('button', { name: '로그인' }).click()
  const select = page.getByLabel('행사 고르기')
  const names = await select.locator('option').first().waitFor({ state: 'attached' }).then(() => select.locator('option').allTextContents())
  assert.ok(names.length >= 2, '시연 행사가 2개 이상 필요')
  await dashboard(names[0])
  await select.selectOption({ label: names[1] })
  await dashboard(names[1])
  await page.reload()
  await dashboard(names[1])
  assert.deepEqual(errors, [])
  console.log('ALL OK')
} finally {
  await browser.close()
}
