jest.mock('axios', () => ({
  __esModule: true,
  default: {
    create: jest.fn((config) => ({
      defaults: config,
      get: jest.fn().mockResolvedValue({ data: { status: 'UP' } }),
      interceptors: { request: { use: jest.fn() } }
    }))
  }
}));
