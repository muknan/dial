export type Kind = 'MOVIE' | 'SHOW'
export interface Quality { h: number; fps: number; hevc: boolean; isRaw: boolean; backup: boolean }
export interface Source extends Quality { id: number; raw: string; days: number }
export interface Channel {
  key: string; name: string; place: string; topic: string; logo: string; epg: string; number: number; slot: string; near: boolean; starts: number
  fold: string; rank: number; days: number; sources: Source[]
}
export interface Programme { epg: string; start: number; stop: number; title: string; about: string; episode: string; picture: string }
export interface Copy extends Quality { id: number; ext: string; place: string; raw: string }
export interface Title {
  kind: Kind; key: string; name: string; sort: string; year: number; poster: string; rating: number; added: number; h: number
  plot: string; genre: string; wide: string; cast: string; near: boolean; shelves: string[]; copies: Copy[]
}
export interface Shelf { id: string; name: string; place: string; count: number }
export interface Titles { titles: Title[]; shelves: Shelf[] }
export interface Pack { id: string; name: string; keys: string[] }
/** Something half-watched. [key] is the movie or the show it belongs to. */
export interface Progress { key: string; kind: Kind; id: number; ext: string; name: string; poster: string; season: number; episode: number; label: string; position: number; duration: number; at: number }
export interface Reminder { key: string; name: string; title: string; start: number; stop: number }
export interface Login { server: string; user: string; pass: string }
export interface Account { expires: number; connections: number; formats: string[]; clock: number }
export interface MovieInfo { plot: string; cast: string; genre: string; wide: string; minutes: number; rating: number; year: number; trailer: string }
export interface Episode { id: number; season: number; number: number; title: string; ext: string; plot: string; image: string; minutes: number }
export interface ShowInfo { plot: string; cast: string; genre: string; wide: string; rating: number; year: number; trailer: string; episodes: Episode[] }
export interface PlaceCount { code: string; name: string; channels: number }
export const HOUR = 3600_000
