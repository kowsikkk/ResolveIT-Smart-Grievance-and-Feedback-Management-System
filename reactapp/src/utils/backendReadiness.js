import api from './axiosConfig';
import { isRequestCanceled, isTimeoutError } from './errorMessages';

export const HEALTH_ENDPOINT = '/health';
export const READINESS_ENDPOINT = '/health/ready';
export const MAX_STARTUP_WAIT_MS = 6 * 60 * 1000; // 6 minutes
export const REQUEST_TIMEOUT_MS = 15 * 1000; // 15 seconds per probe
export const INITIAL_RETRY_DELAY_MS = 3 * 1000; // 3 seconds
export const MAX_RETRY_DELAY_MS = 15 * 1000; // 15 seconds cap
export const READY_STALE_MS = 4 * 60 * 1000; // 4 minutes

const INITIAL_STATE = {
  status: 'idle', // 'idle' | 'checking' | 'starting' | 'ready' | 'unavailable'
  attempt: 0,
  elapsedMs: 0,
  lastCheckedAt: null,
  lastReadyAt: null,
  errorMessage: '',
  lastError: null
};

let state = { ...INITIAL_STATE };
const listeners = new Set();
let inFlightPromise = null;
let activeAbortController = null;
let activeDelayTimer = null;
let activeDelayReject = null;
let runGeneration = 0;

const notify = () => {
  const snapshot = { ...state };
  listeners.forEach((listener) => listener(snapshot));
};

const updateState = (partial) => {
  state = { ...state, ...partial };
  notify();
};

export const getReadinessState = () => ({ ...state });

export const subscribeReadiness = (listener) => {
  listeners.add(listener);
  listener({ ...state });
  return () => {
    listeners.delete(listener);
  };
};

export const isReadinessFresh = (now = Date.now()) => {
  if (state.status !== 'ready' || !state.lastReadyAt) {
    return false;
  }
  return now - state.lastReadyAt < READY_STALE_MS;
};

const isValidHealthResponse = (response) => {
  if (!response || response.status !== 200) {
    return false;
  }
  const data = response.data;
  return Boolean(data && data.status === 'UP' && data.service === 'ResolveIT');
};

const isValidDatabaseReadinessResponse = (response) => {
  if (!isValidHealthResponse(response)) {
    return false;
  }
  return response.data.database === 'UP';
};

const classifyProbeFailure = (error, checkingDatabase = false) => {
  const status = error?.response?.status;
  if (status === 502) {
    return 'The server returned HTTP 502 Bad Gateway while starting up.';
  }
  if (status === 503) {
    return checkingDatabase
      ? 'The database is still waking up or temporarily unavailable (HTTP 503).'
      : 'The server is temporarily unavailable (HTTP 503).';
  }
  if (status === 504) {
    return 'The server gateway timed out (HTTP 504).';
  }
  if (isTimeoutError(error)) {
    return checkingDatabase
      ? 'The database readiness check timed out while waiting for the server.'
      : 'The health check request timed out while waiting for the server.';
  }
  if (!error?.response) {
    return 'Unable to reach the server yet. It may still be waking up or blocked by a network/cross-origin issue.';
  }
  return `The server returned an unexpected response (HTTP ${status}).`;
};

const clearPendingDelay = () => {
  if (activeDelayTimer !== null) {
    clearTimeout(activeDelayTimer);
    activeDelayTimer = null;
  }
  if (activeDelayReject) {
    const rejectFn = activeDelayReject;
    activeDelayReject = null;
    rejectFn(Object.assign(new Error('Warm-up cancelled'), { code: 'ERR_CANCELED' }));
  }
};

const waitWithCancel = (delayMs) =>
  new Promise((resolve, reject) => {
    activeDelayReject = reject;
    activeDelayTimer = setTimeout(() => {
      activeDelayTimer = null;
      activeDelayReject = null;
      resolve();
    }, delayMs);
  });

export const cancelWarmUp = () => {
  runGeneration += 1;
  clearPendingDelay();
  if (activeAbortController) {
    activeAbortController.abort();
    activeAbortController = null;
  }
  inFlightPromise = null;
};

export const resetReadinessForTests = () => {
  cancelWarmUp();
  state = { ...INITIAL_STATE };
  listeners.clear();
};

export const markBackendUnavailable = (error) => {
  const now = Date.now();
  const message = error
    ? classifyProbeFailure(error, false)
    : 'Connection to the server was lost. Checking server availability...';
  updateState({
    status: 'starting',
    lastCheckedAt: now,
    lastReadyAt: null,
    errorMessage: message,
    lastError: error || null
  });
  return startWarmUp({ force: true });
};

/**
 * Starts a bounded two-stage warm-up sequence:
 * 1) GET /health confirms the application container is awake (no DB hit).
 * 2) GET /health/ready confirms database connectivity (bounded + server-cached).
 * Deduplicates concurrent calls and stops completely once ready (no background keep-alive pings).
 */
export const startWarmUp = (options = {}) => {
  const {
    force = false,
    maxWaitMs = MAX_STARTUP_WAIT_MS,
    requestTimeoutMs = REQUEST_TIMEOUT_MS,
    initialDelayMs = INITIAL_RETRY_DELAY_MS,
    maxDelayMs = MAX_RETRY_DELAY_MS
  } = options;

  if (!force && isReadinessFresh()) {
    return Promise.resolve(true);
  }

  if (inFlightPromise) {
    return inFlightPromise;
  }

  const generation = ++runGeneration;
  const startedAt = Date.now();

  updateState({
    status: state.status === 'unavailable' ? 'starting' : 'checking',
    attempt: 0,
    elapsedMs: 0,
    errorMessage: '',
    lastError: null
  });

  const run = async () => {
    let attempt = 0;
    let delayMs = initialDelayMs;
    let appAvailable = false;

    while (generation === runGeneration) {
      attempt += 1;
      const elapsedBefore = Date.now() - startedAt;

      const controller = new AbortController();
      activeAbortController = controller;

      updateState({
        attempt,
        elapsedMs: elapsedBefore,
        status: attempt === 1 && state.status === 'checking' ? 'checking' : 'starting'
      });

      try {
        if (!appAvailable) {
          const healthResponse = await api.get(HEALTH_ENDPOINT, {
            timeout: requestTimeoutMs,
            signal: controller.signal,
            withCredentials: false
          });

          if (generation !== runGeneration) {
            return false;
          }

          if (!isValidHealthResponse(healthResponse)) {
            updateState({
              status: 'starting',
              lastCheckedAt: Date.now(),
              elapsedMs: Date.now() - startedAt,
              errorMessage: 'The server responded, but it is not ready yet.'
            });
          } else {
            appAvailable = true;
          }
        }

        if (appAvailable) {
          const readyResponse = await api.get(READINESS_ENDPOINT, {
            timeout: requestTimeoutMs,
            signal: controller.signal,
            withCredentials: false
          });

          if (generation !== runGeneration) {
            return false;
          }

          const now = Date.now();
          if (isValidDatabaseReadinessResponse(readyResponse)) {
            updateState({
              status: 'ready',
              attempt,
              elapsedMs: now - startedAt,
              lastCheckedAt: now,
              lastReadyAt: now,
              errorMessage: '',
              lastError: null
            });
            return true;
          }

          updateState({
            status: 'starting',
            lastCheckedAt: now,
            elapsedMs: now - startedAt,
            errorMessage: 'The server is awake, but the database is not ready yet.'
          });
        }
      } catch (error) {
        if (generation !== runGeneration || isRequestCanceled(error)) {
          return false;
        }

        const status = error?.response?.status;
        if (appAvailable && (status === 502 || status === 504 || !error?.response)) {
          // App became unreachable again; re-check /health on the next attempt.
          appAvailable = false;
        }

        const now = Date.now();
        updateState({
          status: 'starting',
          lastCheckedAt: now,
          elapsedMs: now - startedAt,
          errorMessage: classifyProbeFailure(error, appAvailable),
          lastError: error
        });
      } finally {
        if (activeAbortController === controller) {
          activeAbortController = null;
        }
      }

      const elapsedAfter = Date.now() - startedAt;
      if (elapsedAfter >= maxWaitMs) {
        updateState({
          status: 'unavailable',
          elapsedMs: elapsedAfter,
          errorMessage:
            'The server is currently unavailable after waiting several minutes. Please try again in a moment, or check the service status.'
        });
        return false;
      }

      const remainingMs = maxWaitMs - elapsedAfter;
      const sleepMs = Math.min(delayMs, remainingMs);
      delayMs = Math.min(Math.round(delayMs * 1.5), maxDelayMs);

      try {
        await waitWithCancel(sleepMs);
      } catch (_) {
        return false;
      }
    }

    return false;
  };

  inFlightPromise = run().finally(() => {
    if (generation === runGeneration) {
      inFlightPromise = null;
    }
  });

  return inFlightPromise;
};

/**
 * Ensures the backend and database passed a fresh readiness check before a dependent action.
 * Never retries the caller's POST/PUT/DELETE action.
 */
export const ensureBackendReady = (options = {}) => {
  if (isReadinessFresh()) {
    return Promise.resolve(true);
  }
  return startWarmUp(options);
};
