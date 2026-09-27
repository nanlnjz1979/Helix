import fs from 'node:fs';
import path from 'node:path';
import { redactText } from './redaction.mjs';

export function parseLogFiles(value) {
  return String(value || '')
    .split(',')
    .map((item) => item.trim())
    .filter(Boolean);
}

function safeName(value, index) {
  const base = path.basename(value).replace(/[^a-zA-Z0-9._-]/g, '_') || `log-${index + 1}`;
  return `${String(index + 1).padStart(2, '0')}-${base}`;
}

export function collectLogs({
  root,
  reportDir,
  files = [],
  readFile = fs.readFileSync,
  writeFile = fs.writeFileSync,
  exists = fs.existsSync,
  stat = fs.statSync
}) {
  const logDir = path.join(reportDir, 'logs');
  fs.mkdirSync(logDir, { recursive: true });
  const records = [];
  files.forEach((source, index) => {
    const absolute = path.isAbsolute(source) ? source : path.resolve(root, source);
    const reportPath = path.join('logs', safeName(source, index));
    const target = path.join(reportDir, reportPath);
    if (!exists(absolute)) {
      records.push({ source: path.isAbsolute(source) ? path.basename(source) : source, status: 'MISSING', reportPath });
      return;
    }
    if (!stat(absolute).isFile()) {
      records.push({ source: path.isAbsolute(source) ? path.basename(source) : source, status: 'INVALID', reportPath });
      return;
    }
    const content = redactText(readFile(absolute, 'utf8'));
    writeFile(target, content);
    records.push({
      source: path.isAbsolute(source) ? path.basename(source) : source,
      status: 'COLLECTED',
      reportPath
    });
  });
  return { files: records };
}
