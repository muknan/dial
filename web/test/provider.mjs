// An Xtream panel with invented content, in the naming style of a real one, for trying the web app without an account.
//   node test/provider.mjs [folder with live.ts and film.mp4]   → http://localhost:8098, name "mary", password "secret"
import { createServer } from 'node:http'
import { createReadStream, existsSync, readFileSync, statSync } from 'node:fs'
import { open } from 'node:fs/promises'
import { gzipSync } from 'node:zlib'

const HOUR = 3600_000
/** Cuts a clip into six-second pieces, each beginning with a whole picture and the tables that say what's inside. */
let cut = null
function pieces(file) {
  if (cut) return cut; const b = readFileSync(file), P = 188, starts = []; let pid = -1
  for (let i = 0; i + P <= b.length; i += P) { const id = (b[i + 1] & 31) << 8 | b[i + 2], unit = b[i + 1] & 64, extra = b[i + 3] & 32; if (unit && extra && b[i + 4] && b[i + 5] & 64) { let at = i + 5 + b[i + 4]; if (b[at] === 0 && b[at + 1] === 0 && b[at + 2] === 1 && (b[at + 3] & 0xf0) === 0xe0) { if (pid < 0) pid = id; if (id === pid) starts.push(i) } } }
  const tables = []; for (let i = 0; i < b.length && tables.length < 3; i += P) { const id = (b[i + 1] & 31) << 8 | b[i + 2]; if (id === 0 || id === 0x1000 || id === 0x11) tables.push(b.subarray(i, i + P)) }
  const every = 3; cut = []; for (let k = 0; k + every <= starts.length; k += every) cut.push(Buffer.concat([...tables, b.subarray(starts[k], starts[k + every] ?? b.length)])); cut.each = 6; return cut
}
export function provider({ clips = '', cors = true, pictures = false } = {}) {
  const liveCats = { 1: '|CA| ✪ LOCALS CH', 2: '|CA| ✪ SPORT', 3: '|CA| ✪ BELL TSN', 4: '|CA| ✪ ENGLISH CH', 5: '|CA| ✪ CANADA SD', 6: '|CA| ✪ SPORTSNET PPV', 7: '|US| ✪ SPORTS', 8: '|US| ✪ NEWS', 9: '|US| ✪ ENTERTAINMENT', 10: '|UK| ✪ UK ᵁᴴᴰ/ᴴᴰ', 11: '|FR| ✪ TNT HD', 12: 'XXX | ✪ FOR ADULTS 2023', 14: '|US| ✪ BOX OFFICE 24/7' }
  const vodCats = { 101: '|EN| ✪ New Releases', 102: '|EN| ✪ ACTION', 103: '|EN| ✪ COMEDY', 105: '|EN| ✪ KIDS', 104: '✪ ORIGINAL NETFLIX 4K  MULTI', 107: '|FR| ✪ ACTION', 108: '|EN| ✪ CHRISTMAS' }, showCats = { 201: '|EN| ✪ SERIES', 202: '|EN| ✪ NETFLIX', 203: '|EN| ✪ COMEDY' }
  const channels = []; let id = 1000; const add = (cat, epg, days, ...names) => { for (const name of names) channels.push({ id: ++id, name, cat, epg, days }) }
  add(1, 'cbht.ca', 3, 'CA| CBC HALIFAX HD', 'CA| CBC HALIFAX FHD'); add(5, 'cbht.ca', 0, 'CA| CBC HALIFAX SD'); add(1, 'cjch.ca', 0, 'CA| CTV ATLANTIC ᶠᴴᴰ'); add(1, 'cihf.ca', 0, 'CA| GLOBAL MARITIMES HD'); add(1, 'ctv2a.ca', 0, 'CA| CTV TWO ATLANTIC HD'); add(1, 'ctvt.ca', 0, 'CA| CTV TORONTO FHD'); add(1, 'cbcv.ca', 0, 'CA| CBC VANCOUVER HD')
  for (let n = 1; n < 6; n++) { add(3, `tsn${n}.ca`, 2, `CA| TSN ${n} ᶠᴴᴰ`); add(2, `tsn${n}.ca`, 0, `CA: TSN${n} HD`); add(5, `tsn${n}.ca`, 0, `|CA| TSN ${n} SD`) }
  for (const s of ['ONTARIO', 'EAST', 'WEST', 'PACIFIC', 'ONE', '360']) { add(2, `sn${s.toLowerCase()}.ca`, 0, `CA| SPORTSNET ${s} FHD`); add(5, `sn${s.toLowerCase()}.ca`, 0, `CA| SN ${s} SD`) }
  for (const [e, n] of Object.entries({ showcase: 'SHOWCASE FHD', hgtv: 'HGTV CANADA HD', w: 'W NETWORK HD', cbcnn: 'CBC NEWS NETWORK FHD', ctvnews: 'CTV NEWS CHANNEL HD', cp24: 'CP24 HD', twn: 'THE WEATHER NETWORK HD', tree: 'TREEHOUSE HD', ytv: 'YTV HD', disc: 'DISCOVERY CHANNEL HD', hist: 'HISTORY HD', crave1: 'CRAVE 1 HD', much: 'MUCH MUSIC HD', food: 'FOOD NETWORK HD' })) add(4, `${e}.ca`, 0, `CA| ${n}`)
  add(4, '', 0, 'CA| SLICE HD', 'CA| BRAVO HD', 'CA| TLC HD', 'CA| A&E HD', 'CA| AMC HD', 'CA| FX HD')
  add(6, '', 0, 'CA| NHL PPV 01: Canadiens vs Bruins', 'CA| NHL PPV 02: Senators vs Maple Leafs @ 11:58 PM ET', 'CA| NHL PPV 04:')
  add(7, 'espn.us', 0, 'US| ESPN FHD', 'US| ESPN HD'); add(7, 'nfln.us', 0, 'US| NFL NETWORK HD'); add(8, 'cnn.us', 0, 'US| CNN FHD', 'US| CNN HD'); add(9, '', 0, 'US| HBO EAST HD', 'US| HBO WEST HD'); add(14, '', 0, 'US| FRIENDS 24/7'); add(10, 'bbc1.uk', 0, 'UK| BBC ONE FHD'); add(11, '', 0, 'FR| TF1 HD', 'FR| M6 HD'); add(12, '', 0, 'XXX | CHANNEL 1')
  for (let n = 1; n <= 400; n++) add(9, '', 0, `US| REGIONAL ${n} HD`)
  const movies = [['EN - Harbour Lights (2026)', [101, 102]], ['EN - Harbour Lights (2026) 4K', [104]], ['EN - The Long Tide (2025)', [102]], ['EN - Paper Lanterns (2025)', [103]], ['EN - Snow on Main Street (2023)', [108]], ['EN - Little Fox Big Moon (2025)', [105]], ['EN - The Quiet Orchard (2026) CAM', [101]], ['EN - Copper Sky (2025)', [101, 102]], ['EN - The Salt Road and Other Very Long Journeys Home (2025)', [101]], ['FR - Le Film (2020)', [107]], ['EN - Unité 9 (2019)', [102]], ...[...Array(160).keys()].map(i => [`EN - Northern Story ${i + 1} (${1990 + i % 35})`, [i % 2 ? 103 : 102]])]
  const shows = [['EN - Lobster Season (2024)', [201, 202]], ['EN - The Antigonish Files (2025)', [201]], ['EN - Two Doors Down (2023)', [203]], ...[...Array(20).keys()].map(i => [`EN - Series Number ${i + 1} (2020)`, [201]])]
  const pic = (w, h, n) => pictures ? `http://localhost:${server.address().port}/pic/${w}x${h}/${n}.svg` : ''
  const cats = m => Object.entries(m).map(([k, v]) => ({ category_id: k, category_name: v, parent_id: 0 })), state = { asked: [], dead: new Set(), user: 'mary', pass: 'secret', emptyLive: false, limit: 0, linger: 0, open: 0, refused: 0, odd: new Set(), shut: false, formats: ['m3u8', 'ts'], visits: 0 }
  const guide = () => {
    const base = Date.now() - Date.now() % HOUR, stamp = t => new Date(t).toISOString().replace(/[-:T]|\.\d+Z/g, '') + ' +0000', names = ['The Evening Report', 'Harbour Kitchen', 'Great Canadian Barns', 'Late Movie: The Long Tide', 'Coastal Weather &amp; Marine Forecast'], games = { 'tsn1.ca': 'NHL Hockey: Canadiens at Bruins', 'tsn4.ca': 'NBA Basketball: Raptors vs Celtics', 'sneast.ca': 'NHL Hockey: Senators at Maple Leafs', 'espn.us': 'College Football: Bowl Game' }
    let out = '<?xml version="1.0" encoding="utf-8"?><tv>'
    ;[...new Set(channels.map(c => c.epg).filter(Boolean))].forEach((e, i) => { for (let h = -30; h <= 60; h++) { const game = h === 0 && games[e]; if (games[e] && (h === 1 || h === 2)) continue; const s = base + h * HOUR; out += `<programme start="${stamp(s)}" stop="${stamp(s + (game ? 3 : 1) * HOUR)}" channel="${e.toUpperCase()}"><title lang="en">${game || names[(h + i + 300) % 5]}</title><desc lang="en"><![CDATA[What happens next, told plainly and with a few surprises along the way.]]></desc></programme>` } })
    return gzipSync(out + '</tv>')
  }
  const b64 = s => Buffer.from(s).toString('base64')
  const answer = (action, q) => ({
    '': () => ({ user_info: { username: 'mary', auth: 1, status: 'Active', exp_date: '1830000000', max_connections: '1', allowed_output_formats: state.formats }, server_info: { timezone: 'Europe/London', timestamp_now: Math.floor(Date.now() / 1000), time_now: new Date().toISOString().slice(0, 19).replace('T', ' ') } }),
    get_live_categories: () => cats(liveCats), get_live_streams: () => state.emptyLive ? [] : channels.map((c, i) => ({ num: i + 1, name: state.rename ? c.name.replace(...state.rename) : c.name, stream_id: i % 3 ? c.id : `${c.id}`, stream_icon: null, epg_channel_id: c.epg || null, category_id: `${c.cat}`, tv_archive: c.days ? 1 : 0, tv_archive_duration: `${c.days}` })),
    get_vod_categories: () => cats(vodCats), get_vod_streams: () => movies.map(([name, c], i) => ({ name, stream_id: 5000 + i, stream_icon: pic(300, 450, i), rating: `${6 + i % 4}.${i % 10}`, added: `${1790000000 - i * 1000}`, category_id: `${c[0]}`, category_ids: c, container_extension: name.includes('Paper') || state.mkv ? 'mkv' : 'mp4' })),
    get_series_categories: () => cats(showCats), get_series: () => shows.map(([name, c], i) => ({ name, series_id: 7000 + i, cover: pic(300, 450, 200 + i), plot: 'Three generations of one family keep a wharf, a secret and a very old boat afloat.', cast: 'Invented Person, Someone Else', genre: 'Drama', releaseDate: '2024-01-01', rating: '8.1', last_modified: `${1790000000 - i * 1000}`, backdrop_path: [pic(1280, 720, i)], category_id: `${c[0]}`, category_ids: c })),
    get_series_info: () => ({ info: { plot: 'Three generations of one family keep a wharf, a secret and a very old boat afloat.', genre: 'Drama', rating: '8.1', backdrop_path: [pic(1280, 720, 0)] }, episodes: Object.fromEntries([1, 2].map(s => [s, ['Setting Day', 'Cold Snap', 'The Wharf Meeting', 'Fog', 'Hauling Back', 'Bait Money', 'Storm Watch', 'Landing Day'].map((t, i) => ({ id: `${9000 + s * 100 + i + 1}`, episode_num: i + 1, title: `Lobster Season - S0${s}E0${i + 1} - ${t}`, container_extension: 'mp4', season: s, info: { duration_secs: 2640, plot: 'The boats go out before dawn and not everyone agrees on where to set.', movie_image: pic(640, 360, i) } }))])) }),
    get_vod_info: () => ({ info: { plot: "A ferry captain finds a light on the water that shouldn't be there, and follows it further than the charts go.", cast: 'Invented Person, Someone Else, Another Name', genre: 'Drama, Mystery', backdrop_path: [pic(1280, 720, 9)], duration_secs: 6840, rating: '7.8', releasedate: '2026-03-01', youtube_trailer: 'abcdefghijk' } }),
    get_short_epg: () => { const s = Math.floor((Date.now() - Date.now() % HOUR) / 1000); return { epg_listings: [0, 1, 2, 3].map(i => ({ title: b64(`Short guide show ${i + 1}`), description: b64(`From the short guide for ${q.get('stream_id')}`), start_timestamp: `${s + i * 3600}`, stop_timestamp: `${s + (i + 1) * 3600}` })) } },
  })[action]?.()
  const server = createServer(async (req, res) => {
    const u = new URL(req.url, 'http://x'), p = u.pathname.split('/').slice(1), q = u.searchParams, end = (code, body = '', type = 'text/plain') => { res.writeHead(code, { 'content-type': type }); res.end(body) }
    if (cors) { res.setHeader('access-control-allow-origin', '*'); res.setHeader('access-control-allow-headers', '*'); res.setHeader('access-control-expose-headers', '*') }
    if (req.method === 'OPTIONS') return end(204)
    if (p[0] === 'pic') { const n = parseInt(p[2]) * 47 % 360, [w, h] = p[1].split('x'); return end(200, `<svg xmlns="http://www.w3.org/2000/svg" width="${w}" height="${h}"><defs><linearGradient id="g" x2="1" y2="1"><stop stop-color="hsl(${n} 45% 42%)"/><stop offset="1" stop-color="hsl(${n + 50} 50% 16%)"/></linearGradient></defs><rect width="100%" height="100%" fill="url(#g)"/><circle cx="70%" cy="34%" r="16%" fill="hsl(${n + 30} 60% 66%)" opacity=".55"/></svg>`, 'image/svg+xml') }
    if (p[0] === 'hls') { const all = pieces(`${clips}/live.ts`); state.asked.push(u.pathname); return end(200, all[parseInt(p[2]) % all.length], 'video/mp2t') }
    if (['live', 'movie', 'series', 'timeshift'].includes(p[0])) {
      if (state.shut) res.removeHeader('access-control-allow-origin')
      state.asked.push(u.pathname.replace(/\/mary\/secret/, '')); const n = parseInt(p.at(-1)), file = `${clips}/${p[0] !== 'live' && p[0] !== 'timeshift' ? p.at(-1).endsWith('.mkv') ? 'film.mkv' : 'film.mp4' : state.odd.has(n) ? 'odd.ts' : 'live.ts'}`
      if (p[1] !== state.user || p[2] !== state.pass) return end(403); if (state.dead.has(n) || !existsSync(file)) return end(404)
      if (p.at(-1).endsWith('.m3u8')) {
        // As the real ones do it: a rolling list of short pieces, behind a redirect to an address that's good for this visit.
        if (!q.has('token')) { res.writeHead(302, { location: `${u.pathname}?token=t${++state.visits}` }); return res.end() }
        const live = p[0] === 'live', all = pieces(file), now = Math.floor(Date.now() / 1000 / all.each), first = live ? now - 4 : 0, list = [...Array(live ? 4 : all.length).keys()].map(i => first + i)
        return end(200, `#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:${all.each}\n#EXT-X-MEDIA-SEQUENCE:${first}\n${list.map(k => `${k % all.length ? '' : '#EXT-X-DISCONTINUITY\n'}#EXTINF:${all.each}.0,\n/hls/${n}/${k}.ts\n`).join('')}${live ? '' : '#EXT-X-ENDLIST\n'}`, 'application/vnd.apple.mpegurl')
      }
      const size = statSync(file).size, r = /bytes=(\d+)-(\d*)/.exec(req.headers.range ?? '')
      if (p[0] === 'movie' || p[0] === 'series') { (state.ranges ??= []).push(`${((Date.now() - (state.t0 ??= Date.now())) / 1000).toFixed(1)}s ${req.headers.range ?? 'all'}${state.limit && state.open >= state.limit ? ' refused' : ''}`); if (state.closedFilms) { res.removeHeader('access-control-allow-origin'); return end(403) } if (state.limit) { if (state.open >= state.limit) { state.refused++; return end(403) } state.open++; res.on('close', () => setTimeout(() => { state.open-- }, state.linger)) } const a = r ? +r[1] : 0, b = r?.[2] ? +r[2] : size - 1; res.writeHead(r ? 206 : 200, { 'content-type': file.endsWith('mkv') ? 'video/x-matroska' : 'video/mp4', 'accept-ranges': 'bytes', 'content-length': b - a + 1, ...r ? { 'content-range': `bytes ${a}-${b}/${size}` } : {} }); return createReadStream(file, { start: a, end: b }).pipe(res) }
      // Like the real ones: over the plan's limit is refused, and a stream still counts for a moment after it's closed.
      if (state.limit) { if (state.open >= state.limit) { state.refused++; return end(403) } state.open++; res.on('close', () => setTimeout(() => { state.open-- }, state.linger)) }
      // Live comes at about the speed it plays, after a few seconds' worth at once.
      res.writeHead(200, { 'content-type': 'video/mp2t' }); const f = await open(file), step = Math.ceil(size / 120 / 4 / 188) * 188; let at = 0, going = true; const send = async (much) => { const b = Buffer.alloc(much), { bytesRead } = await f.read(b, 0, much, at); at += bytesRead; if (bytesRead) res.write(b.subarray(0, bytesRead)); else { res.end(); going = false } }
      await send(step * 20); const t = setInterval(() => { if (going) send(step) }, 230); res.on('close', () => { clearInterval(t); going = false; f.close().catch(() => {}) }); return
    }
    const action = p[0] === 'xmltv.php' ? 'xmltv' : p[0] === 'player_api.php' ? q.get('action') ?? '' : null; if (action === null) return end(404); state.asked.push(action || 'account')
    if (q.get('username') !== state.user || q.get('password') !== state.pass) return end(200, JSON.stringify({ user_info: { auth: 0 } }), 'application/json')
    if (action === 'xmltv') return end(200, guide(), 'application/xml'); const a = answer(action, q); return a ? end(200, JSON.stringify(a), 'application/json') : end(404)
  })
  return { state, server, start: (port = 0) => new Promise(ok => server.listen(port, '127.0.0.1', () => ok(`http://localhost:${server.address().port}`))), stop: () => { server.closeAllConnections(); server.close() } }
}
if (process.argv[1]?.replaceAll('\\', '/').endsWith('test/provider.mjs')) console.log(await provider({ clips: process.argv[2], pictures: true }).start(8098))
