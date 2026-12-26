import React, { createContext, useContext, useEffect, useState, useCallback, useMemo } from 'react';
import {
  subscribeReadiness,
  getReadinessState,
  startWarmUp,
  ensureBackendReady,
  markBackendUnavailable,
  cancelWarmUp
} from '../utils/backendReadiness';

const BackendReadinessContext = createContext(null);

const DEFAULT_FALLBACK_VALUE = {
  status: 'ready',
  isReady: true,
  isWarmingUp: false,
  isUnavailable: false,
  attempt: 0,
  elapsedMs: 0,
  lastCheckedAt: null,
  lastReadyAt: null,
  errorMessage: '',
  lastError: null,
  retry: async () => true,
  ensureReady: async () => true,
  markBackendUnavailable: async () => false
};

export const BackendReadinessProvider = ({ children, autoStart = true }) => {
  const [readiness, setReadiness] = useState(() => getReadinessState());

  useEffect(() => {
    const unsubscribe = subscribeReadiness(setReadiness);
    if (autoStart) {
      startWarmUp();
    }
    return () => {
      unsubscribe();
      cancelWarmUp();
    };
  }, [autoStart]);

  const retry = useCallback(() => startWarmUp({ force: true }), []);
  const ensureReady = useCallback(() => ensureBackendReady(), []);
  const reportUnavailable = useCallback((error) => markBackendUnavailable(error), []);

  const value = useMemo(
    () => ({
      ...readiness,
      isReady: readiness.status === 'ready',
      isWarmingUp: readiness.status === 'checking' || readiness.status === 'starting',
      isUnavailable: readiness.status === 'unavailable',
      retry,
      ensureReady,
      markBackendUnavailable: reportUnavailable
    }),
    [readiness, retry, ensureReady, reportUnavailable]
  );

  return (
    <BackendReadinessContext.Provider value={value}>
      {children}
    </BackendReadinessContext.Provider>
  );
};

export const useBackendReadiness = () => {
  const context = useContext(BackendReadinessContext);
  return context || DEFAULT_FALLBACK_VALUE;
};

export default BackendReadinessContext;
