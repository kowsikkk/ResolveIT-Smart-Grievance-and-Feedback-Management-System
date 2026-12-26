import React from 'react';
import { Navigate } from 'react-router-dom';

const getDefaultDashboardForRole = (role) => {
  if (role === 'admin') return '/admin/dashboard';
  if (role === 'officer') return '/officer/dashboard';
  return '/dashboard';
};

const ProtectedRoute = ({ children, allowedRoles }) => {
  const userId = sessionStorage.getItem('userId');
  const token = sessionStorage.getItem('token');
  const role = (sessionStorage.getItem('loginRole') || '').toLowerCase();

  if (!userId || !token) {
    return <Navigate to="/login" replace />;
  }

  if (Array.isArray(allowedRoles) && allowedRoles.length > 0) {
    const normalizedAllowed = allowedRoles.map((r) => r.toLowerCase());
    if (!role || !normalizedAllowed.includes(role)) {
      return <Navigate to={getDefaultDashboardForRole(role)} replace />;
    }
  }

  return children;
};

export default ProtectedRoute;
