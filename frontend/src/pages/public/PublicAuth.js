import React, { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { useDispatch } from 'react-redux';
import './publicPages.css';
import { typedAuthClient } from '../../services/typedHelixApi';
import { loginSuccess, registerSuccess } from '../../store/actions/authActions';
import PasswordField from '../../components/forms/PasswordField';

export default function PublicAuth({ mode = 'login' }) {
  const navigate = useNavigate();
  const dispatch = useDispatch();
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const isRegister = mode === 'register';
  const [error, setError] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [challenge, setChallenge] = useState(null);
  const [challengeCode, setChallengeCode] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [verificationEmail, setVerificationEmail] = useState('');

  const clearSession = () => {
    localStorage.removeItem('token');
    localStorage.removeItem('refreshToken');
    localStorage.removeItem('user');
  };

  const finishSession = async (session) => {
    localStorage.setItem('token', session.accessToken);
    if (session.refreshToken) localStorage.setItem('refreshToken', session.refreshToken);
    else localStorage.removeItem('refreshToken');
    try {
      const identity = await typedAuthClient.me();
      if (!identity?.id || !identity?.role) throw new Error('无法确认当前账号身份');
      const user = { ...identity, email: identity.email || email };
      localStorage.setItem('user', JSON.stringify(user));
      dispatch(isRegister ? registerSuccess(user, session.accessToken) : loginSuccess(user, session.accessToken));
      navigate(identity.role === 'admin' ? '/admin/overview' : '/dashboard');
    } catch (requestError) {
      clearSession();
      throw requestError;
    }
  };

  const startChallenge = (session) => {
    if (session.status === 'mfa_required') {
      setChallenge({ type: 'mfa', challengeId: session.challengeId, expiresAt: session.expiresAt });
      return true;
    }
    if (session.status === 'password_change_required') {
      setChallenge({ type: 'password', challengeId: session.challengeId, expiresAt: session.expiresAt });
      return true;
    }
    return false;
  };

  const submit = async (event) => {
    event.preventDefault();
    if (!email || !password || submitting) return;
    setError('');
    setSubmitting(true);
    try {
      const session = isRegister
        ? await typedAuthClient.register(email, password)
        : await typedAuthClient.login(email, password);
      if (isRegister && session.status === 'email_verification_required') {
        setVerificationEmail(session.email || email);
        return;
      }
      if (!isRegister && startChallenge(session)) return;
      await finishSession(session);
    } catch (requestError) {
      setError(requestError?.response?.data?.message || requestError.message || (isRegister ? '注册失败' : '登录失败'));
    } finally {
      setSubmitting(false);
    }
  };
  const resendVerification = async () => {
    if (!verificationEmail || submitting) return;
    setError('');
    setSubmitting(true);
    try {
      await typedAuthClient.requestEmailVerification(verificationEmail);
      setError('验证邮件已重新发送，请检查邮箱');
    } catch (requestError) {
      setError(requestError?.response?.data?.message || requestError.message || '邮件发送失败');
    } finally {
      setSubmitting(false);
    }
  };
  const submitChallenge = async (event) => {
    event.preventDefault();
    if (!challenge || submitting) return;
    setError('');
    if (challenge.type === 'password' && newPassword !== confirmPassword) {
      setError('两次输入的新密码不一致');
      return;
    }
    if (!challengeCode && challenge.type === 'mfa') {
      setError('请输入验证码');
      return;
    }
    if (!newPassword && challenge.type === 'password') {
      setError('请输入新密码');
      return;
    }
    setSubmitting(true);
    try {
      const session = challenge.type === 'password'
        ? await typedAuthClient.changePassword(challenge.challengeId, newPassword)
        : await typedAuthClient.verifyMfaChallenge(challenge.challengeId, challengeCode);
      if (startChallenge(session)) {
        setChallengeCode('');
        setNewPassword('');
        setConfirmPassword('');
        return;
      }
      await finishSession(session);
    } catch (requestError) {
      setError(requestError?.response?.data?.message || requestError.message || '验证失败');
    } finally {
      setSubmitting(false);
    }
  };

  if (challenge) {
    const isPasswordChallenge = challenge.type === 'password';
    return <div className="auth-page"><header className="auth-header" onClick={() => navigate('/')}><span className="helix-mark">H</span><b>Helix 量化</b></header><div className="auth-card"><h1>{isPasswordChallenge ? '首次登录需要修改密码' : '输入 MFA 验证码'}</h1><p>{isPasswordChallenge ? '请设置新密码后继续使用 Helix 量化' : '使用验证器验证码或一次性恢复码完成登录'}</p><form onSubmit={submitChallenge}>{isPasswordChallenge ? <><label>新密码<PasswordField aria-label="新密码" value={newPassword} onChange={(event) => setNewPassword(event.target.value)} placeholder="至少 16 位字符" /></label><label>确认新密码<PasswordField aria-label="确认新密码" value={confirmPassword} onChange={(event) => setConfirmPassword(event.target.value)} placeholder="再次输入新密码" /></label></> : <label>验证码<input aria-label="验证码" value={challengeCode} onChange={(event) => setChallengeCode(event.target.value)} placeholder="输入 6 位验证码或恢复码" /></label>}{error && <p role="alert" className="auth-error">{error}</p>}<button className="public-primary large" type="submit" disabled={submitting}>{isPasswordChallenge ? '保存新密码' : '验证并登录'}</button></form><div className="auth-switch"><button type="button" onClick={() => { setChallenge(null); setError(''); }}>返回登录</button></div></div><footer>历史回测不代表未来收益 · 不构成投资建议</footer></div>;
  }

  if (verificationEmail) {
    return <div className="auth-page"><header className="auth-header" onClick={() => navigate('/')}><span className="helix-mark">H</span><b>Helix 量化</b></header><div className="auth-card"><h1>请验证邮箱</h1><p>验证邮件已发送至 {verificationEmail}，请点击邮件中的链接完成注册。</p>{error && <p role="alert" className="auth-error">{error}</p>}<button className="public-primary large" type="button" onClick={resendVerification} disabled={submitting}>重新发送验证邮件</button><div className="auth-switch"><button type="button" onClick={() => { setVerificationEmail(''); setError(''); }}>返回注册</button><button type="button" onClick={() => navigate('/login')}>返回登录</button></div></div><footer>验证链接有效期为 15 分钟</footer></div>;
  }

  return <div className="auth-page"><header className="auth-header" onClick={() => navigate('/')}><span className="helix-mark">H</span><b>Helix 量化</b></header><div className="auth-card"><h1>{isRegister ? '创建账号' : '登录'}</h1><p>{isRegister ? '注册 Helix 量化，开始可复现研究' : '使用邮箱或用户名登录 Helix 量化'}</p><form onSubmit={submit}><label>{isRegister ? '邮箱' : '邮箱或用户名'}<input value={email} onChange={(e) => setEmail(e.target.value)} placeholder={isRegister ? 'example@email.com' : '请输入邮箱或用户名'} /></label><label>密码<PasswordField value={password} onChange={(e) => setPassword(e.target.value)} placeholder="至少 8 位字符" /></label>{error && <p role="alert" className="auth-error">{error}</p>}<button className="public-primary large" type="submit" disabled={submitting}>{isRegister ? '注册并开始研究' : '登录'}</button></form>{!isRegister && <div className="auth-forgot"><button type="button" onClick={() => navigate('/forgot-password')}>忘记密码？</button></div>}<div className="auth-switch">{isRegister ? '已有账号？' : '还没有账号？'}<button onClick={() => navigate(isRegister ? '/login' : '/register')}>{isRegister ? '直接登录' : '免费注册'}</button></div></div><footer>历史回测不代表未来收益 · 不构成投资建议</footer></div>;
}
