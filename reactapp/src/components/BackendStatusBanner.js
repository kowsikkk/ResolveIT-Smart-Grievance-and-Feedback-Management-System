import React from 'react';
import { useBackendReadiness } from '../context/BackendReadinessContext';
import './BackendStatusBanner.css';

const BackendStatusBanner = () => {
  const { status, isWarmingUp, isUnavailable, attempt, errorMessage, retry } =
    useBackendReadiness();

  if (status === 'idle' || status === 'ready') {
    return null;
  }

  if (isWarmingUp) {
    return (
      <div className="backend-status-banner backend-status-warming" role="status" aria-live="polite">
        <span className="backend-status-spinner" aria-hidden="true" />
        <span className="backend-status-text">
          Starting server. Please wait...
          {attempt > 1 && (
            <span className="backend-status-subtext">
              {' '}Waking up the backend service (attempt {attempt}). You can browse freely while it starts.
            </span>
          )}
        </span>
      </div>
    );
  }

  if (isUnavailable) {
    return (
      <div className="backend-status-banner backend-status-unavailable" role="alert">
        <span className="backend-status-text">
          {errorMessage || 'Server is currently unavailable. Please try again later.'}
        </span>
        <button type="button" className="backend-status-retry-btn" onClick={retry}>
          Retry Connection
        </button>
      </div>
    );
  }

  return null;
};

export default BackendStatusBanner;
