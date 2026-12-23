// Walks the built web app the way a person would, on a pretend provider with invented channels.
//   node build.mjs && node test/walk.mjs <folder with live.ts and film.mp4> [part of a name]
import { chromium } from 'playwright'
import assert from 'node:assert/strict'
import { createServer } from 'node:http'
import { mkdtemp, rm } from 'node:fs/promises'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { Readable } from 'node:stream'
import relay from '../relay/worker.js'
import { SCREENS, crowded, launch, provider, signIn, site, visit } from './shot.mjs'

const clips = process.argv[2] ?? '', only = process.argv[3] ?? '', KEY = 'a-key-for-the-test-0001'
const rail = (page, name) => page.locator('.rail').getByRole('button', { name, exact: true })
const video = page => page.locator('video').evaluate(v => ({ at: v.currentTime, paused: v.paused, w: v.videoWidth, src: v.currentSrc, volume: v.volume }))
const until = async (what, f, ms = 12_000) => { const end = Date.now() + ms; for (;;) { if (await f()) return; if (Date.now() > end) throw new Error(`never happened: ${what}`); await new Promise(r => setTimeout(r, 80)) } }
const moving = async page => { await until('a moving picture', async () => { const v = await video(page); return v.w > 0 && v.at > 0 && !v.paused }); const a = (await video(page)).at; await until('the picture goes on', async () => (await video(page)).at > a + .3) }
const sideways = page => page.evaluate(() => { const w = innerWidth, over = []; for (const e of document.querySelectorAll('.app button,.app h1,.app h2,.app p,.panel button,.panel p,.watch button,.watch h2')) { if (e.closest('.track,.grid,.guide .bar,.long') || !e.checkVisibility({ visibilityProperty: true })) continue; const r = e.getBoundingClientRect(); if (r.width && (r.right > w + 1 || r.left < -1)) over.push(e.textContent.slice(0, 30) + ' ' + Math.round(r.right)) } return document.documentElement.scrollWidth > w ? ['the page itself', ...over] : over })

const walks = {
  // Long names and long descriptions, as real guides have them.
  async 'words keep clear of the buttons on every page'({ page }) {
    const clear = async n => { await page.waitForTimeout(300); assert.deepEqual(await crowded(page), [], n) }
    for (let i = 0; i < 4; i++) { await clear('home, pick ' + i); await page.getByRole('button', { name: 'Something else' }).click() }
    await rail(page, 'Live TV').click(); await page.locator('.chan').first().waitFor(); await clear('live tv')
    await rail(page, 'Guide').click(); await page.locator('.cell:not(.live):not(.none)').nth(1).click(); await page.locator('.panel').waitFor(); await clear('a programme'); await page.keyboard.press('Escape')
    await rail(page, 'Movies').click(); await clear('movies'); await page.locator('.poster').first().click(); await page.getByRole('button', { name: 'Play', exact: true }).waitFor(); await clear('a movie')
  },
  async 'a channel plays in the corner, then fills the window, then comes back'({ page }) {
    await rail(page, 'Live TV').click(); await page.locator('.groups').getByRole('button', { name: 'Sports', exact: true }).click(); assert.equal((await video(page)).src, '', 'choosing a list starts nothing')
    const tsn = page.locator('.chan', { hasText: 'TSN 1' }); await tsn.click(); await moving(page); assert.equal(await page.locator('.watch').count(), 0)
    const src = (await video(page)).src, at = (await video(page)).at; await tsn.click(); await page.locator('.watch').waitFor(); const v = await video(page); assert.equal(v.src, src, 'it must not load again'); assert.ok(v.at >= at)
    await page.mouse.move(500, 300); await page.mouse.move(520, 320); await page.getByRole('button', { name: 'Add favourite' }).waitFor()
    await page.waitForTimeout(3500); assert.equal(await page.locator('.bottom.in').count(), 0, 'the controls leave when the mouse rests')
    await page.mouse.click(520, 320); await until('one click pauses', async () => (await video(page)).paused); await page.mouse.click(520, 320); await until('and plays again', async () => !(await video(page)).paused)
    await page.mouse.wheel(0, 300); await until('the wheel turns it down', async () => (await video(page)).volume < .99)
    await page.keyboard.press('Escape'); if (await page.locator('.watch').count()) await page.keyboard.press('Escape'); await page.locator('.watch').waitFor({ state: 'detached' }); await moving(page)
    const box = await page.locator('.corner').boundingBox(), stage = await page.locator('.stage').boundingBox(); assert.ok(Math.abs(box.x - stage.x) < 2 && Math.abs(box.width - stage.width) < 2, 'the picture sits in the corner')
    await rail(page, 'Home').click(); await until('leaving Live TV stops it', () => page.locator('video').evaluate(v => !v.getAttribute('src') && v.readyState === 0))
  },
  async 'right click, favourites, and the same after a restart'({ page, url }) {
    await rail(page, 'Live TV').click(); await page.locator('.chan', { hasText: 'CTV Atlantic' }).click({ button: 'right' }); await page.locator('.panel').getByRole('button', { name: 'Add to favourites' }).click(); await page.locator('.panel').waitFor({ state: 'detached' })
    await page.goto('about:blank'); await page.goto(url); await page.getByRole('heading', { name: 'Your channels' }).waitFor(); await page.locator('.now', { hasText: 'CTV Atlantic' }).first().waitFor()
    await rail(page, 'Settings').click(); await page.getByRole('button', { name: /^Sign out/ }).click(); await page.locator('.panel').getByRole('button', { name: 'Sign out' }).click(); await page.getByLabel('Server address').waitFor()
    const left = await page.evaluate(async () => [Object.keys(localStorage).filter(k => /login|fav|recent/i.test(k) && !/^(\[\]|""|null)?$/.test(localStorage[k])), (await indexedDB.databases()).length]); assert.deepEqual(left[0], [], 'nothing personal stays after signing out')
  },
  async 'a channel hidden before its provider renames it stays hidden'({ page, p }) {
    await rail(page, 'Live TV').click(); await page.locator('.chan', { hasText: 'CTV Atlantic' }).waitFor(); await page.getByRole('button', { name: 'Sports', exact: true }).first().click(); await page.locator('.chan', { hasText: 'TSN 1' }).click({ button: 'right' })
    await page.locator('.panel').getByRole('button', { name: /^Hide/ }).click(); await until('it is gone', async () => await page.locator('.chan', { hasText: 'TSN 1' }).count() === 0)
    p.state.rename = [/TSN ?1\b/, 'ARENA PLUS']; await rail(page, 'Settings').click(); await page.getByRole('button', { name: /^Refresh lists now/ }).click(); await page.waitForTimeout(1500); await page.getByRole('button', { name: /^Refresh lists now/ }).waitFor()
    await rail(page, 'Live TV').click(); await page.getByRole('button', { name: 'Sports', exact: true }).first().click(); await page.locator('.chan', { hasText: 'TSN 2' }).waitFor(); assert.equal(await page.locator('.chan', { hasText: /Arena Plus/i }).count(), 0, 'it came back under its new name')
  },
  async 'a movie: play, skip, back, carry on'({ page }) {
    await rail(page, 'Movies').click(); await page.locator('.poster', { hasText: 'Harbour Lights' }).first().click(); await page.getByRole('button', { name: 'Play', exact: true }).click(); await moving(page)
    await page.mouse.move(500, 300); await page.mouse.move(520, 320); const line = await page.getByLabel('Where it is').boundingBox(); await page.mouse.click(line.x + line.width / 2, line.y + line.height / 2); await until('the skip', async () => { const v = await video(page); return v.at > 65 && v.at < 90 }); await moving(page)
    await page.keyboard.press('ArrowRight'); await page.keyboard.press('Escape'); if (await page.locator('.watch').count()) await page.keyboard.press('Escape')
    await page.getByRole('button', { name: /^Resume at 1:/ }).waitFor(); await page.goBack(); await page.getByRole('heading', { name: 'Movies', exact: true }).waitFor()
    await rail(page, 'Home').click(); await page.getByRole('heading', { name: 'Continue watching' }).waitFor()
  },
  async 'an .mkv with Dolby sound, on a plan for one stream'({ page, p }) {
    p.state.limit = 1; p.state.linger = 1200; const heard = () => page.locator('video').evaluate(v => v.webkitAudioDecodedByteCount)
    await rail(page, 'Movies').click(); await page.locator('.poster', { hasText: 'Harbour Lights' }).first().click(); await page.getByRole('button', { name: 'Play', exact: true }).click(); const t0 = Date.now(); await moving(page); if (process.env.SAY) console.log('first picture after', Date.now() - t0, 'ms', p.state.ranges)
    assert.ok(p.state.asked.some(a => a.endsWith('.mkv')), 'the pretend file has to be an .mkv'); await until('its sound is heard', async () => await heard() > 20_000)
    await page.mouse.move(500, 300); await page.mouse.move(520, 320); const line = await page.getByLabel('Where it is').boundingBox()
    for (const [part, from, to] of [[.8, 110, 135], [.3, 40, 60]]) {
      const before = await heard(); await page.mouse.move(520, 320); await page.mouse.click(line.x + line.width * part, line.y + line.height / 2); await until(`the skip to ${part}`, async () => { const v = await video(page); return v.at > from && v.at < to }); await moving(page); await until('sound after the skip', async () => await heard() > before + 20_000)
    }
    if (process.env.SAY) console.log('asked', p.state.asked.filter(a => /mkv/.test(a)).length, 'refused', p.state.refused, 'ranges', p.state.ranges)
    assert.ok(p.state.refused > 0, 'the provider never refused, so this proved nothing')
    assert.equal(await page.locator('.toast.in').count(), 0, 'nothing to complain about'); await page.keyboard.press('Escape')
  },
  async 'a film the provider refuses says so, not that the browser is at fault'({ page, p }) {
    p.state.closedFilms = true; await rail(page, 'Movies').click(); await page.locator('.poster', { hasText: 'Harbour Lights' }).first().click(); await page.getByRole('button', { name: 'Play', exact: true }).click()
    await page.locator('.watch').getByText(/films come from a server browsers aren't allowed to use\. The Windows and TV apps can play it/).waitFor({ timeout: 20_000 })
  },
  async 'a dead stream gives way to the next one'({ page, p }) {
    await rail(page, 'Live TV').click(); const row = page.locator('.chan', { hasText: 'CBC Halifax' }); p.state.asked.length = 0; await row.click(); await moving(page); const first = parseInt(p.state.asked.find(a => a.startsWith('/live')).split('/').pop())
    await rail(page, 'Home').click(); p.state.dead.add(first); p.state.asked.length = 0; await rail(page, 'Live TV').click(); await row.click(); await moving(page); const last = parseInt(p.state.asked.filter(a => a.startsWith('/live')).pop().split('/').pop()); assert.notEqual(last, first)
    for (let i = first - 1; i < first + 60; i++) p.state.dead.add(i); await page.locator('.chan', { hasText: 'Global Halifax' }).click(); await page.locator('.corner .say').getByText(/./).waitFor(); await until('it says why', async () => /[a-z]{3}.*\./i.test(await page.locator('.corner .say').innerText().catch(() => '')) && !/Opening/.test(await page.locator('.corner .say').innerText().catch(() => 'Opening')), 25_000)
  },
  async 'a bad stream is left out the next time'({ page, p }) {
    const ids = () => p.state.asked.filter(a => a.startsWith('/live')).map(a => parseInt(a.split('/').pop())), toast = page.locator('.toast.in', { hasText: "wasn't working" })
    await rail(page, 'Live TV').click(); const row = page.locator('.chan', { hasText: 'CBC Halifax' }), other = page.locator('.chan', { hasText: 'CTV Atlantic' }); p.state.dead.add(1002); p.state.asked.length = 0; await row.click(); await moving(page); assert.equal(ids()[0], 1002); await toast.waitFor(); await toast.waitFor({ state: 'detached' })
    await other.click(); await moving(page); p.state.asked.length = 0; await row.click(); await moving(page); assert.ok(!ids().includes(1002), 'the bad stream was tried again'); assert.equal(await toast.count(), 0)
  },
  async 'one stream at a time, and the last one still counts for a moment'({ page, p }) {
    await rail(page, 'Live TV').click(); p.state.limit = 1; p.state.linger = 1500; let said = 0; await page.exposeFunction('__said', () => { said++ })
    await page.evaluate(() => { new MutationObserver(() => { if (/wasn't working/.test(document.querySelector('.toast')?.textContent ?? '')) window.__said() }).observe(document.body, { subtree: true, childList: true, characterData: true }) })
    for (const n of ['CBC Halifax', 'CTV Atlantic', 'Global Halifax', 'CBC Halifax']) { p.state.asked.length = 0; await page.locator('.chan', { hasText: n }).click(); await moving(page); const ids = new Set(p.state.asked.filter(a => a.startsWith('/live')).map(a => parseInt(a.split('/').pop()))); assert.equal(ids.size, 1, `${n} left its best stream: ${[...ids]}`) }
    assert.ok(p.state.refused > 0, 'the provider never refused, so this proved nothing'); assert.equal(said, 0, 'a good stream was called broken')
  },
  async 'a format the browser lacks, then video the browser may not have'({ page, p }) {
    await rail(page, 'Live TV').click(); const row = page.locator('.chan', { hasText: 'CBC Halifax' }), ids = () => p.state.asked.filter(a => a.startsWith('/live')).map(a => parseInt(a.split('/').pop()))
    p.state.odd.add(1002); p.state.asked.length = 0; await row.click(); await moving(page); assert.equal(ids()[0], 1002); assert.notEqual(ids().pop(), 1002)
    assert.equal(await page.locator('.toast.in', { hasText: "wasn't working" }).count(), 0, 'nothing is wrong with that stream'); await row.click(); await page.locator('.watch').waitFor(); await page.mouse.move(500, 300); await page.mouse.move(520, 320); await page.getByRole('button', { name: 'Stream info' }).click(); await page.getByText('Left out').waitFor(); await page.getByText(/can't play its format/).waitFor()
    await page.keyboard.press('Escape'); if (await page.locator('.watch').count()) await page.keyboard.press('Escape'); p.state.shut = true; await page.locator('.chan', { hasText: 'Global Halifax' }).click(); await page.locator('.corner .say', { hasText: 'blocked by this browser' }).waitFor()
  },
  async 'ready-made lists, hiding a channel and following a team'({ page }) {
    const panel = page.locator('.panel'); await rail(page, 'Settings').click(); await page.getByRole('button', { name: /^Pick your channels/ }).click(); await page.getByRole('button', { name: /^Sports \(CA\)/ }).click(); await page.getByRole('button', { name: /^Done, 1 list/ }).click()
    await rail(page, 'Home').click(); await page.getByRole('heading', { name: 'Sports (CA)' }).waitFor(); await rail(page, 'Live TV').click(); await page.locator('.groups').getByRole('button', { name: 'Sports (CA)' }).click()
    const row = page.locator('.chan', { hasText: 'TSN 2' }); await row.click({ button: 'right' }); await panel.getByRole('button', { name: 'Hide this channel' }).click(); await panel.getByText('TSN 2 is hidden').waitFor(); await panel.getByRole('button', { name: 'Done' }).click(); await row.waitFor({ state: 'detached' })
    await rail(page, 'Settings').click(); await page.getByRole('button', { name: /^Hidden channels/ }).click(); await panel.getByRole('button', { name: /^TSN 2/ }).click(); await rail(page, 'Live TV').click(); await row.waitFor()
    await rail(page, 'Search').click(); await page.getByRole('searchbox').fill('senators'); await page.getByRole('button', { name: /^Follow/ }).click(); await rail(page, 'Home').click(); await page.getByRole('heading', { name: 'Senators', exact: true }).waitFor()
  },
  async 'a show goes on to its next episode, and a programme starts over'({ page, p }) {
    await rail(page, 'Shows').click(); await page.locator('.poster', { hasText: 'Lobster Season' }).first().click(); await page.locator('.episode').first().click(); await moving(page); const wake = async () => { await page.mouse.move(500, 300); await page.mouse.move(520, 330) }
    await wake(); await page.getByRole('button', { name: 'Next episode' }).click(); await moving(page); assert.match(p.state.asked.filter(a => a.startsWith('/series')).pop(), /9102/)
    await page.locator('video').evaluate(v => { v.currentTime = v.duration - 1 }); await until('the third by itself', async () => /9103/.test(p.state.asked.filter(a => a.startsWith('/series')).pop())); await moving(page)
    await page.keyboard.press('Escape'); if (await page.locator('.watch').count()) await page.keyboard.press('Escape'); await page.locator('.watch').waitFor({ state: 'detached' })
    await rail(page, 'Live TV').click(); await page.locator('.chan', { hasText: 'CBC Halifax' }).click({ button: 'right' }); await page.locator('.panel').getByRole('button', { name: /^Start over/ }).click(); await moving(page); assert.match(p.state.asked.filter(a => a.startsWith('/timeshift')).pop(), /^\/timeshift\/\d+\/\d{4}-\d\d-\d\d:\d\d-\d\d\/\d+\.ts$/)
    await wake(); await page.getByRole('button', { name: 'Back to live' }).click(); await moving(page); assert.match(p.state.asked.pop(), /^\/live/)
  },
  async 'choosing a stream is remembered'({ page, p, url }) {
    const live = () => p.state.asked.filter(a => a.startsWith('/live')); await rail(page, 'Live TV').click(); const row = page.locator('.chan', { hasText: 'CBC Halifax' }); await row.click(); await moving(page); await row.click({ button: 'right' })
    await page.locator('.panel').getByRole('button', { name: /^Choose a stream/ }).click(); const list = page.locator('.panel .choice, .panel .choices button'); const n = await list.count(); assert.ok(n >= 3, `${n} choices`); p.state.asked.length = 0; await list.last().click(); await moving(page); const mine = live()[0]
    await page.goto('about:blank'); await page.goto(url); await rail(page, 'Live TV').click(); p.state.asked.length = 0; await page.locator('.chan', { hasText: 'CBC Halifax' }).click(); await moving(page); assert.equal(parseInt(live()[0].split('/').pop()), parseInt(mine.split('/').pop()), 'the choice is remembered')
  },
  async 'every setting opens, says something and closes'({ page }) {
    await rail(page, 'Settings').click(); const rows = page.locator('.settings .list > button'), first = await rows.count(); assert.ok(first >= 15, `${first} settings`); const seen = []
    for (let i = 0; i < first; i++) {
      if (!await page.locator('.settings').count()) { await rail(page, 'Settings').click(); await rows.first().waitFor() } if (i >= await rows.count()) break; const name = (await rows.nth(i).innerText()).split('\n')[0]; if (/^(Countries|Pick your|Mouse|How to)/.test(name)) continue; await rows.nth(i).click(); await page.waitForTimeout(250)
      const open = await page.locator('.panel').count(); if (open) { assert.ok((await page.locator('.panel').innerText()).length > 12, name); assert.deepEqual(await sideways(page), [], name); await page.keyboard.press('Escape'); await page.locator('.panel').waitFor({ state: 'detached' }) } seen.push(name + (open ? '' : '*'))
    }
    if (process.env.SAY) console.log(seen.join(' | ')); assert.ok(seen.length >= 14, `only ${seen.length} were opened`)
  },
  async 'arrow keys alone'({ page }) {
    await page.keyboard.press('ArrowDown'); assert.match(await page.evaluate(() => document.activeElement.textContent), /Watch/); await page.keyboard.press('Enter'); await moving(page)
    await page.waitForTimeout(400); await page.keyboard.press('ArrowLeft'); await page.locator('.drawer').waitFor(); await page.keyboard.press('Escape'); await page.locator('.drawer').waitFor({ state: 'detached' }); assert.equal(await page.locator('.watch').count(), 1)
    const was = await page.title(); await page.keyboard.press('PageDown'); await until('the next channel', async () => await page.title() !== was); await page.keyboard.press('l'); await until('the last one', async () => await page.title() === was)
    await page.keyboard.press('Escape'); if (await page.locator('.watch').count()) await page.keyboard.press('Escape'); await page.keyboard.press('/'); await page.keyboard.type('tsn'); await page.locator('.page:has(.find) .now', { hasText: 'TSN 1' }).first().waitFor(); await page.keyboard.press('ArrowDown'); assert.ok(await page.evaluate(() => document.activeElement.tagName === 'BUTTON'))
  },
  'the guide': async ({ page }) => {
    await rail(page, 'Guide').click(); await page.locator('.cell').first().waitFor(); const cut = () => page.locator('.cell > span').evaluateAll(all => { const names = document.querySelector('.who').getBoundingClientRect().right; return all.filter(e => { const r = e.getBoundingClientRect(), c = e.parentElement.getBoundingClientRect(); return c.right > names + 40 && c.left < innerWidth && e.textContent && r.left < names - 1 }).map(e => e.textContent) }); assert.deepEqual(await cut(), []); await page.locator('.grid').evaluate(e => { e.scrollLeft += 150 }); await page.waitForTimeout(300); assert.deepEqual(await cut(), [], 'names lose their first letters'); await page.getByRole('button', { name: 'Tomorrow evening' }).click(); await page.waitForTimeout(900); const c = await page.locator('.cell:not(.none)').evaluateAll(all => { const e = all.find(x => { const r = x.getBoundingClientRect(); return r.left > 400 && r.right < innerWidth }); const r = e.getBoundingClientRect(); return [r.x + r.width / 2, r.y + r.height / 2] })
    await page.mouse.click(...c); await page.getByRole('button', { name: 'Remind me' }).click(); await page.locator('.cell .icon').first().waitFor()
  },
}
const alone = {
  async 'laptop · what a browser refuses, and the relay'(b, s) {
    const p = provider({ clips, cors: false }), at = await p.start(), r = createServer(async (q, o) => { const a = await relay.fetch(new Request(`http://${q.headers.host}${q.url}`, { method: q.method, headers: q.headers.range ? { range: q.headers.range } : {} }), { KEY }); o.writeHead(a.status, Object.fromEntries(a.headers)); a.body ? Readable.fromWeb(a.body).on('error', () => o.end()).pipe(o) : o.end() }); await new Promise(ok => r.listen(0, '127.0.0.1', ok))
    const { page, errors } = await visit(b, 'laptop', s.url), way = `http://localhost:${r.address().port}`
    try {
      await page.getByLabel('Server address').fill(at); await page.getByLabel('Username').fill('mary'); await page.getByLabel('Password').fill('secret'); await page.getByRole('button', { name: 'Sign in' }).click(); await page.getByRole('heading', { name: 'Ways around it' }).waitFor()
      const set = async a => { await page.getByRole('button', { name: /relay$/ }).click(); await page.getByLabel('Relay address').fill(a); await page.getByRole('button', { name: 'Save' }).click(); await page.getByRole('button', { name: 'Sign in' }).click() }
      await set(`${way}/not-the-right-key-0`); await page.getByText("Your relay didn't accept its key").waitFor(); await set(`${way}/${KEY}`); await page.getByRole('button', { name: 'Start watching' }).click(); await page.getByRole('button', { name: 'Skip for now' }).click()
      await rail(page, 'Live TV').click(); await page.locator('.chan').first().click(); await moving(page)
      const list = await (await fetch(`${way}/${KEY}/${at.replace('://', '/')}/live/mary/secret/1001.m3u8`)).text(); assert.match(list, new RegExp(`^${way}/${KEY}/http/localhost:\\d+/hls/`, 'm'), 'addresses in a playlist go through the relay')
      assert.deepEqual(errors.filter(e => !/CORS|Access-Control/.test(e)), [])
    } finally { await page.context().close(); r.closeAllConnections(); r.close(); p.stop() }
  },
  // The real thing: a secure page and an http provider. Both names lead back to this computer.
  async 'laptop · a browser that blocks an http provider says so, and how to fix it'(b, s) {
    const p = provider({ clips }), at = (await p.start()).replace(/localhost|127\.0\.0\.1/, 'provider.test'), r = createServer(async (q, o) => { const a = await relay.fetch(new Request(`http://${q.headers.host}${q.url.replace('provider.test', 'localhost')}`), { KEY }); o.writeHead(a.status, Object.fromEntries(a.headers)); a.body ? Readable.fromWeb(a.body).on('error', () => o.end()).pipe(o) : o.end() }); await new Promise(ok => r.listen(0, '127.0.0.1', ok))
    const own = await chromium.launch({ channel: 'chrome', args: ['--host-resolver-rules=MAP provider.test 127.0.0.1', '--disable-features=LocalNetworkAccessChecks', '--autoplay-policy=no-user-gesture-required'] }), context = await own.newContext({ viewport: { width: 1440, height: 900 }, serviceWorkers: 'block' })
    await context.route('https://dial.test/**', async w => { const a = await fetch(w.request().url().replace('https://dial.test', new URL(s.url).origin)); await w.fulfill({ status: a.status, headers: Object.fromEntries([...a.headers].filter(([k]) => !/encoding|length/.test(k))), body: Buffer.from(await a.arrayBuffer()) }) })
    const page = await context.newPage(); page.setDefaultTimeout(12_000)
    try {
      await page.goto('https://dial.test/'); const go = () => page.getByRole('button', { name: 'Sign in', exact: true }).click()
      await page.getByLabel('Server address').fill(at); await page.getByLabel('Username').fill('mary'); await page.getByLabel('Password').fill('secret'); await go(); await page.getByRole('heading', { name: 'Allow it in this browser' }).waitFor({ timeout: 30_000 }); if (process.env.SHOT) await page.screenshot({ path: `${process.env.SHOT}/signin.png`, fullPage: true })
      await page.getByRole('button', { name: /relay$/ }).click(); await page.getByLabel('Relay address').fill(`http://localhost:${r.address().port}/${KEY}`); await page.getByRole('button', { name: 'Save' }).click(); await go(); await page.getByRole('button', { name: 'Start watching' }).click(); await page.getByRole('button', { name: 'Skip for now' }).click()
      await rail(page, 'Movies').click(); await page.locator('.poster', { hasText: 'Harbour Lights' }).first().waitFor()
      // Lists are in. Without the relay, nothing gets through any more.
      await rail(page, 'Settings').click(); await page.getByRole('button', { name: /^Relay/ }).click(); await page.getByLabel('Relay address').fill(''); await page.getByRole('button', { name: 'Save' }).click(); assert.equal(await page.locator('.fixit').count(), 0)
      await rail(page, 'Live TV').click(); await page.locator('.chan').first().click(); await page.locator('.corner .say', { hasText: 'This browser is blocking your provider' }).waitFor(); await page.locator('.fixit').first().click()
      await page.locator('.panel', { hasText: 'Insecure content' }).getByRole('button', { name: 'Reload' }).waitFor(); if (process.env.SHOT) await page.screenshot({ path: `${process.env.SHOT}/letin.png` }); await page.keyboard.press('Escape')
      if (process.env.SHOT) await page.screenshot({ path: `${process.env.SHOT}/blocked.png` })
      await page.reload(); await rail(page, 'Movies').click(); await page.locator('.poster', { hasText: 'Harbour Lights' }).first().click(); await page.getByRole('button', { name: /^Play/ }).click()
      await page.locator('.why', { hasText: 'This browser is blocking your provider' }).waitFor(); await page.getByRole('button', { name: 'How to fix it' }).last().waitFor(); if (process.env.SHOT) await page.screenshot({ path: `${process.env.SHOT}/film.png` })
    } finally { await own.close(); r.closeAllConnections(); r.close(); p.stop() }
  },
  // "Insecure content: Allow", set in the browser's own settings the way a person does, has to be enough for everything, on every visit.
  async 'laptop · once an http provider is allowed, it works on every visit'(b, s) {
    const p = provider({ clips }), at = (await p.start()).replace(/localhost|127\.0\.0\.1/, 'provider.test'), dir = await mkdtemp(join(tmpdir(), 'dial-')), home = 'https://dial.test/'
    const open = async () => {
      const c = await chromium.launchPersistentContext(dir, { channel: 'chrome', headless: true, viewport: { width: 1280, height: 720 }, serviceWorkers: 'block', args: ['--host-resolver-rules=MAP provider.test 127.0.0.1', '--disable-features=LocalNetworkAccessChecks', '--autoplay-policy=no-user-gesture-required'] })
      await c.route(/^https?:\/\/dial\.test\//, async w => { const a = await fetch(w.request().url().replace(/^https?:\/\/dial\.test/, new URL(s.url).origin)); await w.fulfill({ status: a.status, headers: Object.fromEntries([...a.headers].filter(([k]) => !/encoding|length/.test(k))), body: Buffer.from(await a.arrayBuffer()) }) })
      const page = c.pages()[0] ?? await c.newPage(); page.setDefaultTimeout(12_000); return { c, page }
    }
    let { c, page } = await open()
    try {
      // Refused at first. The page's own steps, followed to the letter, let it in and carry on with what was typed.
      await page.goto(home); await page.getByLabel('Server address').fill(at); await page.getByLabel('Username').fill('mary'); await page.getByLabel('Password').fill('secret'); await page.getByRole('button', { name: 'Sign in', exact: true }).click()
      const steps = page.locator('.letin'); await steps.waitFor({ timeout: 30_000 }); await c.grantPermissions(['clipboard-read', 'clipboard-write'], { origin: 'https://dial.test' }); await steps.getByRole('button', { name: 'Copy address' }).click(); await steps.getByRole('button', { name: 'Copied' }).waitFor()
      await steps.getByRole('button', { name: 'Reload and sign in' }).click(); await page.getByText('still blocking your provider').waitFor({ timeout: 30_000 })
      const tab = await c.newPage(); await tab.goto(await page.evaluate(() => navigator.clipboard.readText())); await tab.locator('site-details-permission[label="Insecure content"] select#permission').selectOption('allow'); await page.waitForTimeout(500); await tab.close()
      // Once allowed, a server that's off isn't the browser's doing.
      await page.getByLabel('Server address').fill('http://provider.test:9'); await page.getByRole('button', { name: 'Sign in', exact: true }).click(); await steps.waitFor({ timeout: 30_000 })
      await steps.getByRole('button', { name: 'Reload and sign in' }).click(); await page.getByText("Couldn't reach that server.").waitFor({ timeout: 30_000 })
      await page.getByLabel('Server address').fill(at); await page.getByRole('button', { name: 'Sign in', exact: true }).click(); await page.getByRole('button', { name: 'Start watching' }).waitFor({ timeout: 30_000 }); assert.equal(await page.evaluate(() => sessionStorage.length), 0, 'nothing typed is left behind')
      await page.getByRole('button', { name: 'Start watching' }).click(); await page.getByRole('button', { name: 'Skip for now' }).click(); await page.locator('.featured').waitFor()
      for (const visit of ['first', 'second']) {
        if (visit === 'second') { await c.close(); ({ c, page } = await open()); await page.goto(home); await page.locator('.featured').waitFor() }
        await rail(page, 'Live TV').click(); await page.locator('.chan', { hasText: 'CBC Halifax' }).first().click(); await moving(page)
        const n = p.state.asked.length; await rail(page, 'Settings').click(); await page.getByRole('button', { name: /^Refresh lists now/ }).click(); await until('the lists are asked for again', async () => p.state.asked.length > n + 4)
        await page.waitForTimeout(1500); assert.equal(await page.locator('.fixit').count(), 0, `no notice about blocking on the ${visit} visit`)
      }
    } finally { await c.close(); p.stop(); await rm(dir, { recursive: true, force: true, maxRetries: 5 }).catch(() => {}) }
  },
  async 'laptop · a wrong password, a sleeping server, then in'(b, s) {
    const p = provider({ clips }), at = await p.start(), { page } = await visit(b, 'laptop', s.url), go = async (a, w) => { await page.getByLabel('Server address').fill(a); await page.getByLabel('Username').fill('mary'); await page.getByLabel('Password').fill(w); await page.getByRole('button', { name: 'Sign in' }).click() }
    try {
      await go(at, 'nope'); await page.getByText("That username or password isn't right.").waitFor(); assert.equal(await page.getByLabel('Password').inputValue(), 'nope', 'what was typed stays'); await page.getByLabel('Password').fill('nop'); assert.equal((await page.locator('.wrong').innerText()).trim(), '', 'the message goes once it is being put right')
      await go('http://localhost:9', 'secret'); await page.getByText("Couldn't reach that server.").waitFor(); await go('not an address', 'secret'); await until('it says so', async () => (await page.locator('.wrong').innerText()).trim().length > 10); await go(at, 'secret'); await page.getByRole('button', { name: 'Start watching' }).waitFor()
    } finally { await page.context().close(); p.stop() }
  },
  async "laptop · movies that are late or don't come say so, and can be asked for again"(b, s) {
    const p = provider({ clips }), at = await p.start(), { page } = await visit(b, 'laptop', s.url), shot = async n => { if (process.env.SHOT) await page.waitForTimeout(400), await page.screenshot({ path: `${process.env.SHOT}/${n}.png` }) }; page.setDefaultTimeout(12_000)
    let arrive; p.state.moviesHeld = new Promise(ok => { arrive = ok }); p.state.movies = 'fail'
    try {
      await signIn(page, at); await rail(page, 'Movies').click(); await page.getByText('Your movies are on the way').waitFor(); await shot('coming')
      arrive(); await page.getByText("Your movies didn't arrive").waitFor(); await shot('missed'); const ended = () => until('the refresh ends', async () => !await page.locator('.busy').count()); await ended()
      // Opening Dial again tries by itself, and a press on the button meanwhile stays on this page.
      p.state.moviesHeld = new Promise(ok => { arrive = ok }); await page.reload(); await rail(page, 'Movies').click(); await page.getByText('Your movies are on the way').waitFor(); await page.locator('.empty .btn').click({ force: true })
      await page.getByRole('button', { name: 'Trying again…' }).waitFor(); await shot('trying'); arrive(); await page.getByText("Your movies didn't arrive").waitFor(); await ended(); const live = () => p.state.asked.filter(a => a === 'get_live_streams').length, was = live()
      p.state.movies = ''; await page.getByRole('button', { name: 'Try again' }).click(); const film = page.locator('.poster', { hasText: 'Harbour Lights' }).first(); await film.waitFor(); assert.equal(live(), was, 'only what was missing is asked for')
      // An empty answer later on doesn't take them away.
      p.state.movies = 'empty'; const n = p.state.asked.length; await rail(page, 'Settings').click(); await page.getByRole('button', { name: /^Refresh lists now/ }).click(); await until('the lists are asked for again', async () => p.state.asked.slice(n).includes('get_series')); await until('the refresh ends', async () => !await page.locator('.busy').count())
      await page.reload(); await rail(page, 'Movies').click(); await film.waitFor()
    } finally { await page.context().close(); p.stop() }
  },
  async "laptop · talk on a sports channel doesn't wear a film's poster"(b, s) {
    const p = provider({ clips, pictures: true }), at = await p.start(), { page } = await visit(b, 'laptop', s.url)
    try {
      await signIn(page, at); await rail(page, 'Live TV').click(); await page.locator('.groups').getByRole('button', { name: 'Sports', exact: true }).click(); await page.locator('.chan', { hasText: 'TSN 3' }).click()
      await page.locator('.story .airing', { hasText: 'The Quiet Orchard' }).waitFor(); assert.equal(await page.locator('.story .airing img').count(), 0)
    } finally { await page.context().close(); p.stop() }
  },
  async 'laptop · a provider that only sends HLS'(b, s) {
    const p = provider({ clips }); p.state.formats = ['m3u8']; const at = await p.start(), { page, errors } = await visit(b, 'laptop', s.url)
    try { await signIn(page, at); await rail(page, 'Live TV').click(); await page.locator('.chan', { hasText: 'CBC Halifax' }).click(); await moving(page); assert.match(p.state.asked.find(a => a.startsWith('/live')), /m3u8$/); await page.locator('.chan', { hasText: 'CTV Atlantic' }).click(); await moving(page); assert.deepEqual(errors, []) } finally { await page.context().close(); p.stop() }
  },
  async 'laptop · opens without internet'(b) {
    const p = provider({ clips }), at = await p.start(), s = await site(), { page } = await visit(b, 'laptop', s.url + '?sw')
    try { await signIn(page, at); await page.evaluate(() => navigator.serviceWorker.ready); await page.waitForTimeout(500); s.stop(); p.stop(); await page.goto('about:blank'); await page.goto(s.url + '?sw'); await page.locator('.featured').waitFor(); await rail(page, 'Live TV').click(); await page.locator('.chan').first().waitFor() } finally { await page.context().close() }
  },
}
/** Every page on a phone: nothing off the side, holding opens the menu, the picture on top with the channels under it. */
for (const screen of ['small', 'iphone']) alone[`${screen} · every page fits, and holding a channel`] = async (b, s) => {
  const p = provider({ clips, pictures: true }), at = await p.start(), { page, errors } = await visit(b, screen, s.url), fits = async n => assert.deepEqual(await sideways(page), [], n), tool = n => page.locator('.tools').getByRole('button', { name: n })
  try {
    await fits('sign in'); await signIn(page, at, true); await page.getByRole('button', { name: 'Skip for now' }).waitFor(); await fits('pick'); await page.getByRole('button', { name: 'Skip for now' }).click(); await page.locator('.featured').waitFor(); await fits('Home')
    for (const t of ['Live TV', 'Guide', 'Movies', 'Shows']) { await rail(page, t).tap(); await page.waitForTimeout(300); await fits(t) }
    await page.locator('.poster').first().tap(); await page.locator('.episode').first().waitFor(); await fits('a show'); await page.getByRole('button', { name: 'Back', exact: true }).tap(); await tool('Search').tap(); await page.getByRole('searchbox').fill('harb'); await page.waitForTimeout(400); await fits('search'); await tool('Settings').tap(); await fits('settings')
    await page.getByRole('button', { name: /^Best quality/ }).tap(); await fits('a panel'); await page.getByRole('button', { name: 'Close' }).tap(); await rail(page, 'Live TV').tap()
    const row = page.locator('.chan').nth(1), hold = async f => row.evaluate((e, f) => { const r = e.getBoundingClientRect(), o = { bubbles: true, cancelable: true, pointerType: 'touch', clientX: r.x + 80, clientY: r.y + 20 }; e.dispatchEvent(new PointerEvent(f, o)) }, f)
    await hold('pointerdown'); await page.locator('.panel').waitFor(); await hold('pointerup'); await row.evaluate(e => e.click()); await page.waitForTimeout(200); assert.equal(await page.locator('.panel').count(), 1, 'letting go must not open the channel'); assert.equal(await page.locator('.watch').count(), 0); await page.getByRole('button', { name: 'Close' }).tap()
    await row.tap(); await page.locator('.over.tall').waitFor(); await fits('the player'); if (screen === 'small') { await moving(page); const v = await page.locator('.stage').boundingBox(); assert.ok(v.y < 2 && Math.abs(v.height - v.width * 9 / 16) < 2, 'the picture is on top') }
    await page.evaluate(() => history.back()); await page.locator('.watch').waitFor({ state: 'detached' }); assert.deepEqual(errors.filter(e => !/interactive-widget/.test(e)), [])
  } finally { await page.context().close(); p.stop() }
}

const s = await site(), edge = await launch(SCREENS.laptop), safari = await launch(SCREENS.iphone), results = []
const run = async (name, f) => { const t = Date.now(); try { await f(); results.push(true); console.log(`ok    ${name} (${((Date.now() - t) / 1000).toFixed(1)} s)`) } catch (e) { results.push(false); console.log(`FAIL  ${name}\n      ${String(e.stack ?? e).split('\n').slice(0, 9).join('\n      ')}`) } }
const jobs = [...Object.entries(walks).map(([n, f]) => [`laptop · ${n}`, async () => {
  const p = provider({ clips }), at = await p.start(), { page, errors, ctx } = await visit(edge, 'laptop', s.url), hosts = new Set(); page.setDefaultTimeout(12_000)
  ctx.on('request', r => { if (/^http/.test(r.url())) hosts.add(new URL(r.url()).host) })
  try { p.state.mkv = /mkv|refuses says/.test(n); await signIn(page, at); await f({ page, p, url: s.url }); assert.deepEqual(errors.filter(e => !((p.state.shut || p.state.closedFilms) && /CORS/.test(e))), []); assert.deepEqual([...hosts].filter(h => ![new URL(s.url).host, new URL(at).host, 'raw.githubusercontent.com', 'api.tvmaze.com'].includes(h)), [], 'no other site is asked') } finally { await ctx.close(); p.stop() }
}]), ...Object.entries(alone).map(([n, f]) => [n, () => f(n.startsWith('iphone') ? safari : edge, s)])].filter(([n]) => n.includes(only))
// Three at a time: more, and the pictures start to stutter.
await Promise.all([0, 1, 2].map(async () => { for (let j; (j = jobs.shift());) await run(...j) }))
await edge.close(); await safari.close(); s.stop(); const bad = results.filter(r => !r).length; console.log(bad ? `${bad} of ${results.length} failed` : `All ${results.length} passed`); process.exit(bad ? 1 : 0)
