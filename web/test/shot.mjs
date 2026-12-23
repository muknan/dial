// Signs in to the pretend provider and hands over a page: shared by walk.mjs and by hand-made checks.
import { createServer } from 'node:http'
import { readFile } from 'node:fs/promises'
import { chromium, webkit, devices } from 'playwright'
import { provider } from './provider.mjs'

const types = { html: 'text/html', js: 'text/javascript', css: 'text/css', svg: 'image/svg+xml', png: 'image/png', txt: 'text/plain', webmanifest: 'application/manifest+json' }
/** Serves dist/ with the same headers as the live site. */
export async function site(dir = import.meta.dirname + '/../dist') {
  const csp = JSON.parse(await readFile(import.meta.dirname + '/../vercel.json', 'utf8')).headers[0].headers[0].value
  const s = createServer(async (q, r) => { const p = new URL(q.url, 'http://x').pathname; try { const b = await readFile(dir + (p === '/' ? '/index.html' : p)); r.writeHead(200, { 'content-type': types[p === '/' ? 'html' : p.split('.').pop()] ?? 'application/octet-stream', 'content-security-policy': csp, 'cache-control': 'no-cache' }); r.end(b) } catch { r.writeHead(404); r.end() } })
  await new Promise(ok => s.listen(0, '127.0.0.1', ok)); return { url: `http://localhost:${s.address().port}/`, stop: () => { s.closeAllConnections(); s.close() } }
}
export const SCREENS = { laptop: { viewport: { width: 1280, height: 720 } }, tablet: { viewport: { width: 900, height: 700 } }, iphone: { ...devices['iPhone 13'], webkit: true }, small: { viewport: { width: 320, height: 568 }, deviceScaleFactor: 2, isMobile: true, hasTouch: true } }
/** Edge, because the test browser has no H.264; WebKit for the iPhone's layout. */
export const launch = s => s.webkit ? webkit.launch() : chromium.launch({ channel: 'msedge', args: ['--autoplay-policy=no-user-gesture-required'] })
export async function visit(browser, screen, url) {
  const { webkit: _, ...o } = SCREENS[screen]; const ctx = await browser.newContext({ ...o, timezoneId: 'America/Halifax', locale: 'en-CA' })
  await ctx.route(/raw\.githubusercontent\.com|tvmaze\.com/, r => r.abort()); const page = await ctx.newPage(); const errors = []
  page.on('pageerror', e => errors.push(String(e.stack ?? e))); page.on('console', m => { if (m.type() === 'error' && !/Failed to load resource|ERR_/.test(m.text())) errors.push(m.text()) })
  await page.goto(url); return { page, ctx, errors }
}
export async function signIn(page, server, pick = false) {
  await page.getByLabel('Server address').fill(server); await page.getByLabel('Username').fill('mary'); await page.getByLabel('Password').fill('secret'); await page.getByRole('button', { name: 'Sign in' }).click()
  await page.getByRole('button', { name: 'Start watching' }).click(); if (!pick) { await page.getByRole('button', { name: 'Skip for now' }).click(); await page.locator('.featured').waitFor() }
}
/** Words that touch a button, run into each other or are cut through the middle: what makes a page look careless. */
export const crowded = page => page.evaluate(() => {
  const seen = e => e.checkVisibility({ opacityProperty: true, visibilityProperty: true }), bad = [], scope = document.querySelector('.panel') ?? document.body
  const clip = (e, r) => { const o = { l: r.left, t: r.top, r: r.right, b: r.bottom }; for (let p = e; p; p = p.parentElement) { if (getComputedStyle(p).overflow === 'visible') continue; const q = p.getBoundingClientRect(); o.l = Math.max(o.l, q.left); o.t = Math.max(o.t, q.top); o.r = Math.min(o.r, q.right); o.b = Math.min(o.b, q.bottom) } return o }
  const words = [], walk = document.createTreeWalker(scope, NodeFilter.SHOW_TEXT)
  while (walk.nextNode()) { const n = walk.currentNode, e = n.parentElement; if (!n.data.trim() || !seen(e) || e.closest('script,style')) continue; const g = document.createRange(); g.selectNodeContents(n); const full = g.getBoundingClientRect(), r = clip(e, full); if (r.r - r.l > 1 && r.b - r.t > 1) words.push({ e, r, full, t: n.data.trim().slice(0, 40) }) }
  const buttons = [...scope.querySelectorAll('button')].filter(b => seen(b) && b.offsetHeight <= 52).map(b => ({ b, r: clip(b, b.getBoundingClientRect()) })).filter(x => x.r.r - x.r.l > 1 && x.r.b - x.r.t > 1)
  const layer = e => { for (let p = e; p; p = p.parentElement) if (/fixed|sticky/.test(getComputedStyle(p).position)) return p; return null }
  for (const w of words) {
    if (!w.e.closest('button')) for (const { b, r } of buttons) { if (layer(b) !== layer(w.e)) continue; const over = Math.min(w.r.r, r.r) - Math.max(w.r.l, r.l), gap = Math.max(r.t - w.r.b, w.r.t - r.b); if (over > 0 && gap < 4) bad.push(`"${w.t}" is ${Math.round(gap)} px from "${(b.textContent || b.ariaLabel || '').trim().slice(0, 20)}"`) }
    const box = w.e.closest('button'); if (box) { const q = box.getBoundingClientRect(); if (w.full.bottom > q.bottom + 1 && w.r.b > q.bottom + 1) bad.push(`"${w.t}" runs out of its button`) }
  }
  for (let i = 0; i < words.length; i++) for (let j = i + 1; j < words.length; j++) { const a = words[i], b = words[j]; if (layer(a.e) !== layer(b.e) || a.e.contains(b.e) || b.e.contains(a.e)) continue; const x = Math.min(a.r.r, b.r.r) - Math.max(a.r.l, b.r.l), y = Math.min(a.r.b, b.r.b) - Math.max(a.r.t, b.r.t); if (x > 3 && y > 4) bad.push(`"${a.t}" lies over "${b.t}"`) }
  return [...new Set(bad)]
})
export { provider }
