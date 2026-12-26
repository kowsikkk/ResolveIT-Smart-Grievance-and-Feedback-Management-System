import React from 'react';
import { BrowserRouter as Router, Routes, Route, Navigate } from 'react-router-dom';
import Login from './components/Login';
import Register from './components/Register';
import Dashboard from './components/Dashboard';
import ComplaintForm from './components/ComplaintForm';
import Profile from './components/Profile';
import ComplaintStatus from './components/ComplaintStatus';
import AdminDashboard from './components/AdminDashboard';
import AdminComplaintDetail from './components/AdminComplaintDetail';
import EscalationDetail from './components/EscalationDetail';
import ReportsExports from './components/ReportsExports';
import OfficerDashboard from './components/OfficerDashboard';
import OfficerComplaintDetail from './components/OfficerComplaintDetail';
import EmailVerification from './components/EmailVerification';
import ProtectedRoute from './components/ProtectedRoute';
import BackendStatusBanner from './components/BackendStatusBanner';
import { BackendReadinessProvider } from './context/BackendReadinessContext';
import './App.css';

function App() {
  return (
    <BackendReadinessProvider>
      <Router>
        <div className="App">
          <BackendStatusBanner />
          <Routes>
          <Route path="/login" element={<Login />} />
          <Route path="/register" element={<Register />} />
          <Route path="/verify-email" element={<EmailVerification />} />
          <Route path="/dashboard" element={
            <ProtectedRoute>
              <Dashboard />
            </ProtectedRoute>
          } />
          <Route path="/complaint" element={<ComplaintForm />} />
          <Route path="/profile" element={
            <ProtectedRoute>
              <Profile />
            </ProtectedRoute>
          } />
          <Route path="/complaint-status/:id" element={
            <ProtectedRoute>
              <ComplaintStatus />
            </ProtectedRoute>
          } />
          <Route path="/admin/dashboard" element={
            <ProtectedRoute allowedRoles={['admin']}>
              <AdminDashboard />
            </ProtectedRoute>
          } />
          <Route path="/admin/complaint/:id" element={
            <ProtectedRoute allowedRoles={['admin']}>
              <AdminComplaintDetail />
            </ProtectedRoute>
          } />
          <Route path="/admin/escalation/:id" element={
            <ProtectedRoute allowedRoles={['admin']}>
              <EscalationDetail />
            </ProtectedRoute>
          } />
          <Route path="/admin/reports" element={
            <ProtectedRoute allowedRoles={['admin']}>
              <ReportsExports />
            </ProtectedRoute>
          } />
          <Route path="/officer/dashboard" element={
            <ProtectedRoute allowedRoles={['officer', 'admin']}>
              <OfficerDashboard />
            </ProtectedRoute>
          } />
          <Route path="/officer/complaint/:id" element={
            <ProtectedRoute allowedRoles={['officer', 'admin']}>
              <OfficerComplaintDetail />
            </ProtectedRoute>
          } />
          <Route path="/" element={<Navigate to="/login" replace />} />
        </Routes>
        </div>
      </Router>
    </BackendReadinessProvider>
  );
}

export default App;