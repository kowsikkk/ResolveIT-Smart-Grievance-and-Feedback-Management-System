import React, { useState, useEffect } from 'react';
import { useNavigate, Link } from 'react-router-dom';
import api from '../utils/axiosConfig';
import './Register.css';

const VERIFICATION_REQUEST_KEY = 'resolveit_verification_request_id';
const VERIFICATION_EMAIL_KEY = 'resolveit_verification_email';

const Register = () => {
  const navigate = useNavigate();
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [email, setEmail] = useState('');
  const [role, setRole] = useState('user');
  const [error, setError] = useState('');
  const [successMessage, setSuccessMessage] = useState('');
  const [emailVerified, setEmailVerified] = useState(false);
  const [verificationSent, setVerificationSent] = useState(false);
  const [sendingVerification, setSendingVerification] = useState(false);
  const [verificationRequestId, setVerificationRequestId] = useState('');
  const [cooldownSeconds, setCooldownSeconds] = useState(0);
  const [showVerifyButton, setShowVerifyButton] = useState(false);

  const clearStoredVerification = () => {
    sessionStorage.removeItem(VERIFICATION_REQUEST_KEY);
    sessionStorage.removeItem(VERIFICATION_EMAIL_KEY);
  };

  useEffect(() => {
    const message = sessionStorage.getItem('successMessage');
    if (message) {
      setSuccessMessage(message);
      sessionStorage.removeItem('successMessage');
      setTimeout(() => setSuccessMessage(''), 5000);
    }

    const savedEmail = sessionStorage.getItem(VERIFICATION_EMAIL_KEY);
    const savedRequestId = sessionStorage.getItem(VERIFICATION_REQUEST_KEY);
    if (savedEmail && savedRequestId) {
      setEmail(savedEmail);
      setShowVerifyButton(savedEmail.includes('@') && savedEmail.includes('.'));
      setVerificationRequestId(savedRequestId);
      setVerificationSent(true);
    }
  }, []);

  useEffect(() => {
    if (cooldownSeconds <= 0) {
      return undefined;
    }
    const timer = setInterval(() => {
      setCooldownSeconds((prev) => (prev > 1 ? prev - 1 : 0));
    }, 1000);
    return () => clearInterval(timer);
  }, [cooldownSeconds]);

  useEffect(() => {
    if (!email || !verificationRequestId || emailVerified) {
      return undefined;
    }

    let cancelled = false;

    const checkVerification = async () => {
      try {
        const response = await api.get('/api/auth/verification-status', {
          params: { email, requestId: verificationRequestId }
        });
        if (cancelled) {
          return;
        }
        const data = response.data || {};
        if (data.verified) {
          setEmailVerified(true);
          setError('');
          setSuccessMessage('Email verified successfully! You can now register.');
          setTimeout(() => setSuccessMessage(''), 4000);
        } else if (data.expired || data.used) {
          setEmailVerified(false);
          setVerificationSent(false);
          setVerificationRequestId('');
          clearStoredVerification();
          setError(
            data.expired
              ? 'Verification link expired. Please request a new verification email.'
              : 'Verification link has already been used. Please verify again.'
          );
        }
      } catch (err) {
        if (!cancelled && err.response?.status === 429) {
          setError(err.response?.data?.message || 'Too many verification status checks. Please wait.');
        }
      }
    };

    checkVerification();
    const interval = setInterval(checkVerification, 3000);
    return () => {
      cancelled = true;
      clearInterval(interval);
    };
  }, [email, verificationRequestId, emailVerified]);

  const handleEmailChange = (e) => {
    const emailValue = e.target.value;
    setEmail(emailValue);
    setShowVerifyButton(emailValue.includes('@') && emailValue.includes('.'));
    setEmailVerified(false);
    setVerificationSent(false);
    setVerificationRequestId('');
    setCooldownSeconds(0);
    setError('');
    clearStoredVerification();
  };

  const handleVerifyEmail = async () => {
    const trimmedEmail = email.trim();
    if (!trimmedEmail || !trimmedEmail.includes('@') || !trimmedEmail.includes('.')) {
      setError('Please enter a valid email address.');
      return;
    }

    setSendingVerification(true);
    setError('');
    setSuccessMessage('Sending verification email...');

    try {
      const response = await api.post('/api/auth/send-verification', { email: trimmedEmail });
      const requestId = response.data?.requestId;
      if (!requestId) {
        setSuccessMessage('');
        setVerificationSent(false);
        setError('Unable to initiate email verification. Please try again.');
        return;
      }

      setVerificationRequestId(requestId);
      setVerificationSent(true);
      setEmailVerified(false);
      setCooldownSeconds(60);
      sessionStorage.setItem(VERIFICATION_REQUEST_KEY, requestId);
      sessionStorage.setItem(VERIFICATION_EMAIL_KEY, trimmedEmail);
      setSuccessMessage(
        response.data?.message || 'Verification email sent! Please check your inbox.'
      );
      setTimeout(() => setSuccessMessage(''), 5000);
    } catch (err) {
      setSuccessMessage('');
      setVerificationSent(false);
      const retryAfter = err.response?.data?.retryAfterSeconds;
      if (err.response?.status === 429 && retryAfter) {
        setCooldownSeconds(Number(retryAfter));
      }
      setError(
        err.response?.data?.message || 'Failed to send verification email. Please try again.'
      );
    } finally {
      setSendingVerification(false);
    }
  };

  const handleSubmit = async (e) => {
    e.preventDefault();
    if (!emailVerified || !verificationRequestId) {
      setError('Please verify your email before registering.');
      return;
    }

    setError('');

    try {
      const response = await api.post('/api/auth/register', {
        username,
        password,
        email: email.trim(),
        role,
        verificationRequestId
      });

      if (response.data.userId && response.data.token) {
        clearStoredVerification();
        sessionStorage.setItem('token', response.data.token);
        sessionStorage.setItem('userId', response.data.userId);
        sessionStorage.setItem('username', username);
        navigate('/dashboard');
      }
    } catch (err) {
      const serverMessage = err.response?.data?.message;
      if (err.response?.status === 409) {
        setError(serverMessage || 'Username already exists.');
      } else if (err.response?.status === 400) {
        setError(serverMessage || 'Invalid data. Please check all fields.');
        if (serverMessage && serverMessage.toLowerCase().includes('verif')) {
          setEmailVerified(false);
          setVerificationSent(false);
          setVerificationRequestId('');
          clearStoredVerification();
        }
      } else {
        setError(serverMessage || 'Registration failed. Please try again.');
      }
    }
  };

  const verifyButtonLabel = sendingVerification
    ? 'Sending...'
    : cooldownSeconds > 0
      ? `Resend (${cooldownSeconds}s)`
      : verificationSent
        ? 'Resend'
        : 'Verify';

  return (
    <div className="register-container">
      <div className="register-left">
        <div className="register-welcome">
          <h1>Join Us</h1>
          <p>Create your account to submit and track your complaints efficiently</p>
        </div>
      </div>
      <div className="register-right">
        <div className="register-form">
        <h2>ResolveIT</h2>
        <h3>Create Account</h3>
        
        <form onSubmit={handleSubmit}>
          <div className="form-group">
            <label>Username</label>
            <input
              type="text"
              placeholder="Enter username"
              value={username}
              onChange={(e) => setUsername(e.target.value)}
              required
            />
          </div>
          
          <div className="form-group">
            <label>Email</label>
            <div className="email-input-container">
              <input
                type="email"
                placeholder="Enter email"
                value={email}
                onChange={handleEmailChange}
                required
                className={emailVerified ? 'verified' : ''}
              />
              {showVerifyButton && !emailVerified && (
                <button
                  type="button"
                  onClick={handleVerifyEmail}
                  className="verify-btn"
                  disabled={sendingVerification || cooldownSeconds > 0}
                >
                  {verifyButtonLabel}
                </button>
              )}
              {emailVerified && (
                <span className="verified-icon">✓</span>
              )}
            </div>
            {verificationSent && !emailVerified && (
              <p className="verification-note">Check your email and click the verification link</p>
            )}
          </div>
          
          <div className="form-group">
            <label>Password</label>
            <input
              type="password"
              placeholder="Enter password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              required
            />
          </div>
          
          <div className="form-group">
            <label>Role</label>
            <select
              value={role}
              onChange={(e) => setRole(e.target.value)}
              required
            >
              <option value="user">User</option>
              <option value="admin">Admin</option>
              <option value="officer">Officer</option>
            </select>
          </div>
          
          {error && <div className="erroris">{error}</div>}
          {successMessage && <div className="success">{successMessage}</div>}
          
          <button type="submit" className="register-btn">Register</button>
          
          <div className="switch-form">
            Already have an account? 
            <Link to="/login" className="link-btn">
              Login here
            </Link>
          </div>
          
          <div className="anonymous-option">
            <p>Or submit a complaint without registration:</p>
            <button type="button" onClick={() => navigate('/complaint', { state: { from: '/register' } })} className="anonymous-btn">
              Submit Anonymous Complaint
            </button>
          </div>
        </form>
        </div>
      </div>
    </div>
  );
};

export default Register;
