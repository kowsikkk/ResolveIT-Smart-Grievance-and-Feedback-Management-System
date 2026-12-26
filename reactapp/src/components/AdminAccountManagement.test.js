import React from 'react';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import AdminAccountManagement from './AdminAccountManagement';
import api from '../utils/axiosConfig';

jest.mock('../utils/axiosConfig', () => ({
  __esModule: true,
  default: {
    get: jest.fn(),
    post: jest.fn(),
    delete: jest.fn()
  }
}));

describe('AdminAccountManagement component', () => {
  const sampleUsers = [
    { id: 1, username: 'boss', email: 'boss@example.com', role: 'admin', active: true },
    { id: 2, username: 'off1', email: 'off1@example.com', role: 'officer', active: true },
    { id: 3, username: 'alice', email: 'alice@example.com', role: 'user', active: true },
    { id: 4, username: 'old_off', email: 'old@example.com', role: 'officer', active: false }
  ];

  const sampleAudit = [
    {
      id: 10,
      actorUsername: 'boss',
      action: 'CREATE_ACCOUNT',
      targetUsername: 'off1',
      targetRole: 'officer',
      details: 'Account created by admin',
      createdAt: '2026-12-26T10:00:00Z'
    }
  ];

  beforeEach(() => {
    jest.clearAllMocks();
    sessionStorage.clear();
    sessionStorage.setItem('username', 'boss');
    api.get.mockImplementation((url) => {
      if (url === '/api/admin/users') return Promise.resolve({ data: sampleUsers });
      if (url === '/api/admin/audit-logs') return Promise.resolve({ data: sampleAudit });
      return Promise.reject(new Error('Unexpected URL: ' + url));
    });
  });

  test('lists all roles, disables self/last-admin/inactive deletion, and renders audit logs', async () => {
    render(<AdminAccountManagement />);

    expect((await screen.findAllByText('boss')).length).toBeGreaterThanOrEqual(1);
    expect(screen.getByText('off1')).toBeInTheDocument();
    expect(screen.getByText('alice')).toBeInTheDocument();
    expect(screen.getByText('old_off')).toBeInTheDocument();
    expect(screen.getByText('CREATE_ACCOUNT')).toBeInTheDocument();

    const deleteButtons = screen.getAllByRole('button', { name: 'Delete' });
    // boss (self & last active admin) disabled, off1 enabled, alice enabled, old_off disabled
    expect(deleteButtons[0]).toBeDisabled();
    expect(deleteButtons[1]).toBeEnabled();
    expect(deleteButtons[2]).toBeEnabled();
    expect(deleteButtons[3]).toBeDisabled();
  });

  test('creates a new officer account via form and notifies parent', async () => {
    const onAccountsChanged = jest.fn();
    api.post.mockResolvedValueOnce({
      data: { id: 5, username: 'off2', email: 'off2@example.com', role: 'officer', active: true }
    });

    render(<AdminAccountManagement onAccountsChanged={onAccountsChanged} />);
    await screen.findByText('off1');

    fireEvent.click(screen.getByRole('button', { name: /\+ create account/i }));

    fireEvent.change(screen.getByLabelText('Username'), { target: { value: 'off2' } });
    fireEvent.change(screen.getByLabelText('Email'), { target: { value: 'off2@example.com' } });
    fireEvent.change(screen.getByLabelText('Temporary Password'), { target: { value: 'SecurePass99!' } });
    fireEvent.change(screen.getByLabelText('Role'), { target: { value: 'officer' } });

    fireEvent.click(screen.getByRole('button', { name: 'Create Account' }));

    await waitFor(() => {
      expect(api.post).toHaveBeenCalledWith('/api/admin/users', {
        username: 'off2',
        email: 'off2@example.com',
        password: 'SecurePass99!',
        role: 'officer'
      });
    });
    expect(onAccountsChanged).toHaveBeenCalledTimes(1);
    expect(await screen.findByText(/created successfully/i)).toBeInTheDocument();
  });

  test('requires confirmation modal before deleting an officer account', async () => {
    const onAccountsChanged = jest.fn();
    api.delete.mockResolvedValueOnce({
      data: { message: 'Account deactivated successfully.', userId: 2, unassignedActiveComplaints: 2 }
    });

    render(<AdminAccountManagement onAccountsChanged={onAccountsChanged} />);
    await screen.findByText('off1');

    const deleteButtons = screen.getAllByRole('button', { name: 'Delete' });
    fireEvent.click(deleteButtons[1]);

    expect(screen.getByRole('dialog')).toBeInTheDocument();
    expect(screen.getByText(/open complaints assigned to this officer will be unassigned/i)).toBeInTheDocument();
    expect(api.delete).not.toHaveBeenCalled();

    fireEvent.click(screen.getByRole('button', { name: 'Confirm Delete' }));

    await waitFor(() => {
      expect(api.delete).toHaveBeenCalledWith('/api/admin/users/2');
    });
    expect(onAccountsChanged).toHaveBeenCalledTimes(1);
    expect(await screen.findByText(/2 active complaint\(s\) were unassigned/i)).toBeInTheDocument();
  });
});
