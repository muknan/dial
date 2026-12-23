export function logos(text: string): void
export function fold(s: string): string
export function plain(s: string): string
export function placeName(code: string): string
export function suggestedPlaces(): string[]
export function regions(): { id: string; name: string }[]
export function ownRegion(): string
export function topics(): { id: string; name: string }[]
export function isGame(title: string): boolean
export function rank(sources: any[], maxHeight: number, pinned: number, now: number): number[]
export function qualityName(height: number): string
export function streamName(raw: string): string
export function cinema(raw: string): boolean
export function named(title: string): boolean
export function saysFilm(title: string): boolean
export function yearIn(about: string): number
export function readTitle(title: string): { name: string; year: number; fold: string }
export function titles(rows: any[], cats: [string, string][], places: string[]): any
export function tally(rows: any[], cats: Record<string, string>): any
export function channels(rows: any[], cats: Record<string, string>, places: string[], region: string, adult: boolean, now: number): any[]
export function packs(list: any[], places: string[]): any[]
export function unknownRank(): number
export function eventLasts(): number
