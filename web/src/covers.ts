// The right picture for what's on: the guide's own, then the same movie or show in the viewer's library, then a public TV database.
// A wrong picture is worse than none, so anything that could be two different titles is left without one.
import * as rules from '../rules/rules.mjs'
import * as lib from './library'
import { isFilm } from './onnow'
import { prefs } from './prefs'
import { put } from './store'
import type { Channel, Programme, Title } from './types'

export interface Cover { poster: string; title?: Title }
const DAY = 86_400_000

/** Sports channels fill whole evenings with talk that shares a name with some film, so there only the guide's word counts. */
const film = (c: Channel, p: Programme) => c.topic === 'SPORTS' ? rules.saysFilm(p.title) : isFilm(p)
function own(c: Channel, p: Programme): Title | undefined {
  if (!rules.named(p.title)) return
  const { fold, year: written } = rules.readTitle(p.title); if (!fold) return
  const year = written || rules.yearIn(p.about); const all = lib.named(fold).filter(t => t.poster); const want = film(c, p) ? 'MOVIE' : 'SHOW'
  const only = (l: Title[]) => l.length === 1 ? l[0] : undefined
  if (year) return all.find(t => t.year === year && t.kind === want) ?? all.find(t => t.year === year) ?? only(all.filter(t => t.kind === want && Math.abs(t.year - year) <= 1))
  return only(all.filter(t => t.kind === want))
}
const web = (p: Programme) => prefs.webPictures.value ? lib.covers.value[rules.readTitle(p.title).fold] : undefined
/** Only what's already known here; quick enough for hundreds of channels. */
export function quick(c: Channel, p: Programme): Cover { const title = own(c, p); return { poster: p.picture || title?.poster || c.topic !== 'SPORTS' && !film(c, p) && rules.named(p.title) && web(p)?.url || '', title } }

const waiting = new Set<string>(); let line: Promise<unknown> = Promise.resolve()
/** Looks a show up by name when nothing here has a picture for it, two questions a second at most. */
export function look(c: Channel, p: Programme) {
  if (!prefs.webPictures.value || isFilm(p) || lib.isEvent(c) || ['SPORTS', 'NEWS', 'ADULT', 'LOOPS'].includes(c.topic) || !rules.named(p.title)) return
  const { name, fold } = rules.readTitle(p.title); const had = lib.covers.value[fold]
  if (fold.length < 4 || waiting.has(fold) || had && Date.now() - had.at < (had.url ? 90 : 14) * DAY || quick(c, p).poster) return
  waiting.add(fold)
  line = line.then(async () => {
    try {
      const r = await fetch(`https://api.tvmaze.com/search/shows?q=${encodeURIComponent(name)}`, { credentials: 'omit', referrerPolicy: 'no-referrer' }); if (!r.ok) throw r.status
      const same = ((await r.json()) as any[]).map(x => x.show).filter(s => s && rules.fold(s.name ?? '') === fold)
      // The same name in two countries ("The Office", "Ghosts"): the North American one is what these channels carry.
      const at = (s: any) => { const i = ['CA', 'US', 'GB', ''].indexOf((s.network ?? s.webChannel)?.country?.code ?? ''); return i < 0 ? 9 : i }
      const best = same.sort((a, b) => at(a) - at(b))[0]
      lib.covers.value = { ...lib.covers.value, [fold]: { url: best?.image?.medium ?? '', at: Date.now() } }; put('covers', lib.covers.value).catch(() => {})
    } catch { /* no picture this time */ } finally { waiting.delete(fold) }
    await new Promise(ok => setTimeout(ok, 550))
  })
}
