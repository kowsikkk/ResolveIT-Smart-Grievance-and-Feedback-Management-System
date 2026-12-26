import React from 'react';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import Register from './Register';
import api from '../utils/axiosConfig';

const mockNavigate = jest.fn();

jest.mock(
  'react-router-dom',
  () => ({
    useNavigate: () => mockNavigate,
    Link: ({ to, children, ...props }) => <a href={to} {...props}>{children}</a>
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

describe('Register component', () => {
  beforeEach(() => {
    jest.clearAllMocks();
    sessionStorage.clear();
  });

  test('restricts public registration to User accounts only', () => {
    render(<Register />);

    expect(screen.queryByRole('option', { name: 'Admin' })).not.toBeInTheDocument();
    expect(screen.queryByRole('option', { name: 'Officer' })).not.toBeInTheDocument();
    expect(screen.getByText(/officer and admin accounts can only be created by an administrator/i)).toBeInTheDocument();
  });

  test('shows real backend error when verification email fails to send', async () => {
    api.post.mockRejectedValueOnce({
      response: {
        status: 503,
        data: { message: 'Email service is not configured on the server.' }
      }
    });

    render(<Register />);

    fireEvent.change(screen.getByPlaceholderText('Enter email'), {
      target: { value: 'alice@example.com' }
    });
    fireEvent.click(screen.getByRole('button', { name: 'Verify' }));

    expect(
      await screen.findByText(/email service is not configured on the server/i)
    ).toBeInTheDocument();
    expect(screen.queryByText(/check your email and click the verification link/i)).not.toBeInTheDocument();
  });

  test('checks backend verification status and submits verificationRequestId on register', async () => {
    api.post
      .mockResolvedValueOnce({
        data: {
          message: 'Verification email sent successfully.',
          requestId: 'req-abc',
          expiresInMinutes: 15
        }
      })
      .mockResolvedValueOnce({
        data: {
          message: 'Registration successful',
          userId: 10,
          token: 'jwt-token'
        }
      });

    api.get.mockResolvedValue({
      data: { verified: true, expired: false, used: false, valid: true }
    });

    render(<Register />);

    fireEvent.change(screen.getByPlaceholderText('Enter username'), {
      target: { value: 'alice' }
    });
    fireEvent.change(screen.getByPlaceholderText('Enter email'), {
      target: { value: 'alice@example.com' }
    });
    fireEvent.change(screen.getByPlaceholderText('Enter password'), {
      target: { value: 'Secret123!' }
    });

    fireEvent.click(screen.getByRole('button', { name: 'Verify' }));

    await waitFor(() => {
      expect(api.get).toHaveBeenCalledWith('/api/auth/verification-status', {
        params: { email: 'alice@example.com', requestId: 'req-abc' }
      });
    });

    expect(await screen.findByText(/email verified successfully/i)).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Register' }));

    await waitFor(() => {
      expect(api.post).toHaveBeenLastCalledWith('/api/auth/register', {
        username: 'alice',
        password: 'Secret123!',
        email: 'alice@example.com',
        role: 'user',
        verificationRequestId: 'req-abc'
      });
    });
    expect(sessionStorage.getItem('loginRole')).toBe('user');
  });
});
