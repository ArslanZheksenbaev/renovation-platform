/**
 * Скриншоты продукта для лендинга (ТЗ-11, п. 9) -> public/landing/shots/.
 *
 * Локальный стенд: docker compose (backend, MinIO) + `npm run dev`. Ссылки MinIO подписаны на `minio:9000`,
 * поэтому Chromium запускается с --host-resolver-rules (правка hosts не нужна).
 * Данные — только тестовые аккаунты @stroycheck.test.
 *
 *   LANDING_PW=<пароль тестовых аккаунтов> ORDER_ID=… MILESTONE_ID=… GENERATION_ID=…  *   MILESTONE_TITLE="Покраска" node scripts/landing-screenshots.mjs public/landing/shots
 */
import { chromium } from 'playwright';
const [outDir = 'public/landing/shots'] = process.argv.slice(2);
const pw = process.env.LANDING_PW;
const O = process.env.ORDER_ID, M = process.env.MILESTONE_ID, G = process.env.GENERATION_ID;
const TITLE = process.env.MILESTONE_TITLE ?? 'Покраска';
if (!pw || !O || !M || !G) { console.error('set LANDING_PW, ORDER_ID, MILESTONE_ID, GENERATION_ID'); process.exit(1); }
const browser = await chromium.launch({ args: ['--host-resolver-rules=MAP minio 127.0.0.1'] });
const consent = encodeURIComponent(JSON.stringify({ v: 1, analytics: false, ts: new Date().toISOString() }));
async function session(viewport, scale) {
  const mobile = viewport.width < 500;
  const ctx = await browser.newContext({ viewport, deviceScaleFactor: scale, locale: 'ru-RU', isMobile: mobile, hasTouch: mobile });
  await ctx.addCookies([{ name: 'sc_consent', value: consent, domain: 'localhost', path: '/' }]);
  const page = await ctx.newPage();
  await page.addInitScript(() => { const add = () => { const s = document.createElement('style'); s.textContent = 'nextjs-portal{display:none!important}'; document.head.appendChild(s); }; document.readyState === 'loading' ? document.addEventListener('DOMContentLoaded', add) : add(); });
  const go = async (url) => {
    for (let i = 0; i < 3; i++) { try { await page.goto(url, { waitUntil: 'domcontentloaded' }); break; } catch { await page.waitForTimeout(1500); } }
    await page.waitForLoadState('networkidle');
    // load lazy images: scroll through the page, then wait for every <img> to finish
    await page.evaluate(async () => { for (let y = 0; y < document.body.scrollHeight; y += 400) { window.scrollTo(0, y); await new Promise(r => setTimeout(r, 120)); } window.scrollTo(0, 0); });
    await page.waitForFunction(() => [...document.images].every(i => i.complete && i.naturalWidth > 0), null, { timeout: 15000 }).catch(() => {});
    await page.waitForTimeout(800);
  };
  await go('http://localhost:3000/login');
  await page.locator('input[type=email], input[name=email]').first().fill('customer@stroycheck.test');
  await page.locator('input[type=password]').first().fill(pw);
  await page.getByRole('button', { name: 'Войти', exact: true }).click();
  await page.waitForURL(/\/orders/, { timeout: 30000 }); await page.waitForLoadState('networkidle');
  return { page, go };
}
const shot = (page, name, clip) => page.screenshot({ path: `${outDir}/${name}.jpg`, type: 'jpeg', quality: 90, clip, fullPage: !!clip });
// box of the card that holds an element with given text (climbs to the nearest bordered ancestor)
const cardBox = (page, text) => page.evaluate((text) => {
  const el = [...document.querySelectorAll('h1,h2,h3,h4,td,span,div,a')].find(e => e.childElementCount === 0 && e.textContent.trim() === text);
  let n = el; while (n && n !== document.body) { const cs = getComputedStyle(n); if (parseFloat(cs.borderTopWidth) > 0 && parseFloat(cs.borderRadius) > 0 && n.getBoundingClientRect().width > 600) break; n = n.parentElement; }
  const r = n.getBoundingClientRect(); return { x: r.x - 16, y: r.y + scrollY - 16, width: r.width + 32, height: r.height + 32 };
}, text);

const d = await session({ width: 1440, height: 900 }, 2);
await d.go(`http://localhost:3000/orders/${O}/milestones/${M}`);
await shot(d.page, 'stage-desktop', { x: 100, y: 120, width: 1240, height: 900 });
await d.go(`http://localhost:3000/orders/${O}`);
const box = await cardBox(d.page, TITLE);
console.log('order box', JSON.stringify(box));
await shot(d.page, 'order-stages-desktop', box);
await d.go(`http://localhost:3000/design/${G}/estimate`); await d.page.waitForTimeout(1500);
await shot(d.page, 'estimate-desktop', { x: 100, y: 290, width: 1240, height: 840 });

const m = await session({ width: 390, height: 844 }, 3);
await m.go(`http://localhost:3000/orders/${O}/milestones/${M}`);
await m.page.evaluate((t) => { const h = [...document.querySelectorAll('h1')].find(e => e.textContent.trim() === t); window.scrollTo(0, h.getBoundingClientRect().top + scrollY - 120); }, TITLE);
await m.page.waitForTimeout(600);
await m.page.screenshot({ path: `${outDir}/stage-mobile.jpg`, type: 'jpeg', quality: 90 });
await browser.close(); console.log('ok');
