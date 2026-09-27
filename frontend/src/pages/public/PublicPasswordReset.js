import React, { useEffect, useState } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import './publicPages.css';
import './passwordReset.css';
import { typedAuthClient } from '../../services/typedHelixApi';
import PasswordField from '../../components/forms/PasswordField';

function readError(requestError, fallback) {
  if (requestError?.response?.status === 401) return '重置链接无效或已过期';
  return requestError?.response?.data?.message || requestError?.message || fallback;
}

function AuthFrame({ title, subtitle, children }) {
  const navigate = useNavigate();
  return <div className="auth-page">
    <header className="auth-header" onClick={() => navigate('/')}>
      <span className="helix-mark">H</span><b>Helix 量化</b>
    </header>
    <div className="auth-card">
      <h1>{title}</h1>
      <p>{subtitle}</p>
      {children}
    </div>
    <footer>历史回测不代表未来收益 · 不构成投资建议</footer>
  </div>;
}

function RequestForm() {
  const navigate = useNavigate();
  const [email, setEmail] = useState('');
  const [error, setError] = useState('');
  const [submitted, setSubmitted] = useState(false);
  const [submitting, setSubmitting] = useState(false);

  const submit = async (event) => {
    event.preventDefault();
    if (!email || submitting) return;
    setError('');
    setSubmitting(true);
    try {
      await typedAuthClient.requestPasswordReset(email);
      setSubmitted(true);
    } catch (requestError) {
      setError(readError(requestError, '暂时无法发送重置邮件，请稍后再试'));
    } finally {
      setSubmitting(false);
    }
  };

  if (submitted) {
    return <div className="auth-result">
      <p role="status">如果账号存在，重置邮件已发送</p>
      <button className="public-primary large" type="button" onClick={() => navigate('/login')}>返回登录</button>
    </div>;
  }

  return <>
    <form onSubmit={submit}>
      <label>邮箱<input aria-label="邮箱" value={email} onChange={(event) => setEmail(event.target.value)} placeholder="example@email.com" /></label>
      {error && <p role="alert" className="auth-error">{error}</p>}
      <button className="public-primary large" type="submit" disabled={submitting}>发送重置邮件</button>
    </form>
    <div className="auth-switch"><button type="button" onClick={() => navigate('/login')}>返回登录</button></div>
  </>;
}

function ResetForm() {
  const navigate = useNavigate();
  const location = useLocation();
  const [token, setToken] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [error, setError] = useState('');
  const [submitting, setSubmitting] = useState(false);

  useEffect(() => {
    const incomingToken = new URLSearchParams(location.search).get('token') || '';
    setToken(incomingToken);
    if (incomingToken) {
      window.history.replaceState({}, document.title, `${location.pathname}${location.hash || ''}`);
    }
  }, [location.hash, location.pathname, location.search]);

  const submit = async (event) => {
    event.preventDefault();
    if (submitting) return;
    setError('');
    if (!token) {
      setError('重置链接无效或已过期');
      return;
    }
    if (newPassword !== confirmPassword) {
      setError('两次输入的新密码不一致');
      return;
    }
    if (newPassword.length < 8 || newPassword.length > 128) {
      setError('密码长度必须为 8-128 位');
      return;
    }
    setSubmitting(true);
    try {
      await typedAuthClient.resetPassword(token, newPassword);
      navigate('/login');
    } catch (requestError) {
      setError(readError(requestError, '密码重置失败，请稍后再试'));
    } finally {
      setSubmitting(false);
    }
  };

  return <>
    <form onSubmit={submit}>
      <label>新密码<PasswordField aria-label="新密码" value={newPassword} onChange={(event) => setNewPassword(event.target.value)} placeholder="至少 8 位字符" /></label>
      <label>确认新密码<PasswordField aria-label="确认新密码" value={confirmPassword} onChange={(event) => setConfirmPassword(event.target.value)} placeholder="再次输入新密码" /></label>
      {error && <p role="alert" className="auth-error">{error}</p>}
      <button className="public-primary large" type="submit" disabled={submitting}>保存新密码</button>
    </form>
    <div className="auth-switch"><button type="button" onClick={() => navigate('/login')}>返回登录</button></div>
  </>;
}

export default function PublicPasswordReset({ mode = 'request' }) {
  return mode === 'reset'
    ? <AuthFrame title="设置新密码" subtitle="请输入新的登录密码，完成后需要重新登录"><ResetForm /></AuthFrame>
    : <AuthFrame title="找回密码" subtitle="输入注册邮箱，我们会发送重置链接"><RequestForm /></AuthFrame>;
}
