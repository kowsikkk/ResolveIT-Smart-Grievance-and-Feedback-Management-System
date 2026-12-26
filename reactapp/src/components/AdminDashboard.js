import React, { useState, useEffect } from 'react';
import { useNavigate } from 'react-router-dom';
import api from '../utils/axiosConfig';
import PriorityPieChart from './PriorityPieChart';
import CategoryChart from './CategoryChart';
import AdminAccountManagement from './AdminAccountManagement';
import './Dashboard.css';
import './AdminDashboard.css';

const AdminDashboard = () => {
  const [complaints, setComplaints] = useState([]);
  const [escalatedComplaints, setEscalatedComplaints] = useState([]);
  const [officers, setOfficers] = useState([]);
  const [stats, setStats] = useState({ total: 0, new: 0, inProgress: 0, resolved: 0 });
  const [filter, setFilter] = useState('all');
  const [priorityFilter, setPriorityFilter] = useState('all');
  const [message, setMessage] = useState('');
  const navigate = useNavigate();

  const getDaysRemaining = (complaint) => {
    const daysSinceCreated = Math.floor((new Date() - new Date(complaint.createdAt)) / (1000 * 60 * 60 * 24));
    const escalationDays = complaint.escalationDays !== null && complaint.escalationDays !== undefined ? complaint.escalationDays : 30;
    return escalationDays - daysSinceCreated;
  };

  useEffect(() => {
    fetchComplaints();
    fetchOfficers();
    fetchStats();
    fetchEscalatedComplaints();
  }, [filter, priorityFilter]);

  const fetchComplaints = async () => {
    try {
      const response = await api.get('/api/admin/complaints');
      let filteredComplaints = response.data;
      if (filter !== 'all') {
        filteredComplaints = filteredComplaints.filter(c => c.status === filter);
      }
      if (priorityFilter !== 'all') {
        filteredComplaints = filteredComplaints.filter(c => c.priority === priorityFilter);
      }
      filteredComplaints.sort((a, b) => new Date(b.createdAt) - new Date(a.createdAt));
      setComplaints(filteredComplaints);
    } catch (error) {
      console.error('Error fetching complaints from database:', error);
      
      const demoComplaints = [
        {
          id: 1,
          subject: 'Water Supply Issue',
          description: 'No water supply for 3 days in our area',
          category: 'Water',
          priority: 'High',
          status: 'New',
          submissionType: 'Public',
          createdAt: new Date().toISOString(),
          assignedTo: null,
          user: { username: 'john_doe', email: 'john@example.com' }
        },
        {
          id: 2,
          subject: 'Road Repair Needed on Main Street',
          description: 'Multiple potholes causing traffic issues',
          category: 'Roads',
          priority: 'Medium',
          status: 'IN PROGRESS',
          submissionType: 'Public',
          createdAt: new Date(Date.now() - 1 * 24 * 60 * 60 * 1000).toISOString(),
          assignedTo: { id: 1, username: 'officer1' },
          user: { username: 'jane_smith', email: 'jane@example.com' }
        },
        {
          id: 3,
          subject: 'Streetlight Not Working',
          description: 'Streetlight has been out for a week',
          category: 'Electricity',
          priority: 'Low',
          status: 'IN PROGRESS',
          submissionType: 'Anonymous',
          createdAt: new Date(Date.now() - 3 * 24 * 60 * 60 * 1000).toISOString(),
          assignedTo: { id: 2, username: 'officer2' },
          user: null
        },
        {
          id: 4,
          subject: 'Garbage Collection Issue',
          description: 'Garbage not collected for 5 days',
          category: 'Sanitation',
          priority: 'High',
          status: 'Resolved',
          submissionType: 'Public',
          createdAt: new Date(Date.now() - 5 * 24 * 60 * 60 * 1000).toISOString(),
          assignedTo: { id: 1, username: 'officer1' },
          user: { username: 'mike_wilson', email: 'mike@example.com' }
        },
        {
          id: 5,
          subject: 'Traffic Signal Malfunction',
          description: 'Traffic light stuck on red for 2 hours',
          category: 'Traffic',
          priority: 'High',
          status: 'New',
          submissionType: 'Public',
          createdAt: new Date(Date.now() - 4 * 60 * 60 * 1000).toISOString(),
          assignedTo: null,
          user: { username: 'sarah_jones', email: 'sarah@example.com' }
        }
      ];
      
      let filteredComplaints = demoComplaints;
      if (filter !== 'all') {
        filteredComplaints = filteredComplaints.filter(c => c.status === filter);
      }
      if (priorityFilter !== 'all') {
        filteredComplaints = filteredComplaints.filter(c => c.priority === priorityFilter);
      }
      filteredComplaints.sort((a, b) => new Date(b.createdAt) - new Date(a.createdAt));
      setComplaints(filteredComplaints);
    }
  };

  const fetchOfficers = async () => {
    try {
      const response = await api.get('/api/admin/officers');
      setOfficers(response.data);
    } catch (error) {
      console.error('Error fetching officers from database:', error);
      setOfficers([
        { id: 1, username: 'officer1', email: 'officer1@example.com' },
        { id: 2, username: 'officer2', email: 'officer2@example.com' },
        { id: 3, username: 'officer3', email: 'officer3@example.com' }
      ]);
    }
  };

  const fetchStats = async () => {
    try {
      const response = await api.get('/api/admin/complaints/stats');
      setStats(response.data);
    } catch (error) {
      console.error('Error fetching stats from database:', error);
      setStats({
        total: 5,
        new: 2,
        inProgress: 1,
        resolved: 1
      });
    }
  };

  const fetchEscalatedComplaints = async () => {
    try {
      const response = await api.get('/api/admin/complaints/escalated');
      setEscalatedComplaints(response.data.filter(c => c.status === 'IN PROGRESS'));
    } catch (error) {
      console.error('Error fetching escalated complaints:', error);
      
      const demoEscalated = [
        {
          id: 6,
          subject: 'Persistent Water Leakage',
          description: 'Water pipe leaking for over 10 days, no action taken',
          category: 'Water',
          priority: 'High',
          status: 'IN PROGRESS',
          submissionType: 'Public',
          createdAt: new Date(Date.now() - 5 * 24 * 60 * 60 * 1000).toISOString(),
          assignedTo: { id: 1, username: 'officer1' },
          user: { username: 'alex_brown', email: 'alex@example.com' },
          daysOverdue: 3
        },
        {
          id: 7,
          subject: 'Unresolved Noise Complaint',
          description: 'Construction noise complaint filed 3 days ago',
          category: 'Noise',
          priority: 'Medium',
          status: 'IN PROGRESS',
          submissionType: 'Public',
          createdAt: new Date(Date.now() - 3 * 24 * 60 * 60 * 1000).toISOString(),
          assignedTo: { id: 2, username: 'officer2' },
          user: { username: 'lisa_white', email: 'lisa@example.com' },
          daysOverdue: 1
        }
      ];
      
      setEscalatedComplaints(demoEscalated);
    }
  };

  const handleAssignComplaint = async (complaintId, officerId) => {
    try {
      await api.put(`/api/admin/complaints/${complaintId}/assign`, { officerId });
      const officer = officers.find(o => o.id == officerId);
      setMessage(`Complaint #${complaintId} assigned to ${officer?.username || 'Officer'}`);
      
      fetchComplaints();
      setTimeout(() => setMessage(''), 3000);
    } catch (error) {
      console.error('Error assigning complaint:', error);
      setMessage('Error assigning complaint. Please try again.');
      setTimeout(() => setMessage(''), 3000);
    }
  };

  const handleStatusUpdate = async (complaintId, newStatus) => {
    try {
      await api.put(`/api/admin/complaints/${complaintId}/status`, { status: newStatus });
      setMessage(`Complaint #${complaintId} status updated to ${newStatus}`);
      
      fetchComplaints();
      fetchStats();
      fetchEscalatedComplaints();
      setTimeout(() => setMessage(''), 3000);
    } catch (error) {
      console.error('Error updating complaint status:', error);
      setMessage('Error updating status. Please try again.');
      setTimeout(() => setMessage(''), 3000);
    }
  };

  const handleLogout = () => {
    sessionStorage.removeItem('userId');
    sessionStorage.removeItem('token');
    sessionStorage.removeItem('username');
    sessionStorage.removeItem('loginRole');
    navigate('/login');
  };

  return (
    <div className="dashboard-container admin-dashboard">
      <div className="dashboard-header">
        <h1>Admin Dashboard</h1>
        <div className="header-actions">
          <button onClick={() => navigate('/admin/reports')} className="generate-btn">
            <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor">
              <path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/>
              <polyline points="7,10 12,15 17,10"/>
              <line x1="12" y1="15" x2="12" y2="3"/>
            </svg>
            Generate
          </button>
          <button onClick={handleLogout} className="logout-btn">Logout</button>
          <div className="profile-avatar" onClick={() => {
            sessionStorage.setItem('loginRole', 'admin');
            navigate('/profile');
          }}>
            <span>{sessionStorage.getItem('username')?.charAt(0).toUpperCase() || 'A'}</span>
          </div>
        </div>
      </div>

      {message && <div className="success-message">{message}</div>}
      
      <div className="dashboard-content">
        <div className="dashboard-card">
          <h2>Statistics Overview</h2>
          <div className="stats-grid">
            <div className="stat-item">
              <span className="stat-label">Total</span>
              <span className="stat-value">{stats.total || 0}</span>
            </div>
            <div className="stat-item">
              <span className="stat-label">New</span>
              <span className="stat-value new">{stats.new || 0}</span>
            </div>
            <div className="stat-item">
              <span className="stat-label">IN PROGRESS</span>
              <span className="stat-value assigned">{stats.inProgress || stats.assigned || 0}</span>
            </div>
            <div className="stat-item">
              <span className="stat-label">Resolved</span>
              <span className="stat-value resolved">{stats.resolved || 0}</span>
            </div>
          </div>
        </div>

        <div className="charts-container">
          <PriorityPieChart complaints={complaints} />
          <CategoryChart complaints={complaints} />
        </div>

        <div className="dashboard-card escalation-card">
          <div className="card-header">
            <h2>🚨 Escalation ({escalatedComplaints.length})</h2>
          </div>
          
          <div className="escalation-content">
            {escalatedComplaints.length === 0 ? (
              <div className="no-escalation-message">
                <div className="success-icon">✅</div>
                <p>No complaints require escalation at this time</p>
              </div>
            ) : (
              <div className="escalated-complaints-grid">
                {escalatedComplaints.map(complaint => (
                  <div key={complaint.id} className="escalated-complaint-card">
                    <div className="escalation-header">
                      <div className="complaint-id-title">
                        <span className="complaint-id">#{complaint.id}</span>
                        <h4 className="complaint-title">{complaint.subject}</h4>
                      </div>
                      <div className="escalation-badges">
                        <span className="overdue-badge">
                          <svg width="12" height="12" viewBox="0 0 24 24" fill="currentColor">
                            <path d="M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm-2 15l-5-5 1.41-1.41L10 14.17l7.59-7.59L19 8l-9 9z"/>
                          </svg>
                          {complaint.daysOverdue} days overdue
                        </span>
                        <span className={`priority-badge priority-${complaint.priority?.toLowerCase()}`}>
                          {complaint.priority}
                        </span>
                      </div>
                    </div>
                    <div className="escalation-meta">
                      <div className="meta-item">
                        <span className="meta-label">Assigned to:</span>
                        <span className="meta-value">{complaint.assignedTo?.username || 'Unassigned'}</span>
                      </div>
                      <div className="meta-item">
                        <span className="meta-label">Created:</span>
                        <span className="meta-value">{new Date(complaint.createdAt).toLocaleDateString()}</span>
                      </div>
                      <div className="meta-item">
                        <span className="meta-label">Category:</span>
                        <span className="meta-value">{complaint.category}</span>
                      </div>
                    </div>
                    <div className="escalation-actions">
                      <button 
                        onClick={() => navigate(`/admin/escalation/${complaint.id}`)}
                        className="view-escalated-btn"
                      >
                        <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
                          <path d="M1 12s4-8 11-8 11 8 11 8-4 8-11 8-11-8-11-8z"/>
                          <circle cx="12" cy="12" r="3"/>
                        </svg>
                        View Details
                      </button>
                    </div>
                  </div>
                ))}
              </div>
            )}
          </div>
        </div>

        <div className="dashboard-card">
          <div className="card-header">
            <h2>All Complaints ({complaints.length})</h2>
            <div className="filter-controls">
              <select value={filter} onChange={(e) => setFilter(e.target.value)} className="filter-select">
                <option value="all">All Status</option>
                <option value="NEW">NEW</option>
                <option value="IN PROGRESS">IN PROGRESS</option>
                <option value="Resolved">Resolved</option>
              </select>
              <select value={priorityFilter} onChange={(e) => setPriorityFilter(e.target.value)} className="filter-select">
                <option value="all">All Priority</option>
                <option value="High">High</option>
                <option value="Medium">Medium</option>
                <option value="Low">Low</option>
              </select>
            </div>
          </div>
          
          <div className="complaints-list">
            {complaints.length === 0 ? (
              <p>No complaints found</p>
            ) : (
              complaints.map(complaint => (
                <div key={complaint.id} className="complaint-item admin-complaint-item">
                  {complaint.status === 'IN PROGRESS' && complaint.assignedTo && (
                    <div className="time-remaining-badge" style={{
                      background: getDaysRemaining(complaint) < 0 ? 'linear-gradient(135deg, #dc3545, #c82333)' :
                                 getDaysRemaining(complaint) <= 7 ? 'linear-gradient(135deg, #dc3545, #c82333)' : 
                                 getDaysRemaining(complaint) <= 15 ? 'linear-gradient(135deg, #ffc107, #ff9800)' : 
                                 'linear-gradient(135deg, #28a745, #20c997)',
                      color: 'white',
                      padding: '4px 10px',
                      borderRadius: '6px',
                      fontSize: '11px',
                      fontWeight: '600',
                      marginBottom: '8px',
                      display: 'inline-block'
                    }}>
                      ⏱️ {getDaysRemaining(complaint) >= 0 ? `${getDaysRemaining(complaint)} days remaining` : 'ESCALATED'}
                    </div>
                  )}
                  <div className="complaint-header" onClick={() => navigate(`/admin/complaint/${complaint.id}`)}>
                    <h3>#{complaint.id} - {complaint.subject}</h3>
                    <div className="complaint-badges">
                      <span className={`priority-badge priority-${complaint.priority?.toLowerCase()}`}>
                        {complaint.priority}
                      </span>
                      <span className={`status-badge status-${complaint.status?.toLowerCase().replace(' ', '-')}`}>
                        {complaint.status}
                      </span>
                    </div>
                  </div>
                  
                  <div className="complaint-meta">
                    <div className="meta-left">
                      <span>Category: {complaint.category}</span>
                      <span>Submitted by: {complaint.user?.username || 'Anonymous'}</span>
                      <span>Date: {new Date(complaint.createdAt).toLocaleDateString()}</span>
                    </div>
                    <div className="meta-right">
                      <span>Assigned to: {complaint.assignedTo?.username || 'Unassigned'}</span>
                    </div>
                  </div>
                  
                  <div className="admin-actions">
                    <select 
                      onChange={(e) => handleAssignComplaint(complaint.id, e.target.value)}
                      defaultValue=""
                      className="action-select"
                    >
                      <option value="">Assign Officer...</option>
                      {officers.map(officer => (
                        <option key={officer.id} value={officer.id}>
                          {officer.username}
                        </option>
                      ))}
                    </select>
                    {complaint.status === 'Resolved' ? (
                      <button 
                        onClick={() => handleStatusUpdate(complaint.id, 'IN PROGRESS')}
                        className="unresolve-btn"
                      >
                        <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
                          <path d="M3 12l2-2m0 0l7-7 7 7M5 10v10a1 1 0 001 1h3m10-11l2 2m-2-2v10a1 1 0 01-1 1h-3m-6 0a1 1 0 001-1v-4a1 1 0 011-1h2a1 1 0 011 1v4a1 1 0 001 1m-6 0h6"/>
                        </svg>
                        Unresolve
                      </button>
                    ) : (
                      <button 
                        onClick={() => handleStatusUpdate(complaint.id, 'Resolved')}
                        className="resolve-btn"
                      >
                        <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
                          <path d="M20 6L9 17l-5-5"/>
                        </svg>
                        Mark as Resolved
                      </button>
                    )}
                  </div>
                </div>
              ))
            )}
          </div>
        </div>
        <AdminAccountManagement
          onAccountsChanged={() => {
            fetchOfficers();
            fetchComplaints();
          }}
        />
      </div>
    </div>
  );
};

export default AdminDashboard;