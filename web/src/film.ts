// Opens a film file by itself instead of handing its address to the browser. Browsers refuse many .mkv files, play others
// without their Dolby sound, and never say why a file wouldn't open. The picture is passed on untouched, a piece at a time.
import { ALL_FORMATS, AppendOnlyStreamTarget, AudioSampleSink, AudioSampleSource, canEncodeAudio, CustomSource, EncodedAudioPacketSource, EncodedPacketSink, EncodedVideoPacketSource, Input, Mp4OutputFormat, Output, type AudioSample, type EncodedPacket, type InputAudioTrack } from 'mediabunny'
import { FarFile, type FileTrouble } from './file'

export interface FilmTrouble extends FileTrouble { decoder?: boolean }
export interface Sound { id: string; name: string; language: string; on: boolean }
interface Told { fail(why: FilmTrouble): void; ready(): void; silent(format: string): void }

const AHEAD = 30, BEHIND = 30
const wait = (ms: number) => new Promise<void>(done => { setTimeout(done, ms) })
const Media: typeof MediaSource | undefined = (window as any).ManagedMediaSource ?? window.MediaSource
const takes = (...codecs: string[]) => !!Media?.isTypeSupported(`video/mp4; codecs="${codecs.join(',')}"`)
export const canOpenFilms = !!Media && 'WritableStream' in window
const names: Record<string, string> = { ac3: 'Dolby Digital', eac3: 'Dolby Digital Plus', dts: 'DTS', truehd: 'Dolby TrueHD', aac: 'AAC', mp3: 'MP3', opus: 'Opus', flac: 'FLAC' }

/** How one sound track can be played here: as it is, turned into something the browser knows, or not at all. */
async function way(t: InputAudioTrack, picture: string): Promise<'' | 'as is' | 'opus' | 'aac'> {
  const codec = await t.getCodec(), text = await t.getCodecParameterString().catch(() => null)
  if (codec && text && codec !== 'ac3' && codec !== 'eac3' && takes(picture, text)) return 'as is'
  if (codec === 'ac3' || codec === 'eac3') {
    // The worker is one of Dial's own files: the page's rules don't allow code from anywhere else.
    (globalThis as any)[Symbol.for('@mediabunny/ac3:workerUrl')] ??= new URL('parts/dolby.js', document.baseURI).href
    const { registerAc3Decoder } = await import('@mediabunny/ac3'); registerAc3Decoder()
  }
  if (!await t.canDecode()) return ''
  for (const [to, code] of [['opus', 'opus'], ['aac', 'mp4a.40.2']] as const) if (takes(picture, code) && await canEncodeAudio(to, { numberOfChannels: 2, sampleRate: 48_000, bitrate: 192_000 })) return to
  return ''
}

export class Film {
  sounds: Sound[] = []; format = { video: '', audio: '' }
  private input: Input; private media = new Media!(); private buffer: SourceBuffer | null = null; private type = ''
  private turn = 0; private gone = false; private file: FarFile; private from = 0; private fed = 0
  private tracks: InputAudioTrack[] = []; private ways: string[] = []; private sound = -1; private picture = ''
  private packets!: EncodedPacketSink; private seekLater = 0

  constructor(private video: HTMLVideoElement, url: string, startAt: number, private tell: Told) {
    this.file = new FarFile(url)
    this.input = new Input({ formats: ALL_FORMATS, source: new CustomSource({ getSize: this.file.length, read: this.file.read, prefetchProfile: 'none', maxCacheSize: 16 << 20 }) })
    video.addEventListener('seeking', this.sought)
    if ((window as any).ManagedMediaSource) video.disableRemotePlayback = true
    const at = URL.createObjectURL(this.media)
    this.media.addEventListener('sourceopen', () => { URL.revokeObjectURL(at); this.open(startAt).catch(e => this.failed(e)) }, { once: true }); video.src = at
  }

  private failed(e: unknown) {
    if (this.gone) return
    const why = Object.keys(this.file.why).length ? this.file.why : { decoder: true }
    if (!(e instanceof DOMException && e.name === 'AbortError')) console.warn('Dial: this file stopped', (e as Error)?.name, why)
    this.close(); this.tell.fail(why)
  }

  private async open(startAt: number) {
    const v = await this.input.getPrimaryVideoTrack(); if (this.gone) return
    const picture = await v?.getCodecParameterString(); if (!v || !picture || !takes(picture)) throw new Error('No picture this browser can show')
    this.picture = picture; this.format.video = picture; this.packets = new EncodedPacketSink(v)
    this.tracks = await this.input.getAudioTracks()
    for (const t of this.tracks) this.ways.push(await way(t, picture).catch(() => ''))
    const speaks = await Promise.all(this.tracks.map(t => t.getLanguageCode().catch(() => 'und'))), called = await Promise.all(this.tracks.map(t => t.getName().catch(() => null)))
    const length = await this.input.getDurationFromMetadata().catch(() => null) || await this.input.computeDuration(); if (this.gone) return
    const good = this.ways.map((w, n) => w ? n : -1).filter(n => n >= 0); this.sound = good.find(n => /^en/.test(speaks[n])) ?? good[0] ?? -1
    this.sounds = good.map(n => ({ id: String(n), name: called[n] ?? '', language: speaks[n], on: n === this.sound }))
    this.media.duration = length
    const start = startAt < length - 5 ? startAt : 0; if (start) this.video.currentTime = start
    if (this.sound < 0 && this.tracks.length) this.tell.silent(names[String(await this.tracks[0].getCodec())] ?? '')
    this.tell.ready(); await this.feed(start)
  }

  choose(id: string) {
    if (Number(id) === this.sound || !this.ways[Number(id)]) return
    this.sound = Number(id); this.sounds.forEach(s => { s.on = s.id === id }); this.feed(this.video.currentTime).catch(e => this.failed(e))
  }

  private sought = () => {
    const t = this.video.currentTime
    if (!this.buffer || t >= this.from && t <= this.fed + 4) return
    clearTimeout(this.seekLater); this.seekLater = window.setTimeout(() => { if (!this.gone) this.feed(this.video.currentTime).catch(e => this.failed(e)) }, 120)
  }

  /** Reads from the picture just before [at] and keeps about half a minute ready, until the end or until another place is wanted. */
  private async feed(at: number) {
    const me = ++this.turn, on = () => !this.gone && me === this.turn
    this.from = at; this.fed = at
    const key = await this.packets.getKeyPacket(at, { verifyKeyPackets: true }) ?? await this.packets.getFirstKeyPacket(); if (!on()) return
    if (!key) throw new Error('Nothing to show'); this.from = Math.min(at, Math.max(0, key.timestamp))
    const track = this.tracks[this.sound], how = this.ways[this.sound] ?? ''
    const code = !track ? '' : how === 'as is' ? (await track.getCodecParameterString())! : how === 'opus' ? 'opus' : 'mp4a.40.2'
    await this.empty(`video/mp4; codecs="${[this.picture, code].filter(Boolean).join(',')}"`); if (!on()) return
    this.format.audio = track ? names[String(await track.getCodec())] ?? '' : ''

    const out = new Output({ format: new Mp4OutputFormat({ fastStart: 'fragmented', minimumFragmentDuration: .5 }), target: new AppendOnlyStreamTarget(new WritableStream<Uint8Array>({ write: async b => { if (on()) await this.append(b, on) } })) })
    try {
      const v = (await this.input.getPrimaryVideoTrack())!, pictures = new EncodedVideoPacketSource((await v.getCodec())!), about = { decoderConfig: (await v.getDecoderConfig()) ?? undefined }
      out.addVideoTrack(pictures, { rotation: await v.getRotation() })
      const same = track && how === 'as is' ? new EncodedAudioPacketSource((await track.getCodec())!) : null, turned = track && !same ? new AudioSampleSource({ codec: how as 'opus' | 'aac', bitrate: 192_000, transform: { numberOfChannels: 2, sampleRate: 48_000 } }) : null
      if (same) out.addAudioTrack(same); if (turned) out.addAudioTrack(turned)
      await out.start()
      const sink = same && new EncodedPacketSink(track), heard = same && { decoderConfig: (await track.getDecoderConfig()) ?? undefined }
      let p: EncodedPacket | null = key, s: EncodedPacket | null = sink ? await sink.getPacket(this.from) ?? await sink.getFirstPacket() : null
      const samples = turned ? new AudioSampleSink(track).samples(this.from) : null; let a: AudioSample | null = samples ? (await samples.next()).value ?? null : null
      try {
        while (on() && (p || s || a)) {
          const sounds = s?.timestamp ?? a?.timestamp ?? Infinity
          if (p && p.timestamp <= sounds) { await pictures.add(p, about); this.fed = Math.max(this.fed, p.timestamp); p = await this.packets.getNextPacket(p) }
          else if (s) { if (s.timestamp >= 0) await same!.add(s, heard!); if (!p) this.fed = Math.max(this.fed, s.timestamp); s = await sink!.getNextPacket(s) }
          else if (a) { if (a.timestamp >= 0) await turned!.add(a); a.close(); a = null; a = (await samples!.next()).value ?? null }
          while (on() && this.fed > Math.max(this.video.currentTime, at) + AHEAD) await wait(200)
        }
      } finally { a?.close(); samples?.return().catch(() => {}) }
      if (!on()) { out.cancel().catch(() => {}); return }
      await out.finalize(); await this.quiet(); if (on() && this.media.readyState === 'open') this.media.endOfStream()
    } catch (e) { out.cancel().catch(() => {}); if (on()) throw e }
  }

  // ---- Handing it to the browser ----

  private quiet() { const b = this.buffer; return !b?.updating ? Promise.resolve() : new Promise<void>(done => { b.addEventListener('updateend', () => done(), { once: true }) }) }
  private async empty(type: string) {
    await this.quiet(); if (this.gone) return
    if (!this.buffer) { this.buffer = this.media.addSourceBuffer(type); this.type = type; return }
    if (this.media.readyState === 'open') this.buffer.abort()
    if (this.buffer.buffered.length) { this.buffer.remove(0, Infinity); await this.quiet(); if (this.gone) return }
    if (type !== this.type) { this.buffer.changeType(type); this.type = type }
  }
  private async append(b: Uint8Array, on: () => boolean) {
    for (;;) {
      await this.quiet(); if (!on() || !this.buffer) return
      if (this.video.error) throw this.video.error
      const have = this.buffer.buffered, now = this.video.currentTime
      if (have.length && now - have.start(0) > BEHIND * 2) { this.buffer.remove(0, now - BEHIND); this.from = Math.max(this.from, now - BEHIND); continue }
      try { this.buffer.appendBuffer(b as BufferSource); this.file.steady = true; return await this.quiet() } catch (e) {
        if ((e as Error).name !== 'QuotaExceededError') throw e
        // Full: a very big film. Let go of what has been seen, and wait for some more of it to be.
        if (have.length && now - have.start(0) > 6) { this.buffer.remove(0, now - 5); this.from = Math.max(this.from, now - 5) } else await wait(700)
      }
    }
  }

  close() { if (this.gone) return; this.gone = true; this.turn++; clearTimeout(this.seekLater); this.video.removeEventListener('seeking', this.sought); this.input.dispose(); this.file.close() }
}
