// Full screen. The picture is underneath; this is only what appears over it, and what the keys do.
import { signal, useSignal } from '@preact/signals'
import { useEffect, useLayoutEffect, useRef } from 'preact/hooks'
import { Art, Btn, Busy, ChannelRow, Line, Logo, Long, Round, Side, coverOf, streamQuality, useLayout } from './parts'
import type { IconName } from './icons'
import { look } from './covers'
import * as lib from './library'
import * as play from './play'
import { prefs } from './prefs'
import * as ui from './ui'
import { qualityName, streamName } from '../rules/rules.mjs'
import { byTouch, clock, day, episodeName, facts, press, span, through, timecode, under } from './words'
import type { Channel } from './types'

const over = signal<'none' | 'bar' | 'controls'>('bar'); const pointed = signal(false); const touched = signal(0); const digits = signal(''); const stats = signal(false); const seekTo = signal(-1); const native = signal(false)
let run = 0; let typing = 0; let seeking = 0
const show = (byKey = false) => { over.value = 'controls'; pointed.value = !byKey; touched.value++ }

// ---- The browser's own full screen ----

const apple = () => !document.documentElement.requestFullscreen && 'webkitEnterFullscreen' in play.video
export const canFill = () => !!document.fullscreenEnabled || apple()
export function fill() { if (document.fullscreenElement) document.exitFullscreen().catch(() => {}); else if (apple()) (play.video as any).webkitEnterFullscreen(); else document.documentElement.requestFullscreen({ navigationUI: 'hide' }).then(() => (screen.orientation as any)?.lock?.('landscape')).catch(() => {}) }
document.addEventListener('fullscreenchange', () => { native.value = !!document.fullscreenElement })

function goTo(ms: number) { seekTo.value = Math.max(0, Math.min(ms, Math.max(0, play.duration.value - 2000))); clearTimeout(seeking); seeking = window.setTimeout(() => { play.seek(seekTo.value); seekTo.value = -1; run = 0 }, 350) }
function nudge(dir: number) { const step = run < 4 ? 10_000 : run < 12 ? 30_000 : 60_000; run++; goTo((seekTo.value >= 0 ? seekTo.value : play.position.value) + dir * step); if (over.value === 'none') over.value = 'bar' }
const number = () => { clearTimeout(typing); const n = Number(digits.value); digits.value = ''; if (n) ui.byNumber(n) }

const last = () => { const i = play.item.value; return i?.kind === 'show' && i.index + 1 < i.episodes.length && play.duration.value > 60_000 && play.duration.value - play.position.value < 30_000 && prefs.autoNext.value }

/** What a key does while a picture fills the window. True when it did something. */
export function keys(e: KeyboardEvent): boolean {
  const live = play.isLive(), k = e.key, first = !e.repeat, failed = play.status.value === 'failed', inside = (document.activeElement as HTMLElement | null)?.closest('.over') && over.value === 'controls' && !pointed.value
  touched.value++
  if (k === 'Escape') { if (digits.value) digits.value = ''; else if (!ui.drawer.value && over.value === 'controls' && !pointed.value) over.value = 'none'; else ui.back(); return true }
  if (k === 'PageUp' || k === 'PageDown') { if (live) { over.value = 'bar'; ui.step(k === 'PageUp' ? 1 : -1) } return true }
  if (k === 'l' || k === 'L') { if (first) ui.lastChannel(); return true }
  if (k === 'm' || k === 'M') { if (first) { play.mute(); show() } return true }
  if (k === 'f' || k === 'F') { if (first) fill(); return true }
  if (live && /^\d$/.test(k)) { if (first && digits.value.length < 5) digits.value += k; clearTimeout(typing); typing = window.setTimeout(number, 1600); return true }
  if (k === ' ' && !inside) { if (first) { play.togglePause(); over.value = 'bar' } return true }
  if (ui.drawer.value) { if (k === 'ArrowRight') { ui.drawer.value = false; return true } return false }
  if (failed && live && (k === 'ArrowUp' || k === 'ArrowDown')) { over.value = 'bar'; ui.step(k === 'ArrowUp' ? 1 : -1); return true }
  if (inside || failed) return false
  if (k === 'ArrowUp' || k === 'ArrowDown') { if (live) { over.value = 'bar'; ui.step(k === 'ArrowUp' ? 1 : -1) } else show(true); return true }
  if (k === 'ArrowLeft') { if (live) { if (first) ui.drawer.value = true } else nudge(-1); return true }
  if (k === 'ArrowRight') { if (live) over.value = 'bar'; else nudge(1); return true }
  if (k === 'Enter') { if (digits.value) number(); else if (last() && over.value === 'none') play.next(); else if (live) show(true); else { play.togglePause(); over.value = 'bar' } return true }
  return false
}

const Sleeping = () => play.sleepAt.value > 0 ? <span class="soft small">Stops at {clock(play.sleepAt.value)}</span> : null

function LiveBar({ c }: { c: Channel }) {
  const now = lib.now.value, p = lib.nowOn(c), next = lib.nextOn(c), cover = coverOf(c, p), event = lib.isEvent(c)
  useEffect(() => { const t = setTimeout(() => lib.fillGuide(c), 800); return () => clearTimeout(t) }, [c.key]); useEffect(() => { if (p) look(c, p) }, [p?.title])
  const extra = p ? p.episode || p.about || cover.title?.plot || '' : ''
  return <><div class="what">{cover.poster ? <Art url={cover.poster} class="cover" /> : <Logo c={c} class="mid" big />}
    <div class="grow"><p class="by">{cover.poster && <Logo c={c} class="small" />}<span>{facts(c.number > 0 && String(c.number), event ? under(c, now) : p && c.name, streamQuality(c))}</span></p><h2>{event ? c.name : p?.title ?? c.name}</h2>{extra && <p class="soft small one">{extra}</p>}</div>
    <div class="right"><time>{clock(now)}</time><Sleeping /></div></div>
    {p && !event && <><div class="times"><time>{clock(p.start)}</time><Line at={through(p.start, p.stop, now)} /><time>{clock(p.stop)}</time></div>{next && <p class="soft small one">Next at {clock(next.start)}:  {next.title}</p>}</>}</>
}

function VodBar() {
  const i = play.item.value!, q = qualityName(play.size.value.h), pos = seekTo.value >= 0 ? seekTo.value : play.position.value, d = play.duration.value; if (i.kind === 'live') return null
  const e = i.kind === 'show' ? i.episodes[i.index] : null, cover = i.kind === 'replay' ? coverOf(i.channel, i.programme).poster : i.title.poster
  const title = i.kind === 'replay' ? i.programme.title : i.title.name, by = i.kind === 'replay' ? facts(i.channel.name, day(i.programme.start, lib.now.value), span(i.programme.start, i.programme.stop)) : e ? facts(`Season ${e.season}, episode ${e.number}`, episodeName(e.title, i.title.name), q) : facts(i.title.year > 0 && String(i.title.year), q)
  // A programme still being recorded grows as it plays: don't promise when it ends.
  const part = i.kind === 'replay' && i.until < i.programme.stop
  return <><div class="what">{cover && <Art url={cover} class="cover" />}<div class="grow"><h2>{title}</h2><p class="soft">{by}</p></div>
    <div class="right"><time>{clock(lib.now.value)}</time>{d > 0 && !part && <span class="soft small">Ends at {clock(Date.now() + (d - pos) / play.speed.value)}</span>}<Sleeping /></div></div>
    <div class="times"><time>{timecode(pos)}</time><input type="range" class="slide" aria-label="Where it is" aria-valuetext={timecode(pos)} min={0} max={Math.max(1, d)} step={1000} value={pos} disabled={!d} style={{ '--at': `${d ? pos / d * 100 : 0}%` }} onInput={x => { touched.value++; goTo(Number(x.currentTarget.value)) }} /><time>{d > 0 ? timecode(d) : ''}</time></div></>
}

interface Control { id?: string; label: string; icon: IconName; on?: boolean; act: () => void }
function controls(failed: boolean, tall: boolean): Control[] {
  const live = play.isLive(), c = play.channel(), i = play.item.value; play.trackVersion.value
  const sounds = play.tracks(false), caps = play.tracks(true), pause: Control = { id: 'play', label: play.paused.value ? 'Play' : 'Pause', icon: play.paused.value ? 'play' : 'pause', act: play.togglePause }
  const tracks = (text: boolean) => ui.ask({ title: text ? 'Captions' : 'Sound', choices: [...text ? [{ label: 'Off', chosen: !caps.some(t => t.on), act: () => play.choose(true, null) }] : [], ...(text ? caps : sounds).map(t => ({ label: t.label, chosen: t.on, act: () => play.choose(text, t.id) }))] })
  const out: (Control | false | undefined | null)[] = [failed && !!c && !live && { label: 'Back to live', icon: 'live', act: () => ui.watch(c) }, failed && lib.shut.value && { label: 'How to fix it', icon: 'fix', act: ui.letIn }, failed && { label: 'Try again', icon: 'restart', act: play.tryAgain }]
  if (live && c) { const p = lib.nowOn(c); out.push(!failed && pause, !failed && { id: 'fav', label: lib.isFav(c) ? 'Favourite' : 'Add favourite', icon: lib.isFav(c) ? 'star' : 'starOff', on: lib.isFav(c), act: () => lib.toggleFav(c) }, { label: 'Last channel', icon: 'last', act: ui.lastChannel }, !tall && { label: 'Channels', icon: 'live', act: () => { ui.drawer.value = true } },
    !!p && lib.replayDays(c) > 0 && { label: 'Start over', icon: 'restart', act: () => play.catchUp(c, p) }, !failed && { label: 'Not working?', icon: 'fix', act: play.notWorking }, c.sources.length > 1 && { label: 'Streams', icon: 'streams', on: lib.pinnedSource(c) !== undefined, act: () => ui.streams(c) }) }
  else if (!failed) out.push(pause, i?.kind === 'show' && i.index + 1 < i.episodes.length && { label: 'Next episode', icon: 'next', act: play.next }, i?.kind === 'show' && i.index > 0 && { label: 'Previous', icon: 'previous', act: play.previous }, !!c && { label: 'Back to live', icon: 'live', act: () => ui.watch(c) }, { label: 'Not working?', icon: 'fix', act: play.notWorking })
  if (!failed) out.push(sounds.length > 1 && { label: 'Sound', icon: 'sound', act: () => tracks(false) }, caps.length > 0 && { label: 'Captions', icon: 'captions', on: caps.some(t => t.on), act: () => tracks(true) },
    { label: 'Picture', icon: 'picture', on: play.fit.value !== 'contain', act: () => ui.ask({ title: 'Picture', say: 'Zoom removes black bars by trimming the edges.', choices: (Object.keys(play.FITS) as play.Fit[]).map(f => ({ label: play.FITS[f], chosen: play.fit.value === f, act: () => { play.fit.value = f } })) }) },
    !!document.pictureInPictureEnabled && { label: 'Small window', icon: 'small', act: () => { (document.pictureInPictureElement ? document.exitPictureInPicture() : play.video.requestPictureInPicture()).catch(() => ui.say("The small window isn't available for this.")) } },
    !live && { label: 'Speed', icon: 'speed', on: play.speed.value !== 1, act: () => ui.ask({ title: 'Speed', choices: [.75, 1, 1.25, 1.5, 2].map(v => ({ label: v === 1 ? 'Normal' : `${v}×`, chosen: play.speed.value === v, act: () => play.playAt(v) })) }) },
    { label: 'Sleep timer', icon: 'sleep', on: play.sleepAt.value > 0, act: ui.sleepMenu }, { label: 'Stream info', icon: 'info', on: stats.value, act: () => { stats.value = !stats.value } })
  return out.filter((x): x is Control => !!x)
}
const Controls = ({ failed, tall }: { failed: boolean; tall: boolean }) => <div class="controls"><Side id="controls">{controls(failed, tall).map(x => <Btn key={x.id ?? x.label} icon={x.icon} label={x.label} on={x.on} act={() => { touched.value++; x.act() }} />)}</Side>
  {!byTouch && <span class="volume"><Round icon={play.muted.value || play.volume.value === 0 ? 'mute' : 'loud'} label={play.muted.value ? 'Sound on' : 'Mute'} act={play.mute} /><input type="range" class="slide paper" aria-label="Volume" min={0} max={1} step={.05} value={play.muted.value ? 0 : play.volume.value} style={{ '--at': `${(play.muted.value ? 0 : play.volume.value) * 100}%` }} onInput={e => { touched.value++; play.loud(Number(e.currentTarget.value)) }} /></span>}
  {canFill() && !tall && <Round icon={native.value ? 'narrow' : 'wide'} label={native.value ? 'Leave full screen' : 'Full screen'} act={fill} />}</div>

function Stats() {
  const rows = useSignal(play.stats()); useEffect(() => { const t = setInterval(() => { rows.value = play.stats() }, 1000); return () => clearInterval(t) }, [])
  const s = play.channel()?.sources.find(s => s.id === play.current.value)
  return <dl class="stats">{[...rows.value, ...s ? [['Stream', streamName(s.raw)]] : []].map(([k, v]) => <div key={k}><dt>{k}</dt><dd>{v}</dd></div>)}</dl>
}
function Channels({ close }: { close: () => void }) {
  const hidden = new Set(lib.hidden.value), now = play.channel()?.key, list = ui.zap.value.map(k => lib.byKey.value.get(k)).filter((c): c is Channel => !!c && !hidden.has(c.key)), at = useRef(Math.max(0, list.findIndex(c => c.key === now))).current
  return <Long id="drawer" items={list} height={65} start={at} row={c => <ChannelRow key={c.key} c={c} playing={c.key === now} open={() => { close(); ui.switchTo(c) }} />} />
}
function NextUp() {
  const i = play.item.value; if (i?.kind !== 'show') return null; const e = i.episodes[i.index + 1]
  return <button type="button" class="nextup" onClick={x => { x.stopPropagation(); play.next() }}><span class="soft small">Next episode in {Math.max(0, Math.trunc((play.duration.value - play.position.value) / 1000))} seconds</span><b class="two">{episodeName(e.title, i.title.name) || `Season ${e.season}, episode ${e.number}`}</b><span class="soft small">{press} to play it now</span></button>
}

export function Player() {
  const { tall } = useLayout(), item = play.item.value, s = play.status.value, live = play.isLive(), c = play.channel(), failed = s === 'failed', o = over.value, box = useRef<HTMLDivElement>(null), shown = o !== 'none' || failed
  useEffect(() => { pointed.value = matchMedia('(any-pointer: fine)').matches || byTouch; return () => { stats.value = false; digits.value = ''; seekTo.value = -1; if (document.fullscreenElement) document.exitFullscreen().catch(() => {}) } }, [])
  useEffect(() => { over.value = 'bar'; seekTo.value = -1 }, [c?.key, item?.kind === 'show' ? item.index : 0])
  useEffect(() => { if (o === 'none' || play.paused.value || s !== 'playing' || ui.panel.value) return; const t = setTimeout(() => { over.value = 'none' }, o === 'controls' ? pointed.value ? 3000 : 8000 : 4500); return () => clearTimeout(t) }, [o, touched.value, s, play.paused.value, ui.panel.value])
  // Controls called up by a key take the focus; ones a mouse called up don't.
  useLayoutEffect(() => { if (o === 'controls' && !pointed.value) box.current?.querySelector<HTMLElement>('.controls button')?.focus() }, [o, pointed.value])
  useEffect(() => { if (ui.drawer.value && !tall) box.current?.querySelector<HTMLElement>('.drawer [aria-current], .drawer button')?.focus() }, [ui.drawer.value])
  const taps = useRef({ at: 0, id: 0 }), click = (e: MouseEvent) => {
    if (ui.drawer.value) { ui.drawer.value = false; return }
    if (play.hushed.value) return play.unhush()
    if ((e as PointerEvent).pointerType !== 'mouse') { if (o === 'none') show(); else over.value = 'none'; return }
    // One click pauses, two fill the screen: wait a moment to tell them apart.
    const p = taps.current; if (Date.now() - p.at < 300) { clearTimeout(p.id); p.at = 0; fill(); return }
    p.at = Date.now(); p.id = window.setTimeout(() => { p.at = 0; if (play.status.value === 'playing') { play.togglePause(); show() } }, 260)
  }
  const bars = <>{failed && <p class="why" role="alert">{play.problem.value}</p>}{live && c ? <LiveBar c={c} /> : item && <VodBar />}</>
  const busy = (s === 'opening' || s === 'waiting') && <div class="wait"><Busy say={s === 'opening' ? 'Opening…' : 'Catching up…'} /></div>, sound = play.hushed.value && <button type="button" class="hush" onClick={e => { e.stopPropagation(); play.unhush() }}>{press} for sound</button>
  if (tall) return <div class="over tall" ref={box}>
    <div class="screen" onClick={click}>{busy}{sound}{(o !== 'none' || failed) && <div class="tap"><Round icon="back" label="Back" act={() => ui.back()} />{(s === 'playing' || play.paused.value) && <Round icon={play.paused.value ? 'play' : 'pause'} label={play.paused.value ? 'Play' : 'Pause'} act={() => { touched.value++; play.togglePause() }} class="big" />}{canFill() && <Round icon="wide" label="Full screen" act={fill} />}</div>}{last() && <NextUp />}</div>
    <div class="under"><div class="info">{bars}</div><Controls failed={failed} tall />{stats.value && <Stats />}{live && <Channels close={() => {}} />}</div></div>
  return <div class={`over${shown || ui.drawer.value ? '' : ' quiet'}`} ref={box} onClick={click} onPointerMove={e => { if (e.pointerType === 'mouse' && (e.movementX || e.movementY)) show() }} onWheel={e => { if (ui.drawer.value) return; play.loud(play.volume.value - Math.sign(e.deltaY) * .05); show() }}>
    {busy}{sound}
    <div class={`bottom${shown ? ' in' : ''}`} inert={!shown} onClick={e => { if ((e.target as Element).closest('button,input')) e.stopPropagation() }}>{bars}<div class={o === 'controls' || failed ? '' : 'gone'}><Controls failed={failed} tall={false} /></div></div>
    {(o === 'controls' || failed) && <div class="topleft"><Btn icon="back" label="Back" act={() => ui.back()} /></div>}
    {last() && o === 'none' && <NextUp />}{stats.value && !ui.drawer.value && <Stats />}
    {digits.value && <div class="digits"><b>{digits.value}</b><span class="soft">{lib.numbered(Number(digits.value))?.name ?? 'No channel'}</span></div>}
    {ui.drawer.value && <div class="drawer" onClick={e => e.stopPropagation()}><Channels close={() => { ui.drawer.value = false }} /></div>}
  </div>
}
