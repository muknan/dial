// What's worth watching this minute: a handful for the big card on Home, and the rows under it.
import * as rules from '../rules/rules.mjs'
import { quick, type Cover } from './covers'
import * as lib from './library'
import { prefs } from './prefs'
import { HOUR, type Channel, type Programme } from './types'

export interface NowItem { channel: Channel; programme?: Programme; cover: Cover }
export interface OnNow { picks: NowItem[]; movies: NowItem[]; sports: NowItem[]; kids: NowItem[] }
const UNKNOWN = rules.unknownRank()
const uniq = <T,>(l: T[], by: (x: T) => unknown) => { const s = new Set(); return l.filter(x => { const k = by(x); if (s.has(k)) return false; s.add(k); return true }) }
const isFilm = (p: Programme) => p.stop - p.start >= 70 * 60_000 || rules.saysFilm(p.title)

/** The well-known channels of the viewer's countries, their own area first: what most people would pick as favourites. */
export function wellKnown(most = 60): Channel[] {
  const v = lib.visible.value.filter(c => !lib.isEvent(c) && c.topic !== 'ADULT' && c.topic !== 'LOOPS'); const places = prefs.places.value
  const near = v.filter(c => c.near && c.topic === 'LOCAL')
  const named = places.flatMap((p, i) => v.filter(c => c.place === p && c.rank < UNKNOWN).sort((a, b) => a.rank - b.rank).slice(0, Math.trunc(i === 0 ? most * 2 / 3 : most / 4)))
  const known = uniq([...near, ...named], c => c.key)
  return uniq(known.length >= 12 ? known : uniq([...known, ...v.filter(c => c.place === places[0] || c.place === 'ANY')], c => c.key), c => c.fold).slice(0, most)
}

/** Games on right now: the viewer's own and best-known channels first, then event channels that are live. */
function sportNow(t: number): lib.Match[] {
  const v = lib.visible.value, places = prefs.places.value
  const on = uniq(v.filter(c => c.topic === 'SPORTS').map(c => ({ channel: c, programme: lib.nowOn(c, t) })).filter(m => m.programme && rules.isGame(m.programme.title)), m => m.programme!.title).slice(0, 16)
  const at = (c: Channel) => { const i = places.indexOf(c.place); return i < 0 ? 9 : i }
  return [...on, ...v.filter(c => lib.isEvent(c) && lib.liveAt(c, t)).sort((a, b) => at(a) - at(b)).slice(0, 24 - on.length).map(channel => ({ channel }))]
}

export function whatsOn(): OnNow {
  const t = Date.now(), visible = lib.visible.value, places = prefs.places.value; const known = wellKnown(120); const knownAt = new Map(known.map((c, i) => [c.key, i]))
  const listed = lib.chosen.value.flatMap(p => p.channels), inLists = new Set(listed.map(c => c.key)), favs = new Set(lib.favs.value), recents = new Set(lib.recents.value.slice(0, 8)), hidden = new Set(lib.hidden.value)
  const item = (c: Channel): NowItem | null => { const p = lib.nowOn(c, t); return p && p.title.trim() ? { channel: c, programme: p, cover: quick(c, p) } : null }
  const score = (x: NowItem) => {
    const c = x.channel, p = x.programme!, gone = (t - p.start) / (p.stop - p.start), at = knownAt.get(c.key); let s = 0
    if (favs.has(c.key)) s += 45
    if (recents.has(c.key)) s += 15
    if (inLists.has(c.key)) s += 22
    if (c.near) s += 12
    if (c.place === places[0]) s += 10
    if (at !== undefined) s += 12 - at * 8 / 120
    s += x.cover.title ? 18 + x.cover.title.rating : x.cover.poster ? 12 : 0
    if (c.topic === 'SPORTS' && rules.isGame(p.title)) s += 24
    if (c.topic === 'NEWS') s -= 12
    if (c.topic === 'KIDS') s -= 8
    if (gone < .25) s += 8
    if (gone > .8) s -= 30
    return s
  }
  const mine = [...lib.favs.value, ...lib.recents.value].map(k => lib.byKey.value.get(k)).filter((c): c is Channel => !!c && !hidden.has(c.key) && !lib.isEvent(c) && c.topic !== 'ADULT')
  const some = (l: Channel[]) => l.map(item).filter((x): x is NowItem => !!x)
  const picks = uniq(some(uniq([...mine, ...listed, ...known], c => c.key)).filter(x => rules.named(x.programme!.title) && x.programme!.stop - t > 8 * 60_000).map(x => ({ x, s: score(x) })).sort((a, b) => b.s - a.s).map(o => o.x), x => rules.fold(x.programme!.title)).slice(0, 8)
  const first = places.slice(0, 3); const order = (a: Channel, b: Channel) => (knownAt.get(a.key) ?? 999) - (knownAt.get(b.key) ?? 999) || first.indexOf(a.place) - first.indexOf(b.place)
  const movies = some(uniq(visible.filter(c => first.includes(c.place) && ['MOVIES', 'ENTERTAINMENT', 'LOCAL', 'DOCS'].includes(c.topic)).filter(c => { const p = lib.nowOn(c, t); return !!p && isFilm(p) && p.stop - p.start <= 4 * HOUR && p.stop - t > 20 * 60_000 && rules.named(p.title) }).sort(order), c => rules.fold(lib.nowOn(c, t)!.title)).slice(0, 160))
    .filter(x => x.cover.title?.kind === 'MOVIE' || x.channel.topic === 'MOVIES').map(x => ({ x, n: x.cover.title ? 0 : x.cover.poster ? 1 : 2 })).sort((a, b) => a.n - b.n).map(o => o.x).slice(0, 20)
  const kids = uniq(some(visible.filter(c => first.includes(c.place) && c.topic === 'KIDS').sort(order)).filter(x => rules.named(x.programme!.title)), x => rules.fold(x.programme!.title)).slice(0, 16)
  const sports = sportNow(t).map(m => ({ ...m, cover: m.programme ? quick(m.channel, m.programme) : NONE }))
  // Before the guide arrives there's still a channel to offer.
  const fallback = () => uniq(mine.length || known.length ? [...mine, ...known] : visible, c => c.key).slice(0, 5).map(c => ({ channel: c, programme: lib.nowOn(c, t), cover: NONE }))
  return { picks: picks.length ? picks : fallback(), movies, sports, kids }
}
export const NONE: Cover = { poster: '' }
export { isFilm }
