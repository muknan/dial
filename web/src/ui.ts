// Where the viewer is and what they can do from there. Outlives any one screen, so coming back lands on the same spot.
import { batch, computed, effect, signal } from '@preact/signals'
import * as rules from '../rules/rules.mjs'
import type { IconName } from './icons'
import * as lib from './library'
import * as net from './net'
import * as play from './play'
import { prefs, titlePlaces } from './prefs'
import { RELAY, clock, count, day, facts, runtime, span, timecode } from './words'
import type { Channel, Copy, Episode, Kind, Programme, Progress, Shelf, Source, Title } from './types'

export const TABS = { SEARCH: 'Search', HOME: 'Home', LIVE: 'Live TV', GUIDE: 'Guide', MOVIES: 'Movies', SHOWS: 'Shows', SETTINGS: 'Settings' }
export type Tab = keyof typeof TABS
export type Page = { is: 'details'; title: Title } | { is: 'wall'; kind: Kind; shelf: Shelf | null } | { is: 'pick' } | { is: 'help' } | { is: 'countries' }
export interface Choice { label: string; detail?: string; chosen?: boolean; danger?: boolean; icon?: IconName; stay?: boolean; act: () => void }
/** The one panel used for every menu, picker and question. */
export interface Panel { title: string; say?: string; choices: Choice[]; closesIn?: number; pin?: (typed: string) => string | null; relay?: boolean }

const start = location.hash.slice(1).toUpperCase()
export const tab = signal<Tab>(start in TABS ? start as Tab : prefs.startLive.value ? 'LIVE' : 'HOME')
export const pages = signal<Page[]>([])
export const panel = signal<Panel | null>(null)
export const notice = signal('')
/** The player's list of channels is open. */
export const drawer = signal(false)
export const page = computed(() => pages.value.at(-1))

export const group = signal(''); export const channelIn = signal<Record<string, string>>({}); export const pick = signal(''); export const query = signal('')
/** How far each page was scrolled when it was left. */
export const places = new Map<string, number>()
/** What next and previous step through: the list the channel was opened from. */
export const zap = signal<string[]>([]); let before = ''

let quiet = 0
export function say(text: string) { notice.value = text; clearTimeout(quiet); quiet = window.setTimeout(() => { notice.value = '' }, 4200) }
export const hush = () => { notice.value = '' }
play.notice.subscribe(n => { if (n) { say(n); play.notice.value = '' } })
play.status.subscribe(s => { if (s === 'failed') hush() })
export const ask = (p: Panel | null) => { panel.value = p }

function leaveVideo() { if (!play.full.value && play.item.value) play.stop() }
export function go(t: Tab) { if (t === tab.value && !pages.value.length) { document.querySelector('.page')?.scrollTo({ top: 0, behavior: 'smooth' }); return } batch(() => { if (pages.value.some(p => p.is === 'pick')) prefs.seenPick.value = true; pages.value = []; if (t !== 'LIVE') leaveVideo(); tab.value = t }) }
export function open(p: Page) { leaveVideo(); pages.value = [...pages.value, p] }

// ---- Back: the browser's button, the phone's swipe, Esc and the one on screen all do the same ----

const canBack = computed(() => !!panel.value || play.full.value || pages.value.length > 0 || tab.value !== 'HOME')
/** True when Back did something inside the app. */
export function back(): boolean {
  if (panel.value) ask(null)
  else if (play.full.value && drawer.value) drawer.value = false
  else if (play.full.value) exitFull()
  else if (pages.value.length) { if (page.value?.is === 'pick') prefs.seenPick.value = true; pages.value = pages.value.slice(0, -1) }
  else if (tab.value !== 'HOME') go('HOME')
  else return false
  return true
}
let guarded = false; let skip = false
const guard = () => { if (canBack.value && !guarded) { guarded = true; history.pushState({ dial: 1 }, '') } }
export function watchHistory() {
  if (history.state?.dial) guarded = true
  effect(() => {
    const need = canBack.value; const hash = tab.value === 'HOME' ? '' : '#' + tab.value.toLowerCase()
    if (need) guard(); else if (guarded) { guarded = false; skip = true; history.back() }
    if (location.hash !== hash && !skip) history.replaceState(history.state, '', hash || location.pathname + location.search)
  })
  addEventListener('popstate', () => { if (skip) { skip = false; if (location.hash) history.replaceState(null, '', location.pathname + location.search); return } guarded = false; back(); guard() })
}

export function exitFull() {
  const c = play.channel()
  if (document.fullscreenElement) document.exitFullscreen().catch(() => {})
  drawer.value = false; play.setFull(false)
  if (tab.value === 'LIVE' && !pages.value.length && c && play.isLive() && corner.value) {
    // Stepping through channels may have moved on: the list follows, and the picture carries on in the corner.
    if (channelsIn(group.value).some(x => x.key === c.key)) channelIn.value = { ...channelIn.value, [group.value]: c.key }
    if (!prefs.preview.value) play.stop()
  } else play.stop()
}
effect(() => { if (!play.item.value && play.full.value) exitFull() }) // the movie ended or the sleep timer ran out
/** Where the picture goes while it's in the corner of Live TV; null where there's no corner, as on a phone. */
export const corner = signal<HTMLElement | null>(null)

// ---- Live ----

export interface Group { id: string; label: string; section?: string }
export const groups = computed<Group[]>(() => {
  const v = lib.visible.value; const topics = new Set(v.map(c => c.topic)), at = new Set(v.map(c => c.place))
  return [{ id: 'fav', label: 'Favourites' }, ...lib.chosen.value.map(p => ({ id: `pack:${p.id}`, label: p.name })), ...lib.recents.value.length ? [{ id: 'recent', label: 'Recently watched' }] : [],
    ...rules.topics().filter(t => topics.has(t.id)).map(t => ({ id: `topic:${t.id}`, label: t.name })), ...prefs.places.value.filter(p => at.has(p)).map(p => ({ id: `place:${p}`, label: rules.placeName(p), section: 'Countries' }))]
})
const known = (keys: string[]) => keys.map(k => lib.byKey.value.get(k)).filter((c): c is Channel => !!c)
export function channelsIn(id: string): Channel[] {
  const v = lib.visible.value, [kind, of] = [id.split(':')[0], id.slice(id.indexOf(':') + 1)]
  if (id === 'fav') return known(lib.favs.value)
  if (id === 'recent') return known(lib.recents.value)
  if (kind === 'pack') return lib.packs.value.find(p => p.id === of)?.channels ?? []
  if (id === 'topic:EVENTS') { const t = Date.now(); const n = (c: Channel) => lib.liveAt(c, t) ? 0 : c.starts ? 1 : 2; return v.filter(lib.isEvent).sort((a, b) => n(a) - n(b) || a.starts - b.starts) }
  // "Local" means here: another country's town stations are under that country.
  if (id === 'topic:LOCAL') { const l = v.filter(c => c.topic === 'LOCAL'); const own = l.filter(c => c.place === prefs.places.value[0]); return own.length ? own : l }
  if (kind === 'topic') return v.filter(c => c.topic === of)
  if (kind === 'place') return v.filter(c => c.place === of)
  return v
}
/** Favourites once there are some, or the first ready-made list; until then, the stations from around here. */
export const firstGroup = () => { const g = groups.value; return lib.favs.value.length ? 'fav' : (g.find(x => x.id.startsWith('pack:')) ?? g.find(x => x.id === 'topic:LOCAL') ?? g.find(x => x.id.startsWith('topic:')) ?? g[0]).id }

const remember = (next: Channel) => { const now = play.channel()?.key; if (play.full.value && now && now !== next.key) before = now }
export function watch(c: Channel, from: Channel[] = []) {
  remember(c); const l = (from.length ? from : lib.visible.value.filter(x => x.topic === c.topic)).map(x => x.key); zap.value = l.includes(c.key) ? l : [c.key, ...l]
  play.live(c); play.setFull(true)
}
export function step(by: number) {
  const z = zap.value, i = Math.max(0, z.indexOf(play.channel()?.key ?? '')), h = new Set(lib.hidden.value)
  // Skips channels hidden or removed since the list was opened.
  for (let n = 1; n <= z.length; n++) { const k = z[((i + by * n) % z.length + z.length) % z.length]; const c = lib.byKey.value.get(k); if (c && !h.has(k)) { remember(c); play.live(c, 350); return } }
}
export function switchTo(c: Channel) { remember(c); if (!zap.value.includes(c.key)) zap.value = lib.visible.value.map(x => x.key); play.live(c) }
export function lastChannel() { const c = lib.byKey.value.get(before) ?? lib.byKey.value.get(lib.recents.value.find(k => k !== play.channel()?.key) ?? ''); if (c) switchTo(c); else say('No earlier channel yet.') }
export function byNumber(n: number) { const c = lib.numbered(n); if (c) switchTo(c); else say(`There's no channel ${n}.`) }
const replay = (c: Channel, p: Programme) => { zap.value = [c.key]; play.catchUp(c, p); play.setFull(true) }

/** What's in a ready-made list, and what can be done with it. */
export function packMenu(p: lib.FullPack) {
  const on = prefs.packs.value.includes(p.id), gone = prefs.packsOut.value.filter(x => x.startsWith(p.id + '/'))
  ask({ title: p.name, say: p.channels.map(c => c.name).join(', '), choices: [
    { label: on ? 'Take it off Home and Live TV' : 'Show it on Home and in Live TV', icon: on ? 'hide' : 'check', act: () => lib.togglePack(p) },
    ...p.channels.some(c => !lib.isFav(c)) ? [{ label: 'Make them all favourites', detail: `${count(p.channels.length, 'channel')} in one go`, icon: 'star' as const, act: () => { lib.favAll(p); say(`All of ${p.name} is in your favourites.`) } }] : [],
    ...gone.length ? [{ label: 'Put back what was taken out', detail: count(gone.length, 'channel'), icon: 'restart' as const, act: () => { prefs.packsOut.value = prefs.packsOut.value.filter(x => !gone.includes(x)); say(`${p.name} is complete again.`) } }] : []] })
}
/** [from] is the list it was opened in: "fav", "pack:ca.sports"… */
export function channelMenu(c: Channel, from = '') {
  const fav = lib.isFav(c), pack = from.startsWith('pack:') ? lib.packs.value.find(p => p.id === from.slice(5)) : undefined, p = lib.nowOn(c)
  ask({ title: c.name, say: facts(rules.placeName(c.place), count(c.sources.length, 'stream')), choices: [
    { label: fav ? 'Remove from favourites' : 'Add to favourites', icon: fav ? 'starOff' : 'star', act: () => { lib.toggleFav(c); say(fav ? `${c.name} is no longer a favourite.` : `${c.name} is now a favourite.`) } },
    ...from === 'fav' && lib.favs.value.length > 1 ? [{ label: 'Move in favourites', detail: 'Place it higher or lower', icon: 'move' as const, stay: true, act: () => moveFav(c) }] : [],
    ...pack ? [{ label: `Take out of ${pack.name}`, icon: 'hide' as const, stay: true, act: () => { lib.takeOut(pack.id, c, true); ask({ title: `${c.name} is out of ${pack.name}`, say: "It's still in every other list.", closesIn: 8000, choices: [{ label: 'Done', act: () => {} }, { label: 'Undo', act: () => lib.takeOut(pack.id, c, false) }] }) } }] : [],
    ...c.sources.length > 1 ? [{ label: 'Choose a stream', detail: (lib.pinnedSource(c) === undefined ? 'Automatic: ' : '') + describe(lib.ranked(c)[0]), icon: 'streams' as const, stay: true, act: () => streams(c) }] : [],
    ...p && lib.replayDays(c) > 0 ? [{ label: 'Start over', detail: p.title, icon: 'restart' as const, act: () => replay(c, p) }] : [],
    { label: 'Hide this channel', icon: 'hide', stay: true, act: () => { lib.hide(c.key, true); ask({ title: `${c.name} is hidden`, say: "It won't show in any list. You can bring hidden channels back in Settings.", closesIn: 8000, choices: [{ label: 'Done', act: () => {} }, { label: 'Undo', act: () => lib.hide(c.key, false) }] }) } }] })
}
function moveFav(c: Channel) {
  ask({ title: `Move ${c.name}`, say: `Now number ${lib.favs.value.indexOf(c.key) + 1} of ${lib.favs.value.length} in your favourites.`, choices: [
    { label: 'Move up', stay: true, act: () => { lib.moveFav(c, -1); moveFav(c) } }, { label: 'Move down', stay: true, act: () => { lib.moveFav(c, 1); moveFav(c) } }, { label: 'Done', act: () => {} }] })
}
export const describe = (s: Source) => facts((rules.qualityName(lib.heightOf(s)) || 'Quality unknown') + (s.fps >= 50 ? ` ${s.fps} fps` : ''), lib.checked(s) && 'checked', lib.failedLately(s) && "didn't work earlier")
export function streams(c: Channel) {
  const pinned = lib.pinnedSource(c), playing = play.channel()?.key === c.key; const use = (id: number | null) => playing && play.isLive() ? play.useStream(id) : lib.pin(c, id)
  ask({ title: `Streams for ${c.name}`, say: 'Automatic uses the best one that works and moves on if it stops.', choices: [{ label: 'Automatic', chosen: pinned === undefined, act: () => use(null) },
    ...lib.ranked(c).map(s => ({ label: describe(s), detail: rules.streamName(s.raw) + (playing && play.current.value === s.id ? '  ·  playing now' : ''), chosen: pinned === s.id, act: () => use(s.id) }))] })
}
/** What choosing a programme in the guide does, for past, present and future. */
export function programme(c: Channel, p: Programme, from: Channel[]) {
  const now = Date.now(), live = now >= p.start && now < p.stop, days = lib.replayDays(c), again = days > 0 && p.start < now && now - p.start < days * 86_400_000
  if (live && !again) return watch(c, from)
  const on = lib.hasReminder(c, p)
  ask({ title: p.title, say: facts(c.name, day(p.start, now), span(p.start, p.stop)) + (p.about ? '\n\n' + p.about : ''), choices: [
    ...live ? [{ label: 'Watch live', icon: 'play' as const, act: () => watch(c, from) }] : [],
    ...again ? [{ label: live ? 'Start from the beginning' : 'Watch from the start', icon: 'restart' as const, act: () => replay(c, p) }] : [],
    ...p.start > now ? [{ label: on ? 'Cancel the reminder' : 'Remind me when it starts', detail: on ? '' : 'While Dial is open', icon: 'bell' as const, act: () => { lib.toggleReminder(c, p); say(on ? 'Reminder cancelled.' : `You'll see a reminder here at ${clock(p.start)}.`) } }] : [],
    ...!live ? [{ label: `Go to ${c.name}`, detail: 'Live now', icon: 'live' as const, act: () => watch(c, from) }] : []] })
}

// ---- Movies and shows ----

export const copies = (t: Title) => play.rankCopies(t.copies, titlePlaces())
export function playMovie(t: Title, startAt = 0, copy?: number) { const c = copies(t); play.movie(t, copy === undefined ? c : [...c.filter(x => x.id === copy), ...c.filter(x => x.id !== copy)], startAt); play.setFull(true) }
export function playEpisode(t: Title, all: Episode[], i: number, startAt = 0) { play.episode(t, all, i, startAt); play.setFull(true) }
/** The first copy of a show that actually has episodes. */
export async function episodes(list: Copy[]): Promise<Episode[]> { for (const c of list) { const e = (await net.show(lib.login.value!, c.id)).episodes; if (e.length) return e } return [] }
/** Picks up where it stopped; a finished episode moves on to the next one. */
export async function resume(p: Progress) {
  const t = lib.titleOf(p.kind, p.key); if (!t) return say(`${p.name} is no longer available.`)
  if (p.kind === 'MOVIE') return playMovie(t, p.position, p.id)
  let e: Episode[]; try { e = await episodes(copies(t)) } catch (x) { return say((x as net.ProviderError).say) }
  let i = e.findIndex(x => x.id === p.id); if (i < 0) i = e.findIndex(x => x.season === p.season && x.number === p.episode)
  if (i < 0) open({ is: 'details', title: t }); else if (lib.done(p) && i + 1 < e.length) playEpisode(t, e, i + 1); else playEpisode(t, e, i, lib.done(p) ? 0 : p.position)
}
export function titleMenu(t: Title) {
  const fav = lib.isMine(t)
  ask({ title: t.name, say: facts(t.year > 0 && String(t.year), rules.qualityName(t.h)), choices: [{ label: 'Open', icon: 'play', act: () => open({ is: 'details', title: t }) },
    { label: fav ? 'Remove from My list' : 'Add to My list', icon: fav ? 'starOff' : 'star', act: () => { lib.toggleMine(t); say(fav ? 'Removed from My list.' : `${t.name} is in My list.`) } }] })
}
export const progressMenu = (p: Progress) => ask({ title: p.name, say: p.label || (p.kind === 'MOVIE' ? `Stopped at ${timecode(p.position)}` : ''), choices: [{ label: 'Carry on watching', icon: 'play', act: () => resume(p) }, { label: 'Remove from Continue watching', icon: 'hide', act: () => { lib.forget(p); say(`${p.name} was removed. It will start from the beginning next time.`) } }] })
/** How to let Dial through, in the browsers that have a setting for it. */
export const letIn = () => {
  const chromium = 'chrome' in window && !matchMedia('(pointer: coarse)').matches
  ask({ title: 'Let Dial reach your provider', say: `Your provider's address starts with http. Dial's own page is secure, so ${chromium ? 'this browser blocks the two from talking until you allow it' : "this browser doesn't let the two talk, and has no setting for it"}.\n\n` + (chromium
    ? '1. Click the icon just left of the web address.\n2. Open Site settings.\n3. Beside Insecure content, choose Allow.\n4. Come back here and press Reload.\n\nYou only do this once. “Load unsafe scripts” works too, but only until you close the tab, and clearing site settings undoes it.\n\nYour sign-in and video then travel unencrypted, as they do in most IPTV apps.'
    : 'Use Dial on Windows or Android TV, which have no such limit, or set up a relay.'), choices: [
    ...chromium ? [{ label: 'Reload', icon: 'restart' as const, act: () => location.reload() }] : [], { label: 'Use a relay instead', icon: 'streams', stay: true, act: () => ask({ title: 'Relay', say: RELAY, choices: [], relay: true }) }] })
}
export const sleepMenu = () => ask({ title: 'Sleep timer', say: play.sleepAt.value ? `Stops at ${clock(play.sleepAt.value)}.` : 'Stops the picture and sound by itself.', choices: [0, 15, 30, 45, 60, 90, 120].map(m => ({ label: m ? runtime(m) : 'Off', chosen: !m && !play.sleepAt.value, act: () => { play.sleepIn(m); say(m ? `Stops at ${clock(play.sleepAt.value)}.` : 'Sleep timer is off.') } })) })

play.mediaKeys(step)
