import React, { useState, useEffect, useRef, useCallback } from 'react';
import api from '../utils/axiosConfig';
import { useBackendReadiness } from '../context/BackendReadinessContext';
import { getApiErrorMessage, isBackendStartupError } from '../utils/errorMessages';
import './AdminAccountManagement.css';

const AdminAccountManagement = ({ onAccountsChanged }) => {
  const { isReady, ensureReady, markBackendUnavailable } = useBackendReadiness();
  const [users, setUsers] = useState([]);
  const [auditLogs, setAuditLogs] = useState([]);
  const [roleFilter, setRoleFilter] = useState('all');
  const [loading, setLoading] = useState(true);
  const [feedback, setFeedback] = useState({ type: '', text: '' });
  const [showCreateForm, setShowCreateForm] = useState(false);
  const [newUsername, setNewUsername] = useState('');
  const [newEmail, setNewEmail] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [newRole, setNewRole] = useState('officer');
  const [isCreating, setIsCreating] = useState(false);
  const [pendingDelete, setPendingDelete] = useState(null);
  const [isDeleting, setIsDeleting] = useState(false);
  const creatingRef = useRef(false);
  const deletingRef = useRef(false);

  const currentUsername = (sessionStorage.getItem('username') || '').toLowerCase();

  const fetchAccountData = useCallback(async () => {
    try {
      const [usersRes, auditRes] = await Promise.all([
        api.get('/api/admin/users'),
        api.get('/api/admin/audit-logs')
      ]);
      setUsers(Array.isArray(usersRes.data) ? usersRes.data : []);
      setAuditLogs(Array.isArray(auditRes.data) ? auditRes.data : []);
    } catch (error) {
      if (isBackendStartupError(error)) {
        markBackendUnavailable(error);
      }
      setFeedback({
        type: 'error',
        text: getApiErrorMessage(error, {
          fallback: 'Unable to load account management data.'
        })
      });
    } finally {
      setLoading(false);
    }
  }, [markBackendUnavailable]);

  useEffect(() => {
    fetchAccountData();
  }, [fetchAccountData]);

  const activeAdminCount = users.filter(
    (u) => u.active && (u.role || '').toLowerCase() === 'admin'
  ).length;

  const filteredUsers = users.filter((u) => {
    if (roleFilter === 'all') return true;
    return (u.role || '').toLowerCase() === roleFilter;
  });

  const canDeleteUser = (user) => {
    if (!user.active) return false;
    if ((user.username || '').toLowerCase() === currentUsername) return false;
    if ((user.role || '').toLowerCase() === 'admin' && activeAdminCount <= 1) return false;
    return true;
  };

  const getDeleteDisabledReason = (user) => {
    if (!user.active) return 'Already deactivated';
    if ((user.username || '').toLowerCase() === currentUsername) {
      return 'You cannot delete your own account';
    }
    if ((user.role || '').toLowerCase() === 'admin' && activeAdminCount <= 1) {
      return 'Cannot delete the last active Admin account';
    }
    return '';
  };

  const handleCreateAccount = async (e) => {
    e.preventDefault();
    if (creatingRef.current) return;

    const trimmedUsername = newUsername.trim();
    const trimmedEmail = newEmail.trim();
    if (trimmedUsername.length < 3) {
      setFeedback({ type: 'error', text: 'Username must be at least 3 characters.' });
      return;
    }
    if (newPassword.length < 8) {
      setFeedback({ type: 'error', text: 'Password must be at least 8 characters.' });
      return;
    }

    creatingRef.current = true;
    setIsCreating(true);
    setFeedback({ type: '', text: '' });

    try {
      const ready = await ensureReady();
      if (!ready) {
        setFeedback({ type: 'error', text: 'Server is currently unavailable. Please wait and try again.' });
        return;
      }

      await api.post('/api/admin/users', {
        username: trimmedUsername,
        email: trimmedEmail,
        password: newPassword,
        role: newRole
      });

      setNewUsername('');
      setNewEmail('');
      setNewPassword('');
      setNewRole('officer');
      setShowCreateForm(false);
      setFeedback({
        type: 'success',
        text: `Account "${trimmedUsername}" (${newRole}) created successfully.`
      });
      await fetchAccountData();
      if (onAccountsChanged) onAccountsChanged();
    } catch (error) {
      if (isBackendStartupError(error)) {
        markBackendUnavailable(error);
      }
      setFeedback({
        type: 'error',
        text: getApiErrorMessage(error, {
          fallback: 'Unable to create account. Please check all fields and try again.'
        })
      });
    } finally {
      creatingRef.current = false;
      setIsCreating(false);
    }
  };

  const handleConfirmDelete = async () => {
    if (!pendingDelete || deletingRef.current) return;

    deletingRef.current = true;
    setIsDeleting(true);
    setFeedback({ type: '', text: '' });

    try {
      const ready = await ensureReady();
      if (!ready) {
        setFeedback({ type: 'error', text: 'Server is currently unavailable. Please wait and try again.' });
        return;
      }

      const response = await api.delete(`/api/admin/users/${pendingDelete.id}`);
      const unassigned = response.data?.unassignedActiveComplaints || 0;
      const suffix =
        unassigned > 0
          ? ` ${unassigned} active complaint(s) were unassigned for reassignment.`
          : '';
      setFeedback({
        type: 'success',
        text: `Account "${pendingDelete.username}" deactivated.${suffix}`
      });
      setPendingDelete(null);
      await fetchAccountData();
      if (onAccountsChanged) onAccountsChanged();
    } catch (error) {
      if (isBackendStartupError(error)) {
        markBackendUnavailable(error);
      }
      setFeedback({
        type: 'error',
        text: getApiErrorMessage(error, {
          fallback: 'Unable to delete account. Please try again.'
        })
      });
      setPendingDelete(null);
    } finally {
      deletingRef.current = false;
      setIsDeleting(false);
    }
  };

  return (
    <div className="dashboard-card account-mgmt-card">
      <div className="card-header">
        <h2>Account Management ({filteredUsers.length})</h2>
        <div className="filter-controls">
          <select
            aria-label="Filter accounts by role"
            value={roleFilter}
            onChange={(e) => setRoleFilter(e.target.value)}
            className="filter-select"
          >
            <option value="all">All Roles</option>
            <option value="user">Users</option>
            <option value="officer">Officers</option>
            <option value="admin">Admins</option>
          </select>
          <button
            type="button"
            className="account-toggle-create-btn"
            onClick={() => setShowCreateForm((prev) => !prev)}
          >
            {showCreateForm ? 'Close Form' : '+ Create Account'}
          </button>
        </div>
      </div>

      {feedback.text && (
        <div
          className={`account-feedback ${feedback.type === 'error' ? 'is-error' : 'is-success'}`}
          role={feedback.type === 'error' ? 'alert' : 'status'}
        >
          {feedback.text}
        </div>
      )}

      {showCreateForm && (
        <form onSubmit={handleCreateAccount} className="create-account-form">
          <div className="create-account-grid">
            <div className="create-account-field">
              <label htmlFor="admin-new-username">Username</label>
              <input
                id="admin-new-username"
                type="text"
                value={newUsername}
                onChange={(e) => setNewUsername(e.target.value)}
                placeholder="Min 3 characters"
                minLength={3}
                maxLength={50}
                required
              />
            </div>
            <div className="create-account-field">
              <label htmlFor="admin-new-email">Email</label>
              <input
                id="admin-new-email"
                type="email"
                value={newEmail}
                onChange={(e) => setNewEmail(e.target.value)}
                placeholder="user@example.com"
                required
              />
            </div>
            <div className="create-account-field">
              <label htmlFor="admin-new-password">Temporary Password</label>
              <input
                id="admin-new-password"
                type="password"
                value={newPassword}
                onChange={(e) => setNewPassword(e.target.value)}
                placeholder="Min 8 characters"
                minLength={8}
                required
                autoComplete="new-password"
              />
            </div>
            <div className="create-account-field">
              <label htmlFor="admin-new-role">Role</label>
              <select
                id="admin-new-role"
                value={newRole}
                onChange={(e) => setNewRole(e.target.value)}
                required
              >
                <option value="user">User</option>
                <option value="officer">Officer</option>
                <option value="admin">Admin</option>
              </select>
            </div>
          </div>
          <div className="create-account-actions">
            <button
              type="submit"
              className="account-create-submit-btn"
              disabled={!isReady || isCreating}
            >
              {isCreating ? 'Creating...' : 'Create Account'}
            </button>
          </div>
        </form>
      )}

      {loading ? (
        <p className="account-muted">Loading accounts...</p>
      ) : filteredUsers.length === 0 ? (
        <p className="account-muted">No accounts found.</p>
      ) : (
        <div className="accounts-table-wrapper">
          <table className="accounts-table">
            <thead>
              <tr>
                <th>Username</th>
                <th>Email</th>
                <th>Role</th>
                <th>Status</th>
                <th>Action</th>
              </tr>
            </thead>
            <tbody>
              {filteredUsers.map((user) => {
                const isSelf = (user.username || '').toLowerCase() === currentUsername;
                const deletable = canDeleteUser(user);
                const disabledReason = getDeleteDisabledReason(user);
                return (
                  <tr key={user.id} className={user.active ? '' : 'account-row-inactive'}>
                    <td>
                      {user.username}
                      {isSelf && <span className="account-self-tag">You</span>}
                    </td>
                    <td>{user.email || '-'}</td>
                    <td>
                      <span className={`account-role-badge role-${(user.role || 'user').toLowerCase()}`}>
                        {user.role}
                      </span>
                    </td>
                    <td>
                      <span className={`account-status-badge ${user.active ? 'active' : 'inactive'}`}>
                        {user.active ? 'Active' : 'Deactivated'}
                      </span>
                    </td>
                    <td>
                      <button
                        type="button"
                        className="account-delete-btn"
                        disabled={!isReady || !deletable}
                        title={disabledReason || `Delete ${user.username}`}
                        onClick={() => setPendingDelete(user)}
                      >
                        Delete
                      </button>
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}

      {auditLogs.length > 0 && (
        <div className="audit-log-section">
          <h3>Recent Account Activity</h3>
          <ul className="audit-log-list">
            {auditLogs.slice(0, 8).map((entry) => (
              <li key={entry.id} className="audit-log-item">
                <span className="audit-action">{entry.action}</span>
                <span className="audit-summary">
                  <strong>{entry.actorUsername}</strong> → {entry.targetUsername} ({entry.targetRole})
                  {entry.details ? ` — ${entry.details}` : ''}
                </span>
                <span className="audit-time">
                  {entry.createdAt ? new Date(entry.createdAt).toLocaleString() : ''}
                </span>
              </li>
            ))}
          </ul>
        </div>
      )}

      {pendingDelete && (
        <div className="account-modal-overlay" role="dialog" aria-modal="true" aria-labelledby="delete-account-title">
          <div className="account-modal">
            <h3 id="delete-account-title">Confirm Account Deletion</h3>
            <p>
              Are you sure you want to deactivate <strong>{pendingDelete.username}</strong> ({pendingDelete.role})?
            </p>
            <p className="account-modal-note">
              This immediately prevents login and invalidates any active session tokens. Complaint history is preserved.
              {(pendingDelete.role || '').toLowerCase() === 'officer' &&
                ' Open complaints assigned to this officer will be unassigned for reassignment.'}
            </p>
            <div className="account-modal-actions">
              <button
                type="button"
                className="account-modal-cancel-btn"
                onClick={() => setPendingDelete(null)}
                disabled={isDeleting}
              >
                Cancel
              </button>
              <button
                type="button"
                className="account-modal-confirm-btn"
                onClick={handleConfirmDelete}
                disabled={isDeleting}
              >
                {isDeleting ? 'Deactivating...' : 'Confirm Delete'}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};

export default AdminAccountManagement;
