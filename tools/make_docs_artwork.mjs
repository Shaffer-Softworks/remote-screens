// Builds the README's artwork from the captured pictures (see docs/SCREENSHOTS.md): banner.png, feature-design.png,
// feature-themes.png and feature-automations.png. Run it after the two capture tools.
// Usage: node tools/make_docs_artwork.mjs
import { chromium } from 'playwright'
import { readFileSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const root = join(dirname(fileURLToPath(import.meta.url)), '..')
const shots = join(root, 'docs', 'screenshots')
const data = path => `data:image/png;base64,${readFileSync(path).toString('base64')}`
const img = (name, style) => `<img src="${data(join(shots, `${name}.png`))}" style="${style}">`

const CSS = `
  * { box-sizing: border-box; margin: 0 }
  body { width: 1280px; background: transparent; -webkit-font-smoothing: antialiased;
    font-family: -apple-system, 'Segoe UI', Roboto, sans-serif; color: #f4f8fb }
  .card { position: relative; width: 1280px; overflow: hidden; border-radius: 24px;
    background:
      radial-gradient(760px 520px at 84% 12%, rgba(38, 198, 170, .34), transparent 70%),
      radial-gradient(820px 620px at 8% 104%, rgba(62, 126, 226, .42), transparent 70%),
      linear-gradient(135deg, #0c1626, #0b1b26 55%, #0a2024) }
  .card::after { content: ''; position: absolute; inset: 0; border-radius: 24px;
    box-shadow: inset 0 0 0 1px rgba(255, 255, 255, .09) }
  img { position: absolute; filter: drop-shadow(0 26px 40px rgba(0, 0, 0, .5)) }
  .brand { display: flex; align-items: center; gap: 14px; font-size: 23px; font-weight: 600 }
  .brand img { position: static; width: 44px; filter: none }
  h1 { font-size: 62px; line-height: 1.04; letter-spacing: -.03em; font-weight: 700; margin: 34px 0 20px }
  p { font-size: 22px; line-height: 1.45; color: #b9c9d6 }
  pre { position: absolute; font: 16.5px/1.62 ui-monospace, SFMono-Regular, Menlo, monospace; color: #d5e2ec;
    padding: 24px 28px; border-radius: 16px; background: #0d151d; border: 1px solid rgba(255, 255, 255, .13);
    box-shadow: 0 26px 50px rgba(0, 0, 0, .45) }
  pre b { color: #58d8c0; font-weight: 400 }
`

const ART = {
  banner: [640, `
    <div style="position:absolute;left:64px;top:0;height:640px;width:440px;display:flex;flex-direction:column;justify-content:center">
      <div class="brand"><img src="${data(join(root, 'addon', 'logo.png'))}">Remote Screens</div>
      <h1>Your home,<br>on the wall.</h1>
      <p>Turn Android tablets into<br>Home Assistant wall screens.</p>
    </div>
    ${img('player-theme-slate-light', 'width:560px;left:672px;top:46px')}
    ${img('player-living', 'width:696px;left:540px;top:154px')}`],
  'feature-design': [560, `
    ${img('stage', 'width:800px;left:56px;top:30px')}
    ${img('player-living', 'width:540px;left:690px;top:176px')}`],
  'feature-themes': [560, `
    ${img('player-theme-slate-amber', 'width:520px;left:48px;top:50px')}
    ${img('player-theme-slate-indigo', 'width:520px;left:712px;top:50px')}
    ${img('player-theme-slate-light', 'width:640px;left:320px;top:112px')}`],
  'feature-automations': [560, `
    ${img('player-alert-garage', 'width:656px;left:572px;top:71px')}
    <pre style="left:56px;top:122px"><b>action</b>: remote_screens.send_notification
<b>data</b>:
  <b>all</b>: true
  <b>title</b>: Garage door is open
  <b>message</b>: It has been open for 10 minutes.
  <b>presentation</b>: alert
  <b>level</b>: warning
  <b>wake</b>: true</pre>`],
}

const browser = await chromium.launch()
await Promise.all(Object.entries(ART).map(async ([name, [height, html]]) => {
  const page = await browser.newPage({ viewport: { width: 1280, height }, deviceScaleFactor: 2 })
  await page.setContent(`<style>${CSS}</style><div class="card" style="height:${height}px">${html}</div>`)
  await page.evaluate(() => Promise.all([...document.images].map(image => image.decode())))
  await page.screenshot({ path: join(shots, `${name}.png`), omitBackground: true })
  console.log(`${name}.png`)
}))
await browser.close()
