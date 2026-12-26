import React, { useState, useRef } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import api from '../utils/axiosConfig';
import { useBackendReadiness } from '../context/BackendReadinessContext';
import { getApiErrorMessage, isBackendStartupError } from '../utils/errorMessages';
import './EmailVerification.css';

const EmailVerification = () => {
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const { isReady, isWarmingUp, isUnavailable, ensureReady, markBackendUnavailable } =
    useBackendReadiness();
  const [decision, setDecision] = useState(null);
  const [submitting, setSubmitting] = useState(false);
  const [errorMessage, setErrorMessage] = useState('');
  const [statusMessage, setStatusMessage] = useState('');
  const submittingRef = useRef(false);
  const email = searchParams.get('email') || '';
  const token = searchParams.get('token') || '';
  const hasValidParams = Boolean(email.trim() && token.trim());

  const handleAccept = async () => {
    if (submittingRef.current) {
      return;
    }

    if (!hasValidParams) {
      setErrorMessage('Invalid verification link. Missing email or verification token.');
      setDecision('error');
      return;
    }

    submittingRef.current = true;
    setSubmitting(true);
    setErrorMessage('');

    try {
      const ready = await ensureReady();
      if (!ready) {
        setErrorMessage('Server is currently unavailable. Please wait and try again.');
        setDecision('error');
        return;
      }

      const response = await api.post('/api/auth/verify-email', { email, token });
      if (response.data && response.data.verified === true) {
        setStatusMessage(response.data.message || 'Email verified successfully!');
        setDecision('accepted');
      } else {
        setErrorMessage(response.data?.message || 'Email verification failed. Please request a new link.');
        setDecision('error');
      }
    } catch (error) {
      if (isBackendStartupError(error)) {
        markBackendUnavailable(error);
      }
      const message = getApiErrorMessage(error, {
        context: 'email-verification',
        fallback: 'Unable to verify your email. The link may be invalid or expired.'
      });
      setErrorMessage(message);
      setDecision('error');
    } finally {
      submittingRef.current = false;
      setSubmitting(false);
    }
  };

  const handleDecline = () => {
    setDecision('declined');
    setTimeout(() => {
      navigate('/register');
    }, 1500);
  };

  return (
    <div className="verification-container">
      <div className="verification-card">
        <div className="verification-header">
          <div className="brand-logo">
            <div className="logo-circle">
              <svg width="40" height="40" viewBox="0 0 24 24" fill="white">
                <path d="M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm-2 15l-5-5 1.41-1.41L10 14.17l7.59-7.59L19 8l-9 9z"/>
              </svg>
            </div>
            <div className="brand-text">
              <h1>ResolveIT</h1>
              <span>Email Verification</span>
            </div>
          </div>
        </div>
        
        <div className="verification-body">
          <div className="verification-content">
            <div className="email-info">
              <div className="email-badge">
                <svg width="24" height="24" viewBox="0 0 24 24" fill="currentColor">
                  <path d="M20 4H4c-1.1 0-1.99.9-1.99 2L2 18c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V6c0-1.1-.9-2-2-2zm0 4l-8 5-8-5V6l8 5 8-5v2z"/>
                </svg>
                <span>{email || 'No email provided'}</span>
              </div>
            </div>
            
            <div className="verification-message">
              <h2>Verify Your Email Address</h2>
              <p>To complete your registration and secure your account, please confirm that you own this email address.</p>
            </div>
            
            <div className="terms-section">
              <div className="terms-header">
                <svg width="20" height="20" viewBox="0 0 24 24" fill="currentColor">
                  <path d="M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm-2 15l-5-5 1.41-1.41L10 14.17l7.59-7.59L19 8l-9 9z"/>
                </svg>
                <span>What happens when you verify:</span>
              </div>
              <div className="terms-list">
                <div className="term-item">
                  <span className="term-dot"></span>
                  <span>Receive important account notifications</span>
                </div>
                <div className="term-item">
                  <span className="term-dot"></span>
                  <span>Get updates on your complaint status</span>
                </div>
                <div className="term-item">
                  <span className="term-dot"></span>
                  <span>Enhanced account security</span>
                </div>
                <div className="term-item">
                  <span className="term-dot"></span>
                  <span>Your privacy is protected</span>
                </div>
              </div>
            </div>

            {decision === null && hasValidParams && (
              <div className="action-buttons">
                <button
                  onClick={handleAccept}
                  className="verify-btn"
                  disabled={!isReady || submitting}
                >
                  <svg width="20" height="20" viewBox="0 0 24 24" fill="currentColor">
                    <path d="M9 16.17L4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41z"/>
                  </svg>
                  {submitting
                    ? 'Verifying...'
                    : isWarmingUp
                      ? 'Starting server...'
                      : isUnavailable
                        ? 'Server Unavailable'
                        : 'Verify Email'}
                </button>
                <button onClick={handleDecline} className="cancel-btn" disabled={submitting}>
                  Cancel
                </button>
              </div>
            )}

            {decision === null && !hasValidParams && (
              <div className="result-message declined">
                <div className="result-animation">
                  <svg width="60" height="60" viewBox="0 0 24 24" fill="currentColor">
                    <path d="M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm3.5 6L12 10.5 8.5 8 7 9.5 10.5 12 7 14.5 8.5 16 12 13.5 15.5 16 17 14.5 13.5 12 17 9.5 15.5 8z"/>
                  </svg>
                </div>
                <h3>Invalid Verification Link</h3>
                <p>This link is missing required verification details. Please request a new verification email.</p>
                <div className="result-actions">
                  <button onClick={() => navigate('/register')} className="cancel-btn">
                    Back to Registration
                  </button>
                </div>
              </div>
            )}

            {decision === 'accepted' && (
              <div className="result-message success">
                <div className="result-animation">
                  <svg width="60" height="60" viewBox="0 0 24 24" fill="currentColor">
                    <path d="M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm-2 15l-5-5 1.41-1.41L10 14.17l7.59-7.59L19 8l-9 9z"/>
                  </svg>
                </div>
                <h3>{statusMessage || 'Email Verified Successfully!'}</h3>
                <p>Please return to the registration tab to complete your registration.</p>
                <div className="result-actions">
                  <button onClick={() => navigate('/register')} className="cancel-btn">
                    Go to Registration
                  </button>
                </div>
              </div>
            )}

            {decision === 'error' && (
              <div className="result-message declined">
                <div className="result-animation">
                  <svg width="60" height="60" viewBox="0 0 24 24" fill="currentColor">
                    <path d="M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm3.5 6L12 10.5 8.5 8 7 9.5 10.5 12 7 14.5 8.5 16 12 13.5 15.5 16 17 14.5 13.5 12 17 9.5 15.5 8z"/>
                  </svg>
                </div>
                <h3>Verification Failed</h3>
                <p>{errorMessage}</p>
                <div className="result-actions">
                  <button onClick={() => navigate('/register')} className="cancel-btn">
                    Back to Registration
                  </button>
                </div>
              </div>
            )}

            {decision === 'declined' && (
              <div className="result-message declined">
                <div className="result-animation">
                  <svg width="60" height="60" viewBox="0 0 24 24" fill="currentColor">
                    <path d="M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm3.5 6L12 10.5 8.5 8 7 9.5 10.5 12 7 14.5 8.5 16 12 13.5 15.5 16 17 14.5 13.5 12 17 9.5 15.5 8z"/>
                  </svg>
                </div>
                <h3>Verification Cancelled</h3>
                <p>Redirecting back to registration...</p>
              </div>
            )}
          </div>
        </div>
      </div>
    </div>
  );
};

export default EmailVerification;
