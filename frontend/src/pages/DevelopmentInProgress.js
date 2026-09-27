import React from 'react';
import { useNavigate } from 'react-router-dom';
import './DevelopmentInProgress.css';

export default function DevelopmentInProgress({ featureName }) {
  const navigate = useNavigate();

  return (
    <section className="development-page" aria-label={`${featureName}开发中`}>
      <div className="development-panel">
        <span className="development-status">开发中</span>
        <h1>{featureName}</h1>
        <p>该功能正在建设中，完成后会在这里开放。</p>
        <button type="button" className="development-back" onClick={() => navigate('/dashboard')}>
          返回工作台
        </button>
      </div>
    </section>
  );
}
