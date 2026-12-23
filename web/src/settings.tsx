import { Head, usePlace } from './parts'
import * as lib from './library'
import * as net from './net'
import * as play from './play'
import { prefs } from './prefs'
import * as ui from './ui'
import { placeName, qualityName, regions } from '../rules/rules.mjs'
import { byTouch, clock, count, date, day, facts, more } from './words'

declare const VERSION: string
interface Setting { label: string; value?: string; about?: string; section?: string; act: () => void }
const onOff = (b: boolean) => b ? 'On' : 'Off'
const choose = <T,>(title: string, say: string, options: [T, string][], now: T, set: (v: T) => void) => ui.ask({ title, say, choices: options.map(([v, label]) => ({ label, chosen: v === now, act: () => set(v) })) })

function adult() {
  const p = prefs, set = (on: boolean) => { p.adult.value = on; ui.ask(null); ui.say(on ? 'Adult channels will show after the lists refresh.' : 'Adult channels are hidden.'); lib.refreshSoon() }
  if (p.adult.value) return set(false)
  if (p.pin.value) return ui.ask({ title: 'Enter your PIN', say: 'To show adult channels.', choices: [], pin: t => { if (t !== p.pin.value) return "That's not the PIN."; set(true); return null } })
  ui.ask({ title: 'Choose a PIN', say: "You'll need these four digits to show adult channels.", choices: [], pin: typed => { ui.ask({ title: 'Type it again', say: "To make sure it's the one you meant.", choices: [], pin: again => { if (again !== typed) return "That didn't match. Try again."; p.pin.value = typed; set(true); return null } }); return null } })
}
const shift = (m: number) => { const h = m / 60; return `${h > 0 ? '+' : ''}${h} ${Math.abs(h) === 1 ? 'hour' : 'hours'}` }

export function Settings() {
  const p = prefs, ref = usePlace<HTMLDivElement>('SETTINGS'), now = lib.now.value, s = lib.sync.value, hidden = lib.hidden.value, follows = lib.follows.value, region = regions().find(r => r.id === p.region.value)
  const all: Setting[] = [
    { label: 'Countries', value: p.places.value.map(placeName).join(', '), about: 'Only these show up, in this order.', section: 'Channels', act: () => ui.open({ is: 'countries' }) },
    { label: 'Pick your channels', value: facts(lib.chosen.value.length > 0 && count(lib.chosen.value.length, 'list'), lib.favs.value.length > 0 && count(lib.favs.value.length, 'favourite')) || 'None yet', about: 'Ready-made lists such as Sports and Movies, and your favourites.', act: () => ui.open({ is: 'pick' }) },
    { label: 'Your part of Canada', value: region?.name ?? 'Not set', about: 'Puts your local stations and regional sports first.', act: () => choose('Your part of Canada', 'Local stations and regional sports feeds from here come first.', [...regions().map(r => [r.id, r.name] as [string, string]), ['', 'Not set']], p.region.value, v => { p.region.value = v; lib.refreshSoon() }) },
    { label: 'Hidden channels', value: hidden.length ? count(hidden.length, 'channel') : 'None', about: 'Pick one to bring it back.', act: () => hidden.length ? ui.ask({ title: 'Hidden channels', say: 'Pick one to bring it back.', choices: [{ label: 'Bring all back', act: () => { lib.unhideAll(); ui.say('All channels are back.') } }, ...hidden.map(k => lib.byKey.value.get(k)).filter(c => !!c).map(c => ({ label: c.name, detail: placeName(c.place), act: () => { lib.hide(c.key, false); ui.say(`${c.name} is back.`) } }))] }) : ui.say(`No channels are hidden. ${more('a channel')} to hide it.`) },
    { label: 'Following', value: follows.join(', ') || 'Nothing yet', about: 'Teams and shows with their own row on Home.', act: () => follows.length ? ui.ask({ title: 'Following', say: 'Pick one to stop following it. Add more from Search.', choices: follows.map(w => ({ label: w, act: () => { lib.follow(w, false); ui.say(`${w} is no longer on Home.`) } })) }) : ui.go('SEARCH') },
    { label: 'Best quality to use', value: p.maxHeight.value ? qualityName(p.maxHeight.value) : 'Best available', about: 'Choose a lower one if your internet is slow.', section: 'Picture and sound', act: () => choose('Best quality to use', 'Choose a lower one if channels stop to load.', [[0, 'Best available'], [1080, 'Full HD'], [720, 'HD'], [480, 'SD']], p.maxHeight.value, v => { p.maxHeight.value = v }) },
    ...matchMedia('(min-width: 1080px)').matches ? [{ label: 'Corner preview', value: onOff(p.preview.value), about: 'The first click on a channel plays it in the corner.', act: () => { p.preview.value = !p.preview.value; if (!p.preview.value && !play.full.value) play.stop() } }, ...p.preview.value ? [{ label: 'Preview sound', value: onOff(p.previewSound.value), act: () => { p.previewSound.value = !p.previewSound.value } }] : []] : [],
    { label: 'Captions', value: onOff(p.captions.value), about: 'Turned on whenever a channel or movie has them.', act: () => { p.captions.value = !p.captions.value } },
    { label: 'Play the next episode', value: onOff(p.autoNext.value), act: () => { p.autoNext.value = !p.autoNext.value } },
    { label: 'Larger text', value: onOff(p.large.value), about: 'Makes everything on screen a little bigger.', section: 'Screen and help', act: () => { p.large.value = !p.large.value } },
    { label: byTouch ? 'How to get around' : 'Mouse and keyboard', about: byTouch ? 'Taps worth knowing, and Dial on your home screen.' : 'Shortcuts worth knowing.', act: () => ui.open({ is: 'help' }) },
    { label: "Pictures for what's on", value: onOff(p.webPictures.value), about: 'Looks up the name of a show on TVmaze, a free TV database, when your provider has no picture for it.', act: () => { p.webPictures.value = !p.webPictures.value } },
    { label: 'When Dial opens', value: p.startLive.value ? 'Live TV' : 'Home', section: 'Guide and start', act: () => { p.startLive.value = !p.startLive.value } },
    { label: 'Guide times', value: p.guideShift.value ? shift(p.guideShift.value) : 'As sent by your provider', about: `Fix a guide that runs early or late. This device's own time is ${clock(now)}.`, act: () => choose('Guide times', 'If a 7:00 show is listed at 6:00, choose +1 hour.', [...Array(17).keys()].map(i => (i - 8) * 60).map(m => [m, m ? shift(m) : 'As sent by your provider'] as [number, string]), p.guideShift.value, v => { lib.shiftGuide(v) }) },
    { label: 'Clear watch history', about: 'Recently watched and Continue watching.', section: 'Privacy', act: () => ui.ask({ title: 'Clear watch history?', say: 'Recently watched and Continue watching will be emptied. Favourites stay.', choices: [{ label: 'Cancel', act: () => {} }, { label: 'Clear', danger: true, act: () => { lib.clearHistory(); ui.say('Watch history is cleared.') } }] }) },
    { label: 'Adult channels', value: p.adult.value ? 'Shown' : 'Hidden', about: 'Needs a PIN to turn on.', act: adult },
    { label: s || 'Refresh lists now', value: p.syncedAt.value ? `Last done ${((d: string) => d === 'Today' || d === 'Yesterday' ? d.toLowerCase() : d)(day(p.syncedAt.value, now))} at ${clock(p.syncedAt.value)}` : '', about: 'Happens by itself twice a day while Dial is open.', section: 'Your service', act: () => { if (!s) lib.refresh().then(() => ui.say('Everything is up to date.'), (e: net.ProviderError) => ui.say(e.say)) } },
    { label: 'Subscription', value: p.expires.value ? `Until ${date(p.expires.value)}` : 'No end date', about: p.connections.value ? `${count(p.connections.value, 'stream')} at a time.` : '', act: () => ui.say(p.expires.value ? `Your provider says it runs until ${date(p.expires.value)}.` : "Your provider didn't give an end date.") },
    { label: 'Relay', value: lib.relay.value ? 'On' : 'Off', about: "For providers that browsers can't reach by themselves.", act: () => ui.ask({ title: 'Relay', say: RELAY, choices: [], relay: true }) },
    { label: 'Sign out', about: 'Removes the sign-in, favourites and history from this browser.', act: () => ui.ask({ title: 'Sign out?', say: "The sign-in, favourites, history and lists are removed from this browser. This can't be undone.", choices: [{ label: 'Cancel', act: () => {} }, { label: 'Sign out', danger: true, act: () => { play.stop(); lib.signOut().then(() => { ui.places.clear(); ui.query.value = ''; ui.go('HOME') }) } }] }) },
    { label: `Dial ${VERSION}`, about: 'Plays the service you already have. It has no channels of its own.', act: () => ui.say(`You're on version ${VERSION}.`) },
  ]
  return <div class="page settings" ref={ref}><Head title="Settings" />
    <div class="list">{all.map(x => <>{x.section && <h3 key={x.section}>{x.section}</h3>}<button type="button" key={x.label} onClick={x.act}><span class="grow"><b>{x.label}</b>{x.about && <span class="soft">{x.about}</span>}</span>{x.value && <span class="value">{x.value}</span>}</button></>)}</div>
  </div>
}
export const RELAY = "A small program in your own free Cloudflare account that passes your provider's lists and video to this browser. Only you have its address. Leave the box empty to stop using it."
export const RELAY_HELP = 'https://github.com/muknan/dial/tree/main/web/relay'
