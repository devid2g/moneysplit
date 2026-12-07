// Ricava le PNG dell'icona dagli SVG scritti da make_icon.py (serve Playwright con Chromium).
// Uso (dalla radice del repo): node tools/icon/render_png.js
const fs = require('fs');
const path = require('path');
const { chromium } = require('playwright');

const root = path.resolve(__dirname, '..', '..');
const out = path.join(__dirname, 'out');
const res = path.join(root, 'app', 'src', 'main', 'res');
const densities = { mdpi: 48, hdpi: 72, xhdpi: 96, xxhdpi: 144, xxxhdpi: 192 };

async function render(page, svgFile, size, dest) {
  const svg = fs.readFileSync(path.join(out, svgFile), 'utf8')
    .replace(/width="\d+" height="\d+"/, `width="${size}" height="${size}"`);
  await page.setViewportSize({ width: size, height: size });
  await page.setContent(`<html><body style="margin:0;background:transparent">${svg}</body></html>`);
  await page.locator('svg').screenshot({ path: dest, omitBackground: true });
}

(async () => {
  const browser = await chromium.launch();
  const page = await browser.newPage({ deviceScaleFactor: 1 });
  for (const [d, size] of Object.entries(densities)) {
    const dir = path.join(res, `mipmap-${d}`);
    fs.mkdirSync(dir, { recursive: true });
    await render(page, 'icon_square.svg', size, path.join(dir, 'ic_launcher.png'));
    await render(page, 'icon_round.svg', size, path.join(dir, 'ic_launcher_round.png'));
  }
  await render(page, 'icon_square.svg', 512, path.join(out, 'icon_512.png'));
  await browser.close();
  console.log('PNG generate.');
})();
