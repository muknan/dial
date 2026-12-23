// First run: sign in, then say which countries matter. Nothing else is asked.
import { useSignal } from '@preact/signals'
import { useEffect, useRef } from 'preact/hooks'
import { Btn, Head, Icon, LetIn, Logo, press, usePlace } from './parts'
import * as lib from './library'
import * as net from './net'
import { wellKnown } from './onnow'
import { prefs } from './prefs'
import { RELAY, RELAY_HELP } from './words'
import * as ui from './ui'
import { ownRegion, suggestedPlaces } from '../rules/rules.mjs'
import { byTouch, count, more, press as pressWord } from './words'
import type { Channel, PlaceCount } from './types'

export const Welcome = () => lib.login.value ? <Countries first /> : <SignIn />

/** What was typed, kept in this tab just long enough to reload the page and carry on. */
const AGAIN = 'dial.again'
const typed = (): string[] => { try { const s = sessionStorage.getItem(AGAIN); sessionStorage.removeItem(AGAIN); return s ? JSON.parse(s) : [] } catch { return [] } }

function SignIn() {
  const kept = useRef<string[] | null>(null); kept.current ??= typed(); const again = kept.current
  const server = useSignal(again[0] ?? ''), user = useSignal(again[1] ?? ''), pass = useSignal(again[2] ?? ''), busy = useSignal(false), problem = useSignal<{ say: string; why?: net.Why } | null>(null)
  const field = (label: string, s: typeof server, more: object) => <label class="field"><span>{label}</span><input value={s.value} autocapitalize="off" autocorrect="off" spellcheck={false} onInput={e => { s.value = e.currentTarget.value; problem.value = null }} {...more} /></label>
  const go = async () => {
    if (busy.value) return
    const l = net.parseLogin(server.value, user.value, pass.value)
    if (!l) { problem.value = { say: 'Enter the server address your provider gave you.' }; return }
    if (!l.user || !l.pass) { problem.value = { say: 'Enter your username and password too.' }; return }
    busy.value = true; problem.value = null
    try { await lib.signIn(l) } catch (x) { const p = x as net.ProviderError; problem.value = { say: again.length && p.why === 'http' ? 'This browser is still blocking your provider. Check that Insecure content says Allow.' : p.say ?? 'Something went wrong. Try again.', why: p.why } } finally { busy.value = false }
  }
  useEffect(() => { if (again.length) go() }, [])
  const stuck = problem.value?.why === 'http' || problem.value?.why === 'closed', fixable = problem.value?.why === 'http' && 'chrome' in window && !byTouch
  const keep = () => { try { sessionStorage.setItem(AGAIN, JSON.stringify([server.value, user.value, pass.value])) } catch { /* typed again, then */ } }
  return <main class="welcome"><form onSubmit={e => { e.preventDefault(); go() }} autocomplete="on">
    <img src="icon.svg" alt="" width="56" height="56" />
    <h1>Sign in to your TV service</h1>
    <p class="soft">Use the Xtream Codes details from your provider. They're usually in the email it sent you.</p>
    {field('Server address', server, { name: 'server', inputMode: 'url', placeholder: 'http://example.com:8080', autocomplete: 'url' })}
    {field('Username', user, { name: 'username', autocomplete: 'username' })}
    {field('Password', pass, { name: 'password', type: 'password', autocomplete: 'current-password' })}
    <div class="wrong" role="alert">{problem.value?.say}</div>
    <Btn main submit busy={busy.value} label={busy.value ? 'Signing in…' : 'Sign in'} act={() => {}} />
    <p class="faint small">Your details stay in this browser and go only to your provider{lib.relay.value ? ', through your relay' : ''}.</p>
  </form>
  {(stuck || lib.relay.value) && <section class="ways" aria-label="Other ways in">
    {fixable && <><h2>Allow it in this browser</h2><LetIn label="Reload and sign in" before={keep} /></>}
    <h2>{fixable ? 'Or' : stuck ? 'Ways around it' : 'Relay'}</h2>
    {stuck && <p><b>Use Dial on Windows or Android TV.</b> The apps don't have this limit.</p>}
    <p><b>Use a relay.</b> {RELAY.split('. ')[0]}. <a href={RELAY_HELP} target="_blank" rel="noopener">How to set one up</a></p>
    <Btn icon="streams" label={lib.relay.value ? 'Change the relay' : 'I have a relay'} act={() => ui.ask({ title: 'Relay', say: RELAY, choices: [], relay: true })} />
  </section>}</main>
}

/** Which countries to keep, in the order picked. Used on first run and again from Settings. */
export function Countries({ first = false }: { first?: boolean }) {
  const all = useSignal<PlaceCount[] | null>(null), picked = useSignal<string[]>([]), problem = useSignal(''), tries = useSignal(0), saving = useSignal(false), reading = useRef<Promise<unknown> | null>(null)
  const show = (found: PlaceCount[]) => {
    if (!picked.value.length) { const want = (prefs.places.value.length ? prefs.places.value : suggestedPlaces()).filter(p => found.some(f => f.code === p)); picked.value = want.length ? want : found.slice(0, 1).map(f => f.code) }
    // The suggested ones lead, so the likely answer is already in view.
    all.value = [...picked.value.map(p => found.find(f => f.code === p)).filter(f => !!f), ...found.filter(f => !picked.value.includes(f.code))]
  }
  useEffect(() => {
    problem.value = ''; let on = true
    // The countries hardly change: show the ones from last time at once, and read the list again meanwhile so saving is quick.
    const known = first ? [] : lib.knownCountries()
    if (known.length) { show(known); reading.current = lib.countries().catch(() => {}) } else lib.countries().then(f => { if (on) show(f) }, e => { if (on) problem.value = e.say })
    return () => { on = false; if (!saving.value) lib.dropList() }
  }, [tries.value])
  const save = async () => {
    if (saving.value) return
    if (!picked.value.length) return ui.say('Pick at least one country.')
    saving.value = true; problem.value = ''
    if (first && picked.value.includes('CA') && !prefs.region.value) prefs.region.value = ownRegion()
    await reading.current; prefs.places.value = [...picked.value]
    try { await new Promise<void>((ok, no) => { lib.refresh(ok).then(() => ok(), no) }); if (!first) { ui.back(); ui.say('Your channels are sorted again.') } }
    catch (e) { saving.value = false; if (first) prefs.places.value = []; problem.value = (e as net.ProviderError).say }
  }
  const list = all.value, n = list?.reduce((a, p) => a + p.channels, 0), k = picked.value
  return <div class={first ? 'page first' : 'page'}>
    {first ? <><h1>Which channels do you watch?</h1></> : <Head title="Which channels do you watch?" />}
    <p class="soft lead">{n === undefined ? "Your provider's list is being read. This can take a minute the first time." : `Your provider has ${count(n, 'entry', 'entries')}. Pick your countries, favourites first, and the rest stays out of your way.`}</p>
    {problem.value ? <><p class="wrong" role="alert">{problem.value}</p><div class="btns"><Btn icon="restart" label="Try again" act={() => list ? save() : tries.value++} />{first && <Btn label="Use different details" act={() => { lib.signOut() }} />}</div></>
      : <><div class="btns sticky"><Btn main icon="check" busy={saving.value || !list} label={!list ? "Reading your provider's list…" : saving.value ? lib.sync.value || 'Sorting your channels…' : first ? 'Start watching' : 'Save'} act={save} />{!first && !saving.value && <Btn label="Cancel" act={ui.back} />}
          {list && <span class="soft">{k.map(p => list.find(f => f.code === p)?.name ?? p).join(', ')}</span>}</div>
        {list && <div class="tiles">{list.map(p => { const at = k.indexOf(p.code); return <button type="button" key={p.code} class={`tile${at >= 0 ? ' on' : ''}`} aria-pressed={at >= 0} onClick={() => { picked.value = at >= 0 ? k.filter(c => c !== p.code) : [...k, p.code] }}><span class="grow"><b>{p.name}</b><span class="soft">{count(p.channels, 'entry', 'entries')}</span></span>{at >= 0 && <i>{at + 1}</i>}</button> })}</div>}</>}
  </div>
}

/** Four logos that show the range of a list: one of each brand before a second one of any. */
function taste(p: lib.FullPack): Channel[] {
  const has = p.channels.filter(c => c.logo), seen = new Set<string>(), brands = new Map<string, number>()
  return (has.length ? has : p.channels).filter(c => { const k = c.logo || c.name; if (seen.has(k)) return false; seen.add(k); return true }).map(c => { const b = c.name.split(' ')[0], n = brands.get(b) ?? 0; brands.set(b, n + 1); return { c, n } }).sort((a, b) => a.n - b.n).slice(0, 4).map(x => x.c)
}

/** A screenful of channels most people here know. Every press is saved at once. */
export function Pick() {
  const packs = lib.packs.value.filter(p => p.channels.length), favs = lib.favs.value, chosen = lib.chosen.value, ref = usePlace<HTMLDivElement>('pick'), all = useSignal<Channel[]>([])
  useEffect(() => { const s = new Set<string>(); all.value = [...favs.map(k => lib.byKey.value.get(k)), ...wellKnown()].filter((c): c is Channel => !!c && !s.has(c.key) && !!s.add(c.key)) }, [lib.channels.value])
  const done = [chosen.length && count(chosen.length, 'list'), favs.length && count(favs.length, 'channel')].filter(Boolean).join(' and ')
  return <div class="page pick" ref={ref}><Head title="Pick your channels" say={`${pressWord} a ready-made list to switch it on, or pick single channels below it. What you choose comes first on Home and in Live TV.`} />
    <div class="btns sticky"><Btn main={!!done} icon={done ? 'check' : undefined} label={done ? `Done, ${done}` : 'Skip for now'} act={ui.back} /></div>
    {packs.length > 0 && <><h2>Ready-made lists <span class="soft small">{more('one')} to see what's in it</span></h2>
      <div class="tiles packs">{packs.map(p => { const on = prefs.packs.value.includes(p.id); return <button type="button" key={p.id} class={`tile pack${on ? ' on' : ''}`} aria-pressed={on} aria-label={`${p.name}, ${count(p.channels.length, 'channel')}`} {...press(() => lib.togglePack(p), () => ui.packMenu(p))}><span class="name"><b>{p.name}</b>{on && <Icon name="check" size={18} />}</span><span class="soft">{count(p.channels.length, 'channel')}</span><span class="taste">{taste(p).map(c => <Logo key={c.key} c={c} class="tiny" />)}</span></button> })}</div>
      <h2>Single channels</h2></>}
    <div class="tiles singles">{all.value.map(c => { const at = favs.indexOf(c.key); return <button type="button" key={c.key} class={`tile single${at >= 0 ? ' on' : ''}`} aria-pressed={at >= 0} {...press(() => lib.toggleFav(c), () => ui.channelMenu(c))}><Logo c={c} class="mid" big /><b class="two">{c.name}</b>{at >= 0 && <i>{at + 1}</i>}</button> })}</div>
  </div>
}

const mouse: [string, string][] = [['Click', 'Opens it. In Live TV the first click plays a channel in the corner, the next one fills the window.'], ['Right-click', 'More for a channel, a movie or a list, such as adding a favourite.'], ['Wheel', 'Scrolls. While you watch, it changes the volume.'], ['Click the picture', 'Pauses, and plays again.'], ['Double-click it', 'Full screen, and back.']]
const keys: [string, string][] = [['Arrows, Enter', 'Move around and open, as on a TV. While you watch live TV, up and down change the channel.'], ['Esc', 'One step back.'], ['Space', 'Pauses, and plays again.'], ['F', 'Full screen, and back.'], ['M', 'Mutes.'], ['Page Up, Page Down', 'Next and previous channel.'], ['Numbers', 'Go straight to a channel.'], ['L', 'The channel you were on before.'], ['/', 'Search.']]
const touch: [string, string][] = [['Tap', 'Opens it. While you watch, a tap shows the controls.'], ['Hold', 'More for a channel, a movie or a list, such as adding a favourite.'], ['Turn the phone', 'The picture fills the screen on its side. Upright, the channels are under it.']]
const install: [string, string][] = [/iphone|ipad|macintosh/i.test(navigator.userAgent) ? ['iPhone and iPad', 'Tap Share, then Add to Home Screen.'] : ['Android', "Open the browser's menu, then Add to Home screen or Install app."]]
export function Help() {
  const parts = byTouch ? [['Touch', touch], ['Dial as an app', install]] as const : [['Mouse', mouse], ['Keyboard', keys]] as const
  return <div class="page help"><Head title={byTouch ? 'How to get around' : 'Mouse and keyboard'} /><div class="cols">{parts.map(([t, l]) => <section key={t}><h2>{t}</h2><dl>{l.map(([a, b]) => <div key={a}><dt>{a}</dt><dd>{b}</dd></div>)}</dl></section>)}</div><div class="btns"><Btn main icon="check" label="Got it" act={ui.back} /></div></div>
}
