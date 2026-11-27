import { createRequire } from 'node:module';

const require = createRequire('/Users/nan/git/Helix/frontend/package.json');
const { chromium } = require('playwright');

const doc = new URL('../../../2026-11-21-ml-backtest-design.html', import.meta.url).pathname;
const browser = await chromium.launch({ channel: 'chrome' });
const page = await browser.newPage({ viewport: { width: 1440, height: 900 } });
const errors = [];
page.on('pageerror', (e) => errors.push(String(e)));
page.on('requestfailed', (r) => errors.push('request failed: ' + r.url().slice(0, 120)));
await page.goto('file://' + doc);
await page.waitForTimeout(800);

const report = await page.evaluate(() => ({
  images: Array.from(document.images).map((i) => ({
    alt: i.closest('.lightbox') ? 'lightbox' : (i.alt || 'figure'),
    ok: i.complete && i.naturalWidth > 0,
    w: i.naturalWidth,
  })),
  sections: document.querySelectorAll('section').length,
  links: Array.from(document.querySelectorAll('.toc a')).map((a) => ({
    href: a.getAttribute('href'),
    ok: !!document.querySelector(a.getAttribute('href')),
  })),
  externalRefs: Array.from(document.querySelectorAll('[src],[href]'))
    .map((el) => el.getAttribute('src') || el.getAttribute('href'))
    .filter((v) => v && !v.startsWith('#') && !v.startsWith('data:')),
  figures: document.querySelectorAll('figure').length,
  tables: document.querySelectorAll('table').length,
  chars: document.body.innerText.length,
}));

console.log(JSON.stringify({ ...report, errors }, null, 2));
await browser.close();
