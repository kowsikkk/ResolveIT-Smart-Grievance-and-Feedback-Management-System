export const isRequestCanceled = (error) => {
  if (!error) return false;
  return error.code === 'ERR_CANCELED' || error.name === 'CanceledError' || error.name === 'AbortError';
};

export const isTimeoutError = (error) => {
  if (!error) return false;
  if (error.code === 'ECONNABORTED' || error.code === 'ETIMEDOUT') return true;
  const message = typeof error.message === 'string' ? error.message.toLowerCase() : '';
  return message.includes('timeout');
};

export const isBackendStartupError = (error) => {
  if (!error || isRequestCanceled(error)) return false;
  const status = error.response?.status;
  if (status === 502 || status === 503 || status === 504) return true;
  if (isTimeoutError(error)) return true;
  if (!error.response) return true;
  return false;
};

/**
 * Produces a safe, user-facing message without assuming every network failure is CORS
 * and without exposing internal configuration, stack traces, or secrets.
 */
export const getApiErrorMessage = (error, options = {}) => {
  const {
    context = 'request',
    fallback = 'Unable to complete your request. Please try again.'
  } = options;

  if (!error) return fallback;
  if (isRequestCanceled(error)) {
    return 'Request was cancelled. Please try again.';
  }

  const status = error.response?.status;
  const serverMessage =
    typeof error.response?.data?.message === 'string' && error.response.data.message.trim()
      ? error.response.data.message.trim()
      : null;

  if (status === 502) {
    return 'The server is temporarily unavailable or still starting up (HTTP 502). Please wait a moment and try again.';
  }

  if (status === 503) {
    if (context === 'email-verification' && serverMessage) {
      return serverMessage;
    }
    return 'The service is temporarily unavailable (HTTP 503). It may still be starting up—please wait and try again.';
  }

  if (status === 504) {
    return 'The server took too long to respond (HTTP 504). Please try again shortly.';
  }

  if (status === 429) {
    return serverMessage || 'Too many requests. Please wait a moment before trying again.';
  }

  if (status === 401) {
    if (context === 'login') {
      return 'Invalid username, password, or role.';
    }
    return 'Your session has expired. Please log in again.';
  }

  if (status === 404) {
    if (context === 'login') {
      return 'User not found. Please check your credentials.';
    }
    return 'The requested resource was not found.';
  }

  if (status === 409 && serverMessage) {
    return serverMessage;
  }

  if (status === 400 && serverMessage) {
    return serverMessage;
  }

  if (status >= 500) {
    if (context === 'email-verification' && serverMessage && !isLikelyInternalError(serverMessage)) {
      return serverMessage;
    }
    return 'A server or database error occurred. Please try again later.';
  }

  if (isTimeoutError(error)) {
    return 'The request timed out while waiting for the server. The server may still be starting up—please wait and try again.';
  }

  if (!error.response) {
    return 'Could not reach the server. It may still be starting up, temporarily offline, or your connection/browser blocked the response. Please wait a moment and try again.';
  }

  if (serverMessage && !isLikelyInternalError(serverMessage)) {
    return serverMessage;
  }

  return fallback;
};

const isLikelyInternalError = (message) => {
  const lower = message.toLowerCase();
  return (
    lower.includes('exception') ||
    lower.includes('stack') ||
    lower.includes('sql') ||
    lower.includes('jdbc') ||
    lower.includes('hibernate') ||
    lower.includes('password') ||
    lower.includes('secret')
  );
};
