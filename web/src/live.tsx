// Live TV: categories, the channels in one, and on a wide screen the moving picture with the story around it.
import { useSignal } from '@preact/signals'
import { useEffect, useMemo, useRef } from 'preact/hooks'
import { Art, Btn, Busy, ChannelRow, Empty, Head, Line, Logo, Long, Status, coverOf, streamQuality, useLayout, usePlace } from './parts'
import { look } from './covers'
import * as lib from './library'
import * as play from './play'
import { prefs } from './prefs'
import * as ui from './ui'
import { clock, facts, hold, more, press, span, through, under } from './words'
import type { Channel, Programme } from './types'

export const GroupPicker = () => {
  const g = ui.groups.value, label = g.find(x => x.id === ui.group.value)?.label ?? 'All channels'
  return <Btn icon="live" label={label} act={() => ui.ask({ title: 'Show', choices: g.map(x => ({ label: x.label, chosen: x.id === ui.group.value, act: () => { ui.group.value = x.id } })) })} />
}

function Story({ c, open }: { c?: Channel; open: () => void }) {
  const corner = useRef<HTMLButtonElement>(null), now = lib.now.value, list = useSignal<Programme[]>([])
  useEffect(() => { ui.corner.value = corner.current; return () => { ui.corner.value = null } }, [])
  useEffect(() => { let on = true; list.value = []; if (c) lib.day(c).then(l => { if (on) list.value = l }); return () => { on = false } }, [c?.key, lib.guideVersion.value])
  const mine = !!c && play.channel()?.key === c.key, s = play.status.value, showing = mine && (s === 'playing' || s === 'waiting')
  const p = list.value.find(x => now >= x.start && now < x.stop) ?? (c && lib.nowOn(c)), later = list.value.filter(x => x.start > now).slice(0, 3), cover = coverOf(c, p), about = p?.about || cover.title?.plot || ''
  useEffect(() => { if (c && p) look(c, p) }, [c?.key, p?.title])
  return <aside class="story"><Status />
    <button type="button" class="corner" ref={corner} onClick={open} aria-label={c ? showing ? `Watch ${c.name} in the whole window` : `Watch ${c.name}` : 'Nothing playing'}>
      {!showing && c && <><Logo c={c} class="huge" big /><span class="say">{mine && s === 'failed' ? play.problem.value : mine && s === 'opening' ? <Busy say="Opening…" /> : `${press} to watch`}</span></>}
    </button>
    {c && <><h2 class="two">{c.name}</h2>
      <p class="faint small">{facts(lib.isEvent(c) && under(c, now), streamQuality(c), c.sources.length > 1 && `${c.sources.length} streams`, lib.replayDays(c) > 0 && 'Catch-up')}</p>
      {p ? <><div class="airing">{cover.poster && <Art url={cover.poster} />}<div class="grow"><b class="two">{p.title}</b>{p.episode && <span class="soft">{p.episode}</span>}<time class="soft">{span(p.start, p.stop)}</time><Line at={through(p.start, p.stop, now)} /></div></div>{about && <p class="soft small three">{about}</p>}</>
        : !lib.isEvent(c) && <p class="faint small">No guide information for this channel.</p>}
      {later.length > 0 && <ul class="later">{later.map(x => <li key={x.start}><time>{clock(x.start)}</time><span>{x.title}</span></li>)}</ul>}
      <p class="faint small hint">{press} the picture for full screen. {more('a channel')} for more.</p></>}
  </aside>
}

export function Live() {
  const { phone, three } = useLayout(), groups = ui.groups.value
  if (!groups.some(g => g.id === ui.group.value)) ui.group.value = ui.firstGroup()
  const group = ui.group.value, list = useMemo(() => ui.channelsIn(group), [group, lib.visible.value, lib.favs.value, lib.packs.value, lib.recents.value])
  const chosen = list.find(c => c.key === ui.channelIn.value[group]) ?? list[0], now = play.channel()
  // Browsing other lists leaves what's playing, and its story, where they are.
  const shown = three && now && !play.full.value ? now : chosen
  const at = Math.max(0, list.findIndex(c => c.key === ui.channelIn.value[group])), id = `LIVE/${group}`, rows = usePlace<HTMLDivElement>(id), names = usePlace<HTMLElement>('LIVE/groups')
  useEffect(() => { if (group === 'topic:EVENTS') lib.freshenEvents() }, [group])
  useEffect(() => { if (shown) lib.fillGuide(shown) }, [shown?.key])
  const open = (c: Channel) => { ui.channelIn.value = { ...ui.channelIn.value, [group]: c.key }; if (three && prefs.preview.value && (play.channel()?.key !== c.key || play.status.value === 'failed')) play.live(c); else ui.watch(c, list) }
  let section = ''
  return <div class="livepage">
    {phone ? <Head title="Live TV" /> : <nav class="groups" ref={names} aria-label="Categories">{groups.map(g => { const head = g.section && g.section !== section ? g.section : ''; section = g.section ?? ''
      return <>{head && <h3>{head}</h3>}<button type="button" key={g.id} class={g.id === group ? 'here' : ''} aria-current={g.id === group || undefined} onClick={() => { ui.group.value = g.id }}>{g.label}</button></> })}</nav>}
    {phone && <div class="bar"><GroupPicker /></div>}
    <div class="rows" ref={rows} key={group}>
      {list.length ? <Long id={id} items={list} height={65} start={at} row={c => <ChannelRow key={c.key} c={c} from={group} playing={now?.key === c.key && play.status.value !== 'idle'} here={three && c.key === shown?.key} open={() => open(c)} />} />
        : group === 'fav' ? <Empty title="No favourites yet" say={`Pick the channels you watch most. They'll be here and first on Home. You can also ${hold('any channel')}.`}><Btn icon="star" label="Pick your channels" main act={() => ui.open({ is: 'pick' })} /></Empty>
        : <Empty title="Nothing here right now" say={phone ? 'Pick another category above.' : 'Pick another category on the left.'} />}
    </div>
    {three && <Story c={shown} open={() => { if (shown) ui.watch(shown, list.includes(shown) ? list : []) }} />}
  </div>
}
