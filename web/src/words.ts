// Times and numbers, said the same way everywhere, all in the viewer's own zone.
import type { Channel } from './types'
import { liveAt } from './library'

const f = (o: Intl.DateTimeFormatOptions) => { const x = new Intl.DateTimeFormat('en-US', o); return (t: number) => x.format(t).replace(/\u202f/g, ' ') }
export const clock = f({ hour: 'numeric', minute: '2-digit', hour12: true })
const dayName = f({ weekday: 'long' }); export const date = f({ year: 'numeric', month: 'long', day: 'numeric' })
/** "8:00 – 11:00 PM", or both halves when they differ. */
export const span = (a: number, b: number) => { const x = clock(a), y = clock(b); return x.slice(-2) === y.slice(-2) ? `${x.slice(0, -3)} – ${y}` : `${x} – ${y}` }
const midnight = (t: number) => new Date(t).setHours(0, 0, 0, 0)
export function day(t: number, now: number) { const n = Math.round((midnight(t) - midnight(now)) / 86_400_000); return n === 0 ? 'Today' : n === 1 ? 'Tomorrow' : n === -1 ? 'Yesterday' : dayName(t) }
export const runtime = (m: number) => m <= 0 ? '' : m < 60 ? `${m} min` : m % 60 === 0 ? `${m / 60} h` : `${Math.trunc(m / 60)} h ${m % 60} min`
export function timecode(ms: number) { const s = Math.max(0, Math.trunc(ms / 1000)), p = (n: number) => String(n).padStart(2, '0'); return s >= 3600 ? `${Math.trunc(s / 3600)}:${p(Math.trunc(s / 60) % 60)}:${p(s % 60)}` : `${Math.trunc(s / 60)}:${p(s % 60)}` }
export const facts = (...parts: (string | false | null | undefined)[]) => parts.filter(Boolean).join('  ·  ')
export const count = (n: number, one: string, many = one + 's') => `${n.toLocaleString('en-US')} ${n === 1 ? one : many}`
export const through = (a: number, b: number, now: number) => b > a ? Math.max(0, Math.min(1, (now - a) / (b - a))) : 0
/** "Live now", "Starts at 8:00 PM", "Friday at 1:00 PM". */
export const whenIs = (c: Channel, now: number) => !c.starts ? '' : liveAt(c, now) ? 'Live now' : day(c.starts, now) === 'Today' ? `Starts at ${clock(c.starts)}` : c.starts - now < 6 * 86_400_000 ? `${day(c.starts, now)} at ${clock(c.starts)}` : `${date(c.starts).split(',')[0]} at ${clock(c.starts)}`
/** The second line of a channel: for an event, when it is and where it's from. */
export const under = (c: Channel, now: number) => c.topic === 'EVENTS' ? facts(whenIs(c, now), c.slot) : c.slot
/** What stands in for a missing logo: an event's slot says more than the teams' initials. */
export const mark = (c: Channel) => c.topic === 'EVENTS' && c.slot ? c.slot : c.name
export function initials(name: string) {
  const w = name.split(' (')[0].split(/[ -]/).map(x => x.replace(/^[^\p{L}\p{N}+]+|[^\p{L}\p{N}+]+$/gu, '')).filter(Boolean); if (!w.length) return ''
  if (w[0].length <= 5) return [w[0], ...w.slice(1).filter(x => /^\d+$/.test(x)).slice(0, 1)].join(' ')
  const s = w.slice(0, 3).map(x => /^\d+$/.test(x) || x === 'TV' ? x : x[0].toUpperCase()).join(''); return s.length === 1 ? w[0].slice(0, 4) : s
}
/** Providers often repeat the show and episode number in the episode's own title; leave only the real name. */
export function episodeName(title: string, show: string) { const t = title.replace(/^.*?S\d{1,2}\s*[.: ]?E\d{1,3}\s*[-:.]*\s*/i, '').trim(); return t.toLowerCase() === show.toLowerCase() || /^episode \d+$/i.test(t) ? '' : t }
/** The same instruction for whatever is in the viewer's hand. */
export const byTouch = matchMedia('(pointer: coarse)').matches && !matchMedia('(any-pointer: fine)').matches
export const press = byTouch ? 'Tap' : 'Click'
export const hold = (what: string) => byTouch ? `hold ${what}` : `right-click ${what}`
export const more = (what: string) => { const s = hold(what); return s[0].toUpperCase() + s.slice(1) }

export const RELAY = "A small program in your own free Cloudflare account that passes your provider's lists and video to this browser. Only you have its address. Leave the box empty to stop using it."
export const RELAY_HELP = 'https://github.com/muknan/dial/tree/main/web/relay'
