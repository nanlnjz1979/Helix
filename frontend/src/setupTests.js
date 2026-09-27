jest.mock('axios', () => ({
  __esModule: true,
  default: {
    create: jest.fn((config) => ({
      defaults: config,
      get: jest.fn().mockResolvedValue({ data: { status: 'UP' } }),
      interceptors: {
        request: { use: jest.fn() },
        response: { use: jest.fn() }
      }
    }))
  }
}));

if (!window.matchMedia) {
  window.matchMedia = (query) => ({
    matches: false,
    media: query,
    onchange: null,
    addListener: () => {},
    removeListener: () => {},
    addEventListener: () => {},
    removeEventListener: () => {},
    dispatchEvent: () => false
  });
}
