import { redactText } from './redaction.mjs';

export function createEventBus({
  onEvent = () => {},
  now = () => new Date().toISOString()
} = {}) {
  let sequence = 0;
  let closed = false;

  return {
    emit(input = {}) {
      if (closed) return null;
      const event = {
        sequence: ++sequence,
        timestamp: now(),
        ...input
      };
      for (const key of ['message', 'text', 'error']) {
        if (typeof event[key] === 'string') event[key] = redactText(event[key]);
      }
      onEvent(event);
      return event;
    },
    close() {
      closed = true;
    }
  };
}
