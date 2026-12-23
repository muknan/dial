// Movies and shows: shelves of posters, everything on one page, and the page of one title.
import { useSignal } from '@preact/signals'
import { useEffect, useLayoutEffect, useMemo, useRef } from 'preact/hooks'
import { Art, Btn, Empty, Head, Line, Long, Poster, Shelf as Row, Side, press, usePlace, useSeen } from './parts'
import * as lib from './library'
import * as net from './net'
import { prefs } from './prefs'
import * as ui from './ui'
import { cinema, placeName, qualityName, streamName } from '../rules/rules.mjs'
import { count, episodeName, facts, runtime, timecode } from './words'
import type { Episode, Kind, MovieInfo, Progress, Shelf, ShowInfo, Title } from './types'

/** The plain words for what providers call CAM or TS. */
const CINEMA = 'Filmed in a cinema'

function Shelved({ k, s }: { k: Kind; s: Shelf }) {
  const on = useSignal(ui.places.has(`${ui.tab.value}/${s.id}`)), ref = useSeen<HTMLDivElement>(() => { on.value = true }, [])
  const list = on.value ? lib.titlesOn(k, s.id).slice(0, 30) : []
  return <div ref={ref} class="lazyshelf" id={`shelf-${s.id}`}>{on.value ? <Row id={s.id} title={s.name}>{list.map(t => <Poster key={t.key} t={t} />)}{s.count > list.length && <button type="button" class="poster all" onClick={() => ui.open({ is: 'wall', kind: k, shelf: s })}><span class="pic"><span><b>See all</b><span class="soft">{count(s.count, 'title')}</span></span></span></button>}</Row> : <section class="shelf"><h2>{s.name}</h2></section>}</div>
}

/** Instead of the shelves while there are none: what's going on, and something to press. */
function Unready({ k, a }: { k: Kind; a: 'coming' | 'missed' | 'none' }) {
  const what = k === 'MOVIE' ? 'movies' : 'shows', again = prefs.missed.value.includes(k)
  return <div class="page"><Head title={k === 'MOVIE' ? 'Movies' : 'Shows'} />
    <Empty title={a === 'coming' ? `Your ${what} are on the way` : a === 'missed' ? `Your ${what} didn't arrive` : `No ${what} here`}
      say={a === 'coming' ? 'The first time can take a minute or two. Live TV is ready now.' : a === 'missed' ? "Your provider didn't send them. Dial tries again by itself every few minutes." : 'Your provider has none for the countries you picked.'}>
      {/* The same button stays in place while it tries: one that turned into another would take a press meant for the first. */}
      {again || a === 'missed' ? <Btn main icon="restart" busy={a === 'coming'} label={a === 'coming' ? 'Trying again…' : 'Try again'} act={lib.getMissed} /> : <Btn icon="live" label="Live TV" act={() => ui.go('LIVE')} />}</Empty></div>
}

export function Shelves({ k }: { k: Kind }) { const a = lib.arrival(k); return a === 'here' ? <All k={k} /> : <Unready k={k} a={a} /> }
function All({ k }: { k: Kind }) {
  const list = lib.shelves(k), ref = usePlace<HTMLDivElement>(k), movie = k === 'MOVIE'
  return <div class="page" ref={ref}>
    <Head title={movie ? 'Movies' : 'Shows'} say={`${count(lib.countOf(k), 'title')} across ${count(list.length, 'shelf', 'shelves')}`} />
    <div class="bar"><Btn icon={movie ? 'movies' : 'shows'} label={movie ? 'All movies' : 'All shows'} act={() => ui.open({ is: 'wall', kind: k, shelf: null })} first />
      <Btn icon="move" label="Jump to a shelf" act={() => ui.ask({ title: 'Shelves', choices: list.map(s => ({ label: s.name, detail: count(s.count, 'title'), act: () => document.getElementById(`shelf-${s.id}`)?.scrollIntoView({ block: 'start' }) })) })} /></div>
    {list.map(s => <Shelved key={s.id} k={k} s={s} />)}
  </div>
}

const sorts = new Map<string, lib.Sort>()
/** Every title on a shelf, or all of them, sorted the way you want. */
export function Wall({ k, shelf }: { k: Kind; shelf: Shelf | null }) {
  const id = `wall/${k}/${shelf?.id ?? ''}`, sort = useSignal<lib.Sort>(sorts.get(id) ?? 'NEWEST'), list = useMemo(() => lib.titlesOn(k, shelf?.id ?? null, sort.value), [sort.value, lib.countOf(k)])
  const ref = usePlace<HTMLDivElement>(id), box = useRef<HTMLDivElement>(null), size = useSignal({ n: 3, h: 247 })
  useLayoutEffect(() => { const e = box.current!; const see = () => { const w = e.clientWidth, gap = w < 700 ? 12 : 18, n = Math.max(2, Math.round((w + gap) / ((w < 700 ? 104 : 142) + gap))); size.value = { n, h: Math.round((w - gap * (n - 1)) / n * 1.5 + 79) } }; see(); const o = new ResizeObserver(see); o.observe(e); return () => o.disconnect() }, [])
  return <div class="page wallpage" ref={ref}>
    <Head title={shelf?.name ?? (k === 'MOVIE' ? 'All movies' : 'All shows')} say={count(list.length, 'title')} />
    <div class="bar"><Btn icon="move" label={lib.SORTS[sort.value]} act={() => ui.ask({ title: 'Sort by', choices: (Object.keys(lib.SORTS) as lib.Sort[]).map(s => ({ label: lib.SORTS[s], chosen: s === sort.value, act: () => { sort.value = s; sorts.set(id, s); ref.current?.scrollTo(0, 0) } })) })} /></div>
    <div class="wall" ref={box} style={{ '--n': size.value.n }}><Long id={id} items={list} height={size.value.h} columns={size.value.n} row={t => <Poster key={t.key} t={t} />} /></div>
  </div>
}

const seasonName = (s: number) => s === 0 ? 'Specials' : `Season ${s}`

function EpisodeCard({ t, e, p, i, all, here }: { t: Title; e: Episode; p?: Progress; i: number; all: Episode[]; here: boolean }) {
  const name = episodeName(e.title, t.name) || `Episode ${e.number}`, start = (at: number) => ui.playEpisode(t, all, i, at), done = !!p && lib.done(p), ref = useRef<HTMLButtonElement>(null)
  useLayoutEffect(() => { const b = ref.current; if (here && b) b.parentElement!.scrollLeft = Math.max(0, b.offsetLeft - 20) }, [here])
  return <button type="button" class="episode" ref={ref} aria-label={`Episode ${e.number}, ${name}`} {...press(() => start(p && !done ? p.position : 0), () => p ? ui.ask({ title: name, choices: [{ label: 'Play from the start', icon: 'restart', act: () => start(0) }, { label: `Resume at ${timecode(p.position)}`, icon: 'play', act: () => start(p.position) }] }) : start(0))}>
    <span class="pic"><Art url={e.image || t.wide} /><span class="len">{done ? 'Watched' : runtime(e.minutes)}</span>{p && !done && <Line at={p.position / p.duration} />}</span>
    <b>{e.number}. {name}</b><span class="faint small two">{e.plot}</span></button>
}

export function Details({ t }: { t: Title }) {
  const movie = useSignal<MovieInfo | null>(null), show = useSignal<ShowInfo | null>(null), problem = useSignal(''), tries = useSignal(0), season = useSignal(-1), copies = useMemo(() => ui.copies(t), [t.key]), ref = usePlace<HTMLDivElement>(`details/${t.key}`)
  useEffect(() => {
    let on = true; problem.value = ''
    ;(async () => {
      try { const l = lib.login.value!; if (t.kind === 'MOVIE') { const m = await net.movie(l, copies[0].id); if (on) movie.value = m } else for (const c of copies) { const s = await net.show(l, c.id); if (!on) return; show.value = s; if (s.episodes.length) break } }
      catch (e) { if (on) problem.value = (e as net.ProviderError).say ?? "This couldn't be opened. Try again." }
    })()
    return () => { on = false }
  }, [t.key, tries.value])
  const info = movie.value ?? show.value, all = show.value?.episodes ?? [], seen = lib.progress.value.filter(p => p.key === t.key && p.kind === t.kind), last = seen[0], similar = useMemo(() => lib.similar(t), [t.key])
  const next = useMemo(() => { if (!all.length) return null; let i = last ? all.findIndex(e => e.id === last.id) : -1; if (last && i < 0) i = all.findIndex(e => e.season === last.season && e.number === last.episode); return i < 0 ? { i: 0, at: 0 } : lib.done(last) ? { i: i + 1 < all.length ? i + 1 : 0, at: 0 } : { i, at: last.position } }, [all, last])
  const s = season.value >= 0 ? season.value : next ? all[next.i].season : 0, seasons = [...new Set(all.map(e => e.season))], ready = t.kind === 'MOVIE' || all.length > 0
  const year = t.year || info?.year || 0, rating = t.rating || info?.rating || 0, genre = info?.genre || t.genre, plot = info?.plot || t.plot, cast = info?.cast || t.cast, mid = last && !lib.done(last), fav = lib.isMine(t), trailer = info?.trailer ?? ''
  const meta = facts(year > 0 && String(year), runtime(movie.value?.minutes ?? 0), rating > 0 && `Rated ${rating.toFixed(1)}`, t.h > 0 && qualityName(t.h), genre.split(/[,/]/).slice(0, 3).map(x => x.trim()).join(', '), cinema(copies[0].raw) && CINEMA)
  return <div class="page details" ref={ref}>
    <div class="backdrop"><Art url={info?.wide || t.wide || t.poster} /></div>
    <Head title={t.name} say={meta} />
    <div class="tell"><p class="plot">{plot}</p>{cast && <p class="soft small">With {cast.split(',').slice(0, 4).map(x => x.trim()).join(', ')}</p>}
      {problem.value && <p class="wrong" role="alert">{problem.value}</p>}
      <div class="btns">
        {!ready ? problem.value ? <Btn icon="restart" label="Try again" act={() => { tries.value++ }} /> : <Btn label={show.value ? 'No episodes yet' : 'Loading…'} busy={!show.value} act={() => {}} />
          : t.kind === 'MOVIE' ? <><Btn icon="play" main first label={mid ? `Resume at ${timecode(last.position)}` : 'Play'} act={() => mid ? ui.playMovie(t, last.position, last.id) : ui.playMovie(t)} />{mid && <Btn icon="restart" label="Start over" act={() => ui.playMovie(t)} />}</>
          : next && <Btn icon="play" main first label={`${last && next.at > 0 ? 'Resume' : 'Play'} season ${all[next.i].season}, episode ${all[next.i].number}`} act={() => ui.playEpisode(t, all, next.i, next.at)} />}
        <Btn icon={fav ? 'star' : 'starOff'} on={fav} label={fav ? 'In My list' : 'Add to My list'} act={() => lib.toggleMine(t)} />
        {trailer && <Btn icon="trailer" label="Trailer" act={() => { window.open(`https://www.youtube.com/watch?v=${trailer}`, '_blank', 'noopener') }} />}
        {t.kind === 'MOVIE' && copies.length > 1 && <Btn icon="streams" label="Versions" act={() => ui.ask({ title: 'Versions', say: 'The best one is used unless you pick another.', choices: copies.map((c, n) => ({ label: facts(qualityName(c.h) || 'Standard', c.place !== 'ANY' && placeName(c.place), cinema(c.raw) && CINEMA), detail: streamName(c.raw), chosen: n === 0, act: () => ui.playMovie(t, mid ? last.position : 0, c.id) })) })} />}
      </div>
    </div>
    {all.length > 0 && <section class="shelf"><div class="season"><h2>Episodes</h2>{seasons.length > 1 ? <Btn icon="move" label={seasonName(s)} act={() => ui.ask({ title: 'Season', choices: seasons.map(x => ({ label: seasonName(x), detail: count(all.filter(e => e.season === x).length, 'episode'), chosen: x === s, act: () => { season.value = x } })) })} /> : <span class="soft">{seasonName(s)}</span>}</div>
      <Side id={`episodes/${t.key}/${s}`} key={s}>{all.map((e, i) => e.season === s && <EpisodeCard key={e.id} t={t} e={e} i={i} all={all} p={seen.find(p => p.id === e.id)} here={next?.i === i && !ui.places.has(`episodes/${t.key}/${s}`)} />)}</Side></section>}
    {similar.length > 0 && <Row id={`like/${t.key}`} title="More like this">{similar.map(x => <Poster key={x.key} t={x} />)}</Row>}
  </div>
}
