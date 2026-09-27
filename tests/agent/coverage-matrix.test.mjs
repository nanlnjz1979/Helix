import fs from 'node:fs';
import path from 'node:path';
import test from 'node:test';
import assert from 'node:assert/strict';
import { createScenarioRegistry, coverageMatrix } from './scenario-registry.mjs';

function readSuiteConfig() {
  return JSON.parse(fs.readFileSync(path.resolve('tests/config/suites.json'), 'utf8'));
}

test('all documented scenarios and profiles have executable coverage', () => {
  const result = coverageMatrix(createScenarioRegistry(), readSuiteConfig());
  assert.deepEqual(result.scenariosWithoutSuites, []);
  assert.deepEqual(result.suitesWithoutScenario, []);
  assert.deepEqual(result.profilesCovered, ['quick', 'business', 'admin', 'release', 'full']);
});
