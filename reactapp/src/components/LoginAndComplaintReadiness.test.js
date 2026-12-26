import React from 'react';
import { render, screen, fireEvent, waitFor, act } from '@testing-library/react';
import Login from './Login';
import ComplaintForm from './ComplaintForm';
import BackendStatusBanner from './BackendStatusBanner';
import { BackendReadinessProvider } from '../context/BackendReadinessContext';
import api from '../utils/axiosConfig';
import { resetReadinessForTests } from '../utils/backendReadiness';

const mockNavigate = jest.fn();

jest.mock(
  'react-router-dom',
  () => ({
    useNavigate: () => mockNavigate,
    useLocation: () => ({ state: { from: '/login' } }),
    Link: ({ to, children, ...props }) => <a href={to} {...props}>{children}</a>
  }),
  { virtual: true }
);

jest.mock('../utils/axiosConfig', () => ({
  __esModule: true,
  default: {
    get: jest.fn(),
    post: jest.fn()
  }
}));

const HEALTH_UP = { status: 200, data: { status: 'UP', service: 'ResolveIT' } };
const DB_READY = { status: 200, data: { status: 'UP', service: 'ResolveIT', database: 'UP' } };

const mockReadyBackend = () => {
  api.get.mockImplementation((url) => {
    if (url === '/health') return Promise.resolve(HEALTH_UP);
    if (url === '/health/ready') return Promise.resolve(DB_READY);
    return Promise.reject(new Error('Unexpected URL: ' + url));
  });
};

describe('Backend readiness UI integration', () => {
  beforeEach(() => {
    jest.clearAllMocks();
    sessionStorage.clear();
    resetReadinessForTests();
  });

  test('shows warming banner and disables Login until /health and /health/ready return UP', async () => {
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

    render(
      <BackendReadinessProvider>
        <BackendStatusBanner />
        <Login />
      </BackendReadinessProvider>
    );

    expect(screen.getByText(/Starting server\. Please wait\.\.\./i)).toBeInTheDocument();
    const loginBtn = screen.getByRole('button', { name: /starting server/i });
    expect(loginBtn).toBeDisabled();

    resolveHealth(HEALTH_UP);

    await waitFor(() => {
      expect(screen.getByRole('button', { name: 'Login' })).toBeEnabled();
    });
    expect(screen.queryByText(/Starting server\. Please wait\.\.\./i)).not.toBeInTheDocument();
  });

  test('preserves Login inputs on 502 and does not auto-retry POST', async () => {
    mockReadyBackend();
    api.post.mockRejectedValueOnce({ response: { status: 502 } });

    render(
      <BackendReadinessProvider>
        <Login />
      </BackendReadinessProvider>
    );

    const userInput = screen.getByPlaceholderText('Enter your username');
    const pwInput = screen.getByPlaceholderText('Enter your password');

    fireEvent.change(userInput, { target: { value: 'alice' } });
    fireEvent.change(pwInput, { target: { value: 'secret123' } });

    const loginBtn = await screen.findByRole('button', { name: 'Login' });
    await waitFor(() => expect(loginBtn).toBeEnabled());

    fireEvent.click(loginBtn);

    expect(await screen.findByText(/HTTP 502/i)).toBeInTheDocument();
    expect(userInput.value).toBe('alice');
    expect(pwInput.value).toBe('secret123');
    expect(api.post).toHaveBeenCalledTimes(1);
  });

  test('prevents duplicate login POSTs on rapid double submission', async () => {
    mockReadyBackend();

    let resolveLogin;
    api.post.mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          resolveLogin = resolve;
        })
    );

    render(
      <BackendReadinessProvider>
        <Login />
      </BackendReadinessProvider>
    );

    fireEvent.change(screen.getByPlaceholderText('Enter your username'), {
      target: { value: 'alice' }
    });
    fireEvent.change(screen.getByPlaceholderText('Enter your password'), {
      target: { value: 'secret123' }
    });

    const loginBtn = await screen.findByRole('button', { name: 'Login' });
    await waitFor(() => expect(loginBtn).toBeEnabled());

    fireEvent.click(loginBtn);
    fireEvent.click(loginBtn);

    await waitFor(() => {
      expect(api.post).toHaveBeenCalledTimes(1);
    });

    resolveLogin({ data: { userId: 1, token: 'tok' } });
    await waitFor(() => {
      expect(mockNavigate).toHaveBeenCalledWith('/dashboard');
    });
  });

  test('shows Retry Connection when backend is unavailable and triggers fresh warm-up', async () => {
    api.get.mockRejectedValueOnce({ response: { status: 502 } });

    render(
      <BackendReadinessProvider autoStart={false}>
        <BackendStatusBanner />
        <Login />
      </BackendReadinessProvider>
    );

    const { startWarmUp } = require('../utils/backendReadiness');
    await act(async () => {
      await startWarmUp({ initialDelayMs: 5, maxDelayMs: 5, maxWaitMs: 1 });
    });

    const retryBtn = await screen.findByRole('button', { name: 'Retry Connection' });
    expect(retryBtn).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Server Unavailable' })).toBeDisabled();

    mockReadyBackend();
    fireEvent.click(retryBtn);

    await waitFor(() => {
      expect(screen.getByRole('button', { name: 'Login' })).toBeEnabled();
    });
  });

  test('preserves ComplaintForm inputs on failure and does not auto-retry POST', async () => {
    mockReadyBackend();
    api.post.mockRejectedValueOnce({ message: 'Network Error' });

    render(
      <BackendReadinessProvider>
        <ComplaintForm />
      </BackendReadinessProvider>
    );

    const titleInput = screen.getByPlaceholderText('Enter complaint title');
    const descInput = screen.getByPlaceholderText('Describe your complaint in detail');
    const selects = screen.getAllByRole('combobox');

    fireEvent.change(titleInput, { target: { value: 'Water outage' } });
    fireEvent.change(descInput, { target: { value: 'No water since morning' } });
    fireEvent.change(selects[0], { target: { value: 'Water' } });
    fireEvent.change(selects[1], { target: { value: 'High' } });

    const submitBtn = await screen.findByRole('button', { name: 'Submit Complaint' });
    await waitFor(() => expect(submitBtn).toBeEnabled());

    fireEvent.click(submitBtn);

    expect(await screen.findByRole('alert')).toHaveTextContent(/could not reach the server/i);
    expect(titleInput.value).toBe('Water outage');
    expect(descInput.value).toBe('No water since morning');
    expect(api.post).toHaveBeenCalledTimes(1);
  });
});
