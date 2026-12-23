import React from 'react';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import EmailVerification from './EmailVerification';
import api from '../utils/axiosConfig';

const mockNavigate = jest.fn();
let mockSearchParams = new URLSearchParams();

jest.mock(
  'react-router-dom',
  () => ({
    useNavigate: () => mockNavigate,
    useSearchParams: () => [mockSearchParams]
  }),
  { virtual: true }
);

jest.mock('../utils/axiosConfig', () => ({
  __esModule: true,
  default: {
    post: jest.fn(),
    get: jest.fn()
  }
}));

describe('EmailVerification component', () => {
  beforeEach(() => {
    jest.clearAllMocks();
    mockSearchParams = new URLSearchParams();
  });

  test('verifies email through backend API and shows success only on verified response', async () => {
    mockSearchParams = new URLSearchParams('token=abc123&email=user@example.com');
    api.post.mockResolvedValueOnce({
      data: { verified: true, message: 'Email verified successfully!' }
    });

    render(<EmailVerification />);

    expect(screen.getByText('user@example.com')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: /verify email/i }));

    await waitFor(() => {
      expect(api.post).toHaveBeenCalledWith('/api/auth/verify-email', {
        email: 'user@example.com',
        token: 'abc123'
      });
    });

    expect(await screen.findByText(/email verified successfully!/i)).toBeInTheDocument();
  });

  test('shows error message when backend rejects expired or invalid token', async () => {
    mockSearchParams = new URLSearchParams('token=expired&email=user@example.com');
    api.post.mockRejectedValueOnce({
      response: {
        status: 400,
        data: { verified: false, message: 'This verification link has expired. Please request a new one.' }
      }
    });

    render(<EmailVerification />);

    fireEvent.click(screen.getByRole('button', { name: /verify email/i }));

    expect(await screen.findByText(/verification failed/i)).toBeInTheDocument();
    expect(screen.getByText(/this verification link has expired/i)).toBeInTheDocument();
    expect(screen.queryByText(/email verified successfully!/i)).not.toBeInTheDocument();
  });

  test('shows invalid link message when query parameters are missing', () => {
    render(<EmailVerification />);

    expect(screen.getByText(/invalid verification link/i)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /verify email/i })).not.toBeInTheDocument();
  });
});
