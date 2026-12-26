import axios from 'axios';

export const API_BASE_URL =
  process.env.REACT_APP_API_URL || 'https://resolveit-backend-kg8l.onrender.com';

const api = axios.create({
  baseURL: API_BASE_URL,
  timeout: 30000
});

const isPublicNoAuthEndpoint = (url = '') => {
  const normalized = url.toLowerCase();
  return (
    normalized === '/api/complaints/submit' ||
    normalized === '/health' ||
    normalized === '/health/ready'
  );
};

api.interceptors.request.use(
  (config) => {
    if (isPublicNoAuthEndpoint(config.url)) {
      return config;
    }
    const token = sessionStorage.getItem('token');
    if (token) {
      config.headers.Authorization = `Bearer ${token}`;
    }
    return config;
  },
  (error) => {
    return Promise.reject(error);
  }
);

api.interceptors.response.use(
  (response) => response,
  (error) => {
    const requestUrl = (error.config?.url || '').toLowerCase();
    const isAuthOrHealth =
      requestUrl.startsWith('/api/auth/') ||
      requestUrl === '/health' ||
      requestUrl === '/health/ready';

    if (error.response?.status === 401 && !isAuthOrHealth) {
      sessionStorage.removeItem('token');
      sessionStorage.removeItem('userId');
      window.location.href = '/';
    }
    return Promise.reject(error);
  }
);

export default api;