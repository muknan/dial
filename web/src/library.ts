// Everything the screens show. What's read here redraws by itself when it changes.
import { batch, computed, signal } from '@preact/signals'
import * as rules from '../rules/rules.mjs'
import { ask } from './api'
import * as net from './net'
import { ProviderError } from './net'
import { forgetPrefs, prefs, titlePlaces } from './prefs'
import * as store from './store'
import { HOUR, type Account, type Channel, type Kind, type Login, type Pack, type PlaceCount, type Programme, type Progress, type Reminder, type Source, type Title, type Titles } from './types'
import { whatsOn, type OnNow } from './onnow'

/** Goes up when an update reads the lists in a new way, so they're fetched again at once instead of half a day later. */
const LISTS = 2
const WEEK = 168 * HOUR
const LASTS = rules.eventLasts()

export const login = signal<Login | null>(null)
export const relay = signal('')
export const channels = signal<Channel[]>([])
export const byKey = computed(() => new Map(channels.value.map(c => [c.key, c])))
export const loaded = signal(false)
export const sync = signal('')
export const readingGuide = signal(false)
export const problem = signal('')
/** This browser won't let Dial talk to the provider at all, because its address starts with http. */
export const shut = signal(false)
export async function checkShut() { const l = login.value; return shut.value = !!l && await net.shutOut(l.server) }
export const now = signal(Date.now())
export const hidden = signal<string[]>([]); export const favs = signal<string[]>([]); export const recents = signal<string[]>([])
export const follows = signal<string[]>([]); export const reminders = signal<Reminder[]>([]); export const progress = signal<Progress[]>([])
const favKeys = signal<{ kind: Kind; key: string }[]>([])
const pinned = signal<Record<string, number>>({})
const health = signal<Record<number, { h: number; failed: number }>>({})
const titles = signal<Record<Kind, Titles>>({ MOVIE: { titles: [], shelves: [] }, SHOW: { titles: [], shelves: [] } })
const packList = signal<Pack[]>([])
const schedule = signal(new Map<string, Programme[]>())
/** Goes up when the guide changes. */
export const guideVersion = signal(0)
export const onNow = signal<OnNow | null>(null)
export const covers = signal<Record<string, { url: string; at: number }>>({})

const keep = (k: string, v: unknown) => { store.put(k, v).catch(e => console.warn('Not saved:', k, e)) }
export const signedIn = computed(() => !!login.value && prefs.places.value.length > 0)
export const isEvent = (c: Channel) => c.topic === 'EVENTS'
/** An event that began so long ago that it must be finished. */
const over = (c: Channel, t: number) => c.starts > 0 && t > c.starts + LASTS
export const liveAt = (c: Channel, t: number) => c.starts > 0 && t >= c.starts - 600_000 && !over(c, t)
const minute = computed(() => Math.floor(now.value / 60_000) * 60_000)
/** Everything worth listing: not hidden, and not an event that has finished. */
export const visible = computed(() => { const h = new Set(hidden.value); const t = minute.value; return channels.value.filter(c => !h.has(c.key) && !over(c, t)) })
export const packs = computed(() => { const out = new Set(prefs.packsOut.value); const h = new Set(hidden.value); return packList.value.map(p => ({ id: p.id, name: p.name, channels: p.keys.filter(k => !h.has(k) && !out.has(`${p.id}/${k}`)).map(k => byKey.value.get(k)).filter(c => !!c) })) })
export type FullPack = typeof packs.value[number]
export const chosen = computed(() => prefs.packs.value.map(id => packs.value.find(p => p.id === id)).filter(p => !!p && p.channels.length > 0) as FullPack[])

// ---- Starting ----

export async function load() {
  const names = ['hidden', 'favs', 'recents', 'follows', 'reminders', 'progress', 'favTitles', 'pinned', 'health', 'covers', 'relay', 'channels', 'MOVIE', 'SHOW', 'packs'] as const
  const [l, ...v] = await Promise.all([store.readLogin(), ...names.map(n => store.get<any>(n))]); const at = Object.fromEntries(names.map((n, i) => [n, v[i]])) as Record<typeof names[number], any>
  batch(() => {
    hidden.value = at.hidden ?? []; favs.value = at.favs ?? []; recents.value = at.recents ?? []; follows.value = at.follows ?? []; reminders.value = (at.reminders ?? []).filter((r: Reminder) => r.stop > Date.now())
    progress.value = at.progress ?? []; favKeys.value = at.favTitles ?? []; pinned.value = at.pinned ?? {}; health.value = at.health ?? {}; covers.value = at.covers ?? {}
    titles.value = { MOVIE: at.MOVIE ?? titles.value.MOVIE, SHOW: at.SHOW ?? titles.value.SHOW }; packList.value = at.packs ?? []; channels.value = at.channels ?? []
    login.value = l; useRelay(at.relay ?? '')
  })
  prefs.in.value = !!l
  loaded.value = true
  await loadSchedule().catch(() => {})
  lookAround()
  tick()
  setInterval(tick, 15_000)
  addEventListener('online', tick); document.addEventListener('visibilitychange', () => { if (!document.hidden) tick() })
}
export function useRelay(r: string) { relay.value = r; if (r) shut.value = false; net.setRelay(r); ask.relay(r) }
export function saveRelay(r: string) { useRelay(r); keep('relay', r || undefined) }

let ticks = 0; let retryAt = 0; let liveReadAt = 0; let scheduleAt = 0
/** Keeps "now" honest and the lists fresh while the page is open. */
function tick() {
  now.value = Date.now()
  if (++ticks % 40 === 0 || Date.now() - scheduleAt > HOUR) loadSchedule().catch(() => {})
  if (ticks % 12 === 0) lookAround()
  if (signedIn.value && !document.hidden && !sync.value && (Date.now() - prefs.syncedAt.value > 12 * HOUR || prefs.listVersion.value < LISTS) && Date.now() > retryAt) refreshSoon()
  else if (signedIn.value && !document.hidden && !sync.value && prefs.missed.value.length && Date.now() > missedAt) getMissed()
}
export function refreshSoon() { retryAt = Date.now() + HOUR / 2; refresh().catch(() => {}) }

async function loadSchedule() {
  scheduleAt = Date.now()
  const m = new Map<string, Programme[]>(); for (const l of await ask.soon(scheduleAt - 60_000, scheduleAt + 6 * HOUR)) m.set(l[0].epg, l)
  batch(() => { schedule.value = m; now.value = Date.now(); guideVersion.value++ })
}
/** Works out what's worth watching now. Quick: it only uses what's already here. */
export function lookAround() { if (channels.value.length) onNow.value = whatsOn() }

// ---- Signing in ----

export async function signIn(typed: Login) {
  const { login: l, account } = await ask.signIn(typed)
  remember(account); await store.saveLogin(l); login.value = l; prefs.in.value = true
  navigator.storage?.persist?.().catch(() => {}) // asks the browser not to clear the lists when space runs short
}
function remember(a: Account) { prefs.clock.value = a.clock; prefs.connections.value = a.connections; prefs.expires.value = a.expires; prefs.hlsOnly.value = a.formats.length > 0 && !a.formats.includes('ts') && a.formats.includes('m3u8') }

const counted = (n: Record<string, number>): PlaceCount[] => Object.entries(n).filter(([c]) => c !== 'XXX').map(([code, n]) => ({ code, name: rules.placeName(code), channels: n })).sort((a, b) => b.channels - a.channels)
/** The countries as of the last refresh; empty when the list has never been counted. */
export const knownCountries = () => counted(prefs.placeCounts.value)
/** Looks through the whole list once and says which countries it has, biggest first. */
export async function countries() { const n = await ask.countries(login.value!); if (Object.keys(n).length) prefs.placeCounts.value = n; fresh = true; return counted(n) }
let fresh = false
/** The list read for the country question is only worth reusing right away. */
export const dropList = () => { fresh = false; ask.drop() }

export async function signOut() {
  const r = relay.value
  await store.wipe(); forgetPrefs()
  batch(() => {
    login.value = null; channels.value = []; packList.value = []; titles.value = { MOVIE: { titles: [], shelves: [] }, SHOW: { titles: [], shelves: [] } }; schedule.value = new Map(); onNow.value = null; problem.value = ''
    hidden.value = []; favs.value = []; recents.value = []; follows.value = []; reminders.value = []; progress.value = []; favKeys.value = []; pinned.value = {}; health.value = {}; covers.value = {}
  })
  dropList(); if (r) saveRelay(r)
}

// ---- Refreshing ----

let running: Promise<void> | null = null
/** Live first (seconds), then movies, shows and the guide; the app is usable as soon as live is in. */
export const refresh = (onLive: () => void = () => {}) => queue(() => refreshAll(onLive))
function queue(work: () => Promise<void>): Promise<void> {
  const next = (running ?? Promise.resolve()).catch(() => {}).then(work); running = next; next.catch(() => {}).finally(() => { if (running === next) running = null })
  return next
}
async function refreshAll(onLive: () => void) {
  const l = login.value; if (!l) return
  problem.value = ''
  try {
    sync.value = 'Sorting your channels…'
    if (!fresh) remember(await ask.account(l))
    await refreshLive(l); onLive()
    await getTitles(l, 'MOVIE'); await getTitles(l, 'SHOW')
    prefs.syncedAt.value = Date.now(); prefs.listVersion.value = LISTS
    shut.value = false
  } catch (e) { problem.value = (e as ProviderError).say ?? 'Something went wrong. Try again.'; shut.value = (e as ProviderError).why === 'http'; throw e } finally { sync.value = '' }
  refreshGuide()
}
async function refreshLive(l: Login) {
  const r = await ask.live(l, prefs.places.value, prefs.region.value, prefs.adult.value); fresh = false
  // An empty answer is a provider hiccup, not "you have no channels": keep what we had.
  if (!r.channels.length && channels.value.length) throw new ProviderError('Your provider sent an empty channel list, so the last one was kept.')
  if (Object.keys(r.counts).length) prefs.placeCounts.value = r.counts
  const old = byKey.value; const by = new Map<number, string>(); for (const c of r.channels) for (const s of c.sources) by.set(s.id, c.key); const here = new Set(r.channels.map(c => c.key))
  // A provider renaming a channel mustn't lose it as a favourite: follow the stream it was saved with.
  const follow = (list: string[]) => [...new Set(list.map(k => here.has(k) ? k : old.get(k)?.sources.map(s => by.get(s.id)).find(Boolean) ?? k))]
  // The same for the rest that was said about a channel, but only to a name that is itself new: joining one that was already there must not hide that one too.
  const moved = (k: string) => { if (here.has(k)) return k; const to = old.get(k)?.sources.map(s => by.get(s.id)).find(Boolean); return to && !old.has(to) ? to : k }
  const p = await ask.packs(r.channels, prefs.places.value)
  batch(() => { favs.value = follow(favs.value); recents.value = follow(recents.value); hidden.value = hidden.value.map(moved); pinned.value = Object.fromEntries(Object.entries(pinned.value).map(([k, s]) => [moved(k), s]))
    reminders.value = reminders.value.map(r => ({ ...r, key: moved(r.key) })); prefs.packsOut.value = prefs.packsOut.value.map(k => { const [list, ...c] = k.split('/'); return `${list}/${moved(c.join('/'))}` })
    channels.value = r.channels; packList.value = p })
  keep('hidden', hidden.value); keep('pinned', pinned.value); keep('reminders', reminders.value); keep('favs', favs.value); keep('recents', recents.value); keep('packs', p)
  liveReadAt = Date.now(); lookAround()
}
/** Not every provider has movies or shows; that must not stop live TV from working. */
async function getTitles(l: Login, k: Kind) {
  sync.value = k === 'MOVIE' ? 'Getting movies…' : 'Getting shows…'; getting.value = k
  const others = () => prefs.missed.value.filter(x => x !== k)
  try { const t = await ask.titles(l, k, titlePlaces()); titles.value = { ...titles.value, [k]: t }; known.clear(); prefs.missed.value = others() }
  catch (e) { console.warn('Part of the refresh failed:', (e as ProviderError).say); missedAt = Date.now() + HOUR / 6; prefs.missed.value = [...others(), k] }
  finally { getting.value = null }
}
const getting = signal<Kind | null>(null); let missedAt = 0
/** Whether movies (or shows) are here, and if not, why: a missing page would leave the viewer guessing. */
export const arrival = (k: Kind): 'here' | 'coming' | 'missed' | 'none' => countOf(k) > 0 ? 'here' : getting.value === k ? 'coming' : prefs.missed.value.includes(k) ? 'missed' : prefs.syncedAt.value ? 'none' : sync.value ? 'coming' : 'missed'
/** Asks again for just the movies or shows that didn't come. */
export function getMissed() {
  if (!prefs.syncedAt.value) return refreshSoon()
  missedAt = Date.now() + HOUR / 6
  queue(async () => { const l = login.value; if (!l) return; try { for (const k of prefs.missed.value) await getTitles(l, k) } finally { sync.value = '' } }).catch(() => {})
}

/** Event names change through the day; opening Live events checks for new ones if the list is half an hour old. */
export function freshenEvents() {
  const l = login.value; if (!l || sync.value || Date.now() - Math.max(liveReadAt, prefs.syncedAt.value) < HOUR / 2) return
  liveReadAt = Date.now(); sync.value = 'Checking for new events…'
  refreshLive(l).catch(() => {}).finally(() => { sync.value = '' })
}

let guideRun = 0
export async function refreshGuide() {
  const l = login.value; const ids = [...new Set(channels.value.map(c => c.epg).filter(Boolean))]; if (!l || !ids.length) return
  const run = ++guideRun; readingGuide.value = prefs.guideAt.value === 0
  // Phones have less room: a day and a half of guide rather than three.
  const small = matchMedia('(pointer: coarse)').matches; const t = Date.now()
  try { await ask.guide(l, ids, t - (small ? 6 : 24) * HOUR, t + (small ? 36 : 60) * HOUR, prefs.guideShift.value * 60_000); if (run === guideRun) { days.clear(); await loadSchedule(); prefs.guideAt.value = Date.now(); lookAround() } }
  catch (e) { console.warn("The guide couldn't be read:", (e as ProviderError).say ?? e) } finally { if (run === guideRun) readingGuide.value = false }
}
export async function shiftGuide(minutes: number) { prefs.guideShift.value = minutes; await store.clearGuide(); days.clear(); asked.clear(); await loadSchedule(); refreshGuide() }

// ---- Now and next ----

export const epg = (c: Channel) => c.epg || `stream:${c.sources[0].id}`
const find = (l: Programme[] | undefined, t: number) => l?.find(p => t >= p.start && t < p.stop)
export const nowOn = (c: Channel, t = now.value) => find(schedule.value.get(epg(c)), t)
export const nextOn = (c: Channel, t = now.value) => schedule.value.get(epg(c))?.find(p => p.start > t)
const days = new Map<string, Promise<Programme[]>>()
/** Everything the guide has for a channel, descriptions included. */
export function day(c: Channel): Promise<Programme[]> { const k = epg(c); let d = days.get(k); if (!d) { if (days.size > 400) days.clear(); days.set(k, d = store.guideOf(k).catch(() => [])) } return d }
const asked = new Map<string, number>()
/** Fills the gap for a channel the big guide file doesn't cover. Once an hour per channel at most. */
export async function fillGuide(c: Channel) {
  const l = login.value; if (!l || nowOn(c, Date.now()) || Date.now() - (asked.get(c.key) ?? 0) < HOUR) return
  asked.set(c.key, Date.now())
  try {
    const shift = prefs.guideShift.value * 60_000; const p = (await net.shortGuide(l, c.sources[0].id, epg(c))).map(x => ({ ...x, start: x.start + shift, stop: x.stop + shift })); if (!p.length) return
    const all = [...(await day(c)).filter(o => !p.some(n => n.start < o.stop && n.stop > o.start)), ...p].sort((a, b) => a.start - b.start)
    await store.saveGuide(epg(c), all); days.set(epg(c), Promise.resolve(all))
    schedule.value = new Map(schedule.value).set(epg(c), all.filter(x => x.stop > Date.now() && x.start < Date.now() + 6 * HOUR)); guideVersion.value++
  } catch { /* the row simply stays without a programme */ }
}

// ---- The viewer's choices ----

const learnt = (s: Source) => ({ ...s, measured: health.value[s.id]?.h ?? 0, failedAt: health.value[s.id]?.failed ?? 0 })
export const heightOf = (s: Source) => health.value[s.id]?.h || s.h
export const failedLately = (s: Source) => Date.now() - (health.value[s.id]?.failed ?? 0) < 6 * HOUR
export const checked = (s: Source) => (health.value[s.id]?.h ?? 0) > 0
export function ranked(c: Channel): Source[] { const all = (byKey.value.get(c.key) ?? c).sources; if (all.length === 1) return all; return rules.rank(all.map(learnt), prefs.maxHeight.value, pinned.value[c.key] ?? 0, Date.now()).map(id => all.find(s => s.id === id)!) }
export const pinnedSource = (c: Channel): number | undefined => pinned.value[c.key]
export function pin(c: Channel, id: number | null) { const p = { ...pinned.value }; if (id === null) delete p[c.key]; else p[c.key] = id; pinned.value = p; keep('pinned', p) }
export function streamPlayed(id: number, h: number) { const o = health.value[id]; if (o?.h === h && !o.failed) return; health.value = { ...health.value, [id]: { h, failed: 0 } }; keep('health', health.value) }
export function streamFailed(id: number) { health.value = { ...health.value, [id]: { h: health.value[id]?.h ?? 0, failed: Date.now() } }; keep('health', health.value) }

const marks = computed(() => { const t = minute.value; return Object.entries(prefs.replays.value).filter(([, m]) => t - Math.abs(m) <= WEEK) })
/** Countries where three channels promised replays and had none, and not one has ever played. */
const noReplaysIn = computed(() => {
  if (marks.value.length < 3) return new Set<string>(); const m = new Map(marks.value); const by = new Map<string, boolean[]>()
  for (const c of channels.value) { const s = c.sources.map(s => m.get(String(s.id))).filter(x => x !== undefined); if (s.length) { const l = by.get(c.place) ?? []; l.push(s.some(x => x < 0)); by.set(c.place, l) } }
  return new Set([...by].filter(([, l]) => l.length >= 3 && !l.some(Boolean)).map(([p]) => p))
})
/** The streams worth asking for a replay. Providers promise replays on channels they never record, so one that had nothing isn't offered again for a week. */
const replays = (c: Channel) => c.days ? c.sources.filter(s => { const m = prefs.replays.value[s.id] ?? 0; return s.days > 0 && (m < 0 || !noReplaysIn.value.has(c.place) && Date.now() - m > WEEK) }) : []
export const replayDays = (c: Channel) => Math.max(0, ...replays(c).map(s => s.days))
export function replaySources(c: Channel) { const ok = replays(c); const ids = new Set((ok.length ? ok : c.sources.filter(s => s.days > 0)).map(s => s.id)); return ranked(c).filter(s => ids.has(s.id)) }
export function replayed(id: number, worked: boolean) { prefs.replays.value = { ...Object.fromEntries(marks.value), [id]: worked ? -Date.now() : Date.now() } }

export const isFav = (c: Channel) => favs.value.includes(c.key)
const setFavs = (l: string[]) => { favs.value = l; keep('favs', l) }
export const toggleFav = (c: Channel) => setFavs(isFav(c) ? favs.value.filter(k => k !== c.key) : [...favs.value, c.key])
export function moveFav(c: Channel, by: number) { const l = [...favs.value]; const i = l.indexOf(c.key); const j = Math.min(l.length - 1, Math.max(0, i + by)); if (i < 0 || i === j) return; l.splice(j, 0, l.splice(i, 1)[0]); setFavs(l) }
export function togglePack(p: { id: string }) { const l = prefs.packs.value; prefs.packs.value = l.includes(p.id) ? l.filter(x => x !== p.id) : [...l, p.id] }
export function takeOut(pack: string, c: Channel, out: boolean) { const k = `${pack}/${c.key}`; prefs.packsOut.value = out ? [...prefs.packsOut.value, k] : prefs.packsOut.value.filter(x => x !== k) }
/** All of a list's channels become favourites, after the ones already there. */
export const favAll = (p: FullPack) => setFavs([...new Set([...favs.value, ...p.channels.map(c => c.key)])])
export const favTitles = computed(() => favKeys.value.map(f => titleOf(f.kind, f.key)).filter(t => !!t))
export const isMine = (t: Title) => favKeys.value.some(f => f.key === t.key && f.kind === t.kind)
export function toggleMine(t: Title) { favKeys.value = isMine(t) ? favKeys.value.filter(f => f.key !== t.key || f.kind !== t.kind) : [{ kind: t.kind, key: t.key }, ...favKeys.value]; keep('favTitles', favKeys.value) }
export function hide(key: string, on: boolean) { hidden.value = on ? [...hidden.value, key] : hidden.value.filter(k => k !== key); keep('hidden', hidden.value) }
export function unhideAll() { hidden.value = []; keep('hidden', []) }
export function watched(c: Channel) { recents.value = [c.key, ...recents.value.filter(k => k !== c.key)].slice(0, 20); prefs.lastChannel.value = c.key; keep('recents', recents.value) }
export function clearHistory() { recents.value = []; progress.value = []; keep('recents', []); keep('progress', []) }
export function follow(word: string, on: boolean) { follows.value = on ? [...follows.value.filter(w => w.toLowerCase() !== word.toLowerCase()), word].sort((a, b) => a.localeCompare(b)) : follows.value.filter(w => w !== word); keep('follows', follows.value) }
export const hasReminder = (c: Channel, p: Programme) => reminders.value.some(r => r.key === c.key && r.start === p.start)
const setReminders = (l: Reminder[]) => { reminders.value = l.sort((a, b) => a.start - b.start); keep('reminders', reminders.value) }
export const toggleReminder = (c: Channel, p: Programme) => setReminders(hasReminder(c, p) ? reminders.value.filter(r => r.key !== c.key || r.start !== p.start) : [...reminders.value, { key: c.key, name: c.name, title: p.title, start: p.start, stop: p.stop }])
export const clearReminder = (r: Reminder) => setReminders(reminders.value.filter(x => x !== r))

// ---- Movies and shows ----

const index = computed(() => (['MOVIE', 'SHOW'] as Kind[]).reduce((o, k) => { const by = new Map<string, Title>(), named = new Map<string, Title[]>(); for (const t of titles.value[k].titles) { by.set(t.key, t); const n = t.key.split(':')[0]; const l = named.get(n); l ? l.push(t) : named.set(n, [t]) } o[k] = { by, named }; return o }, {} as Record<Kind, { by: Map<string, Title>; named: Map<string, Title[]> }>))
export const shelves = (k: Kind) => titles.value[k].shelves
export const countOf = (k: Kind) => titles.value[k].titles.length
export const titleOf = (k: Kind, key: string) => index.value[k].by.get(key)
export const named = (fold: string) => [...index.value.MOVIE.named.get(fold) ?? [], ...index.value.SHOW.named.get(fold) ?? []]
export const SORTS = { NEWEST: 'Newest first', RATED: 'Top rated', YEAR: 'Release year', AZ: 'A to Z' }
export type Sort = keyof typeof SORTS
const az = (a: Title, b: Title) => a.sort < b.sort ? -1 : a.sort > b.sort ? 1 : 0
const order: Record<Sort, (a: Title, b: Title) => number> = { NEWEST: (a, b) => b.added - a.added || az(a, b), RATED: (a, b) => b.rating - a.rating || b.year - a.year || az(a, b), YEAR: (a, b) => b.year - a.year || b.added - a.added || az(a, b), AZ: az }
const known = new Map<string, Title[]>()
export function titlesOn(k: Kind, shelf: string | null, sort: Sort = 'NEWEST'): Title[] {
  const all = titles.value[k].titles; const id = `${k}|${shelf}|${sort}`; let l = known.get(id); if (l && l.length && index.value[k].by.get(l[0].key) === l[0]) return l
  l = (shelf ? all.filter(t => t.shelves.includes(shelf)) : [...all]).sort((a, b) => shelf || sort === 'AZ' ? order[sort](a, b) : Number(b.near) - Number(a.near) || order[sort](a, b)); known.set(id, l); return l
}
export const newest = (k: Kind) => titlesOn(k, shelves(k).find(s => /new release/i.test(s.name))?.id ?? null).slice(0, 24)
export function similar(t: Title): Title[] {
  const big = new Set(shelves(t.kind).filter(s => s.count >= 4000).map(s => s.id)); const mine = t.shelves.filter(s => !big.has(s)); if (!mine.length) return []
  return titles.value[t.kind].titles.map(o => ({ o, n: o === t ? 0 : mine.reduce((n, s) => n + Number(o.shelves.includes(s)), 0) })).filter(x => x.n).sort((a, b) => b.n - a.n || Math.abs(a.o.year - t.year) - Math.abs(b.o.year - t.year) || b.o.rating - a.o.rating).slice(0, 20).map(x => x.o)
}
/** Titles with every word typed, those starting with it first. Accents don't matter. */
export function findTitles(k: Kind, text: string, most = 30): Title[] {
  const words = text.toLowerCase().split(' ').filter(Boolean).slice(0, 6).map(w => [w, rules.fold(w)]); if (!words.length) return []; const lead = text.toLowerCase().trim().replace(/^the /, ''), whole = rules.fold(text)
  return titles.value[k].titles.filter(t => { const n = t.name.toLowerCase(), f = t.key.split(':')[0]; return words.every(([w, p]) => n.includes(w) || /\p{L}/u.test(p) && f.includes(p)) })
    .map(t => ({ t, first: t.sort.startsWith(lead) || !!whole && t.key.startsWith(whole) })).sort((a, b) => Number(b.first) - Number(a.first) || Number(b.t.near) - Number(a.t.near) || b.t.rating - a.t.rating).slice(0, most).map(x => x.t)
}
export const done = (p: Progress) => p.duration > 0 && p.position >= p.duration * .94
export function saveProgress(p: Progress) { progress.value = [p, ...progress.value.filter(x => x.id !== p.id || x.kind !== p.kind)].slice(0, 300); keep('progress', progress.value) }
export const forget = (p: Progress) => { progress.value = progress.value.filter(x => x.key !== p.key || x.kind !== p.kind); keep('progress', progress.value) }
/** The newest entry per title. A finished movie drops off. */
export const continuing = computed(() => { const seen = new Set<string>(); return progress.value.filter(p => { const id = p.kind + p.key; if (seen.has(id)) return false; seen.add(id); return !(p.kind === 'MOVIE' && done(p)) }).slice(0, 20) })

// ---- Finding things ----

export interface Match { channel: Channel; programme?: Programme }
/** A followed team or show: event channels that name it and guide entries for it, soonest first. */
export function matches(word: string): Match[] {
  const t = Date.now(), w = word.toLowerCase(); const seen = new Set<string>(); const shows: Match[] = []; const events: Match[] = []
  for (const c of visible.value) {
    if (isEvent(c)) { if (c.name.toLowerCase().includes(w)) events.push({ channel: c }); continue }
    if (!c.epg) continue
    for (const p of schedule.value.get(c.epg) ?? []) if (p.stop > t && p.title.toLowerCase().includes(w) && !seen.has(p.title + p.start)) { seen.add(p.title + p.start); shows.push({ channel: c, programme: p }) }
  }
  return [...events, ...shows.sort((a, b) => a.programme!.start - b.programme!.start).slice(0, 60)]
}
export function findChannels(text: string): Channel[] {
  const words = text.trim().split(' ').map(rules.fold).filter(Boolean), whole = rules.fold(text); if (!words.length) return []
  return visible.value.filter(c => words.every(w => c.fold.includes(w))).map(c => ({ c, n: c.fold === whole ? 0 : c.fold.startsWith(whole) ? 1 : 2 })).sort((a, b) => a.n - b.n).slice(0, 60).map(x => x.c)
}
export const numbered = (n: number) => n < 1 ? undefined : channels.value.find(c => c.number === n)
