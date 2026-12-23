import { effect, useSignal } from '@preact/signals'
import { render } from 'preact'
import { useEffect, useLayoutEffect, useRef } from 'preact/hooks'
import { Guide } from './guide'
import { Home } from './home'
import * as lib from './library'
import * as net from './net'
import { Live } from './live'
import { Btn, Icon, LetIn, Round, justHeld } from './parts'
import { keys, Player } from './player'
import * as play from './play'
import { prefs } from './prefs'
import { Search } from './search'
import { Settings } from './settings'
import { RELAY_HELP } from './words'
import { Countries, Help, Pick, Welcome } from './start'
import { Details, Shelves, Wall } from './titles'
import * as ui from './ui'
import type { IconName } from './icons'
import { clock, press } from './words'
import type { Tab } from './ui'

const glyph: Record<Tab, IconName> = { SEARCH: 'search', HOME: 'home', LIVE: 'live', GUIDE: 'guide', MOVIES: 'movies', SHOWS: 'shows', SETTINGS: 'settings' }

/** The menu: down the left on a wide window, along the bottom on a phone. */
function Rail() {
  const tabs = (Object.keys(ui.TABS) as Tab[]).filter(t => t === ui.tab.value || (t !== 'MOVIES' || lib.arrival('MOVIE') !== 'none') && (t !== 'SHOWS' || lib.arrival('SHOW') !== 'none'))
  return <nav class="rail" aria-label="Menu">{ui.pages.value.length > 0 && <button type="button" class="back" onClick={() => ui.back()}><Icon name="back" size={22} /><span>Back</span></button>}
    <div>{tabs.map(t => <button type="button" key={t} class={`${t === ui.tab.value ? 'here ' : ''}to-${t.toLowerCase()}`} aria-current={t === ui.tab.value ? 'page' : undefined} onClick={() => ui.go(t)}><Icon name={glyph[t]} size={23} /><span>{ui.TABS[t]}</span></button>)}</div></nav>
}

function Main() {
  const p = ui.page.value, t = ui.tab.value, n = ui.pages.value.length
  useEffect(() => { if (!prefs.seenPick.value && !lib.favs.value.length && !prefs.packs.value.length) ui.open({ is: 'pick' }) }, [])
  return <><Rail /><main key={p ? `${n}${p.is}` : t}>{p ? p.is === 'details' ? <Details t={p.title} key={p.title.key} /> : p.is === 'wall' ? <Wall k={p.kind} shelf={p.shelf} /> : p.is === 'pick' ? <Pick /> : p.is === 'help' ? <Help /> : <Countries />
    : t === 'HOME' ? <Home /> : t === 'LIVE' ? <Live /> : t === 'GUIDE' ? <Guide /> : t === 'MOVIES' ? <Shelves k="MOVIE" /> : t === 'SHOWS' ? <Shelves k="SHOW" /> : t === 'SEARCH' ? <Search /> : <Settings />}</main></>
}

function PinPad({ check }: { check: (t: string) => string | null }) {
  const typed = useSignal(''), wrong = useSignal(''), add = (d: string) => { wrong.value = ''; typed.value += d; if (typed.value.length === 4) { const t = typed.value; typed.value = ''; wrong.value = check(t) ?? '' } }, del = () => { typed.value = typed.value.slice(0, -1) }
  useEffect(() => { const f = (e: KeyboardEvent) => { if (/^\d$/.test(e.key)) add(e.key); else if (e.key === 'Backspace') del() }; addEventListener('keydown', f); return () => removeEventListener('keydown', f) }, [check])
  return <div class="pin"><div class="dots" role="status" aria-label={`${typed.value.length} of 4 digits`}>{[0, 1, 2, 3].map(i => <i key={i} class={i < typed.value.length ? 'on' : ''} />)}</div><p class="wrong" role="alert">{wrong.value}</p>
    <div class="pad">{[...'123456789'].map(d => <button type="button" key={d} onClick={() => add(d)}>{d}</button>)}<button type="button" aria-label="Delete" onClick={del}><Icon name="erase" /></button><button type="button" onClick={() => add('0')}>0</button></div></div>
}
function RelayForm() {
  const v = useSignal(lib.relay.value), wrong = useSignal('')
  return <form class="relay" onSubmit={e => { e.preventDefault(); const r = net.parseRelay(v.value); if (r === null) { wrong.value = "That isn't a web address."; return } lib.saveRelay(r); ui.ask(null); ui.say(r ? 'Your relay will be used from now on.' : 'No relay is used.') }}>
    <label class="field"><span>Relay address</span><input value={v.value} inputMode="url" placeholder="https://dial.you.workers.dev/key" autocomplete="off" autocapitalize="off" spellcheck={false} onInput={e => { v.value = e.currentTarget.value; wrong.value = '' }} /></label><p class="wrong" role="alert">{wrong.value}</p>
    <div class="btns"><Btn main submit label="Save" act={() => {}} /><a class="btn" href={RELAY_HELP} target="_blank" rel="noopener">How to set one up</a></div></form>
}

/** The one panel for menus, pickers and questions: from the right on a wide window, from below on a phone. */
function PanelView({ p }: { p: ui.Panel }) {
  const box = useRef<HTMLDivElement>(null)
  useLayoutEffect(() => { box.current!.focus({ preventScroll: true }); box.current!.querySelector('.chosen')?.scrollIntoView({ block: 'center' }) }, [p])
  useEffect(() => { if (!p.closesIn) return; const t = setTimeout(() => { if (ui.panel.value === p) ui.ask(null) }, p.closesIn); return () => clearTimeout(t) }, [p])
  return <div class="scrim" onClick={e => { if (e.target === e.currentTarget && !justHeld()) ui.ask(null) }}><div class="panel" role="dialog" aria-modal="true" aria-label={p.title} tabIndex={-1} ref={box}>
    <header><h2>{p.title}</h2><Round icon="close" label="Close" act={() => ui.ask(null)} /></header>
    <div class="body">{p.say && <p class="soft say">{p.say}</p>}
      {p.pin ? <PinPad check={p.pin} /> : p.relay ? <RelayForm /> : <>{p.letIn && <LetIn />}<div class="choices">{p.choices.map((c, i) => <button type="button" key={i} class={`${c.chosen ? 'chosen ' : ''}${c.danger ? 'danger' : ''}`} aria-pressed={c.chosen} onClick={() => { if (justHeld()) return; if (!c.stay) ui.ask(null); c.act() }}>{c.icon && <Icon name={c.icon} />}<span class="grow"><b>{c.label}</b>{c.detail && <span class="soft">{c.detail}</span>}</span>{c.chosen && <Icon name="check" size={19} />}</button>)}</div></>}</div>
  </div></div>
}

/** One picture for the whole app: the corner preview and full screen are the same element, so opening one never reloads. */
function Stage() {
  const box = useRef<HTMLDivElement>(null), corner = ui.corner.value, full = play.full.value, s = play.status.value, on = full || !!corner && !!play.item.value && (s === 'playing' || s === 'waiting') && ui.tab.value === 'LIVE' && !ui.pages.value.length
  useLayoutEffect(() => { box.current!.prepend(play.video) }, [])
  useLayoutEffect(() => {
    const b = box.current!; if (full || !corner) { b.style.cssText = ''; return }
    const fit = () => { const r = corner.getBoundingClientRect(); b.style.cssText = `left:${r.left}px;top:${r.top}px;width:${r.width}px;height:${r.height}px` }
    fit(); const o = new ResizeObserver(fit); o.observe(corner); o.observe(document.body); return () => o.disconnect()
  }, [corner, full])
  play.video.style.objectFit = play.fit.value
  return <div class={`stage${full ? ' full' : ''}${on ? '' : ' off'}`} ref={box}>{!full && <><span class="wide"><Icon name="wide" /></span>{play.hushed.value && <span class="hush">{press} for sound</span>}</>}</div>
}

/** A reminder comes up a minute before the start, wherever the viewer is. */
function remind() {
  const now = lib.now.value, due = lib.reminders.value.find(r => now >= r.start - 60_000 && now < r.stop); if (!due || ui.panel.peek()) return
  const c = lib.byKey.peek().get(due.key); if (!c || play.full.peek() && play.channel()?.key === c.key) { lib.clearReminder(due); return }
  ui.ask({ title: due.title, say: `${now < due.start ? 'Starts' : 'Started'} at ${clock(due.start)} on ${due.name}.`, closesIn: 60_000, choices: [{ label: 'Watch now', icon: 'play', act: () => { lib.clearReminder(due); ui.watch(c) } }, { label: 'Not now', act: () => lib.clearReminder(due) }] })
}

function App() {
  if (!lib.loaded.value) return null
  const ready = lib.signedIn.value && (lib.channels.value.length > 0 || prefs.syncedAt.value > 0), full = play.full.value, panel = ui.panel.value
  return <><div class="app" inert={!!panel || full || undefined}>{ready ? <Main /> : <Welcome />}</div><Stage />
    {full && <div class="watch" inert={!!panel || undefined}><Player /></div>}
    {panel && <PanelView p={panel} />}
    <div class={`toast${ui.notice.value && !panel ? ' in' : ''}${full ? ' top' : ''}`} role="status">{ui.notice.value}</div></>
}

// ---- Keys ----

const can = 'button:not([disabled],[tabindex="-1"]),a[href],input:not([disabled])'
/** The nearest thing in the direction of the arrow, straight ahead before off to the side. */
function move(k: string): boolean {
  const scope = document.querySelector('.panel') ?? document.querySelector('.drawer') ?? document.querySelector(play.full.value ? '.watch' : '.app')!, here = document.activeElement as HTMLElement | null
  const all = [...scope.querySelectorAll<HTMLElement>(can)].filter(e => e.checkVisibility?.({ visibilityProperty: true }) ?? e.offsetParent !== null)
  const go = (e?: HTMLElement) => { if (!e) return false; e.focus({ preventScroll: true }); e.scrollIntoView({ block: 'nearest', inline: 'nearest' }); return true }
  if (!here || !scope.contains(here) || here.matches('.panel')) return go(scope.querySelector<HTMLElement>('main [data-first], main .chan, .choices button') ?? all.find(e => !e.closest('.rail')) ?? all[0])
  const a = here.getBoundingClientRect(), down = k === 'ArrowUp' || k === 'ArrowDown', sign = k === 'ArrowDown' || k === 'ArrowRight' ? 1 : -1, row = here.closest('.track'); let best: HTMLElement | undefined, least = Infinity
  for (const e of all) {
    if (e === here) continue; const b = e.getBoundingClientRect(); if (!b.width) continue
    const ahead = down ? sign > 0 ? b.top - a.bottom : a.top - b.bottom : sign > 0 ? b.left - a.right : a.left - b.right
    if (ahead < -6) continue
    const off = down ? Math.max(0, b.left - a.right, a.left - b.right) : Math.max(0, b.top - a.bottom, a.top - b.bottom)
    if (!down && off > 0 && !e.closest('.rail') && (row || off > 60)) continue // sideways stays in its own row
    const far = Math.max(0, ahead) + off * (down ? 1.5 : 4) + (down ? Math.abs(b.left - a.left) * .05 : 0); if (far < least) { least = far; best = e }
  }
  return go(best)
}
addEventListener('keydown', e => {
  if (e.ctrlKey || e.metaKey || e.altKey || !lib.loaded.value) return
  const on = e.target as HTMLElement, text = on.matches?.('input:not([type=range])'), arrow = e.key.startsWith('Arrow')
  if (arrow || e.key === 'Tab' || e.key === 'Enter') document.documentElement.classList.add('bykeys')
  if (e.key === 'Escape' && document.fullscreenElement && !ui.panel.value) return
  if (ui.panel.value) { if (e.key === 'Escape') { e.preventDefault(); ui.back() } else if (arrow && !(text && /Left|Right/.test(e.key))) { e.preventDefault(); move(e.key) } return }
  if (on.matches?.('input[type=range]') && /Left|Right/.test(e.key)) return
  if (play.full.value) { if (keys(e)) e.preventDefault(); else if (arrow) { e.preventDefault(); move(e.key) } return }
  if (e.key === 'Escape') { if (text && ui.query.value && ui.tab.value === 'SEARCH') { e.preventDefault(); ui.query.value = ''; return } if (ui.back()) e.preventDefault(); return }
  if (text) { if (e.key === 'ArrowDown' || e.key === 'ArrowUp') { if (move(e.key)) e.preventDefault() } return }
  if (arrow) { if (move(e.key)) e.preventDefault(); return }
  if (e.key === '/' && lib.signedIn.value) { e.preventDefault(); ui.go('SEARCH') }
})
addEventListener('pointerdown', () => document.documentElement.classList.remove('bykeys'), { capture: true })

// Focus goes back to what opened a panel or the player.
let from: HTMLElement | null = null; let was = false
effect(() => { const open = !!ui.panel.value || play.full.value; if (open === was) return; was = open; if (open) from = document.activeElement as HTMLElement; else requestAnimationFrame(() => { if (from?.isConnected && document.activeElement === document.body) from.focus({ preventScroll: true }) }) })
effect(() => { document.documentElement.classList.toggle('large', prefs.large.value) })
effect(() => { const i = play.item.value; document.title = i && play.full.value ? `${'channel' in i ? i.channel.name : i.title.name} · Dial` : 'Dial' })
play.video.addEventListener('webkitendfullscreen', () => { setTimeout(() => { play.video.play().catch(() => {}) }, 300) })

ui.watchHistory()
render(<App />, document.getElementById('app')!)
lib.load().then(() => { effect(remind) })
// Keeps the screens on this device, so Dial opens straight away and says so plainly when there's no internet.
if ('serviceWorker' in navigator && (location.protocol === 'https:' || location.search.includes('sw'))) navigator.serviceWorker.register('sw.js').catch(() => {})
