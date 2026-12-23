// The heavy work, away from the screen: reading the provider's lists, sorting them with the shared rules, and reading the guide.
import * as rules from '../rules/rules.mjs'
import * as net from './net'
import { eachGuide, get, put, replaceGuide } from './store'
import { read } from './xmltv'
import type { Channel, Kind, Login, Pack, Programme, Shelf, Title, Titles } from './types'

// The country question has already downloaded the whole list once; the first refresh reuses it.
interface Raw { cats: Record<string, string>; rows: any[] }
let raw: Raw | null = null
const list = async (l: Login): Promise<Raw> => raw ?? await Promise.all([net.categories(l, 'LIVE'), net.live(l)]).then(([c, rows]) => raw = { cats: Object.fromEntries(c), rows })
const logos = fetch('logos.txt').then(r => r.ok ? r.text() : '').catch(() => '').then(t => rules.logos(t))

const work = {
  relay: async (r: string) => net.setRelay(r),
  signIn: (l: Login) => net.signIn(l),
  account: (l: Login) => net.account(l),
  async countries(l: Login): Promise<Record<string, number>> { raw = null; const r = await list(l); return rules.tally(r.rows, r.cats) },
  async drop() { raw = null },
  async live(l: Login, places: string[], region: string, adult: boolean) {
    const [r] = await Promise.all([list(l), logos]); raw = null
    const channels: Channel[] = rules.channels(r.rows, r.cats, places, region, adult, Date.now()); const counts: Record<string, number> = rules.tally(r.rows, r.cats)
    if (channels.length) await put('channels', channels)
    return { channels, counts }
  },
  async titles(l: Login, k: Kind, places: string[]): Promise<Titles> {
    const cats = await net.categories(l, k); const rows = cats.length ? await net.titles(l, k) : []
    // As with channels: an empty answer where there used to be titles is a hiccup.
    if (!rows.length && (await get<Titles>(k))?.titles.length) throw new net.ProviderError('Your provider sent an empty list, so the last one was kept.')
    const r = rules.titles(rows, cats, places) as { titles: Title[]; shelves: Shelf[] }; const n: Record<string, number> = {}
    for (const t of r.titles) { t.kind = k; for (const s of t.shelves) n[s] = (n[s] ?? 0) + 1 }
    const out = { titles: r.titles, shelves: r.shelves.map(s => ({ ...s, count: n[s.id] ?? 0 })).filter(s => s.count) }
    await put(k, out); return out
  },
  async packs(channels: Channel[], places: string[]): Promise<Pack[]> { return rules.packs(channels, places) },
  async guide(l: Login, ids: string[], from: number, until: number, shift: number) {
    const r = await net.guide(l); if (r.body) await replaceGuide(await read(r.body, new Set(ids), from, until, shift))
  },
  /** What's on from now for a few hours, for every channel at once; the long descriptions stay behind. */
  async soon(from: number, until: number) {
    const out: Programme[][] = []
    await eachGuide(l => { const n = l.filter(p => p.stop > from && p.start < until).map(p => ({ ...p, about: rules.yearIn(p.about) ? p.about : '' })); if (n.length) out.push(n) })
    return out
  },
}
export type Work = typeof work
const asked = new Map<number, { ok: (r: Response) => void; no: (e: Error) => void }>(); let last = 0
net.askPage((url, wait) => new Promise((ok, no) => { const need = ++last; asked.set(need, { ok, no }); postMessage({ need, url, wait }) }))
onmessage = async e => {
  if (e.data.need) { const { need, body, bad } = e.data, a = asked.get(need)!; asked.delete(need); return bad ? a.no(new net.ProviderError(bad.say, bad.signIn, bad.why)) : a.ok(new Response(body)) }
  const { id, name, args } = e.data
  try { postMessage({ id, ok: await (work as any)[name](...args) }) }
  catch (x: any) { postMessage({ id, bad: x instanceof net.ProviderError ? { say: x.say, signIn: x.signIn, why: x.why } : { say: 'Something went wrong while reading your lists. Try again.', detail: String(x?.stack ?? x) } }) }
}
