import React, { useCallback, useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { typedAuthClient } from '../services/typedHelixApi';
import './SecurityCenter.css';

function formatDate(value) {
  return value ? new Date(value).toLocaleString() : '--';
}

export default function SecurityCenter() {
  const navigate = useNavigate();
  const [state, setState] = useState({ loading: true, error: false, overview: null });
  const [mfa, setMfa] = useState({ setup: null, code: '', recoveryCodes: [], error: '' });
  const [actionError, setActionError] = useState('');
  const [exporting, setExporting] = useState(false);

  const load = useCallback(async () => {
    setState((current) => ({ ...current, loading: true, error: false }));
    try {
      const overview = await typedAuthClient.getSecurityOverview();
      setState({ loading: false, error: false, overview });
    } catch {
      setState({ loading: false, error: true, overview: null });
    }
  }, []);

  useEffect(() => { load(); }, [load]);

  const runAction = async (action) => {
    setActionError('');
    try {
      await action();
      await load();
    } catch (error) {
      setActionError(error?.message || '操作失败，请稍后重试');
    }
  };

  const startMfa = async () => {
    setMfa((current) => ({ ...current, error: '' }));
    try {
      const setup = await typedAuthClient.setupMfa();
      setMfa({ setup, code: '', recoveryCodes: [], error: '' });
    } catch (error) {
      setMfa((current) => ({ ...current, error: error?.message || 'MFA 设置失败' }));
    }
  };

  const confirmMfa = async () => {
    try {
      const result = await typedAuthClient.confirmMfa(mfa.code);
      setMfa((current) => ({ ...current, setup: null, recoveryCodes: result.recoveryCodes || [], error: '' }));
      await load();
    } catch (error) {
      setMfa((current) => ({ ...current, error: error?.message || 'MFA 验证失败' }));
    }
  };

  const disableMfa = async () => {
    const code = window.prompt('请输入当前 MFA 验证码或恢复码');
    if (!code) return;
    await runAction(() => typedAuthClient.disableMfa(code));
  };

  const revokeDevice = async (device) => {
    if (!window.confirm(`确定撤销设备 ${device.installationId} 吗？`)) return;
    await runAction(() => typedAuthClient.revokeDevice(device.deviceId));
  };

  const exportPrivacyData = async () => {
    setExporting(true);
    setActionError('');
    try {
      const result = await typedAuthClient.requestPrivacyExport();
      const blob = await typedAuthClient.downloadPrivacyExport(result.exportId);
      const url = URL.createObjectURL(blob);
      const link = document.createElement('a');
      link.href = url;
      link.download = `helix-privacy-export-${result.exportId}.json`;
      link.click();
      URL.revokeObjectURL(url);
    } catch (error) {
      setActionError(error?.message || '隐私导出失败，请稍后重试');
    } finally {
      setExporting(false);
    }
  };

  const revokeAllSessions = async () => {
    if (!window.confirm('确定退出全部设备吗？当前设备也会被撤销。')) return;
    try {
      await typedAuthClient.revokeAllSessions();
      localStorage.removeItem('token');
      localStorage.removeItem('refreshToken');
      navigate('/login');
    } catch (error) {
      setActionError(error?.message || '退出全部设备失败，请稍后重试');
    }
  };

  if (state.loading) return <section className="security-page"><p>安全信息加载中</p></section>;
  if (state.error) return <section className="security-page"><h2>安全与设备</h2><p>安全信息暂时不可用</p><button type="button" onClick={load}>重试</button></section>;

  const overview = state.overview || {};
  const currentDevice = overview.devices?.find((device) => device.installationId === 'browser-1') || overview.devices?.[0];

  return (
    <section className="security-page" aria-label="安全与设备">
      <header className="security-header"><div><h2>安全与设备</h2><p>查看登录安全状态、活跃会话和已登记设备。</p></div><button type="button" onClick={load}>刷新</button></header>
      {actionError && <p className="security-error" role="alert">{actionError}</p>}
      <div className="security-grid">
        <section className="security-section">
          <div className="security-section-heading"><h3>多因素认证</h3><span>{overview.mfa?.enabled ? '已启用' : '未启用'}</span></div>
          {overview.mfa?.enabled ? <><p>账户已启用 MFA。</p><button type="button" onClick={disableMfa}>关闭 MFA</button></> : <button type="button" onClick={startMfa}>启用 MFA</button>}
          {mfa.setup && <div className="mfa-setup"><p>使用认证器扫描或输入：</p><code>{mfa.setup.otpauthUri}</code><label>MFA 验证码<input aria-label="MFA 验证码" inputMode="numeric" value={mfa.code} onChange={(event) => setMfa((current) => ({ ...current, code: event.target.value }))} /></label><button type="button" onClick={confirmMfa} disabled={!mfa.code}>确认启用</button></div>}
          {mfa.recoveryCodes.length > 0 && <div className="recovery-codes" role="status"><strong>请保存恢复码</strong>{mfa.recoveryCodes.map((code) => <code key={code}>{code}</code>)}</div>}
          {mfa.error && <p className="security-error" role="alert">{mfa.error}</p>}
        </section>
        <section className="security-section">
          <div className="security-section-heading"><h3>当前设备</h3><span>{currentDevice ? '已登记' : '不可用'}</span></div>
          {currentDevice ? <div className="device-row"><div><strong>当前浏览器</strong><span>{currentDevice.platform}</span><span>{currentDevice.installationId}</span><small>更新于 {formatDate(currentDevice.updatedAt)}</small></div><button type="button" aria-label={`撤销设备 ${currentDevice.installationId}`} onClick={() => revokeDevice(currentDevice)}>撤销设备</button></div> : <p>暂无设备信息</p>}
        </section>
      </div>
      <section className="security-section"><div className="security-section-heading"><h3>活跃会话</h3><button type="button" onClick={revokeAllSessions}>退出全部设备</button></div><div className="session-list">{(overview.sessions || []).map((session) => <div className="session-row" key={session.id}><div><strong>{session.current ? '当前会话' : '其他会话'}</strong><span>{session.id}</span><small>过期于 {formatDate(session.expiresAt)}</small></div>{!session.current && <button type="button" onClick={() => runAction(() => typedAuthClient.revokeSession(session.id))}>撤销会话</button>}</div>)}</div></section>
      <section className="security-section"><div className="security-section-heading"><h3>隐私数据导出</h3><button type="button" onClick={exportPrivacyData} disabled={exporting}>{exporting ? '生成中' : '申请隐私导出'}</button></div><p>导出仅包含账号、安全元数据和设备信息，不包含密码、令牌或 MFA 恢复码。</p></section>
    </section>
  );
}
