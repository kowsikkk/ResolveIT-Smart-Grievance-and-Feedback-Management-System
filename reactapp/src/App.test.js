import React from 'react';
import { render, screen, waitFor } from '@testing-library/react';
import App from './App';
import api from './utils/axiosConfig';
import { resetReadinessForTests } from './utils/backendReadiness';

jest.mock(
  'react-router-dom',
  () => ({
    BrowserRouter: ({ children }) => <div>{children}</div>,
    Routes: ({ children }) => <div>{children}</div>,
    Route: ({ path, element }) => (path === '/login' ? element : null),
    Navigate: () => null,
    useNavigate: () => jest.fn(),
    useLocation: () => ({ state: {} }),
    useParams: () => ({ id: '1' }),
    useSearchParams: () => [new URLSearchParams()],
    Link: ({ to, children, ...props }) => <a href={to} {...props}>{children}</a>
  }),
  { virtual: true }
);

jest.mock('./utils/axiosConfig', () => ({
  __esModule: true,
  API_BASE_URL: 'http://localhost:8080',
  default: {
    get: jest.fn(),
    post: jest.fn(),
    put: jest.fn()
  }
}));

describe('App root', () => {
  beforeEach(() => {
    jest.clearAllMocks();
    sessionStorage.clear();
    resetReadinessForTests();
  });

  test('renders ResolveIT login screen and enables login once backend and database are ready', async () => {
    api.get.mockImplementation((url) => {
      if (url === '/health') {
        return Promise.resolve({ status: 200, data: { status: 'UP', service: 'ResolveIT' } });
      }
      if (url === '/health/ready') {
        return Promise.resolve({
          status: 200,
          data: { status: 'UP', service: 'ResolveIT', database: 'UP' }
        });
      }
      return Promise.reject(new Error('Unexpected URL: ' + url));
    });

    render(<App />);

    expect(screen.getByText('ResolveIT')).toBeInTheDocument();
    expect(screen.getByText('Welcome Back')).toBeInTheDocument();

    await waitFor(() => {
      expect(screen.getByRole('button', { name: 'Login' })).toBeEnabled();
    });
    expect(api.get).toHaveBeenCalledWith('/health', expect.objectContaining({ withCredentials: false }));
    expect(api.get).toHaveBeenCalledWith(
      '/health/ready',
      expect.objectContaining({ withCredentials: false })
    );
  });
});
