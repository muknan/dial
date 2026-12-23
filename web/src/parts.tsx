// The pieces every screen is built from.
import { useSignal } from '@preact/signals'
import type { ComponentChildren, JSX } from 'preact'
import { useEffect, useLayoutEffect, useRef } from 'preact/hooks'
import { quick, look, type Cover } from './covers'
import { icons, type IconName } from './icons'
import * as lib from './library'
import * as play from './play'
import * as ui from './ui'
import { clock, day, facts, initials, mark, through, under, whenIs } from './words'
import { qualityName } from '../rules/rules.mjs'
import type { Channel, Programme, Title } from './types'

export const Icon = ({ name, size = 20 }: { name: IconName; size?: number }) => <svg class="icon" viewBox="0 0 24 24" width={size} height={size} aria-hidden="true" dangerouslySetInnerHTML={{ __html: icons[name] }} />

// ---- Pressing: a click or tap opens, a right-click or a long press shows more ----

let held = 0; let down = false; let timer = 0; let finger = false; let at = [0, 0]
// The next touch is a new one, however soon it comes.
addEventListener('pointerdown', () => { held = 0; down = false }, { capture: true })
/** A finger has just been held down; the click its release may cause is not a new press. */
export const justHeld = () => down || Date.now() - held < 700
const drop = () => clearTimeout(timer)
// Wherever the finger lifts, which may be over the menu it opened.
for (const e of ['pointerup', 'pointercancel']) addEventListener(e, () => { if (down) { down = false; held = Date.now() } }, { capture: true })
export function press(open: () => void, more?: () => void) {
  const click = (e: Event) => { drop(); if (justHeld()) { e.preventDefault(); return } open() }
  if (!more) return { onClick: click }
  const long = () => { drop(); if (justHeld()) return; if (finger) { held = Date.now(); down = true } more() }
  return {
    onClick: click, onContextMenu: (e: Event) => { e.preventDefault(); long() },
    onPointerDown: (e: PointerEvent) => { finger = e.pointerType !== 'mouse'; if (finger) { drop(); at = [e.clientX, e.clientY]; timer = window.setTimeout(long, 500) } },
    onPointerMove: (e: PointerEvent) => { if (finger && Math.hypot(e.clientX - at[0], e.clientY - at[1]) > 10) drop() },
    onPointerUp: drop, onPointerCancel: drop,
  }
}

type BtnProps = { icon?: IconName; label: string; act: () => void; main?: boolean; on?: boolean; busy?: boolean; first?: boolean; submit?: boolean }
export const Btn = ({ icon, label, act, main, on, busy, first, submit }: BtnProps) =>
  <button type={submit ? 'submit' : 'button'} class={`btn${main ? ' main' : ''}${on ? ' on' : ''}`} aria-disabled={busy || undefined} aria-pressed={on} data-first={first || undefined} onClick={e => { if (submit) return; e.stopPropagation(); if (!busy) act() }}>
    {busy ? <i class="ring" /> : icon && <Icon name={icon} />}<span>{label}</span></button>
export const Round = ({ icon, label, act, class: c = '' }: { icon: IconName; label: string; act: () => void; class?: string }) =>
  <button type="button" class={`round ${c}`} aria-label={label} title={label} onClick={e => { e.stopPropagation(); act() }}><Icon name={icon} size={22} /></button>
/** The one setting that lets this secure page use an http provider. A web page may not open a browser's settings, so their address is copied. */
export function LetIn({ label = 'Reload', before }: { label?: string; before?: () => void }) {
  const where = `chrome://settings/content/siteDetails?site=${encodeURIComponent(location.origin)}`, copied = useSignal(false), box = useRef<HTMLElement>(null)
  const copy = async () => { try { await navigator.clipboard.writeText(where); copied.value = true; setTimeout(() => { copied.value = false }, 4000) } catch { getSelection()?.selectAllChildren(box.current!) } }
  return <div class="letin"><ol>
    <li><p>Copy the address of Dial's page in your browser's settings.</p><code ref={box}>{where}</code><Btn icon={copied.value ? 'check' : undefined} label={copied.value ? 'Copied' : 'Copy address'} act={copy} /></li>
    <li><p>Open a new tab, paste it where web addresses go, and press Enter.</p></li>
    <li><p>Scroll down to <b>Insecure content</b> and choose <b>Allow</b>.</p></li>
    <li><p>Come back to this tab.</p><Btn main label={label} act={() => { before?.(); location.reload() }} /></li>
  </ol><p class="faint small">You do this once. Your sign-in and video then travel unencrypted, as they do in most IPTV apps.</p></div>
}
export const Busy = ({ say }: { say: string }) => <span class="busy" role="status"><i class="ring" />{say}</span>
export const Line = ({ at, class: c = '' }: { at: number; class?: string }) => <i class={`line ${c}`}><b style={{ width: `${Math.min(1, Math.max(0, at)) * 100}%` }} /></i>
export const Empty = ({ title, say, children }: { title: string; say: string; children?: ComponentChildren }) => <div class="empty"><h2>{title}</h2><p>{say}</p>{children}</div>

// ---- Pictures ----

/** Logos drawn in black or navy vanish on a dark tile; these get a light one. Remembered per picture. */
const dark = new Map<string, boolean>()
function isDark(i: HTMLImageElement) {
  try {
    const c = document.createElement('canvas'); c.width = c.height = 24; const g = c.getContext('2d', { willReadFrequently: true })!; g.drawImage(i, 0, 0, 24, 24)
    const d = g.getImageData(1, 1, 22, 22).data; let light = 0, n = 0, clear = 0
    for (let k = 0; k < d.length; k += 4) if (d[k + 3] < 128) clear++; else { light += (.3 * d[k] + .59 * d[k + 1] + .11 * d[k + 2]) / 255; n++ }
    return clear > 40 && n > 0 && light / n < .3
  } catch { return false }
}
/** A channel's logo, or its name set in type when it has none or it doesn't load. */
export function Logo({ c, class: k = '', big = false }: { c: Channel; class?: string; big?: boolean }) {
  const ok = useSignal(''); const url = c.logo; const name = mark(c); const seen = ok.value === url && !!url
  return <span class={`logo ${k}${seen && dark.get(url) ? ' light' : ''}`}>
    {!seen && <span>{big && name.length <= 24 ? name : initials(name)}</span>}
    {url && <img src={url} alt="" loading="lazy" decoding="async" crossOrigin={url.startsWith('https://raw.githubusercontent.com/') ? 'anonymous' : undefined} referrerPolicy="no-referrer" class={seen ? '' : 'out'}
      onLoad={e => { if (!dark.has(url)) dark.set(url, isDark(e.currentTarget)); ok.value = url }} onError={() => { ok.value = '' }} />}
  </span>
}
/** A picture that never shows a broken icon: without one, the title itself fills the space. */
export function Art({ url, name = '', class: k = '', fail }: { url: string; name?: string; class?: string; fail?: () => void }) {
  const ok = useSignal('')
  return <span class={`art ${k}`}>{name && ok.value !== url && <span>{name}</span>}{url && <img src={url} alt="" loading="lazy" decoding="async" referrerPolicy="no-referrer" class={ok.value === url ? '' : 'out'} onLoad={() => { ok.value = url }} onError={() => { ok.value = ''; fail?.() }} />}</span>
}

const seen = new WeakMap<Element, () => void>()
const watcher = new IntersectionObserver(all => { for (const e of all) if (e.isIntersecting) { seen.get(e.target)?.(); seen.delete(e.target); watcher.unobserve(e.target) } }, { rootMargin: '400px' })
/** Runs once, when the element is on screen or nearly. */
export function useSeen<T extends Element>(act: () => void, deps: unknown[]) {
  const ref = useRef<T>(null)
  useEffect(() => { const e = ref.current; if (!e) return; seen.set(e, act); watcher.observe(e); return () => { seen.delete(e); watcher.unobserve(e) } }, deps)
  return ref
}
export const coverOf = (c?: Channel, p?: Programme): Cover => c && p ? quick(c, p) : { poster: '' }

// ---- Rows and pages ----

/** Keeps a page's or a row's scroll for when the viewer comes back to it. */
export function usePlace<T extends HTMLElement>(id: string, side = false) {
  const ref = useRef<T>(null)
  useLayoutEffect(() => {
    const e = ref.current; if (!e) return; const was = ui.places.get(id) ?? 0; side ? e.scrollLeft = was : e.scrollTop = was
    const keep = () => { ui.places.set(id, side ? e.scrollLeft : e.scrollTop) }
    e.addEventListener('scroll', keep, { passive: true }); return () => e.removeEventListener('scroll', keep)
  }, [id])
  return ref
}
/** A row that runs off the side. With a mouse, an arrow at either end moves it on by most of a screen. */
export function Side({ id, children, class: k = '' }: { id: string; children: ComponentChildren; class?: string }) {
  const ref = usePlace<HTMLDivElement>(id, true); const ends = useSignal('')
  const look = () => { const e = ref.current; if (e) ends.value = `${e.scrollLeft > 4 ? 'l' : ''}${e.scrollLeft + e.clientWidth < e.scrollWidth - 4 ? 'r' : ''}` }
  useEffect(() => { look(); const o = new ResizeObserver(look); o.observe(ref.current!); return () => o.disconnect() }, []); useEffect(look)
  const move = (by: number) => ref.current!.scrollBy({ left: by * ref.current!.clientWidth * .8, behavior: 'smooth' })
  return <div class={`side ${k}`} data-ends={ends.value}>
    <div class="track" ref={ref} onScroll={look}>{children}</div>
    {ends.value.includes('l') && <button type="button" tabIndex={-1} class="arrow l" aria-label="Earlier in this row" onClick={() => move(-1)}><Icon name="earlier" /></button>}
    {ends.value.includes('r') && <button type="button" tabIndex={-1} class="arrow r" aria-label="Further along this row" onClick={() => move(1)}><Icon name="later" /></button>}
  </div>
}
export const Shelf = ({ id, title, children }: { id: string; title: string; children: ComponentChildren }) => <section class="shelf"><h2>{title}</h2><Side id={`${ui.tab.value}/${id}`}>{children}</Side></section>

export function Status() {
  const s = lib.sync.value
  return <div class="status">{s ? <Busy say={s} /> : lib.readingGuide.value ? <Busy say="Getting the guide…" /> : lib.shut.value ? <button type="button" class="fixit small" onClick={ui.letIn}>This browser is blocking your provider. <b>How to fix it</b></button> : lib.problem.value ? <span class="faint small">Couldn't refresh. Showing the last lists.</span> : null}<time>{clock(lib.now.value)}</time></div>
}
/** The top of a page. On a phone it also carries Back, Search and Settings. */
export function Head({ title, say, children, class: k = '' }: { title: string; say?: string; children?: ComponentChildren; class?: string }) {
  const deep = ui.pages.value.length > 0
  return <header class={`head ${k}`}>
    {deep && <Round icon="back" label="Back" act={ui.back} class="phone" />}
    <div class="grow"><h1>{title}</h1>{say && (say.includes(' · ') ? <p class="facts">{say.split(' · ').map(x => <span key={x}>{x}</span>)}</p> : <p>{say}</p>)}</div>
    {children}<Status />
    {!deep && <span class="phone tools">{ui.tab.value !== 'SEARCH' && <Round icon="search" label="Search" act={() => ui.go('SEARCH')} />}{ui.tab.value !== 'SETTINGS' && <Round icon="settings" label="Settings" act={() => ui.go('SETTINGS')} />}</span>}
  </header>
}

/** A long list that only draws what's near the screen. Every row is [height] tall. */
export function Long<T>({ items, height, id, row, start, class: k = '', columns = 1 }: { items: T[]; height: number; id: string; row: (x: T, i: number) => JSX.Element; start?: number; class?: string; columns?: number }) {
  const inner = useRef<HTMLDivElement>(null); const range = useSignal<[number, number]>([0, 24])
  useLayoutEffect(() => {
    const e = inner.current!; let box: HTMLElement = e.parentElement!; while (box.parentElement && !/auto|scroll/.test(getComputedStyle(box).overflowY)) box = box.parentElement
    const see = () => {
      const top = box.getBoundingClientRect().top - e.getBoundingClientRect().top; const n = Math.ceil(box.clientHeight / height)
      const a = Math.max(0, Math.floor(top / height) - 6), b = a + n + 13; const [x, y] = range.value; if (a !== x || b !== y) range.value = [a, b]
    }
    if (start !== undefined && start > 3 && !ui.places.has(id)) box.scrollTop = Math.max(0, (start - 3) * height)
    see(); box.addEventListener('scroll', see, { passive: true }); const o = new ResizeObserver(see); o.observe(box); return () => { box.removeEventListener('scroll', see); o.disconnect() }
  }, [id, height, columns, items.length])
  const rows = Math.ceil(items.length / columns), [a, b] = range.value, out: JSX.Element[] = []
  for (let r = a; r < Math.min(b, rows); r++) out.push(<div class="lrow" key={r} style={{ top: `${r * height}px`, height: `${height}px` }}>{items.slice(r * columns, (r + 1) * columns).map((x, i) => row(x, r * columns + i))}</div>)
  return <div class={`long ${k}`} ref={inner} style={{ height: `${rows * height}px` }}>{out}</div>
}

// ---- Channels ----

/** A channel in any list: number, logo, name, and what's on with how far along it is. */
export function ChannelRow({ c, playing, here, open, from = '' }: { c: Channel; playing: boolean; here?: boolean; open: () => void; from?: string }) {
  const now = lib.now.value, p = lib.nowOn(c), event = lib.isEvent(c), u = event ? under(c, now) : ''
  return <button type="button" class={`chan${here ? ' here' : ''}`} data-key={c.key} aria-current={playing || undefined} {...press(open, () => ui.channelMenu(c, from))}>
    <span class="num">{playing ? <Icon name="play" size={18} /> : c.number > 0 ? c.number : ''}</span>
    <Logo c={c} />
    <span class="grow">
      <span class="name"><b class={p || event ? '' : 'two'}>{c.name}</b>{lib.isFav(c) && <Icon name="star" size={14} />}</span>
      {event ? u && <span class="soft">{lib.liveAt(c, now) && <i class="dot" />}{u}</span> : p && <><span class="soft">{p.title}</span><Line at={through(p.start, p.stop, now)} /></>}
    </span>
  </button>
}

/** A channel and what's on it. [lead] decides which name is the big one: the programme on "on now" rows, the channel on rows of channels. */
export function NowCard({ c, p, lead = true, from = '', open }: { c: Channel; p?: Programme; lead?: boolean; from?: string; open: () => void }) {
  const now = lib.now.value, cover = coverOf(c, p), event = lib.isEvent(c), live = !p || now >= p.start && now < p.stop
  const what = event ? c.name : p?.title ?? '', big = lead || event ? what || c.name : c.name, small = event ? c.slot : big === c.name ? what : c.name
  const ref = useSeen<HTMLButtonElement>(() => { if (p) look(c, p) }, [p?.title])
  return <button type="button" class="now" ref={ref} data-key={c.key} aria-label={facts(c.name, p?.title)} {...press(open, () => ui.channelMenu(c, from))}>
    {cover.poster ? <Art url={cover.poster} class="cover" /> : <Logo c={c} class="mid" big />}
    <span class="grow">
      <b class="two">{big}</b>
      {small && <span class="by">{cover.poster && c.logo && small === c.name && <Logo c={c} class="tiny" />}<span class={big.length < 20 ? 'soft two' : 'soft'}>{small}</span></span>}
      <span class="foot">{event ? <span class="soft">{whenIs(c, now)}</span> : p && (live ? <><Line at={through(p.start, p.stop, now)} /><span class="soft">until {clock(p.stop)}</span></> : <span class="soft">{day(p.start, now)} at {clock(p.start)}</span>)}</span>
    </span>
  </button>
}

export const Poster = ({ t }: { t: Title }) => <PictureCard url={t.poster} name={t.name} under={facts(t.year > 0 && String(t.year), t.h >= 2160 && '4K')} open={() => ui.open({ is: 'details', title: t })} more={() => ui.titleMenu(t)} />
export const PictureCard = ({ url, name, under, at = 0, open, more }: { url: string; name: string; under?: string; at?: number; open: () => void; more?: () => void }) =>
  <button type="button" class="poster" aria-label={facts(name, under)} {...press(open, more)}><span class="pic"><Art url={url} name={name} />{at > 0 && <Line at={at} />}</span><span class="caption"><b class="two">{name}</b><span class="soft">{under}</span></span></button>

/** How wide the window is, for the few things CSS can't decide. */
const wide = matchMedia('(min-width: 760px)'), three = matchMedia('(min-width: 1080px)'), tall = matchMedia('(max-width: 759px) and (orientation: portrait)')
export function useLayout() { const n = useSignal(0); useEffect(() => { const f = () => { n.value++ }; for (const m of [wide, three, tall]) m.addEventListener('change', f); return () => { for (const m of [wide, three, tall]) m.removeEventListener('change', f) } }, []); n.value; return { phone: !wide.matches, three: three.matches, tall: tall.matches } }

export const streamQuality = (c: Channel) => { const mine = play.channel()?.key === c.key; return qualityName(mine && play.size.value.h > 0 ? play.size.value.h : lib.heightOf(lib.ranked(c)[0])) }
