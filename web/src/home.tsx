// Home: one good thing that's on this minute, then rows of what this viewer is likely to want.
import { useSignal } from '@preact/signals'
import { useEffect } from 'preact/hooks'
import type { ComponentChildren } from 'preact'
import { Art, Btn, Head, Icon, Line, Logo, NowCard, PictureCard, Poster, Shelf, coverOf, usePlace } from './parts'
import * as lib from './library'
import * as net from './net'
import { NONE, type NowItem } from './onnow'
import * as ui from './ui'
import { clock, facts, runtime, through } from './words'
import type { Channel } from './types'

const backdrops = new Map<string, string>()

/** The big card: one press to watch it. */
function Featured({ picks }: { picks: NowItem[] }) {
  const now = lib.now.value, i = Math.max(0, picks.findIndex(x => x.channel.key === ui.pick.value)), item = picks[i], c = item.channel, event = lib.isEvent(c)
  const p = lib.nowOn(c) ?? (item.programme && now >= item.programme.start && now < item.programme.stop ? item.programme : undefined)
  const cover = p ? coverOf(c, p) : NONE, t = cover.title, wide = useSignal(''), bad = useSignal('')
  useEffect(() => { if (!ui.pick.value) ui.pick.value = c.key }, [])
  // A movie's wide picture is only in its own page at the provider: one small question, asked once.
  useEffect(() => {
    if (!t) { wide.value = ''; return } wide.value = t.wide || backdrops.get(t.key) || ''; if (wide.value || backdrops.has(t.key) || !lib.login.value) return
    const later = setTimeout(async () => { try { const url = (t.kind === 'MOVIE' ? await net.movie(lib.login.value!, t.copies[0].id) : await net.show(lib.login.value!, t.copies[0].id)).wide; backdrops.set(t.key, url); wide.value = url } catch { backdrops.set(t.key, '') } }, 400)
    return () => clearTimeout(later)
  }, [t?.key])
  const title = event ? c.name : p?.title ?? c.name, about = p?.about || t?.plot || ''
  return <section class="featured" aria-label="On now">
    {wide.value && bad.value !== wide.value ? <Art url={wide.value} class="wide" fail={() => { bad.value = wide.value }} /> : cover.poster ? <Art url={cover.poster} class="tall" /> : <Logo c={c} class="huge" big />}
    <div class="words">
      <p class="by"><Logo c={c} class="small" /><b>{facts(event ? c.slot : c.name, (p || lib.liveAt(c, now)) && 'On now')}</b></p>
      <h2 class={title.length > 34 ? 'long' : ''}>{title}</h2>
      {p && <p class="soft">{facts(`Until ${clock(p.stop)}`, t?.kind === 'MOVIE' && t.year > 0 && String(t.year), p.episode || t?.genre.split(',').slice(0, 2).join(','))}</p>}
      {about && <p class="about">{about}</p>}
      <div class="btns"><Btn icon="play" label="Watch" main act={() => ui.watch(c)} first />{picks.length > 1 && <Btn icon="next" label="Something else" act={() => { ui.pick.value = picks[(i + 1) % picks.length].channel.key }} />}</div>
    </div>
    {p && <Line at={through(p.start, p.stop, now)} class="edge" />}
  </section>
}

export function Home() {
  const now = lib.now.value, hidden = new Set(lib.hidden.value), on = lib.onNow.value, ref = usePlace<HTMLDivElement>('HOME')
  useEffect(() => { lib.lookAround() }, [lib.hidden.value, lib.guideVersion.value, lib.channels.value])
  const channels = (id: string, title: string, list: Channel[]) => list.length > 0 && <Shelf id={id} title={title} key={id}>{list.map(c => <NowCard key={c.key} c={c} p={lib.nowOn(c)} lead={false} from={id} open={() => ui.watch(c, list)} />)}</Shelf>
  const items = (id: string, title: string, all: lib.Match[]): ComponentChildren => {
    const seen = new Set<string>(); const list = all.filter(x => { const k = x.channel.key + x.programme?.start; if (seen.has(k) || hidden.has(x.channel.key) || x.programme && now >= x.programme.stop) return false; seen.add(k); return true })
    const from = [...new Set(list.map(x => x.channel))]
    return list.length > 0 && <Shelf id={id} title={title} key={id}>{list.map(x => <NowCard key={x.channel.key + x.programme?.start} c={x.channel} p={x.programme} open={() => !x.programme || Date.now() >= x.programme.start ? ui.watch(x.channel, from) : ui.programme(x.channel, x.programme, [x.channel])} />)}</Shelf>
  }
  let picks = (on?.picks ?? []).filter(x => !hidden.has(x.channel.key)); const still = picks.filter(x => !x.programme || now < x.programme.stop); if (still.length) picks = still
  const favs = lib.favs.value.map(k => lib.byKey.value.get(k)).filter((c): c is Channel => !!c), chosen = lib.chosen.value, recent = lib.recents.value.map(k => lib.byKey.value.get(k)).filter((c): c is Channel => !!c && !hidden.has(c.key))
  let near = lib.visible.value.filter(c => c.topic === 'LOCAL' && c.near); if (!near.length) near = lib.visible.value.slice(0, 12)
  const hour = new Date(now).getHours()
  return <div class="page" ref={ref}>
    <Head title={hour >= 5 && hour < 12 ? 'Good morning' : hour >= 12 && hour < 17 ? 'Good afternoon' : 'Good evening'} />
    {picks.length > 0 && <Featured picks={picks} />}
    {lib.continuing.value.length > 0 && <Shelf id="continue" title="Continue watching">{lib.continuing.value.map(p => <PictureCard key={p.kind + p.key} url={p.poster} name={p.name} under={p.kind === 'SHOW' ? `Season ${p.season}, ep. ${p.episode}` : `${runtime(Math.trunc((p.duration - p.position) / 60_000)) || '1 min'} left`} at={lib.done(p) ? 0 : p.position / p.duration} open={() => ui.resume(p)} more={() => ui.progressMenu(p)} />)}</Shelf>}
    {channels('fav', 'Your channels', favs)}
    {chosen.map(p => channels(`pack:${p.id}`, p.name, p.channels))}
    {!favs.length && !chosen.length && near.length > 0 && <Shelf id="near" title={near[0].near ? 'Stations near you' : 'Start here'}>
      <button type="button" class="pickcard" onClick={() => ui.open({ is: 'pick' })}><Icon name="star" size={24} /><b>Pick your channels</b><span class="soft two">Ready-made lists, or one by one.</span></button>
      {near.map(c => <NowCard key={c.key} c={c} p={lib.nowOn(c)} lead={false} open={() => ui.watch(c, near)} />)}</Shelf>}
    {lib.follows.value.map(w => items(`follow:${w}`, w, lib.matches(w)))}
    {items('movies-now', 'Movies on now', on?.movies ?? [])}{items('games', 'Games on now', on?.sports ?? [])}{items('kids', 'For the kids', on?.kids ?? [])}
    {recent.length > 1 && channels('recent', 'Recently watched', recent)}
    {lib.favTitles.value.length > 0 && <Shelf id="list" title="My list">{lib.favTitles.value.map(t => <Poster key={t.kind + t.key} t={t} />)}</Shelf>}
    {lib.countOf('MOVIE') > 0 && <Shelf id="movies" title="New movies">{lib.newest('MOVIE').map(t => <Poster key={t.key} t={t} />)}</Shelf>}
    {lib.countOf('SHOW') > 0 && <Shelf id="shows" title="New shows">{lib.newest('SHOW').map(t => <Poster key={t.key} t={t} />)}</Shelf>}
  </div>
}
