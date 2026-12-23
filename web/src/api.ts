// The door to the background worker: call a job by name, get its answer or a ProviderError.
import { ProviderError } from './net'
import type { Work } from './worker'

let worker: Worker | null = null; let last = 0
const waiting = new Map<number, { ok: (v: any) => void; no: (e: Error) => void }>()
function start() {
  worker = new Worker('worker.js', { type: 'module' })
  worker.onmessage = e => {
    const { id, ok, bad } = e.data; const w = waiting.get(id); if (!w) return
    waiting.delete(id)
    if (bad) { if (bad.detail) console.error(bad.detail); w.no(new ProviderError(bad.say, bad.signIn, bad.why)) } else w.ok(ok)
  }
  worker.onerror = e => { console.error(e.message); for (const w of waiting.values()) w.no(new ProviderError('Something went wrong while reading your lists. Try again.')); waiting.clear() }
  return worker
}
type Jobs = { [K in keyof Work]: (...a: Parameters<Work[K]>) => ReturnType<Work[K]> }
export const ask = new Proxy({} as Jobs, { get: (_, name: string) => (...args: unknown[]) => new Promise((ok, no) => { const id = ++last; waiting.set(id, { ok, no }); (worker ?? start()).postMessage({ id, name, args }) }) })
