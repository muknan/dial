// Builds the web app into dist/. The naming rules come from the TV app's Kotlin: compile them first with
//   gradle :rules:compileProductionLibraryKotlinJs
import { build, context } from 'esbuild'
import { cp, mkdir, readFile, readdir, rm, writeFile } from 'node:fs/promises'
import { createHash } from 'node:crypto'

const at = import.meta.dirname, serve = process.argv.includes('--serve')
const version = /version = "([\d.]+)"/.exec(await readFile(`${at}/../desktop/build.gradle.kts`, 'utf8'))[1].replace(/\.0$/, '')
await rm(`${at}/dist`, { recursive: true, force: true }); await mkdir(`${at}/dist`)
await cp(`${at}/public`, `${at}/dist`, { recursive: true }); await cp(`${at}/../shared/assets/logos.txt`, `${at}/dist/logos.txt`)
await mkdir(`${at}/dist/parts`); await cp(`${at}/node_modules/@mediabunny/ac3/dist/bundles/mediabunny-ac3.worker.js`, `${at}/dist/parts/dolby.js`)
const options = {
  absWorkingDir: at, entryPoints: { app: 'src/app.tsx', worker: 'src/worker.ts', style: 'src/style.css' }, entryNames: '[name]', chunkNames: 'parts/[name]-[hash]', outdir: 'dist', bundle: true, splitting: true, format: 'esm',
  target: ['es2022', 'safari16.4', 'chrome109', 'firefox115'], minify: !serve, sourcemap: serve, jsx: 'automatic', jsxImportSource: 'preact', define: { VERSION: JSON.stringify(version), 'process.env.NODE_ENV': '"production"' }, legalComments: 'linked', logLevel: 'info',
}
if (serve) { const c = await context(options); await c.watch(); const s = await c.serve({ servedir: 'dist', port: 5173, host: '127.0.0.1' }); console.log(`http://localhost:${s.port}`) }
else {
  await build(options)
  const files = (await readdir(`${at}/dist`, { recursive: true, withFileTypes: true })).filter(f => f.isFile() && !/robots|LEGAL|dolby|ac3/.test(f.name)).map(f => `${f.parentPath.replaceAll('\\', '/').split('/dist')[1] ?? ''}/${f.name}`.slice(1))
  const hash = createHash('sha256'); for (const f of files.sort()) hash.update(await readFile(`${at}/dist/${f}`))
  const kept = ['./', ...files.filter(f => f !== 'index.html')]
  await writeFile(`${at}/dist/sw.js`, `const BUILD = ${JSON.stringify(hash.digest('hex').slice(0, 10))}, FILES = ${JSON.stringify(kept)}\n` + await readFile(`${at}/src/sw.js`, 'utf8'))
}
