import React, { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import './publicPages.css';

export default function PublicAuth({ mode = 'login' }) {
  const navigate = useNavigate();
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const isRegister = mode === 'register';
  const submit = (event) => { event.preventDefault(); if (email && password) { localStorage.setItem('token', 'prototype-token'); navigate('/dashboard'); } };
  return <div className="auth-page"><header className="auth-header" onClick={() => navigate('/')}><span className="helix-mark">H</span><b>Helix 量化</b></header><div className="auth-card"><h1>{isRegister ? '创建账号' : '登录'}</h1><p>{isRegister ? '注册 Helix 量化，开始可复现研究' : '使用邮箱或用户名登录 Helix 量化'}</p><form onSubmit={submit}><label>{isRegister ? '邮箱' : '邮箱或用户名'}<input value={email} onChange={(e) => setEmail(e.target.value)} placeholder={isRegister ? 'example@email.com' : '请输入邮箱或用户名'} /></label><label>密码<input type="password" value={password} onChange={(e) => setPassword(e.target.value)} placeholder="至少 8 位字符" /></label><button className="public-primary large" type="submit">{isRegister ? '注册并开始研究' : '登录'}</button></form><div className="auth-switch">{isRegister ? '已有账号？' : '还没有账号？'}<button onClick={() => navigate(isRegister ? '/login' : '/register')}>{isRegister ? '直接登录' : '免费注册'}</button></div></div><footer>历史回测不代表未来收益 · 不构成投资建议</footer></div>;
}
