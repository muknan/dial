// Reads a guide file as it arrives, keeping only the channels and hours we show: the whole file can be 200 MB.
import type { Programme } from './types'

const named: Record<string, string> = { amp: '&', lt: '<', gt: '>', quot: '"', apos: "'" }
const clean = (s: string) => s.replace(/<!\[CDATA\[([\s\S]*?)\]\]>|&(#x?[0-9a-f]+|\w+);/gi, (all, raw, e) => {
  if (raw !== undefined) return raw
  if (e[0] === '#') { const n = e[1] === 'x' || e[1] === 'X' ? parseInt(e.slice(2), 16) : parseInt(e.slice(1), 10); return n > 0 && n < 0x110000 ? String.fromCodePoint(n) : '' }
  return named[e.toLowerCase()] ?? all
}).trim()

/** "20261219180000 -0400" → milliseconds. No zone means UTC, as the format says. */
export function time(s: string | undefined): number {
  const m = /^(\d{4})(\d\d)(\d\d)(\d\d)(\d\d)(\d\d)?\s*(?:([+-])(\d\d)(\d\d))?/.exec(s ?? ''); if (!m) return 0
  const t = Date.UTC(+m[1], +m[2] - 1, +m[3], +m[4], +m[5], +(m[6] ?? 0))
  return m[7] ? t - (m[7] === '-' ? -1 : 1) * (+m[8] * 60 + +m[9]) * 60_000 : t
}
const attr = (tag: string, name: string) => new RegExp(`\\s${name}\\s*=\\s*(?:"([^"]*)"|'([^']*)')`).exec(tag)
const inside = (s: string, tag: string) => { const a = s.search(new RegExp(`<${tag}[\\s>]`)); if (a < 0) return ''; const b = s.indexOf('>', a); if (s[b - 1] === '/') return ''; const c = s.indexOf(`</${tag}`, b); return c < 0 ? '' : clean(s.slice(b + 1, c)) }
const value = (m: RegExpExecArray | null) => m ? m[1] ?? m[2] ?? '' : ''

export async function read(body: ReadableStream<Uint8Array>, keep: Set<string>, from: number, until: number, shift: number): Promise<Map<string, Programme[]>> {
  // Some panels send the file zipped without saying so: look at the first two letters.
  const r = body.getReader(); let first = await r.read()
  while (!first.done && first.value.length < 2) { const n = await r.read(); if (n.done) break; const j = new Uint8Array(first.value.length + n.value.length); j.set(first.value); j.set(n.value, first.value.length); first = { done: false, value: j } }
  const head = first.value ?? new Uint8Array()
  let s: ReadableStream<any> = new ReadableStream({ start(c) { c.enqueue(head) }, async pull(c) { const n = await r.read(); n.done ? c.close() : c.enqueue(n.value) }, cancel: () => r.cancel() })
  if (head[0] === 0x1f && head[1] === 0x8b) s = s.pipeThrough(new DecompressionStream('gzip'))
  const text = new TextDecoder(); const out = new Map<string, Programme[]>(); const seen = new Set<string>(); let left = ''
  const parts = s.getReader()
  for (;;) {
    const { done, value: bytes } = await parts.read()
    left += done ? text.decode() : text.decode(bytes, { stream: true })
    let at = 0
    for (;;) {
      const a = left.indexOf('<programme', at); if (a < 0) { at = Math.max(at, left.length - 12); break }
      const b = left.indexOf('</programme>', a); if (b < 0) { at = a; break }
      at = b + 12
      const end = left.indexOf('>', a); const tag = left.slice(a, end); const id = clean(value(attr(tag, 'channel'))).toLowerCase()
      if (!keep.has(id)) continue
      const start = time(value(attr(tag, 'start'))) + shift, stop = time(value(attr(tag, 'stop'))) + shift
      if (stop <= from || start >= until || stop <= start || seen.has(id + start)) continue
      const p = left.slice(end + 1, b); const title = inside(p, 'title'); if (!title) continue
      seen.add(id + start)
      const icon = /<icon\s[^>]*>/.exec(p)
      let l = out.get(id); if (!l) out.set(id, l = [])
      l.push({ epg: id, start, stop, title, about: inside(p, 'desc').slice(0, 400), episode: inside(p, 'sub-title').slice(0, 160), picture: icon ? clean(value(attr(icon[0], 'src'))) : '' })
    }
    left = left.slice(at)
    if (done) break
  }
  for (const l of out.values()) l.sort((a, b) => a.start - b.start)
  return out
}
