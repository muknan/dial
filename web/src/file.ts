// Reads a far-away file over a single connection. Many plans count every open request as a stream, so it reads straight
// on whenever it can, asks for another place only when it has to, and waits its turn when the provider says "too many".
export interface FileTrouble { code?: number; missing?: boolean; blocked?: boolean }

const wait = (ms: number) => new Promise<void>(done => { setTimeout(done, ms) })
const PIECE = 1 << 18, KEEP = 160 // 40 MB
/** Codes providers use for "too many at once"; it passes in a few seconds, once they notice the last request ended. */
const busy = (code: number) => code === 403 || code === 429 || code === 503 || code === 509 || code >= 456 && code <= 458

export class FarFile {
  why: FileTrouble = {}; steady = false; size = 0
  private gone = false; private stop: AbortController | null = null; private reader: ReadableStreamDefaultReader<Uint8Array> | null = null
  private at = -1; private rest: Uint8Array = new Uint8Array(0); private kept = new Map<number, Uint8Array>(); private turn: Promise<unknown> = Promise.resolve()
  constructor(private url: string) {}

  length = () => this.inTurn(async () => { if (!this.size) await this.open(0); return this.size })
  read = (from: number, to: number) => this.inTurn(async () => {
    const out = new Uint8Array(to - from)
    for (let n = Math.floor(from / PIECE); n * PIECE < to; n++) { const p = await this.piece(n), a = Math.max(from, n * PIECE), b = Math.min(to, n * PIECE + p.length); if (b > a) out.set(p.subarray(a - n * PIECE, b - n * PIECE), a - from) }
    return out
  })
  close() { this.gone = true; this.drop(); this.kept.clear() }

  private inTurn<T>(f: () => Promise<T>): Promise<T> { const p = this.turn.then(f, f); this.turn = p.catch(() => {}); return p }
  private drop() { this.stop?.abort(); this.stop = null; this.reader = null; this.at = -1; this.rest = new Uint8Array(0) }

  private async piece(n: number): Promise<Uint8Array> {
    const have = this.kept.get(n); if (have) { this.kept.delete(n); this.kept.set(n, have); return have }
    for (let tries = 0; ; tries++) {
      try {
        // A little further on is quicker reached by reading there than by asking again.
        const next = this.at < 0 ? -1 : this.at / PIECE
        if (next < 0 || n < next || n > next + 8) await this.open(n * PIECE)
        for (let p = this.at / PIECE; p < n; p++) this.keep(p, await this.take())
        const got = await this.take(); this.keep(n, got); return got
      } catch (e) {
        this.drop(); if (this.gone || this.why.code || tries >= (this.steady ? 6 : 1)) throw e
        await wait(400 + 700 * tries)
      }
    }
  }
  private keep(n: number, p: Uint8Array) { this.kept.set(n, p); if (this.kept.size > KEEP) for (const k of this.kept.keys()) if (k) { this.kept.delete(k); break } }

  private async take(): Promise<Uint8Array> {
    const want = Math.min(PIECE, this.size - this.at), out = new Uint8Array(want); let have = 0
    while (have < want) {
      if (!this.rest.length) { const r = await this.reader!.read(); if (r.done) throw new Error('The file broke off'); this.rest = r.value }
      const n = Math.min(want - have, this.rest.length); out.set(this.rest.subarray(0, n), have); this.rest = this.rest.subarray(n); have += n
    }
    this.at += PIECE; return out
  }

  private async open(from: number) {
    this.drop()
    for (let n = 0; ; n++) {
      if (this.gone) throw new DOMException('', 'AbortError')
      const stop = this.stop = new AbortController(); let r: Response; const slow = setTimeout(() => stop.abort(), 20_000)
      try { r = await fetch(this.url, { headers: { range: `bytes=${from}-` }, signal: stop.signal, credentials: 'omit', referrerPolicy: 'no-referrer', cache: 'no-store' }) } catch (e) { if (!this.gone) this.why = stop.signal.aborted ? {} : { blocked: true }; throw e } finally { clearTimeout(slow) }
      if (r.ok && r.body && (r.status === 206 || !from)) {
        this.why = {}; this.size ||= Number(/\/(\d+)$/.exec(r.headers.get('content-range') ?? '')?.[1]) || Number(r.headers.get('content-length')) || 0
        if (!this.size) { stop.abort(); throw new Error('No length') }
        this.reader = r.body.getReader(); this.at = from; return
      }
      stop.abort(); this.why = r.ok ? {} : { code: r.status, missing: r.status === 404 }
      if (!busy(r.status) || n >= 9) throw new Error(`Answered ${r.status}`)
      await wait(250 + 150 * n)
    }
  }
}
