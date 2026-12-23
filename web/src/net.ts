// Talking to a provider from a web page. Browsers add two rules of their own: a secure page can't use an http address,
// and a server has to say that other sites may read its answers. A relay gets round both.
import type { Account, Episode, Kind, Login, MovieInfo, Programme, ShowInfo } from './types'

export type Why = '' | 'http' | 'closed' | 'gone'
/** Every way a provider can let us down, in words for the person watching. */
export class ProviderError extends Error {
  constructor(public say: string, public signIn = false, public why: Why = '') { super(say) }
}

let relay = ''
export const setRelay = (r: string) => { relay = r }
/** The relay's address as typed, tidied; '' for none, null when it isn't an address. */
export function parseRelay(typed: string): string | null {
  const t = typed.trim(); if (!t) return ''
  try { const u = new URL(t.includes('://') ? t : 'https://' + t); return u.origin + u.pathname.replace(/\/+$/, '') } catch { return null }
}
/** "http://a.tv:80/x" becomes "<relay>/http/a.tv:80/x". */
export const via = (url: string) => relay ? `${relay}/${url.replace('://', '/')}` : url

/** Accepts "host:port", a full address, or a whole get.php / player_api.php link with the sign-in inside. */
export function parseLogin(server: string, user: string, pass: string): Login | null {
  const typed = server.trim(); if (!typed) return null
  let u: URL
  try { u = new URL(typed.includes('://') ? typed : 'http://' + typed) } catch { return null }
  if (!/^https?:$/.test(u.protocol) || !u.hostname) return null
  return { server: `${u.protocol}//${u.host}${u.pathname.slice(0, u.pathname.lastIndexOf('/')).replace(/\/+$/, '')}`, user: u.searchParams.get('username') ?? user.trim(), pass: u.searchParams.get('password') ?? pass.trim() }
}

const NOT_XTREAM = 'That server answered, but not like an Xtream service. Check the address.'
const api = (l: Login, q: Record<string, string | number> = {}, page = 'player_api.php') => {
  const u = new URL(`${l.server}/${page}`); u.searchParams.set('username', l.user); u.searchParams.set('password', l.pass)
  for (const k in q) u.searchParams.set(k, String(q[k]))
  return u.toString()
}

/** Whether the browser itself keeps this page from http addresses. Dial's own address over http is asked for: it always answers, so only the browser can say no. */
export async function shutOut(url: string): Promise<boolean> {
  if (relay || location.protocol !== 'https:' || !url.startsWith('http:') || !navigator.onLine) return false
  const asked = performance.now()
  try { await fetch(`http://${location.host}/icon.svg`, { mode: 'no-cors', cache: 'no-store', credentials: 'omit', signal: AbortSignal.timeout(5000) }); return false } catch { return performance.now() - asked < 100 }
}
/** A browser only says "failed". This finds out which kind of failed it was. */
async function whyNot(url: string): Promise<ProviderError> {
  if (!navigator.onLine) return new ProviderError("You're not connected to the internet.")
  if (relay) return new ProviderError("Your relay didn't answer. Check its address in Settings, and your internet connection.", false, 'gone')
  if (await shutOut(url)) return new ProviderError("This browser is blocking your provider, because its address starts with http.", true, 'http')
  try {
    await fetch(new URL(url).origin, { mode: 'no-cors', cache: 'no-store', credentials: 'omit', signal: AbortSignal.timeout(8000) })
    return new ProviderError("Your provider's server is there, but it doesn't let web pages use it.", true, 'closed')
  } catch { return new ProviderError("Couldn't reach that server. Check the address and your internet connection.", false, 'gone') }
}

// The browser's "Insecure content: Allow" counts for a page but never for its workers, so a worker asks the page to fetch for it.
type Ask = (url: string, wait: number) => Promise<Response>
let page: Ask | null = null
export const askPage = (a: Ask) => { page = a }

export async function open(url: string, wait = 90_000): Promise<Response> {
  if (page && !relay && location.protocol === 'https:' && url.startsWith('http:')) return page(url, wait)
  let r: Response; const stop = new AbortController(); const clock = setTimeout(() => stop.abort(), wait)
  try { r = await fetch(via(url), { signal: stop.signal, credentials: 'omit', referrerPolicy: 'no-referrer', cache: 'no-store' }) }
  catch { throw stop.signal.aborted ? new ProviderError("Your provider's server took too long to answer. Try again in a few minutes.", false, 'gone') : await whyNot(url) }
  finally { clearTimeout(clock) }
  if (r.ok) return r
  if (relay && r.headers.get('x-dial-relay') === 'refused') throw new ProviderError("Your relay didn't accept its key. Check its address in Settings.")
  if (r.status === 401 || r.status === 403) throw new ProviderError('Your provider refused the sign-in. Check the username and password.', true)
  if (r.status === 404) throw new ProviderError('No Xtream service was found at that address.', true)
  throw new ProviderError(`Your provider's server had a problem (error ${r.status}). Try again in a few minutes.`)
}
async function json(url: string, wait?: number): Promise<any> {
  const r = await open(url, wait)
  try { return await r.json() } catch { throw new ProviderError(NOT_XTREAM, true) }
}

// ---- Tolerant readers: the same field arrives as "12", 12, null, [] or {} depending on the panel ----

const str = (v: any): string => v == null ? '' : v === true ? '1' : v === false ? '0' : Array.isArray(v) ? v.map(str).filter(Boolean).join(',') : typeof v === 'object' ? '' : String(v).trim()
const int = (v: any) => { const n = Number(str(v)); return Number.isFinite(n) ? Math.trunc(n) : 0 }
const words = (o: any, ...keys: string[]) => { for (const k of keys) { const v = o?.[k]; if (v != null && typeof v !== 'object') { const s = String(v).trim(); if (s && s !== 'null') return s } } return '' }
const picture = (v: any) => { const s = Array.isArray(v) ? v[0] : v; return typeof s === 'string' && s !== 'null' ? s : '' }
const year = (s: string) => Number(/(19|20)\d{2}/.exec(s)?.[0] ?? 0)
const trailer = (s: string) => s.match(/[\w-]{11}/g)?.pop() ?? ''
const minutes = (o: any) => {
  const s = Math.trunc(Number(words(o, 'duration_secs')) / 60); if (s > 0) return s
  const m = Number(words(o, 'episode_run_time', 'runtime')); if (m > 0) return Math.trunc(m)
  const p = words(o, 'duration').split(':').map(Number); return p.length >= 2 && p.every(Number.isFinite) ? p[0] * 60 + p[1] : 0
}
const plain = (s: string) => { try { return new TextDecoder('utf-8', { fatal: true }).decode(Uint8Array.from(atob(s), c => c.charCodeAt(0))).trim() } catch { return s } }

/** How far the server's clock is from UTC, in minutes: replays are asked for in its time, and the zone it names is not always the one it keeps. */
function ahead(named: string, shown: string, stamp: number) {
  const wall = Date.parse(shown.trim().replace(' ', 'T') + 'Z') / 1000
  const quarters = Math.round((wall - stamp) / 900)
  if (stamp > 0 && Number.isFinite(wall) && Math.abs(quarters) <= 56) return quarters * 15
  try { const at = new Date(); return Math.round((Date.parse(at.toLocaleString('en-US', { timeZone: named }) + ' UTC') - Date.parse(at.toLocaleString('en-US', { timeZone: 'UTC' }) + ' UTC')) / 60_000) } catch { return 0 }
}

export async function account(l: Login, wait?: number): Promise<Account> {
  const o = await json(api(l), wait); const u = o?.user_info
  if (!u) throw new ProviderError(NOT_XTREAM, true)
  if (String(u.auth) === '0') throw new ProviderError("That username or password isn't right.", true)
  const status = String(u.status ?? 'Active').toLowerCase(); const expires = int(u.exp_date) * 1000
  if (status === 'expired' || expires > 0 && expires < Date.now()) throw new ProviderError('Your subscription has expired. Renew it with your provider, then try again.', true)
  if (status === 'banned' || status === 'disabled') throw new ProviderError('Your provider has switched this account off. Contact them to sort it out.', true)
  const s = o.server_info ?? {}
  return { expires, connections: int(u.max_connections), formats: Array.isArray(u.allowed_output_formats) ? u.allowed_output_formats.map(str) : [], clock: ahead(str(s.timezone), str(s.time_now), int(s.timestamp_now)) }
}

/** The addresses worth trying for what was typed. A secure page tries the secure ones first. */
export async function signIn(typed: Login): Promise<{ login: Login; account: Account }> {
  const u = new URL(typed.server); const at = (server: string) => ({ ...typed, server })
  const secure = u.protocol === 'https:' ? [typed] : [at(typed.server.replace('http:', 'https:')), ...u.port ? [at(`https://${u.hostname}${u.pathname.replace(/\/$/, '')}`)] : []]
  const tryAll = async (list: Login[], wait: number) => {
    const errors: ProviderError[] = []
    const got = await Promise.any(list.map(async login => { try { return { login, account: await account(login, wait) } } catch (e) { errors.push(e as ProviderError); throw e } })).catch(() => null)
    return { got, errors }
  }
  const first = u.protocol === 'https:' || relay || location.protocol !== 'https:' ? [typed] : secure
  const a = await tryAll(first, 20_000); if (a.got) return a.got
  // The server itself said no: another way in would say the same.
  const said = a.errors.find(e => e.signIn && !e.why); if (said) throw said
  if (first === secure || !relay && first[0] === typed && u.protocol === 'http:') {
    const b = await tryAll(first === secure ? [typed] : secure, 12_000); if (b.got) return b.got
    const all = [...a.errors, ...b.errors]
    throw all.find(e => e.signIn && !e.why) ?? all.find(e => e.why === 'closed') ?? all.find(e => e.why === 'http') ?? a.errors[0]
  }
  throw a.errors[0]
}

const LISTS = { LIVE: ['get_live_categories', 'get_live_streams'], MOVIE: ['get_vod_categories', 'get_vod_streams'], SHOW: ['get_series_categories', 'get_series'] }
const rows = (v: any): any[] => Array.isArray(v) ? v.filter(x => x && typeof x === 'object') : []
export async function categories(l: Login, k: Kind | 'LIVE'): Promise<[string, string][]> { return rows(await json(api(l, { action: LISTS[k][0] }))).map(r => [str(r.category_id), str(r.category_name)]) }
export async function live(l: Login) {
  return rows(await json(api(l, { action: LISTS.LIVE[1] }))).map(f => ({ id: int(f.stream_id), name: str(f.name), cat: str(f.category_id), num: int(f.num), logo: str(f.stream_icon), epg: str(f.epg_channel_id).toLowerCase(), days: int(f.tv_archive) === 1 ? Math.max(1, int(f.tv_archive_duration)) : 0 })).filter(r => r.id)
}
export async function titles(l: Login, k: Kind) {
  return rows(await json(api(l, { action: LISTS[k][1] }))).map(f => {
    const one = str(f.category_id), many = str(f.category_ids)
    return {
      id: int(k === 'MOVIE' ? f.stream_id : f.series_id), name: str(f.name), cats: !many || many === one ? [one].filter(Boolean) : [...new Set([...many.split(','), one].map(s => s.trim()).filter(Boolean))],
      poster: str(f.stream_icon) || str(f.cover), rating: Math.min(10, Math.max(0, Number(str(f.rating)) || 0)), added: Number(str(f.added) || str(f.last_modified)) || 0, ext: str(f.container_extension) || 'mp4',
      year: year(str(f.year) || str(f.releaseDate) || str(f.release_date)), plot: str(f.plot), genre: str(f.genre), wide: str(f.backdrop_path).split(',')[0], cast: str(f.cast),
    }
  }).filter(r => r.id)
}

export async function movie(l: Login, id: number): Promise<MovieInfo> {
  const o = (await json(api(l, { action: 'get_vod_info', vod_id: id })))?.info ?? {}
  return { plot: words(o, 'plot', 'description'), cast: words(o, 'cast', 'actors'), genre: words(o, 'genre'), wide: picture(o.backdrop_path) || words(o, 'cover_big', 'movie_image'), minutes: minutes(o), rating: Number(words(o, 'rating')) || 0, year: year(words(o, 'releasedate', 'release_date', 'releaseDate')), trailer: trailer(words(o, 'youtube_trailer')) }
}
export async function show(l: Login, id: number): Promise<ShowInfo> {
  const o = await json(api(l, { action: 'get_series_info', series_id: id })); const i = o?.info ?? {}; const episodes: Episode[] = []
  const take = (season: number | null, list: any) => rows(list).forEach((e, n) => {
    const x = e.info ?? {}; const sid = int(e.id); if (!sid) return
    episodes.push({ id: sid, season: e.season != null ? int(e.season) : season ?? 1, number: int(e.episode_num) || n + 1, title: words(e, 'title'), ext: words(e, 'container_extension') || 'mp4', plot: words(x, 'plot', 'overview'), image: words(x, 'movie_image', 'cover_big'), minutes: minutes(x) })
  })
  const e = o?.episodes
  if (Array.isArray(e)) e.forEach(x => take(null, x)); else if (e) for (const k in e) take(Number(k), e[k])
  episodes.sort((a, b) => (a.season || 999) - (b.season || 999) || a.number - b.number)
  return { plot: words(i, 'plot'), cast: words(i, 'cast'), genre: words(i, 'genre'), wide: picture(i.backdrop_path) || words(i, 'cover'), rating: Number(words(i, 'rating')) || 0, year: year(words(i, 'releaseDate', 'release_date')), trailer: trailer(words(i, 'youtube_trailer')), episodes }
}
export async function shortGuide(l: Login, id: number, epg: string): Promise<Programme[]> {
  return rows((await json(api(l, { action: 'get_short_epg', stream_id: id, limit: 8 })))?.epg_listings).map(p => ({ epg, start: Number(words(p, 'start_timestamp')) * 1000, stop: Number(words(p, 'stop_timestamp', 'end_timestamp')) * 1000, title: plain(words(p, 'title')), about: plain(words(p, 'description')), episode: '', picture: '' })).filter(p => p.start > 0 && p.stop > p.start)
}
export const guide = (l: Login) => open(api(l, {}, 'xmltv.php'), 180_000)

const path = (l: Login, kind: string, ...more: (string | number)[]) => via([l.server, kind, encodeURIComponent(l.user), encodeURIComponent(l.pass), ...more].join('/'))
export const liveUrl = (l: Login, id: number, hls: boolean) => path(l, 'live', `${id}.${hls ? 'm3u8' : 'ts'}`)
export const fileUrl = (l: Login, k: Kind, id: number, ext: string) => path(l, k === 'MOVIE' ? 'movie' : 'series', `${id}.${ext}`)
/** Catch-up addresses use the server's own clock, whatever the viewer's time zone. */
export function catchUpUrl(l: Login, id: number, start: number, stop: number, clock: number, hls: boolean) {
  const at = new Date(start + clock * 60_000).toISOString()
  return path(l, 'timeshift', Math.max(1, Math.trunc((stop - start) / 60_000)), `${at.slice(0, 10)}:${at.slice(11, 13)}-${at.slice(14, 16)}`, `${id}.${hls ? 'm3u8' : 'ts'}`)
}
