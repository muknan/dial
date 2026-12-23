// Draws the app's icons from icon.svg. Only needed when the mark changes.
import { chromium } from 'playwright'
import { readFile } from 'node:fs/promises'
const at = import.meta.dirname + '/../public', svg = (await readFile(`${at}/icon.svg`, 'utf8')).replace(' rx="24"', '')
const b = await chromium.launch()
for (const n of [180, 192, 512]) { const p = await b.newPage({ viewport: { width: n, height: n } }); await p.setContent(`<style>*{margin:0}svg{display:block;width:${n}px;height:${n}px}</style>${svg}`); await p.screenshot({ path: `${at}/icon-${n}.png` }) }
await b.close()
