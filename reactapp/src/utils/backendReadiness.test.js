import api from './axiosConfig';
import {
  startWarmUp,
  ensureBackendReady,
  getReadinessState,
  resetReadinessForTests,
  READY_STALE_MS
} from './backendReadiness';
import { getApiErrorMessage, isBackendStartupError } from './errorMessages';

jest.mock('./axiosConfig', () => ({
  __esModule: true,
  default: {
    get: jest.fn(),
    post: jest.fn()
  }
}));

const HEALTH_UP = { status: 200, data: { status: 'UP', service: 'ResolveIT' } };
const DB_READY = { status: 200, data: { status: 'UP', service: 'ResolveIT', database: 'UP' } };

describe('backendReadiness utility', () => {
  beforeEach(() => {
    jest.clearAllMocks();
    resetReadinessForTests();
  });

  test('checks /health then /health/ready, marks ready, and stops polling', async () => {
    api.get.mockImplementation((url) => {
      if (url === '/health') return Promise.resolve(HEALTH_UP);
      if (url === '/health/ready') return Promise.resolve(DB_READY);
      return Promise.reject(new Error('Unexpected URL: ' + url));
    });

    const ready = await startWarmUp({ initialDelayMs: 5, maxWaitMs: 500 });

    expect(ready).toBe(true);
    expect(getReadinessState().status).toBe('ready');
    expect(api.get).toHaveBeenCalledTimes(2);
    expect(api.get).toHaveBeenNthCalledWith(
      1,
      '/health',
      expect.objectContaining({ withCredentials: false })
    );
    expect(api.get).toHaveBeenNthCalledWith(
      2,
      '/health/ready',
      expect.objectContaining({ withCredentials: false })
    );

    // Calling ensureBackendReady again while fresh should NOT fire any extra request
    const readyAgain = await ensureBackendReady({ initialDelayMs: 5, maxWaitMs: 500 });
    expect(readyAgain).toBe(true);
    expect(api.get).toHaveBeenCalledTimes(2);
  });

  test('waits for database readiness when /health is UP but /health/ready returns 503', async () => {
    api.get
      .mockResolvedValueOnce(HEALTH_UP)
      .mockRejectedValueOnce({ response: { status: 503 } })
      .mockResolvedValueOnce(DB_READY);

    const ready = await startWarmUp({
      initialDelayMs: 5,
      maxDelayMs: 10,
      maxWaitMs: 1000
    });

    expect(ready).toBe(true);
    expect(getReadinessState().status).toBe('ready');
    expect(api.get).toHaveBeenNthCalledWith(1, '/health', expect.anything());
    expect(api.get).toHaveBeenNthCalledWith(2, '/health/ready', expect.anything());
    expect(api.get).toHaveBeenNthCalledWith(3, '/health/ready', expect.anything());
  });

  test('retries on 502 and unexpected 200 body until backend and database are UP', async () => {
    api.get
      .mockRejectedValueOnce({ response: { status: 502 } })
      .mockResolvedValueOnce({ status: 200, data: '<html>proxy loading</html>' })
      .mockResolvedValueOnce(HEALTH_UP)
      .mockResolvedValueOnce(DB_READY);

    const ready = await startWarmUp({
      initialDelayMs: 5,
      maxDelayMs: 10,
      maxWaitMs: 1000
    });

    expect(ready).toBe(true);
    expect(getReadinessState().status).toBe('ready');
    expect(api.get).toHaveBeenCalledTimes(4);
  });

  test('deduplicates concurrent warm-up requests', async () => {
    let resolveHealth;
    api.get.mockImplementation((url) => {
      if (url === '/health') {
        return new Promise((resolve) => {
          resolveHealth = resolve;
        });
      }
      if (url === '/health/ready') {
        return Promise.resolve(DB_READY);
      }
      return Promise.reject(new Error('Unexpected URL: ' + url));
    });

    const p1 = startWarmUp({ initialDelayMs: 5, maxWaitMs: 500 });
    const p2 = ensureBackendReady({ initialDelayMs: 5, maxWaitMs: 500 });

    expect(api.get).toHaveBeenCalledTimes(1);

    resolveHealth(HEALTH_UP);
    const results = await Promise.all([p1, p2]);

    expect(results).toEqual([true, true]);
    expect(api.get).toHaveBeenCalledTimes(2);
  });

  test('transitions to unavailable when startup deadline is exceeded', async () => {
    api.get.mockRejectedValue({ response: { status: 502 } });

    const ready = await startWarmUp({
      initialDelayMs: 20,
      maxDelayMs: 20,
      maxWaitMs: 10
    });

    expect(ready).toBe(false);
    expect(getReadinessState().status).toBe('unavailable');
    expect(getReadinessState().errorMessage).toMatch(/unavailable/i);
  });

  test('rechecks readiness when previous ready state is stale', async () => {
    const baseTime = 1_700_000_000_000;
    const nowSpy = jest.spyOn(Date, 'now').mockReturnValue(baseTime);

    api.get.mockImplementation((url) => {
      if (url === '/health') return Promise.resolve(HEALTH_UP);
      if (url === '/health/ready') return Promise.resolve(DB_READY);
      return Promise.reject(new Error('Unexpected URL: ' + url));
    });

    await startWarmUp({ initialDelayMs: 5, maxWaitMs: 500 });
    expect(api.get).toHaveBeenCalledTimes(2);

    nowSpy.mockReturnValue(baseTime + READY_STALE_MS + 1000);
    await ensureBackendReady({ initialDelayMs: 5, maxWaitMs: 500 });
    expect(api.get).toHaveBeenCalledTimes(4);

    nowSpy.mockRestore();
  });
});

describe('errorMessages helper', () => {
  test('distinguishes 502, 503, timeout, and network errors without mislabeling CORS', () => {
    expect(getApiErrorMessage({ response: { status: 502 } })).toMatch(/502/);
    expect(getApiErrorMessage({ response: { status: 503 } })).toMatch(/503/);
    expect(getApiErrorMessage({ code: 'ECONNABORTED', message: 'timeout of 30000ms exceeded' })).toMatch(
      /timed out/i
    );

    const networkMsg = getApiErrorMessage({ message: 'Network Error' });
    expect(networkMsg).toMatch(/could not reach the server/i);
    expect(networkMsg).toMatch(/starting up/i);

    expect(isBackendStartupError({ response: { status: 502 } })).toBe(true);
    expect(isBackendStartupError({ response: { status: 400 } })).toBe(false);
  });

  test('hides internal server exception messages on 500 responses', () => {
    const msg = getApiErrorMessage({
      response: { status: 500, data: { message: 'SQLException: password rejected' } }
    });
    expect(msg).not.toMatch(/password/i);
    expect(msg).not.toMatch(/SQLException/i);
  });
});
