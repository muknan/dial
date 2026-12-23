// Do the browser's rules make the same thing of a list as the TV app's? Give it the file SameRulesTest wrote.
import { readFileSync } from 'node:fs'
process.env.TZ = 'America/Halifax'
const r = await import('../rules/rules.mjs')
const t = JSON.parse(readFileSync(process.argv[2], 'utf8'))
r.logos(readFileSync(new URL('../../shared/assets/logos.txt', import.meta.url), 'utf8'))
let bad = 0
function same(what, mine, theirs) {
  if (mine.length !== theirs.length) { bad++; console.log(`${what}: ${mine.length} here, ${theirs.length} on the TV`) }
  theirs.forEach((x, i) => { const a = JSON.stringify(mine[i]), b = JSON.stringify(x); if (a !== b && ++bad < 20) console.log(`${what} ${i}\n  here   ${a}\n  on TV  ${b}`) })
  console.log(`${what}: ${theirs.length} compared`)
}
const rows = t.rows.map(([id, name, cat, num, logo]) => ({ id, name, cat, num, logo, epg: '', days: 0 }))
const list = r.channels(rows, t.cats, t.places, 'ATLANTIC', true, t.at)
same('channels', list.map(c => [c.key, c.name, c.place, c.topic, c.logo, c.number, c.slot, c.near, c.starts, c.sources.map(s => `${s.id}:${s.h}:${s.fps}`).join(',')]), t.channels)
same('packs', r.packs(list, t.places).map(p => [p.id, p.name, p.keys.join(',')]), t.packs)
same('titles', t.titles.map(([n, k]) => { const p = r.readName(n, k); return [n, k, p.place ?? null, p.name, p.key, p.year, p.h] }), t.titles)
same('on now', t.on.map(([s]) => { const p = r.readTitle(s); return [s, p.name, p.year, r.named(s), r.saysFilm(s)] }), t.on)
console.log(bad ? `${bad} differences` : 'The same everywhere.')
process.exit(bad ? 1 : 0)
