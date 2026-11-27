import { readFileSync, writeFileSync } from 'node:fs';

const here = new URL('.', import.meta.url);
const assetDir = new URL('../', here);
const outFile = new URL('../../../2026-11-21-ml-backtest-design.html', here);

let html = readFileSync(new URL('design-doc.template.html', here), 'utf8');
let inlined = 0;

html = html.replace(/\{\{img:([^}]+)\}\}/g, (_, name) => {
  const buf = readFileSync(new URL(name, assetDir));
  inlined += 1;
  return `<img src="data:image/png;base64,${buf.toString('base64')}" alt="${name}">`;
});

writeFileSync(outFile, html);
console.log(`wrote ${outFile.pathname} (${inlined} images inlined, ${(html.length / 1024 / 1024).toFixed(2)} MB)`);
