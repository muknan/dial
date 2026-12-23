// Settings the screens read directly: changing one redraws whatever shows it.
import { signal, type Signal } from '@preact/signals'
import { ownRegion } from '../rules/rules.mjs'
import type { Kind } from './types'

const all: { key: string; s: Signal<any>; d: any }[] = []
function saved<T>(key: string, d: T): Signal<T> {
  let v = d
  try { const x = localStorage.getItem('dial.' + key); if (x !== null) v = JSON.parse(x) } catch { /* a blocked or broken store means the default */ }
  const s = signal(v); let first = true
  s.subscribe(x => { if (first) { first = false; return } try { x === undefined ? localStorage.removeItem('dial.' + key) : localStorage.setItem('dial.' + key, JSON.stringify(x)) } catch { /* private windows can refuse */ } })
  all.push({ key, s, d }); return s
}
export const prefs = {
  in: saved('in', false), places: saved<string[]>('places', []), region: saved('region', ownRegion()),
  maxHeight: saved('maxHeight', 0), preview: saved('preview', true), previewSound: saved('previewSound', true), autoNext: saved('autoNext', true),
  adult: saved('adult', false), pin: saved('pin', ''), startLive: saved('startLive', false), guideShift: saved('guideShift', 0),
  hlsOnly: saved('hlsOnly', false), form: saved<'ts' | 'hls' | ''>('form', ''), captions: saved('captions', false), clock: saved('clock', 0),
  connections: saved('connections', 0), expires: saved('expires', 0), syncedAt: saved('syncedAt', 0), guideAt: saved('guideAt', 0), listVersion: saved('listVersion', 0), missed: saved<Kind[]>('missed', []), lastChannel: saved('lastChannel', ''),
  seenPick: saved('introPick', false), packs: saved<string[]>('packs', []), packsOut: saved<string[]>('packsOut', []), placeCounts: saved<Record<string, number>>('placeCounts', {}),
  replays: saved<Record<string, number>>('replays', {}), large: saved('largeText', false), volume: saved('volume', 100), webPictures: saved('webPictures', true),
}
export function forgetPrefs() { for (const { key, s, d } of all) { s.value = d; try { localStorage.removeItem('dial.' + key) } catch { /* nothing kept */ } } }

/** Movies and shows: the spoken languages that go with the chosen countries. */
export const titlePlaces = () => [...new Set([...prefs.places.value.some(p => ['CA', 'US', 'UK', 'AU', 'NZ', 'IE'].includes(p)) ? ['EN'] : [], 'ANY', ...prefs.places.value, ...prefs.adult.value ? ['XXX'] : []])]
