import { createRequire } from 'node:module';

const require = createRequire('/Users/nan/git/Helix/frontend/package.json');
const { chromium } = require('playwright');

const base = new URL('../', import.meta.url).pathname;
const doc = new URL('../../../2026-11-21-ml-backtest-design.html', import.meta.url).pathname;
const out = '/tmp/ml-backtest-doc';

const browser = await chromium.launch({ channel: 'chrome' });
const page = await browser.newPage({ viewport: { width: 1440, height: 980 }, deviceScaleFactor: 2 });
await page.goto('file://' + doc);
await page.waitForTimeout(600);

await page.screenshot({ path: `${out}-hero.png` });
for (const [name, id] of [['product', 'fig1'], ['windows', 'fig4'], ['contract', 's6']]) {
  await page.evaluate((anchor) => {
    document.getElementById(anchor).scrollIntoView({ block: 'start', behavior: 'instant' });
  }, id);
  await page.waitForTimeout(500);
  await page.screenshot({ path: `${out}-${name}.png` });
}

await page.evaluate(() => {
  document.getElementById('fig1').scrollIntoView({ block: 'start', behavior: 'instant' });
});
await page.waitForTimeout(300);
await page.click('#fig1 img');
await page.waitForTimeout(400);
await page.screenshot({ path: `${out}-lightbox.png` });
await page.keyboard.press('Escape');
await page.close();

const mobile = await browser.newPage({ viewport: { width: 430, height: 900 }, deviceScaleFactor: 2 });
await mobile.goto('file://' + doc);
await mobile.waitForTimeout(500);
await mobile.screenshot({ path: `${out}-mobile.png` });
await mobile.evaluate(() => {
  document.getElementById('s2').scrollIntoView({ block: 'start', behavior: 'instant' });
});
await mobile.waitForTimeout(300);
await mobile.screenshot({ path: `${out}-mobile-body.png` });
await mobile.close();

console.log('captured desktop, lightbox, mobile');
await browser.close();
