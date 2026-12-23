// A private relay for Dial's web app, for providers that browsers can't reach: a plain http address, or a server that
// doesn't let other sites read its answers. It runs in your own free Cloudflare account and keeps nothing.
//
//   https://<worker>/<KEY>/http/provider.example:8080/player_api.php?...
//
// Only someone with the key can use it: without one, anybody could send their traffic through your account.

const KEEP = ['content-type', 'content-length', 'content-range', 'accept-ranges', 'last-modified', 'etag']
const open = { 'access-control-allow-origin': '*', 'access-control-allow-headers': '*', 'access-control-expose-headers': '*', 'access-control-max-age': '86400', 'cache-control': 'no-store' }
const refuse = (status, why) => new Response(why, { status, headers: { ...open, 'x-dial-relay': 'refused' } })

/** Compares without giving away, by how long it takes, how much of the key was right. */
async function same(a, b) {
  const [x, y] = await Promise.all([a, b].map(s => crypto.subtle.digest('SHA-256', new TextEncoder().encode(s)))); const p = new Uint8Array(x), q = new Uint8Array(y)
  let d = 0; for (let i = 0; i < p.length; i++) d |= p[i] ^ q[i]; return d === 0
}

export default {
  async fetch(request, env) {
    if (request.method === 'OPTIONS') return new Response(null, { status: 204, headers: open })
    if (request.method !== 'GET' && request.method !== 'HEAD') return refuse(405, 'Only reading is allowed.')
    const here = new URL(request.url); const [, key, scheme, host, ...rest] = here.pathname.split('/')
    if (!env.KEY || env.KEY.length < 16) return refuse(500, 'Set a KEY of at least 16 characters first.')
    if (!key || !await same(key, env.KEY)) return refuse(403, 'Wrong key.')
    if (!/^https?$/.test(scheme ?? '') || !host) return refuse(400, 'No address.')
    const headers = { 'user-agent': 'Dial/1.3 (relay)' }; const range = request.headers.get('range'); if (range) headers.range = range
    let answer; try { answer = await fetch(`${scheme}://${host}/${rest.join('/')}${here.search}`, { method: request.method, headers, redirect: 'follow' }) } catch { return new Response("The provider didn't answer.", { status: 502, headers: open }) }
    const out = new Headers(open); for (const k of KEEP) { const v = answer.headers.get(k); if (v) out.set(k, v) }
    const type = answer.headers.get('content-type') ?? ''
    if (request.method === 'GET' && answer.ok && (/mpegurl/i.test(type) || /\.m3u8$/i.test(here.pathname))) {
      // The addresses inside a playlist have to come through here too.
      const base = answer.url || `${scheme}://${host}/${rest.join('/')}`, through = u => { try { const to = new URL(u, base); return /^https?:$/.test(to.protocol) ? `${here.origin}/${key}/${to.href.replace('://', '/')}` : u } catch { return u } }
      const text = (await answer.text()).split(/\r?\n/).map(l => !l.trim() ? l : l[0] === '#' ? l.replace(/URI="([^"]+)"/g, (_, u) => `URI="${through(u)}"`) : through(l.trim())).join('\n')
      out.delete('content-length'); out.delete('content-range'); return new Response(text, { headers: out })
    }
    // Unpacked on the way in, so the length it was sent with no longer fits.
    if (answer.headers.get('content-encoding')) out.delete('content-length')
    return new Response(answer.body, { status: answer.status, headers: out })
  },
}
