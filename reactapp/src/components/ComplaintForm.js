import React, { useState, useRef } from 'react';
import { useNavigate, useLocation } from 'react-router-dom';
import api from '../utils/axiosConfig';
import { useBackendReadiness } from '../context/BackendReadinessContext';
import { getApiErrorMessage, isBackendStartupError } from '../utils/errorMessages';
import './ComplaintForm.css';

const ComplaintForm = () => {
  const navigate = useNavigate();
  const location = useLocation();
  const { isReady, isWarmingUp, isUnavailable, ensureReady, markBackendUnavailable } =
    useBackendReadiness();
  const userId = sessionStorage.getItem('userId');
  const isAuthenticated = !!userId;
  const originPage = location.state?.from || '/login';
  const [submissionType] = useState(isAuthenticated ? 'Public' : 'Anonymous');
  const [title, setTitle] = useState('');
  const [description, setDescription] = useState('');
  const [category, setCategory] = useState('');
  const [priority, setPriority] = useState('');
  const [success, setSuccess] = useState('');
  const [error, setError] = useState('');
  const [isSubmitting, setIsSubmitting] = useState(false);
  const submittingRef = useRef(false);
  const [files, setFiles] = useState([]);
  const [previewFile, setPreviewFile] = useState(null);

  const handleFileUpload = (e) => {
    const selectedFiles = Array.from(e.target.files);
    setFiles(prev => [...prev, ...selectedFiles]);
  };

  const removeFile = (index) => {
    setFiles(prev => prev.filter((_, i) => i !== index));
  };

  const handleFileClick = (file) => {
    if (file.type.startsWith('image/')) {
      const reader = new FileReader();
      reader.onload = (e) => {
        setPreviewFile({ url: e.target.result, name: file.name, type: file.type });
      };
      reader.readAsDataURL(file);
    }
  };

  const handleSubmit = async (e) => {
    e.preventDefault();
    if (submittingRef.current) {
      return;
    }

    if (!title || !description || !category || !priority) {
      setError('Please fill in all required fields.');
      return;
    }

    setError('');
    setSuccess('');
    submittingRef.current = true;
    setIsSubmitting(true);

    try {
      const ready = await ensureReady();
      if (!ready) {
        setError('Server is currently unavailable. Your complaint has not been submitted and your inputs are preserved.');
        return;
      }

      const complaintData = {
        subject: title,
        description: description,
        submissionType: submissionType,
        category: category,
        priority: priority,
        status: 'NEW',
        userId: submissionType === 'Public' && userId ? userId : null
      };

      const formData = new FormData();
      Object.keys(complaintData).forEach(key => {
        if (complaintData[key] !== null) {
          formData.append(key, complaintData[key]);
        }
      });

      files.forEach(file => {
        formData.append('files', file);
      });

      await api.post('/api/complaints/submit', formData, {
        headers: {
          'Content-Type': 'multipart/form-data'
        },
        timeout: 60000
      });

      if (isAuthenticated) {
        sessionStorage.setItem('successMessage', 'Complaint submitted successfully!');
        navigate('/dashboard');
      } else {
        sessionStorage.setItem('successMessage', 'Anonymous complaint submitted successfully!');
        navigate(originPage);
      }
    } catch (error) {
      if (isBackendStartupError(error)) {
        markBackendUnavailable(error);
      }
      setError(
        getApiErrorMessage(error, {
          context: 'complaint',
          fallback: 'Unable to submit your complaint. Please check your inputs and try again.'
        })
      );
    } finally {
      submittingRef.current = false;
      setIsSubmitting(false);
    }
  };

  return (
    <div className="complaint-container">
      <div className="complaint-form">
        <div className="header">
          <button className="back-btn" onClick={() => navigate(isAuthenticated ? '/dashboard' : originPage)}>←</button>
          <h2>Submit Complaint</h2>
        </div>

        <form onSubmit={handleSubmit}>
          <div className="form-section">
            <h3>Create complaint with:</h3>
            
            <div className="field-group">
              <input
                type="text"
                placeholder="Enter complaint title"
                value={title}
                onChange={(e) => setTitle(e.target.value)}
                required
              />
              <textarea
                placeholder="Describe your complaint in detail"
                value={description}
                onChange={(e) => setDescription(e.target.value)}
                rows="4"
                required
              />
            </div>

            <div className="field-group">
              <select
                value={category}
                onChange={(e) => setCategory(e.target.value)}
                required
              >
                <option value="">Select category (Sanitation, Traffic, Water, etc.)</option>
                <option value="Sanitation">Sanitation</option>
                <option value="Traffic">Traffic</option>
                <option value="Water">Water</option>
                <option value="Electricity">Electricity</option>
                <option value="Roads">Roads</option>
                <option value="Other">Other</option>
              </select>
            </div>

            <div className="field-group">
              <select
                value={priority}
                onChange={(e) => setPriority(e.target.value)}
                required
              >
                <option value="">Select priority level (Low, Medium, High)</option>
                <option value="Low">Low</option>
                <option value="Medium">Medium</option>
                <option value="High">High</option>
              </select>
            </div>

            <div className="field-group">
              <div className="upload-area" onClick={() => document.getElementById('file-input').click()}>
                <span>Click to upload files or images</span>
                <input
                  id="file-input"
                  type="file"
                  multiple
                  accept="image/*,video/*,.pdf,.doc,.docx"
                  onChange={handleFileUpload}
                  className="file-input"
                />
              </div>
              {files.length > 0 && (
                <div className="uploaded-files">
                  {files.map((file, index) => (
                    <div key={index} className="file-item">
                      <span 
                        onClick={() => handleFileClick(file)} 
                        style={{ cursor: file.type.startsWith('image/') ? 'pointer' : 'default', flex: 1 }}
                      >
                        {file.name}
                      </span>
                      <button type="button" onClick={() => removeFile(index)}>×</button>
                    </div>
                  ))}
                </div>
              )}
            </div>

            {!isAuthenticated && (
              <div className="field-group">
                <p className="anonymous-notice">You are submitting an anonymous complaint</p>
              </div>
            )}
          </div>

          {error && <div className="error-banner" role="alert">{error}</div>}
          {success && <div className="success">{success}</div>}
          <button
            type="submit"
            className="submit-btn"
            disabled={!isReady || isSubmitting}
          >
            {isSubmitting
              ? 'Submitting...'
              : isWarmingUp
                ? 'Starting server...'
                : isUnavailable
                  ? 'Server Unavailable'
                  : 'Submit Complaint'}
          </button>
        </form>
      </div>

      {previewFile && (
        <div className="image-preview-modal" onClick={() => setPreviewFile(null)}>
          <div className="preview-content" onClick={(e) => e.stopPropagation()}>
            <button className="close-preview" onClick={() => setPreviewFile(null)}>×</button>
            <img src={previewFile.url} alt={previewFile.name} />
            <p>{previewFile.name}</p>
          </div>
        </div>
      )}
    </div>
  );
};

export default ComplaintForm;