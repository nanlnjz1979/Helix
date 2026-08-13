import { helixApi, healthClient, healthHttpClient } from './helixApi';

describe('Helix API clients', () => {
  test('keeps health checks outside the versioned business API prefix', async () => {
    healthHttpClient.get = jest.fn().mockResolvedValue({ data: { status: 'UP' } });

    await healthClient.getLive();

    expect(helixApi.defaults.baseURL).toBe('/api/v1');
    expect(healthHttpClient.defaults.baseURL).toBe('');
    expect(healthHttpClient.get).toHaveBeenCalledWith('/health/live');
  });
});
