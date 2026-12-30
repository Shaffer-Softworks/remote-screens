// Captures the README and wiki pictures of the editor from a demo server (see docs/SCREENSHOTS.md).
// Usage: npm i --no-save playwright && npx playwright install chromium
//        python3 tools/docs_demo_layout.py
//        node tools/capture_screenshots.mjs [http://localhost:18099 [picture…]]
import { chromium } from 'playwright'
import { mkdirSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const base = process.argv[2] ?? 'http://localhost:18099'
/** The pictures to save, or all of them when none is named. */
const wanted = process.argv.slice(3)
const out = join(dirname(fileURLToPath(import.meta.url)), '..', 'docs', 'screenshots')
mkdirSync(out, { recursive: true })

const browser = await chromium.launch()
const VIEW = { viewport: { width: 1440, height: 900 }, deviceScaleFactor: 2, colorScheme: 'dark' }
const failures = []
const saved = new Set()

/** Saves [picture] with rounded, see-through corners and a thin edge, for light and dark pages alike. */
async function saveFramed(picture, path) {
  const page = await browser.newPage({ viewport: { width: VIEW.viewport.width, height: VIEW.viewport.height }, deviceScaleFactor: 2 })
  await page.setContent(`<style>
    body { margin: 0; background: transparent }
    div { width: 100vw; height: 100vh; border-radius: 16px; background: url(data:image/png;base64,${picture.toString('base64')}) 0 0 / cover }
    div::after { content: ''; position: fixed; inset: 0; border-radius: 16px; box-shadow: inset 0 0 0 1.5px #4b5257 }
  </style><div></div>`)
  await page.screenshot({ path, omitBackground: true })
  await page.close()
}

/** Runs [steps] on a fresh page with the web UI in [layout], so that one failure does not stop the rest. */
async function visit(layout, steps) {
  const context = await browser.newContext(VIEW)
  await context.addInitScript(value => localStorage.setItem('rs.dashboardLayout', value), layout)
  const page = await context.newPage()
  page.setDefaultTimeout(8000)
  const shot = async (name, target = page) => {
    if (wanted.length && !wanted.includes(name)) return
    await page.mouse.move(0, 0)
    await page.waitForTimeout(700)
    await saveFramed(await target.screenshot(), join(out, `${name}.png`))
    saved.add(name)
    console.log(`${name}.png`)
  }
  try {
    await page.goto(base)
    await steps(page, shot)
  } catch (error) {
    failures.push(error)
    console.error(`${layout}: ${error.message.split('\n')[0]}`)
  }
  await context.close()
}

async function openScreen(page, name = 'Living room tablet') {
  await page.getByRole('button', { name: `Edit ${name}` }).click()
  await page.getByRole('button', { name: 'Save', exact: true }).waitFor()
}

const selectPage = (page, id) => page.locator('select[aria-label="Page"]').selectOption(id)

/** The panels whose editor picture is only the page itself. */
const PAGES = {
  'editor-thermostat': 'thermostat',
  'editor-lights': 'lights',
  'editor-vacuum': 'vacuum',
  'editor-energy-dashboard': 'energy_dashboard',
  'editor-extras': 'extras',
  'editor-room': 'rooms',
}
const HALLWAY_PAGES = {
  'editor-cameras': 'cameras',
  'editor-blinds': 'blinds',
  'editor-security': 'security',
}

await Promise.all([
  visit('current', async (page, shot) => {
    await page.getByRole('button', { name: 'Edit Living room tablet' }).waitFor()
    await shot('screens')
    // The code holds the server's address. This one is reserved for documentation (RFC 5737).
    await page.route('**/api/enrollment', route =>
      route.continue({ postData: { ...route.request().postDataJSON(), host: '192.0.2.10' } }))
    await page.getByRole('button', { name: 'Enroll a tablet' }).click()
    await page.getByRole('button', { name: 'Show QR code' }).click()
    await shot('editor-enroll')
  }),
  visit('current', async (page, shot) => {
    await openScreen(page)
    await selectPage(page, 'living')
    await shot('editor')
    await page.getByRole('button', { name: 'Add', exact: true }).click()
    await shot('editor-add')
  }),
  visit('current', async (page, shot) => {
    await openScreen(page)
    await selectPage(page, 'living')
    await page.locator('.room .tile').first().click()
    await shot('editor-tile')
  }),
  visit('current', async (page, shot) => {
    await openScreen(page)
    await selectPage(page, 'home')
    await shot('editor-compose')
    for (const [name, id] of Object.entries(PAGES)) {
      await selectPage(page, id)
      await shot(name)
    }
  }),
  visit('current', async (page, shot) => {
    await openScreen(page, 'Hallway panel')
    for (const [name, id] of Object.entries(HALLWAY_PAGES)) {
      await selectPage(page, id)
      await shot(name)
    }
  }),
  visit('current', async (page, shot) => {
    await openScreen(page)
    await selectPage(page, 'extras')
    await page.locator('.room .tile').filter({ hasText: 'Bedroom humidifier' }).click()
    await shot('editor-card')
  }),
  visit('current', async (page, shot) => {
    await openScreen(page)
    await page.getByRole('button', { name: 'Screen', exact: true }).click()
    await shot('editor-screen-settings')
  }),
  visit('current', async (page, shot) => {
    await page.getByRole('button', { name: 'Themes', exact: true }).click()
    await page.getByRole('button', { name: 'Duplicate to edit' }).waitFor()
    await page.locator('.list .item').filter({ hasText: /Slate\s*Built-in/ }).click()
    await shot('themes')
  }),
])
await Promise.all([
  visit('stage', async (page, shot) => {
    await page.getByRole('button', { name: 'Open page Living room' }).first().click()
    await shot('stage')
    await page.getByRole('button', { name: 'Tablets', exact: true }).first().click()
    await shot('stage-tablets')
  }),
  visit('stage', async (page, shot) => {
    await page.getByRole('button', { name: 'Open page Home' }).first().click()
    await shot('stage-free-form')
  }),
  visit('current', async (page, shot) => {
    await page.getByRole('button', { name: /^Notifications/ }).first().click()
    await shot('notifications')
  }),
  visit('current', async (page, shot) => {
    await page.getByRole('button', { name: 'Send notification' }).first().click()
    await shot('send-notification')
  }),
  visit('current', async (page, shot) => {
    // The button needs the add-on's bridge for panels, which a demo server on a computer does not have.
    await page.route('**/api/info', async route => {
      const response = await route.fetch()
      await route.fulfill({ response, json: { ...(await response.json()), esp32Panels: true } })
    })
    // A made-up one, as a real search would show the panels of the network that this runs in.
    const found = [{ name: 'Remote Screens panel', address: '192.168.1.50', board: 'Sunton ESP32-3248S035C' }]
    await page.route('**/api/esp32-panels/found', route => route.fulfill({ json: found }))
    await page.reload()
    await page.getByRole('button', { name: 'ESP32 panels' }).click()
    await shot('esp32-panels')
  }),
])

await browser.close()
// With only some wanted, a visit for another picture may fail, such as one that needs a paired tablet.
if (wanted.length ? wanted.some(name => !saved.has(name)) : failures.length) process.exitCode = 1
