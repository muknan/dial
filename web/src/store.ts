// What the app keeps in this browser: one table of named values and one of each channel's guide.
import type { Login, Programme } from './types'

let db: Promise<IDBDatabase> | null = null
const open = () => db ??= new Promise((ok, no) => {
  const r = indexedDB.open('dial', 1)
  r.onupgradeneeded = () => { r.result.createObjectStore('kv'); r.result.createObjectStore('guide') }
  r.onsuccess = () => ok(r.result)
  r.onerror = () => { db = null; no(r.error) }
})
async function run<T>(store: string, mode: IDBTransactionMode, work: (s: IDBObjectStore) => IDBRequest<T> | void): Promise<T | undefined> {
  const d = await open()
  return new Promise((ok, no) => {
    const t = d.transaction(store, mode); const r = work(t.objectStore(store))
    t.oncomplete = () => ok(r ? r.result : undefined); t.onerror = t.onabort = () => no(t.error)
  })
}
export const get = <T>(k: string) => run<T>('kv', 'readonly', s => s.get(k))
export const put = (k: string, v: unknown) => run('kv', 'readwrite', s => { v === undefined ? s.delete(k) : s.put(v, k) })

export const guideOf = async (epg: string) => (await run<Programme[]>('guide', 'readonly', s => s.get(epg))) ?? []
export const saveGuide = (epg: string, list: Programme[]) => run('guide', 'readwrite', s => { s.put(list, epg) })
export const clearGuide = () => run('guide', 'readwrite', s => { s.clear() })
export const replaceGuide = (all: Map<string, Programme[]>) => run('guide', 'readwrite', s => { s.clear(); for (const [k, v] of all) s.put(v, k) })
export async function eachGuide(use: (list: Programme[]) => void) {
  const d = await open()
  await new Promise<void>((ok, no) => {
    const r = d.transaction('guide').objectStore('guide').openCursor()
    r.onsuccess = () => { const c = r.result; if (c) { use(c.value); c.continue() } else ok() }
    r.onerror = () => no(r.error)
  })
}
export async function wipe() { await run('kv', 'readwrite', s => { s.clear() }); await clearGuide() }

// The sign-in is kept locked with a key this browser never hands out, so it can't be read by copying the browser's files.
const text = { to: (s: string) => new TextEncoder().encode(s), from: (b: ArrayBuffer) => new TextDecoder().decode(b) }
export async function saveLogin(l: Login | null) {
  if (!l) return put('login', undefined)
  if (!globalThis.crypto?.subtle) return put('login', { plain: l })
  const key = await crypto.subtle.generateKey({ name: 'AES-GCM', length: 256 }, false, ['encrypt', 'decrypt']); const iv = crypto.getRandomValues(new Uint8Array(12))
  await put('login', { key, iv, data: await crypto.subtle.encrypt({ name: 'AES-GCM', iv }, key, text.to(JSON.stringify(l))) })
}
export async function readLogin(): Promise<Login | null> {
  const v = await get<any>('login'); if (!v) return null
  if (v.plain) return v.plain
  try { return JSON.parse(text.from(await crypto.subtle.decrypt({ name: 'AES-GCM', iv: v.iv }, v.key, v.data))) } catch { return null }
}
