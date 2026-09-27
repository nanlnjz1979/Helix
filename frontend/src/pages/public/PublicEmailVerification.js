import React, { useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import './publicPages.css';
import { typedAuthClient } from '../../services/typedHelixApi';

export default function PublicEmailVerification() {
  const navigate = useNavigate();
  const [status, setStatus] = useState('verifying');
  const [error, setError] = useState('');

  useEffect(() => {
    const token = new URLSearchParams(window.location.search).get('token');
    window.history.replaceState({}, '', '/verify-email');
    if (!token) {
      setStatus('error');
      setError('验证链接无效或已过期');
      return;
    }
    typedAuthClient.verifyEmail(token)
      .then(() => setStatus('success'))
      .catch((requestError) => {
        setStatus('error');
        setError(requestError?.response?.status === 401 ? '验证链接无效或已过期' : (requestError.message || '邮箱验证失败'));
      });
  }, []);

  return <div className="auth-page"><header className="auth-header" onClick={() => navigate('/')}><span className="helix-mark">H</span><b>Helix 量化</b></header><div className="auth-card"><h1>{status === 'success' ? '邮箱验证成功' : status === 'verifying' ? '正在验证邮箱' : '邮箱验证失败'}</h1>{status === 'success' ? <><p>你的邮箱已经验证，可以登录 Helix 量化。</p><button className="public-primary large" type="button" onClick={() => navigate('/login')}>返回登录</button></> : status === 'error' ? <><p role="alert" className="auth-error">{error}</p><button className="public-primary large" type="button" onClick={() => navigate('/login')}>返回登录</button></> : <p>请稍候...</p>}</div><footer>Helix 量化</footer></div>;
}
