import React, { useCallback, useEffect, useState } from 'react';
import { Alert, Button, Card, Col, Empty, Row, Space, Statistic, Typography } from 'antd';
import Table from '../components/SkeletonTable';
import { ReloadOutlined, WarningOutlined } from '@ant-design/icons';
import dayjs from 'dayjs';
import { typedAdminClient } from '../services/typedHelixApi';
import './AdminOverview.css';

const { Title, Text } = Typography;

// 运行状态的中文名、颜色语义与排序权重。后端 statusCounts 的键是英文原样，
// 这里统一映射，避免把 cancelled/failed 这类值直接透传给管理员。
// order 越小越靠前，异常状态（失败/超时）排在最上面。
const STATUS_META = {
  failed: { label: '失败', tone: 'bad', order: 0 },
  timed_out: { label: '超时', tone: 'bad', order: 1 },
  running: { label: '运行中', tone: 'info', order: 2 },
  queued: { label: '排队中', tone: 'wait', order: 3 },
  succeeded: { label: '成功', tone: 'ok', order: 4 },
  cancelled: { label: '已取消', tone: 'muted', order: 5 }
};
const STATUS_FALLBACK = { tone: 'muted', order: 6 };

// 依赖服务状态的展示语义；UP/DOWN 不再直接透传英文。
const SERVICE_STATUS_META = {
  UP: { label: '正常', tone: 'ok' },
  DOWN: { label: '异常', tone: 'bad' },
  DISABLED: { label: '已停用', tone: 'muted' },
  UNKNOWN: { label: '未知', tone: 'wait' }
};

function formatNumber(value) {
  return value === null || value === undefined ? '--' : value;
}

function serviceMetric(value) {
  return value === null || value === undefined ? '--' : value;
}

function statusMeta(status) {
  return { ...STATUS_FALLBACK, label: status, ...(STATUS_META[status] || {}) };
}

export default function AdminOverview() {
  const [state, setState] = useState({ loading: true, data: null, error: null });

  const load = useCallback(async () => {
    setState(previous => ({ ...previous, loading: true, error: null }));
    try {
      const data = await typedAdminClient.getOverview();
      setState({ loading: false, data, error: null });
    } catch (error) {
      setState({ loading: false, data: null, error });
    }
  }, []);

  useEffect(() => { load(); }, [load]);

  if (state.loading && !state.data) return <div aria-live="polite">正在加载运营总览</div>;
  if (state.error?.response?.status === 403) {
    return <Alert type="error" showIcon message="没有运营总览权限" description="请联系系统管理员开通 ADMIN_OVERVIEW_READ 权限。" action={<Button onClick={load}>重试</Button>} />;
  }
  if (state.error && !state.data) {
    return <Alert type="error" showIcon message="运营总览暂时不可用" description="运营指标服务未返回数据，请稍后重试。" action={<Button onClick={load}>重试</Button>} />;
  }
  if (!state.data) return <Empty description="暂无运营数据" />;

  const { generatedAt, runs, outbox, settlement, quality, services = [] } = state.data;
  const statusCounts = runs.statusCounts || {};

  // 运行状态分布：按严重度排序，并算占比。statusCounts 之和作为分母（可能与累计总数不同口径）。
  const statusEntries = Object.entries(statusCounts)
    .map(([status, count]) => ({ status, count, meta: statusMeta(status) }))
    .sort((a, b) => a.meta.order - b.meta.order || b.count - a.count);
  const statusTotal = statusEntries.reduce((sum, entry) => sum + entry.count, 0);

  // 「需要关注」：把分散在各处的非零异常收拢到顶部，零异常时整条不渲染。
  const attention = [];
  if (statusCounts.failed) attention.push({ key: 'failed', label: '失败运行', value: statusCounts.failed });
  if (outbox.failed) attention.push({ key: 'outbox', label: 'Outbox 失败', value: outbox.failed });
  if (quality.failedResultsLast24h) attention.push({ key: 'quality', label: '质量失败（24h）', value: quality.failedResultsLast24h });
  if (settlement.unreconciledRuns) attention.push({ key: 'reconcile', label: '未对账运行', value: settlement.unreconciledRuns });
  services.filter(service => service.status === 'DOWN')
    .forEach(service => attention.push({ key: `service-${service.name}`, label: `${service.name} 异常`, value: service.reason || 'DOWN' }));

  // 依赖服务表：整列全为空的任务列直接隐藏，避免出现整列 "--"。
  const taskColumnDefs = [
    { title: '排队任务', dataIndex: 'queuedTasks', key: 'queuedTasks' },
    { title: '运行任务', dataIndex: 'runningTasks', key: 'runningTasks' },
    { title: '失败任务（24小时）', dataIndex: 'failedTasksLast24h', key: 'failedTasksLast24h' }
  ];
  const serviceColumns = [
    {
      title: '服务', dataIndex: 'name', key: 'name',
      render: (name, row) => (
        <div className="ov-service">
          <span className={`ov-dot ov-dot--${(SERVICE_STATUS_META[row.status] || {}).tone || 'muted'}`} />
          <span className="ov-service__name">{name}</span>
          {row.reason ? <span className="ov-service__reason">{row.reason}</span> : null}
        </div>
      )
    },
    {
      title: '状态', dataIndex: 'status', key: 'status',
      render: status => {
        const meta = SERVICE_STATUS_META[status] || { label: status, tone: 'muted' };
        return <span className={`ov-status ov-status--${meta.tone}`}>{meta.label}</span>;
      }
    },
    ...taskColumnDefs
      .filter(column => services.some(service => service[column.dataIndex] !== null && service[column.dataIndex] !== undefined))
      .map(column => ({ ...column, render: serviceMetric }))
  ];

  return (
    <div className="admin-overview">
      <div className="ov-head">
        <div>
          <Title level={3} className="ov-title">运营总览</Title>
          <Text type="secondary">只读指标与依赖状态{generatedAt ? ` · 数据截至 ${dayjs(generatedAt).format('HH:mm:ss')}` : ''}</Text>
        </div>
        <Button icon={<ReloadOutlined />} onClick={load} loading={state.loading}>刷新</Button>
      </div>

      {attention.length > 0 && (
        <div className="ov-attention" role="status">
          <WarningOutlined className="ov-attention__icon" />
          <span className="ov-attention__label">需要关注</span>
          <div className="ov-attention__items">
            {attention.map(item => (
              <span key={item.key} className="ov-attention__item">{item.label} <b>{item.value}</b></span>
            ))}
          </div>
        </div>
      )}

      <Row gutter={[16, 16]}>
        <Col xs={24} sm={12} lg={6}><Card className="ov-kpi"><Statistic title={<>回测总数 <span className="ov-caliber">累计</span></>} value={formatNumber(runs.total)} /></Card></Col>
        <Col xs={24} sm={12} lg={6}><Card className="ov-kpi"><Statistic title={<>队列等待 <span className="ov-caliber">当前</span></>} value={formatNumber(runs.queueWaiting)} /></Card></Col>
        <Col xs={24} sm={12} lg={6}><Card className="ov-kpi"><Statistic title={<>失败 <span className="ov-caliber">近24h</span></>} value={formatNumber(runs.failedLast24h)} valueStyle={runs.failedLast24h ? { color: 'var(--hx-danger)' } : undefined} /></Card></Col>
        <Col xs={24} sm={12} lg={6}><Card className="ov-kpi"><Statistic title={<>超时 <span className="ov-caliber">近24h</span></>} value={formatNumber(runs.timedOutLast24h)} valueStyle={runs.timedOutLast24h ? { color: 'var(--hx-danger)' } : undefined} /></Card></Col>
      </Row>

      <div className="ov-grid">
        <Card title="运行状态分布" className="ov-panel">
          {statusEntries.length === 0 ? (
            <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无运行数据" />
          ) : (
            <>
              <div className="ov-bar" role="img" aria-label={statusEntries.map(entry => `${entry.meta.label} ${entry.count}`).join('，')}>
                {statusEntries.map(entry => (
                  <span
                    key={entry.status}
                    className={`ov-bar__seg ov-bar__seg--${entry.meta.tone}`}
                    style={{ width: `${statusTotal ? (entry.count / statusTotal) * 100 : 0}%` }}
                  />
                ))}
              </div>
              <ul className="ov-legend">
                {statusEntries.map(entry => (
                  <li key={entry.status} className="ov-legend__row">
                    <span className={`ov-dot ov-dot--${entry.meta.tone}`} />
                    <span className="ov-legend__label">{entry.meta.label}</span>
                    <span className="ov-legend__count">{entry.count}</span>
                    <span className="ov-legend__pct">{statusTotal ? `${Math.round((entry.count / statusTotal) * 100)}%` : '--'}</span>
                  </li>
                ))}
              </ul>
            </>
          )}
        </Card>

        <div className="ov-side">
          <Card title="Outbox" className="ov-panel">
            <Space size="large">
              <Statistic title="待发布" value={formatNumber(outbox.pending)} />
              <Statistic title="失败" value={formatNumber(outbox.failed)} valueStyle={outbox.failed ? { color: 'var(--hx-danger)' } : undefined} />
            </Space>
            <div className="ov-note">{outbox.oldestPendingAt ? `最早待发布：${dayjs(outbox.oldestPendingAt).format('MM-DD HH:mm')}` : '无待发布'}</div>
          </Card>
          <Card title="积分与数据质量" className="ov-panel">
            <Space size="large" wrap>
              <Statistic title="冻结积分" value={formatNumber(settlement.heldPoints)} />
              <Statistic title="未对账运行" value={formatNumber(settlement.unreconciledRuns)} valueStyle={settlement.unreconciledRuns ? { color: 'var(--hx-wait)' } : undefined} />
              <Statistic title="质量告警" value={formatNumber(quality.warningResultsLast24h)} valueStyle={quality.warningResultsLast24h ? { color: 'var(--hx-wait)' } : undefined} />
            </Space>
          </Card>
        </div>
      </div>

      <Card title="依赖服务状态" className="ov-panel">
        <Table rowKey="name" size="small" pagination={false} dataSource={services} columns={serviceColumns} locale={{ emptyText: '暂无服务状态' }} />
      </Card>
    </div>
  );
}
