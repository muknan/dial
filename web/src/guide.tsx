// The time grid. It scrolls like any page, both ways; only the part near the screen is drawn.
import { useSignal } from '@preact/signals'
import { useEffect, useLayoutEffect, useMemo, useRef } from 'preact/hooks'
import { Art, Btn, Empty, Head, Icon, Line, Logo, Long, Round, Status, coverOf, press, useLayout } from './parts'
import { look } from './covers'
import { GroupPicker } from './live'
import * as lib from './library'
import * as ui from './ui'
import { clock, day, facts, span, through } from './words'
import { HOUR, type Channel, type Programme } from './types'

const HALF = HOUR / 2
const pointed = { c: undefined as Channel | undefined, p: undefined as Programme | undefined }

function Row({ c, from, until, seen, px, list, point }: { c: Channel; from: number; until: number; seen: [number, number]; px: number; list: Channel[]; point: (c: Channel, p: Programme) => void }) {
  const all = useSignal<Programme[]>([]), now = lib.now.value
  useEffect(() => { let on = true; lib.day(c).then(l => { if (on) all.value = l }); lib.fillGuide(c); return () => { on = false } }, [c.key, lib.guideVersion.value])
  const x = (t: number) => (t - from) / HALF * px, cells: Programme[] = []; let t = Math.max(from, seen[0] - seen[0] % HALF)
  const gap = (a: number, b: number) => { for (let s = a; s < b;) { const e = Math.min(b, s - s % (2 * HOUR) + 2 * HOUR); cells.push({ epg: '', start: s, stop: e, title: '', about: '', episode: '', picture: '' }); s = e } }
  const end = Math.min(until, seen[1])
  for (const p of all.value) { if (p.stop <= t || p.start >= end) continue; if (p.start > t) gap(t, p.start); cells.push(p); t = p.stop }
  if (t < end) gap(t, end)
  const open = (p: Programme) => p.title ? ui.programme(c, p, list) : now >= p.start && now < p.stop ? ui.watch(c, list) : ui.say("There's no guide information for that time.")
  return <><button type="button" class="who" data-key={c.key} {...press(() => ui.watch(c, list), () => ui.channelMenu(c))}><Logo c={c} /><b class="two">{c.name}</b></button>
    {cells.map(p => { const a = Math.max(p.start, from), b = Math.min(p.stop, until), live = now >= p.start && now < p.stop, w = x(b) - x(a) - 4; return <button type="button" key={p.start} class={`cell${live ? ' live' : ''}${p.title ? '' : ' none'}`} style={{ left: `calc(var(--names) + ${x(a)}px)`, width: `${Math.max(3, w)}px`, '--end': `${x(b) - 4}px` }}
      aria-label={facts(c.name, p.title || 'No information', span(p.start, p.stop))} {...press(() => open(p), () => ui.channelMenu(c))} onPointerEnter={e => { if (e.pointerType === 'mouse') point(c, p) }} onFocus={() => point(c, p)}>
      {w >= 44 && <span>{p.title || 'No information'}</span>}{live && p.title && <Line at={through(a, b, now)} />}{lib.hasReminder(c, p) && <Icon name="bell" size={13} />}</button> })}</>
}

export function Guide() {
  const { phone } = useLayout(), now = lib.now.value, groups = ui.groups.value, box = useRef<HTMLDivElement>(null), n = useSignal(0)
  if (!groups.some(g => g.id === ui.group.value)) ui.group.value = ui.firstGroup()
  const list = useMemo(() => ui.channelsIn(ui.group.value), [ui.group.value, lib.visible.value, lib.favs.value, lib.packs.value])
  const start = now - now % HALF, back = list.some(c => lib.replayDays(c) > 0) ? (phone ? 6 : 24) * HOUR : 0, from = useMemo(() => start - back, [Math.floor(now / HOUR), back]), until = from + back + (phone ? 36 : 48) * HOUR
  const px = phone ? 118 : 180, names = phone ? 104 : 196, height = 57, seen = useSignal<[number, number]>([start, start + 6 * HOUR])
  const see = () => { const e = box.current; if (!e) return; e.style.setProperty('--gone', `${e.scrollLeft}px`); const a = from + e.scrollLeft / px * HALF, b = a + e.clientWidth / px * HALF, step = 2 * HOUR, r: [number, number] = [Math.max(from, Math.floor(a / step) * step - step), Math.ceil(b / step) * step + step]; if (r[0] !== seen.value[0] || r[1] !== seen.value[1]) seen.value = r; ui.places.set('guide-at', a) }
  const jump = (t: number, smooth = true) => box.current?.scrollTo({ left: (t - from) / HALF * px, behavior: smooth ? 'smooth' : 'instant' })
  useLayoutEffect(() => { const at = ui.places.get('guide-at') ?? 0; jump(at > start && at < until ? at : start, false); see(); const o = new ResizeObserver(see); if (box.current) o.observe(box.current); return () => o.disconnect() }, [from, px, list.length > 0])
  useLayoutEffect(() => { const e = box.current; if (!e) return; const i = list.findIndex(c => c.key === ui.channelIn.value[ui.group.value]); e.scrollTop = Math.max(0, (i - 2) * height); pointed.c = undefined; n.value++ }, [ui.group.value])
  n.value
  const c = pointed.c && list.includes(pointed.c) ? pointed.c : list[0], p = pointed.c === c && pointed.p ? pointed.p : c && lib.nowOn(c), cover = coverOf(c, p)
  useEffect(() => { if (c && p?.title) look(c, p) }, [c?.key, p?.title])
  const evening = new Date(now).setHours(19, 0, 0, 0), ticks: number[] = []
  for (let t = Math.max(from, seen.value[0]); t < Math.min(until, seen.value[1]); t += HALF) ticks.push(t)
  const x = (t: number) => (t - from) / HALF * px
  return <div class="guide" style={{ '--names': `${names}px` }}>
    {phone ? <Head title="Guide" /> : <header class="head about">{cover.poster && <Art url={cover.poster} />}<div class="grow"><h1>{p?.title || c?.name || 'Guide'}</h1>
      {c && <p>{facts(c.name, p?.title ? `${day(p.start, now)}, ${span(p.start, p.stop)}` : 'No guide information', p?.episode, !!p?.title && lib.replayDays(c) > 0 && p.start < now && 'Can be replayed', !!p && lib.hasReminder(c, p) && 'Reminder set')}</p>}{p?.about && <p class="faint small one">{p.about}</p>}</div><Status /></header>}
    <div class="bar"><GroupPicker /><Btn label="Now" act={() => jump(start)} />{now < evening && <Btn label="Tonight" act={() => jump(evening)} />}<Btn label={phone ? 'Tomorrow' : 'Tomorrow evening'} act={() => jump(evening + 24 * HOUR)} />
      {!phone && <><Round icon="earlier" label="Earlier" act={() => box.current?.scrollBy({ left: -2 * px, behavior: 'smooth' })} /><Round icon="later" label="Later" act={() => box.current?.scrollBy({ left: 2 * px, behavior: 'smooth' })} /></>}</div>
    {!list.length ? <Empty title="Nothing to show" say="Pick another group above." /> : <div class="grid" ref={box} onScroll={see}><div style={{ width: `${names + x(until)}px` }}>
      <div class="times"><i class="blank" />{ticks.map(t => <time key={t} style={{ left: `${names + x(t) + 10}px` }}>{clock(t)}</time>)}<i class="mark" style={{ left: `${names + x(now)}px` }} /></div>
      <Long id={`guide/${ui.group.value}`} items={list} height={height} row={ch => <Row key={ch.key} c={ch} from={from} until={until} seen={seen.value} px={px} list={list} point={(a, b) => { if (pointed.p === b && pointed.c === a) return; pointed.c = a; pointed.p = b; n.value++ }} />} />
    </div></div>}
  </div>
}
