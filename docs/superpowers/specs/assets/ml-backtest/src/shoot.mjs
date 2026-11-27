import { createRequire } from 'node:module';
import { readFileSync } from 'node:fs';

const require = createRequire('/Users/nan/git/Helix/frontend/package.json');
const { chromium } = require('playwright');

const base = new URL('..', import.meta.url).pathname;
const browser = await chromium.launch({ channel: 'chrome' });

const mock = await browser.newPage({ viewport: { width: 1600, height: 1000 }, deviceScaleFactor: 2 });
for (const [src, out] of [
  ['src/mockup-config.html', 'mockup-config.png'],
  ['src/mockup-result.html', 'mockup-result.png'],
  ['src/mockup-list.html', 'mockup-list.png'],
]) {
  await mock.goto('file://' + base + src);
  await mock.waitForTimeout(400);
  await mock.screenshot({ path: base + out });
  console.log('saved', out);
}
await mock.close();

for (const [svg, out, w, h] of [
  ['flow-architecture.svg', 'flow-architecture.png', 1800, 1000],
  ['flow-windows.svg', 'flow-windows.png', 1600, 760],
]) {
  const page = await browser.newPage({ viewport: { width: w, height: h }, deviceScaleFactor: 2 });
  const raw = readFileSync(base + svg, 'utf8');
  await page.setContent(
    `<!doctype html><html><head><meta charset="utf-8"><style>html,body{margin:0;padding:0;background:#fff}svg{display:block}</style></head><body>${raw}</body></html>`,
    { waitUntil: 'load' }
  );
  await page.waitForTimeout(300);
  await page.screenshot({ path: base + out });
  console.log('saved', out);
  await page.close();
}

await browser.close();
