// The door to the background worker: call a job by name, get its answer or a ProviderError.
import { ProviderError, open } from './net'
import type { Work } from './worker'

let worker: Worker | null = null; let last = 0
/** Fetches for the worker what only a page may fetch, and hands the answer over as it arrives. */
async function fetchFor(w: Worker, need: number, url: string, wait: number) {
  try {
    const r = await open(url, wait)
    try { w.postMessage({ need, body: r.body }, r.body ? [r.body as unknown as Transferable] : []) } catch { w.postMessage({ need, body: await r.blob() }) } // Safari can't hand over a stream
  } catch (x: any) { w.postMessage({ need, bad: x instanceof ProviderError ? { say: x.say, signIn: x.signIn, why: x.why } : { say: "Couldn't reach that server. Check the address and your internet connection.", why: 'gone' } }) }
}
const waiting = new Map<number, { ok: (v: any) => void; no: (e: Error) => void }>()
function start() {
  worker = new Worker('worker.js', { type: 'module' })
  const mine = worker
  worker.onmessage = e => {
    if (e.data.need) return void fetchFor(mine, e.data.need, e.data.url, e.data.wait)
    const { id, ok, bad } = e.data; const w = waiting.get(id); if (!w) return
    waiting.delete(id)
    if (bad) { if (bad.detail) console.error(bad.detail); w.no(new ProviderError(bad.say, bad.signIn, bad.why)) } else w.ok(ok)
  }
  worker.onerror = e => { console.error(e.message); for (const w of waiting.values()) w.no(new ProviderError('Something went wrong while reading your lists. Try again.')); waiting.clear() }
  return worker
}
type Jobs = { [K in keyof Work]: (...a: Parameters<Work[K]>) => ReturnType<Work[K]> }
export const ask = new Proxy({} as Jobs, { get: (_, name: string) => (...args: unknown[]) => new Promise((ok, no) => { const id = ++last; waiting.set(id, { ok, no }); (worker ?? start()).postMessage({ id, name, args }) }) })
