import { useSignal } from '@preact/signals'
import { useEffect, useMemo, useRef } from 'preact/hooks'
import { Btn, Empty, Head, Icon, NowCard, Poster, Round, Shelf, usePlace } from './parts'
import * as lib from './library'
import * as ui from './ui'

/** Everything together as you type: channels, what's on, movies and shows. */
export function Search() {
  const q = ui.query.value, asked = useSignal(q.trim()), box = useRef<HTMLInputElement>(null), ref = usePlace<HTMLDivElement>('SEARCH')
  useEffect(() => { const t = setTimeout(() => { asked.value = q.trim() }, 180); return () => clearTimeout(t) }, [q])
  // A computer is ready to type at once; a phone's keyboard would cover the ideas, so it waits for a tap.
  useEffect(() => { if (matchMedia('(any-pointer: fine)').matches) box.current?.focus({ preventScroll: true }) }, [])
  const w = asked.value, found = useMemo(() => w.length < 2 ? null : { channels: lib.findChannels(w), on: lib.matches(w).filter(m => m.programme).slice(0, 20), movies: lib.findTitles('MOVIE', w), shows: lib.findTitles('SHOW', w) }, [w, lib.visible.value, lib.guideVersion.value, lib.countOf('MOVIE'), lib.countOf('SHOW')])
  // New results start at the left; what has focus keeps it.
  useEffect(() => { ref.current?.querySelectorAll('.track').forEach(t => { t.scrollLeft = 0 }) }, [w])
  const typed = q.trim(), on = lib.follows.value.find(f => f.toLowerCase() === typed.toLowerCase()), o = lib.onNow.value, now = lib.now.value
  const ideas = useMemo(() => { const s = new Set<string>(); return [...o?.picks ?? [], ...o?.movies ?? []].filter(x => x.programme && Date.now() < x.programme.stop && !s.has(x.channel.key) && s.add(x.channel.key)).slice(0, 10) }, [o, Math.floor(now / 60_000)])
  const follow = () => { const name = on ?? typed.split(' ').map(x => x.charAt(0).toUpperCase() + x.slice(1)).join(' '); lib.follow(name, !on); ui.say(on ? `${name} is no longer on Home.` : `${name} now has its own row on Home.`) }
  return <div class="page" ref={ref}>
    <Head title="Search" />
    <div class="bar find"><label class="box"><Icon name="search" /><input ref={box} type="search" value={q} placeholder="Channel, team, movie or show" aria-label="Search" autocomplete="off" autocapitalize="off" spellcheck={false} enterkeyhint="search" onInput={e => { ui.query.value = e.currentTarget.value; ui.places.delete('SEARCH') }} onKeyDown={e => { if (e.key === 'Enter') e.currentTarget.blur() }} />
      {q && <Round icon="close" label="Clear" act={() => { ui.query.value = ''; box.current?.focus() }} />}</label>
      {typed.length >= 3 && <span class="follow"><Btn icon={on ? 'star' : 'starOff'} on={!!on} label={on ? 'Following' : `Follow “${typed.slice(0, 14)}${typed.length > 14 ? '…' : ''}”`} act={follow} /><span class="faint small">Puts its games and episodes on Home.</span></span>}</div>
    {!found ? <>
      <p class="soft lead">Find a channel, a team, a movie or a show. Two letters are enough to start.</p>
      {ideas.length > 0 && <Shelf id="ideas" title="On now">{ideas.map(x => <NowCard key={x.channel.key} c={x.channel} p={x.programme} open={() => ui.watch(x.channel, ideas.map(i => i.channel))} />)}</Shelf>}
      {lib.countOf('MOVIE') > 0 && <Shelf id="new" title="New movies">{lib.newest('MOVIE').map(t => <Poster key={t.key} t={t} />)}</Shelf>}
    </> : !found.channels.length && !found.on.length && !found.movies.length && !found.shows.length ? <Empty title={`Nothing found for “${w}”`} say="Check the spelling, or try fewer letters." /> : <div>
      {found.channels.length > 0 && <Shelf id="ch" title="Channels">{found.channels.map(c => <NowCard key={c.key} c={c} p={lib.nowOn(c)} lead={false} open={() => ui.watch(c, found.channels)} />)}</Shelf>}
      {found.on.length > 0 && <Shelf id="on" title="On TV">{found.on.map(m => <NowCard key={m.channel.key + m.programme!.start} c={m.channel} p={m.programme} open={() => ui.programme(m.channel, m.programme!, [m.channel])} />)}</Shelf>}
      {found.movies.length > 0 && <Shelf id="mv" title="Movies">{found.movies.map(t => <Poster key={t.key} t={t} />)}</Shelf>}
      {found.shows.length > 0 && <Shelf id="sh" title="Shows">{found.shows.map(t => <Poster key={t.key} t={t} />)}</Shelf>}
    </div>}
  </div>
}
