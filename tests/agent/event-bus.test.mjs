import assert from 'node:assert/strict';
import test from 'node:test';
import { createEventBus } from './event-bus.mjs';

test('adds sequence and timestamp to redacted events', () => {
  const events = [];
  const bus = createEventBus({ onEvent: (event) => events.push(event), now: () => '2026-08-15T12:00:00.000Z' });

  bus.emit({
    type: 'output',
    message: 'Authorization: Bearer super-secret-token'
  });
  bus.emit({ type: 'suite-started', suiteId: 'contract' });
  bus.close();

  assert.equal(events.length, 2);
  assert.deepEqual(events.map((event) => event.sequence), [1, 2]);
  assert.equal(events[0].timestamp, '2026-08-15T12:00:00.000Z');
  assert.match(events[0].message, /REDACTED/);
  assert.equal(events[1].suiteId, 'contract');
});

test('does not emit after close', () => {
  const events = [];
  const bus = createEventBus({ onEvent: (event) => events.push(event) });

  bus.close();
  bus.emit({ type: 'run-finished' });

  assert.equal(events.length, 0);
});
