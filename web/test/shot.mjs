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
export { provider }
