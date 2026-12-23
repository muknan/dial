// One player for the corner preview and full screen: providers allow a single connection, and opening one never reloads.
import { signal } from '@preact/signals'
import type Hls from 'hls.js'
import type Mpegts from 'mpegts.js'
import type { Film } from './film'
import * as lib from './library'
import * as net from './net'
import { prefs } from './prefs'
import type { Channel, Copy, Episode, Programme, Title } from './types'
import { cinema, rank } from '../rules/rules.mjs'

export type Item =
  | { kind: 'live'; channel: Channel }
  /** A programme that is still on is recorded only up to now, so it plays in parts: this one is [from] to [until]. */
  | { kind: 'replay'; channel: Channel; programme: Programme; from: number; until: number }
  | { kind: 'movie'; title: Title; copies: Copy[] }
  | { kind: 'show'; title: Title; episodes: Episode[]; index: number }
export type Status = 'idle' | 'opening' | 'playing' | 'waiting' | 'failed'
export const FITS = { contain: 'Fit', cover: 'Zoom to fill', fill: 'Stretch' }
export type Fit = keyof typeof FITS
/** [own]: Dial reads the file itself and feeds the browser, instead of only giving it the address. */
interface Try { id: number; url: string; hls: boolean; own?: boolean }
/** [blocked]: the browser itself kept the video from us, or nothing answered; it doesn't say which. */
interface Failure { code?: number; decoder?: boolean; missing?: boolean; blocked?: boolean }
const MINUTE = 60_000

export const video = document.createElement('video')
video.playsInline = true; video.preload = 'auto'; video.setAttribute('aria-label', 'Picture'); video.setAttribute('x-webkit-airplay', 'allow')

export const item = signal<Item | null>(null)
export const status = signal<Status>('idle')
export const problem = signal('')
/** A short line worth showing, like "Trying stream 2 of 3"; the screen clears it. */
export const notice = signal('')
export const paused = signal(false)
export const size = signal({ w: 0, h: 0 })
export const position = signal(0); export const duration = signal(0)
export const fit = signal<Fit>('contain')
export const speed = signal(1)
/** When the sleep timer stops playback; 0 is off. */
export const sleepAt = signal(0)
export const current = signal(0)
export const full = signal(false)
export const volume = signal(prefs.volume.value / 100); export const muted = signal(false)
/** The browser won't play sound until the page has been touched once. */
export const hushed = signal(false)
export const trackVersion = signal(0)

// What this browser can take. Apple's browsers play HLS by themselves; the rest get the plain stream, which starts sooner.
const media = (window as any).MediaSource ?? (window as any).ManagedMediaSource
const nativeHls = !!video.canPlayType('application/vnd.apple.mpegurl') && /apple/i.test(navigator.vendor)
const canTs = !nativeHls && !!media?.isTypeSupported?.('video/mp4; codecs="avc1.42E01E,mp4a.40.2"')

let queue: Try[] = []; let at = 0; let reopened = 0; let started = false; let resumeAt = 0
let opening = 0; let watchdog = 0; let ticker = 0; let run = 0
let hls: Hls | null = null; let ts: Mpegts.Player | null = null; let film: Film | null = null
/** The film server doesn't let web pages read its files, so there's no use in asking it again. */
let filmsShut = false
/** What went wrong with each try of this opening, by its place in the queue. */
let trouble = new Map<number, Failure>()
/** When the last connection was closed. Providers go on counting it for a few seconds, and refuse the next one meanwhile. */
let hungUp = 0; let never = false; let waits = 0; const COUNTED = 12_000

export const channel = (): Channel | null => { const i = item.value; return i && 'channel' in i ? i.channel : null }
export const isLive = () => item.value?.kind === 'live'

// ---- Opening things ----

const both = (ids: number[], url: (id: number, hls: boolean) => string): Try[] => {
  const first = !canTs || prefs.hlsOnly.value || prefs.form.value === 'hls'
  const a = ids.map(id => ({ id, url: url(id, first), hls: first }))
  // A stream that won't open one way may still open the other.
  return canTs ? [...a, ...ids.slice(0, 2).map(id => ({ id, url: url(id, !first), hls: !first }))] : a
}

/** Shows the channel at once but waits a moment before connecting, so stepping through channels doesn't open ten streams. */
export function live(c: Channel, settle = 0) {
  if (isLive() && channel()?.key === c.key && status.value !== 'failed' && status.value !== 'idle') return
  saveNow(); const l = lib.login.value; if (!l) return
  begin({ kind: 'live', channel: c }, settle, 0, () => both(lib.ranked(c).map(s => s.id), (id, h) => net.liveUrl(l, id, h)))
}
/** How far the recording of a programme goes: its end, or the last full minute while it's still on. */
const recorded = (p: Programme) => Math.min(p.stop, Math.floor(Date.now() / MINUTE) * MINUTE)
export function catchUp(c: Channel, p: Programme, from = p.start) {
  saveNow(); if (!lib.login.value) return
  const until = recorded(p); if (until < p.stop && until - from < MINUTE) return caughtUp(c)
  const i = { kind: 'replay' as const, channel: c, programme: p, from, until }
  begin(i, 0, 0, () => parts(i)); position.value = before(); duration.value = until - p.start
}
const parts = (i: { channel: Channel; from: number; until: number }) => both(lib.replaySources(i.channel).map(s => s.id), (id, h) => net.catchUpUrl(lib.login.value!, id, i.from, i.until, prefs.clock.value, h))
/** Where this part starts inside the programme; position and duration count from the programme's start. */
const before = () => { const i = item.value; return i?.kind === 'replay' ? i.from - i.programme.start : 0 }
function caughtUp(c: Channel) { live(c); notice.value = "You're all caught up. This is live." }

/** Every copy the way most likely to work, then the first two the other way. */
function files(all: { id: number; ext: string; url: string }[]): Try[] {
  const by = (own: boolean) => (f: { id: number; ext: string; url: string }) => ({ id: f.id, url: f.url, hls: false, own })
  if (!media) return all.map(by(false))
  const own = (ext: string) => !filmsShut && !/^(ts|avi|wmv|flv)$/i.test(ext) && !(nativeHls && /^(mp4|m4v|mov)$/i.test(ext))
  return [...all.map(f => by(own(f.ext))(f)), ...all.slice(0, 2).filter(f => !/^(ts|avi|wmv|flv)$/i.test(f.ext)).map(f => by(!own(f.ext))(f))]
}

export function movie(t: Title, copies: Copy[], startAt = 0) {
  saveNow(); const l = lib.login.value; if (!l) return
  begin({ kind: 'movie', title: t, copies }, 0, startAt, () => files(copies.map(c => ({ id: c.id, ext: c.ext, url: net.fileUrl(l, 'MOVIE', c.id, c.ext) }))))
}
export function episode(t: Title, episodes: Episode[], index: number, startAt = 0) {
  saveNow(); const l = lib.login.value; if (!l) return; const e = episodes[index]
  begin({ kind: 'show', title: t, episodes, index }, 0, startAt, () => files([{ id: e.id, ext: e.ext, url: net.fileUrl(l, 'SHOW', e.id, e.ext) }]))
}

let asked = false
function begin(i: Item, settle: number, startAt: number, find: () => Try[]) {
  clearTimeout(opening); clearTimeout(watchdog); clearInterval(ticker)
  item.value = i; problem.value = ''; status.value = 'opening'; paused.value = false; size.value = { w: 0, h: 0 }; position.value = startAt; duration.value = 0; resumeAt = startAt
  if (speed.value !== 1) playAt(1)
  close(); title(i)
  const go = () => { queue = find(); at = 0; reopened = 0; waits = 0; asked = false; trouble = new Map(); queue.length ? connect() : fail("This isn't available to play.") }
  // Straight away when it can be: Safari only plays sound for what a tap itself starts.
  if (settle) opening = window.setTimeout(go, settle); else go()
}

function close() {
  if ((started || ts || hls || film) && !never) hungUp = Date.now()
  run++; started = false; never = false
  try { hls?.destroy() } catch { /* already gone */ } try { ts?.destroy() } catch { /* already gone */ }
  film?.close(); hls = null; ts = null; film = null
  if (video.src || video.srcObject) { video.pause(); video.removeAttribute('src'); video.srcObject = null; video.load() }
}

/** Once the player has finished saying what went wrong: it can't be taken down in the middle of that. */
const after = (me: number, why: Failure) => { setTimeout(() => { if (me === run) failed(why) }, 0) }

async function connect() {
  close(); const me = run; const t = queue[at]; const live = isLive()
  current.value = t.id; status.value = 'opening'; hear(); watch(live ? 12_000 : 25_000)
  const isTs = /\.ts$/.test(t.url)
  if (t.own) watch(40_000)
  try {
    if (t.hls && !nativeHls) {
      const { default: H } = await import('hls.js'); if (me !== run) return
      hls = new H({ startPosition: resumeAt ? resumeAt / 1000 : -1, manifestLoadingMaxRetry: 1, levelLoadingMaxRetry: 2, enableWorker: false })
      hls.on(H.Events.ERROR, (_, d) => { if (d.fatal && me === run) after(me, { code: d.response?.code, missing: d.response?.code === 404, decoder: d.type === 'mediaError' || /codec/i.test(d.details), blocked: d.type === 'networkError' && !d.response?.code && !/timeout/i.test(d.details) }) })
      for (const e of [H.Events.AUDIO_TRACKS_UPDATED, H.Events.SUBTITLE_TRACKS_UPDATED, H.Events.MANIFEST_PARSED]) hls.on(e as any, () => { trackVersion.value++ })
      hls.loadSource(t.url); hls.attachMedia(video)
    } else if (isTs && canTs) {
      const { default: M } = await import('mpegts.js') as unknown as { default: typeof Mpegts }; if (me !== run) return
      M.LoggingControl.enableAll = false
      ts = M.createPlayer({ type: 'mpegts', isLive: live, url: t.url }, { enableWorker: false, lazyLoad: false, autoCleanupSourceBuffer: true, stashInitialSize: 128 * 1024, referrerPolicy: 'no-referrer' } as any)
      ts.on(M.Events.ERROR, (type: string, detail: string, info: any) => { if (me !== run) return; const code = info?.code > 99 ? info.code : 0; after(me, { code, missing: code === 404, decoder: type === 'MediaError', blocked: type === 'NetworkError' && !code && !/timeout/i.test(detail) }) })
      ts.on(M.Events.LOADING_COMPLETE, () => { if (me === run && live) setTimeout(() => { if (me === run) hiccup() }, 1500) })
      ts.attachMediaElement(video); ts.load()
    } else if (t.own) {
      const { Film } = await import('./film'); if (me !== run) return
      film = new Film(video, t.url, resumeAt / 1000, {
        ready: () => { trackVersion.value++ },
        silent: f => { if (me === run) notice.value = `There's no sound: this copy's is ${f || 'in a format'} that browsers can't play. "Not working?" tries another copy.` },
        fail: why => { if (why.blocked) filmsShut = true; after(me, why) },
      })
    } else { video.src = t.url; if (resumeAt) video.addEventListener('loadedmetadata', () => { if (me === run) video.currentTime = resumeAt / 1000 }, { once: true }) }
  } catch { if (me === run) failed({}); return }
  play()
}
function play() {
  hushed.value = false
  video.play()?.catch(e => { if (e?.name !== 'NotAllowedError') return; hushed.value = true; video.muted = true; video.play().catch(() => { paused.value = true }) })
}
/** Nothing on screen after [limit] means this stream is dead, even if the server never says so. */
function watch(limit: number) { clearTimeout(watchdog); watchdog = window.setTimeout(() => failed({}), limit) }

export function tryAgain() { if (!queue.length) return; at = 0; reopened = 0; waits = 0; trouble = new Map(); problem.value = ''; clearTimeout(opening); connect() }

const copiesOf = () => new Set(queue.map(t => t.id)).size
/** "Not working?": moves to the next stream, or opens the only one again, and says which. */
export function notWorking() {
  if (!queue.length) return
  clearTimeout(opening); clearTimeout(watchdog); problem.value = ''; reopened = 0; waits = 0
  if (!isLive()) resumeAt = Math.max(resumeAt, position.value - before())
  const what = isLive() ? 'stream' : 'copy'; const all = copiesOf()
  if (all === 1 && queue.length === 1) notice.value = `There's only one ${what} of this, so it's being opened again.`
  else {
    const c = channel()
    if (isLive() && all > 1) { lib.streamFailed(queue[at].id); if (c && lib.pinnedSource(c) === queue[at].id) lib.pin(c, null) }
    at = (at + 1) % queue.length
    notice.value = at === 0 ? `That was the last ${what}. Starting again with the first.` : at >= all ? `Opening it another way. Press again if it's still not right.` : `Trying ${what} ${at + 1} of ${all}. Press again if it's still not right.`
  }
  connect()
}
/** The viewer picked a particular stream: use it now and from now on. Null goes back to automatic. */
export function useStream(id: number | null) { const c = channel(); if (!c) return; lib.pin(c, id); item.value = null; live(c) }

// ---- What the picture reports ----

function firstFrame() {
  if (started || !item.value || status.value === 'idle') return
  started = true; waits = 0; clearTimeout(watchdog); status.value = 'playing'; problem.value = ''; measure()
  if (isLive() && at < copiesOf()) remember()
  if (item.value.kind === 'replay') lib.replayed(current.value, true)
  if (queue[at] && canTs && !prefs.hlsOnly.value && item.value.kind !== 'movie' && item.value.kind !== 'show') { const f = queue[at].hls ? 'hls' : 'ts'; if (at > 0 && f !== prefs.form.value) prefs.form.value = f }
  if (prefs.captions.value) for (const t of tracks(true).slice(0, 1)) choose(true, t.id)
  clearInterval(ticker); let n = 0
  ticker = window.setInterval(() => {
    const i = item.value; if (!i) return
    position.value = before() + video.currentTime * 1000; duration.value = i.kind === 'replay' ? recorded(i.programme) - i.programme.start : Number.isFinite(video.duration) ? video.duration * 1000 : 0
    if (++n % 20 === 0) saveNow()
    if (n === 40) reopened = 0 // ten good seconds: forgive earlier hiccups
    if (n === 40 && full.value && i.kind === 'live') lib.watched(i.channel)
    if (sleepAt.value && Date.now() >= sleepAt.value) { sleepAt.value = 0; stop(); notice.value = 'Sleep timer ended. Good night.' }
  }, 250)
}
function measure() { const w = video.videoWidth, h = video.videoHeight; if (!h) return; if (h !== size.value.h || w !== size.value.w) size.value = { w, h }; if (isLive() && started) lib.streamPlayed(current.value, h) }
video.addEventListener('playing', () => {
  // The first picture, not just the first sound; a radio channel has no picture to wait for.
  const me = run; const seen = () => { if (me === run) firstFrame() }
  if (started) { status.value = 'playing'; clearTimeout(watchdog) } else if ('requestVideoFrameCallback' in video && video.videoWidth) { video.requestVideoFrameCallback(seen); setTimeout(seen, 1500) } else seen()
})
video.addEventListener('resize', measure)
video.addEventListener('waiting', () => { if (started && !video.paused) { status.value = 'waiting'; watch(isLive() ? 10_000 : 30_000) } })
video.addEventListener('pause', () => { if (started && !video.ended) paused.value = true })
video.addEventListener('play', () => { paused.value = false })
video.addEventListener('ended', () => {
  const i = item.value; if (!i || !started) return
  if (i.kind === 'live') return hiccup()
  if (i.kind === 'replay' && i.until < i.programme.stop) return catchUp(i.channel, i.programme, i.until)
  position.value = duration.value; saveNow(true)
  if (i.kind === 'show' && i.index + 1 < i.episodes.length && prefs.autoNext.value) next(); else stop()
})
video.addEventListener('error', () => { if (item.value && !ts && !hls && video.error && video.getAttribute('src')) { film?.close(); failed(film ? { decoder: true } : { decoder: video.error.code === 3, missing: video.error.code === 4 }) } })
video.textTracks?.addEventListener?.('addtrack', () => { trackVersion.value++ })

/** Streams that were really broken go to the back for a while. A refusal or a blocked one says nothing about the stream. */
function remember() { for (const [n, why] of trouble) if (queue[n] && !refused(why) && !why.blocked) lib.streamFailed(queue[n].id) }
const refused = (why: Failure) => why.code === 401 || why.code === 403 || why.code === 429 || !!why.code && why.code >= 456 && why.code <= 458

function failed(why: Failure): void {
  clearTimeout(watchdog); const i = item.value; if (!i || !queue.length || status.value === 'failed') return
  if (!navigator.onLine) return fail("You're not connected to the internet.")
  // Nothing got through at all: it may be the browser, not the stream. No other copy would do any better then.
  if (!asked && !started && (why.blocked || why.missing && !why.code)) { asked = true; const me = run; lib.checkShut().then(yes => { if (me === run) yes ? fail("This browser is blocking your provider, because its address starts with http.") : failed(why) }); return }
  if (i.kind !== 'live') resumeAt = Math.max(resumeAt, position.value - before())
  // It was playing a moment ago: reconnect to the same stream before giving up on it.
  if (started && !why.decoder) return hiccup()
  // Turned away just after closing another stream: the provider may still be counting that one. Ask again before blaming this one.
  never = true; const mute = why.blocked || why.missing && !why.code
  if (waits < 5 && Date.now() - hungUp < COUNTED && (refused(why) || why.code === 503 || why.code === 509 || mute && waits < 2)) { waits++; clearTimeout(opening); opening = window.setTimeout(connect, 500 + 400 * waits); watch(15_000); return }
  const all = copiesOf(); const more = at + 1 < queue.length
  trouble.set(at, why)
  if (i.kind === 'replay') {
    // The first part played, so the recording has simply not got any further yet.
    if (why.missing && i.from > i.programme.start && i.until < i.programme.stop && !more) return caughtUp(i.channel)
    if (why.missing && i.from === i.programme.start) lib.replayed(queue[at].id, false)
  }
  if (more) {
    at++; reopened = 0; const its = !why.decoder && !why.blocked && !refused(why)
    if (at < all && (its || i.kind !== 'live' && !why.blocked)) notice.value = i.kind === 'live' ? "That stream wasn't working, so this is the next best one." : "That copy wasn't working. Trying another."
    return void connect()
  }
  if (i.kind === 'live') remember()
  const n = prefs.connections.value, every = (f: (w: Failure) => unknown) => trouble.size > 0 && [...trouble.values()].every(f)
  fail(refused(why) && n > 0 && n < 3 ? `Your provider refused this stream. Your plan allows ${n === 1 ? 'one stream' : `${n} streams`} at a time, so check nothing else is playing.`
    : why.decoder || every(w => w.decoder || w.blocked) && [...trouble.values()].some(w => w.decoder) ? `This browser can't play the format of this ${i.kind === 'live' ? 'channel' : 'video'}. The Windows and TV apps can.`
    : [...trouble.values()].some(w => w.blocked) && every(w => w.blocked || w.missing && !w.code) ? `Your provider's lists work here, but its ${i.kind === 'movie' || i.kind === 'show' ? 'films come from a server browsers aren\'t allowed to use' : 'video is blocked by this browser'}. The Windows and TV apps can play it${lib.relay.value ? '' : ', or set up a relay in Settings'}.`
    : i.kind !== 'live' && why.code && !why.missing ? `Your provider's server refused this (error ${why.code}). Try again in a moment.`
    : i.kind === 'live' ? all > 1 ? `None of this channel's ${all} streams are working right now.` : "This channel isn't working right now."
    : i.kind === 'replay' ? why.missing ? 'Your provider has no recording of this programme.' : "This programme can't be replayed right now."
    : /avi|wmv|flv/i.test(i.kind === 'movie' ? i.copies.find(c => c.id === current.value)?.ext ?? '' : i.episodes[i.index].ext) ? "This browser can't play the kind of file your provider has for this. The Windows and TV apps can."
    : "This couldn't be played. Your provider's copy may be missing.")
}
function hiccup(): void {
  if (reopened >= 2) { started = false; reopened = 0; return failed({}) }
  reopened++; status.value = 'waiting'; const i = item.value!
  // Servers can't jump inside a recording: ask for one that starts at the minute it broke off.
  if (i.kind === 'replay') { const from = i.programme.start + Math.floor(position.value / MINUTE) * MINUTE; if (from > i.from && from < i.until) { const n = { ...i, from }; item.value = n; queue = parts(n); at = Math.min(at, Math.max(0, queue.length - 1)); resumeAt = 0 } }
  clearTimeout(opening); opening = window.setTimeout(connect, 400 * reopened)
}
function fail(say: string) { notice.value = ''; clearInterval(ticker); clearTimeout(watchdog); close(); problem.value = say; status.value = 'failed' }

// A phone that was away comes back to live TV that has gone stale: open it again.
let left = 0
document.addEventListener('visibilitychange', () => {
  if (document.hidden) { left = Date.now(); saveNow() } else if (isLive() && status.value !== 'failed' && Date.now() - left > 20_000 && (video.paused || video.readyState < 3)) { reopened = 0; connect() }
})
addEventListener('pagehide', () => { saveNow() })

// ---- Controls ----

export function togglePause() { if (video.paused) { if (isLive() && ts) { reopened = 0; connect() } else play() } else video.pause(); if (hushed.value) unhush() }
export function unhush() { hushed.value = false; hear(); video.play().catch(() => {}) }
export function seek(to: number) {
  const i = item.value; if (!i || i.kind === 'live') return
  const t = Math.max(0, Math.min(to, Math.max(0, duration.value - 1000))), here = t - before()
  if (i.kind === 'replay' && (!started || ![...Array(video.buffered.length).keys()].some(n => here / 1000 >= video.buffered.start(n) && here / 1000 <= video.buffered.end(n)))) {
    // A recording is asked for by the minute: land on the next one going on, the one before going back.
    const minute = Math.floor((t > position.value ? t + MINUTE - 1 : t) / MINUTE) * MINUTE
    return catchUp(i.channel, i.programme, Math.max(i.programme.start, Math.min(i.programme.start + minute, i.programme.stop - MINUTE)))
  }
  position.value = t; resumeAt = here; video.currentTime = here / 1000
}
export function loud(v: number) { volume.value = Math.max(0, Math.min(1, v)); muted.value = false; prefs.volume.value = Math.round(volume.value * 100); hear() }
export function mute() { if (volume.value === 0) loud(.5); else { muted.value = !muted.value; hear() } }
function hear() { const on = !muted.value && !hushed.value && (full.value || prefs.previewSound.value); video.volume = volume.value; video.muted = !on }
prefs.previewSound.subscribe(() => hear())
export function setFull(on: boolean) { full.value = on; hear(); if (!on) fit.value = 'contain' }
export function playAt(v: number) { speed.value = v; video.playbackRate = v; video.defaultPlaybackRate = v }
export const sleepIn = (minutes: number) => { sleepAt.value = minutes ? Date.now() + minutes * MINUTE : 0 }
export function next() { const i = item.value; if (i?.kind === 'show' && i.index + 1 < i.episodes.length) episode(i.title, i.episodes, i.index + 1) }
export function previous() { const i = item.value; if (i?.kind === 'show' && i.index > 0) episode(i.title, i.episodes, i.index - 1) }
export function stop() {
  saveNow(); clearTimeout(opening); clearTimeout(watchdog); clearInterval(ticker); close()
  item.value = null; queue = []; status.value = 'idle'; problem.value = ''; paused.value = false; current.value = 0; hushed.value = false
  if ('mediaSession' in navigator) navigator.mediaSession.metadata = null
}
/** Where we are in a movie or episode, so it can be picked up later. The first half minute doesn't count. */
function saveNow(finished = false) {
  const i = item.value; if (!i || !started && !finished || i.kind !== 'movie' && i.kind !== 'show') return
  const d = Number.isFinite(video.duration) ? video.duration * 1000 : 0, pos = finished ? d : video.currentTime * 1000; if (d <= 0 || pos < 30_000) return
  const base = { key: i.title.key, kind: i.title.kind, name: i.title.name, poster: i.title.poster, position: Math.round(pos), duration: Math.round(d), at: Date.now() }
  if (i.kind === 'movie') { const c = i.copies.find(c => c.id === current.value); if (c) lib.saveProgress({ ...base, id: c.id, ext: c.ext, season: 0, episode: 0, label: '' }) }
  else { const e = i.episodes[i.index]; lib.saveProgress({ ...base, id: e.id, ext: e.ext, season: e.season, episode: e.number, label: e.title }) }
}

// ---- Sound and captions ----

export interface Track { id: string; label: string; on: boolean }
const language = (code: string) => { try { return code && code !== 'und' ? new Intl.DisplayNames(['en'], { type: 'language' }).of(code) ?? '' : '' } catch { return '' } }
const label = (name: string, code: string, n: number) => name || language(code) || `Track ${n + 1}`
export function tracks(text: boolean): Track[] {
  if (text) return [...video.textTracks ?? []].filter(t => t.kind === 'subtitles' || t.kind === 'captions').map((t, n) => ({ id: String(n), label: label(t.label, t.language, n), on: t.mode === 'showing' }))
  if (film) return film.sounds.map((t, n) => ({ id: t.id, label: label(t.name, t.language, n), on: t.on }))
  if (hls) return hls.audioTracks.map((t, n) => ({ id: String(n), label: label(t.name, t.lang ?? '', n), on: n === hls!.audioTrack }))
  return [...((video as any).audioTracks ?? [])].map((t: any, n) => ({ id: String(n), label: label(t.label, t.language, n), on: !!t.enabled }))
}
export function choose(text: boolean, id: string | null) {
  if (text) [...video.textTracks].filter(t => t.kind === 'subtitles' || t.kind === 'captions').forEach((t, n) => { t.mode = String(n) === id ? 'showing' : 'disabled' })
  else if (film) { if (id) film.choose(id) } else if (hls) hls.audioTrack = Number(id); else [...((video as any).audioTracks ?? [])].forEach((t: any, n) => { t.enabled = String(n) === id })
  trackVersion.value++
}
/** Why the streams before this one were passed over, for Stream info. */
const leftOut = () => [...trouble].filter(([n]) => n !== at).map(([n, w]) => `${n + 1}: ${w.decoder ? "can't play its format" : w.code ? `answered ${w.code}` : w.blocked ? 'blocked by the browser' : 'no picture in time'}`).join(', ')
export function stats(): [string, string][] {
  const q = video.getVideoPlaybackQuality?.(); const info: any = ts?.mediaInfo ?? {}; const level = hls && hls.levels[hls.currentLevel]; const b = video.buffered
  const kbps = (ts?.statisticsInfo as any)?.speed; const rate = level ? level.bitrate / 1e6 : kbps ? kbps * 8 / 1000 : 0; const ahead = b.length ? b.end(b.length - 1) - video.currentTime : 0
  return ([['Picture', video.videoHeight ? `${video.videoWidth} × ${video.videoHeight}` : ''], ['Video', info.videoCodec ?? level?.videoCodec ?? film?.format.video ?? ''], ['Sound', info.audioCodec ?? level?.audioCodec ?? film?.format.audio ?? ''], ['Speed', rate ? `${rate.toFixed(1)} Mbit/s` : ''],
    ['Ready ahead', `${Math.max(0, ahead).toFixed(1)} seconds`], ['Missed pictures', q ? `${q.droppedVideoFrames} of ${q.totalVideoFrames}` : ''], ['Left out', leftOut()], ['Sent as', queue[at] ? hls || nativeHls && queue[at].hls ? 'HLS' : ts ? 'One long stream' : 'A file' : '']] as [string, string][]).filter(r => r[1])
}

/** Movie copies: the viewer's language first, then the best picture their setting allows. */
export function rankCopies(copies: Copy[], places: string[]): Copy[] {
  const at = (c: Copy) => { const i = places.indexOf(c.place); return i < 0 ? 99 : i }; const best = rank(copies, prefs.maxHeight.value, 0, Date.now())
  return [...copies].sort((a, b) => at(a) - at(b) || Number(cinema(a.raw)) - Number(cinema(b.raw)) || best.indexOf(a.id) - best.indexOf(b.id))
}

// ---- The keys on a keyboard or headphones, and the phone's lock screen ----

function title(i: Item) {
  if (!('mediaSession' in navigator)) return
  const c = 'channel' in i ? i.channel : null; const p = i.kind === 'replay' ? i.programme : c && lib.nowOn(c)
  const [name, by, art] = i.kind === 'movie' ? [i.title.name, '', i.title.poster] : i.kind === 'show' ? [i.title.name, `Season ${i.episodes[i.index].season}, episode ${i.episodes[i.index].number}`, i.title.poster] : [p?.title || c!.name, c!.name, c!.logo]
  try { navigator.mediaSession.metadata = new MediaMetadata({ title: name, artist: by, artwork: /^https?:/.test(art) ? [{ src: art }] : [] }) } catch { /* an odd picture address */ }
}
export function mediaKeys(step: (by: number) => void) {
  if (!('mediaSession' in navigator)) return
  const on = (a: MediaSessionAction, f: (d: MediaSessionActionDetails) => void) => { try { navigator.mediaSession.setActionHandler(a, f) } catch { /* not on this browser */ } }
  on('play', () => { if (video.paused) togglePause() }); on('pause', () => { if (!video.paused) togglePause() }); on('stop', stop)
  on('nexttrack', () => isLive() ? step(1) : next()); on('previoustrack', () => isLive() ? step(-1) : previous())
  on('seekforward', () => seek(position.value + 10_000)); on('seekbackward', () => seek(position.value - 10_000)); on('seekto', d => { if (d.seekTime != null) seek(d.seekTime * 1000) })
}
