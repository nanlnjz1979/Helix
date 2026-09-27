import React, { useCallback, useEffect, useRef, useState } from 'react';
import { Alert, Button, Card, Progress, Space, Tag, Typography } from 'antd';
import { Link } from 'react-router-dom';
import { ReloadOutlined, PlusOutlined, RightOutlined } from '@ant-design/icons';
import { typedBacktestClient } from '../services/typedHelixApi';

const { Title, Text } = Typography;
const PAGE_SIZE = 25;

const STATUS_LABELS = {
  created: '已创建',
  submitting: '提交中',
  queued: '排队中',
  running: '运行中',
  persisting: '结果保存中',
  cancelling: '取消处理中',
  succeeded: '已完成',
  failed: '执行失败',
  timed_out: '已超时',
  cancelled: '已取消'
};

const STATUS_COLORS = {
  succeeded: 'success',
  failed: 'error',
  timed_out: 'error',
  cancelled: 'default'
};

function errorMessage(error) {
  return error?.response?.data?.message || error?.message || '回测运行加载失败';
}

function formatCreatedAt(value) {
  if (!value) return '--';
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? '--' : date.toLocaleString('zh-CN');
}

export default function BacktestRunList() {
  const [status, setStatus] = useState('');
  const [cursor, setCursor] = useState('');
  const [page, setPage] = useState({ items: [], page: { hasNext: false, nextCursor: null } });
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const requestSequence = useRef(0);

  const load = useCallback(async () => {
    const requestId = requestSequence.current + 1;
    requestSequence.current = requestId;
    setLoading(true);
    setError('');
    const query = { pageSize: PAGE_SIZE };
    if (status) query.status = status;
    if (cursor) query.cursor = cursor;
    try {
      const response = await typedBacktestClient.listRuns(query);
      if (requestId === requestSequence.current) {
        setPage({ items: response?.items || [], page: response?.page || { hasNext: false, nextCursor: null } });
      }
    } catch (loadError) {
      if (requestId === requestSequence.current) {
        setPage({ items: [], page: { hasNext: false, nextCursor: null } });
        setError(loadError);
      }
    } finally {
      if (requestId === requestSequence.current) {
        setLoading(false);
      }
    }
  }, [cursor, status]);

  useEffect(() => {
    load();
  }, [load]);

  const changeStatus = (value) => {
    setStatus(value);
    setCursor('');
  };

  const isForbidden = error?.response?.status === 403;

  if (loading && page.items.length === 0 && !error) {
    return <Card loading title="回测运行列表" />;
  }

  return (
    <Space direction="vertical" size={16} style={{ width: '100%' }}>
      <Space style={{ width: '100%', justifyContent: 'space-between' }} wrap>
        <div>
          <Title level={3} style={{ margin: 0 }}>回测运行列表</Title>
          <Text type="secondary">查看当前账号提交的回测任务及执行状态</Text>
        </div>
        <Space>
          <label htmlFor="backtest-status">状态</label>
          <select
            id="backtest-status"
            aria-label="状态"
            value={status}
            onChange={(event) => changeStatus(event.target.value)}
            style={{ width: 150, height: 32, border: '1px solid #d9d9d9', borderRadius: 6, padding: '0 8px' }}
          >
            <option value="">全部状态</option>
            {Object.entries(STATUS_LABELS).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
          </select>
          <Button icon={<PlusOutlined />} type="primary" href="/backtest">创建回测</Button>
        </Space>
      </Space>

      {error ? (
        <Card>
          <Alert
            type="error"
            showIcon
            message={isForbidden ? '没有权限查看回测运行' : '回测运行加载失败'}
            description={errorMessage(error)}
            action={<Button icon={<ReloadOutlined />} onClick={load}>重试</Button>}
          />
        </Card>
      ) : page.items.length === 0 ? (
        <Card>
          <Text>暂无回测运行</Text>
        </Card>
      ) : (
        <Space direction="vertical" size={12} style={{ width: '100%' }}>
          {page.items.map((run) => {
            const runStatus = String(run.status || '').toLowerCase();
            const statusLabel = STATUS_LABELS[runStatus] || run.status || '未知';
            return (
              <Card key={run.runId} size="small">
                <Space direction="vertical" size={8} style={{ width: '100%' }}>
                  <Space style={{ width: '100%', justifyContent: 'space-between' }} wrap>
                    <Space>
                      <Text strong>{run.runId}</Text>
                      <Tag aria-label={`状态 ${statusLabel}`} color={STATUS_COLORS[runStatus] || 'processing'}>{statusLabel}</Tag>
                    </Space>
                    <Link to={`/backtests/${encodeURIComponent(run.runId)}`} aria-label={`查看详情 ${run.runId}`}>
                      查看详情 <RightOutlined />
                    </Link>
                  </Space>
                  <Space wrap>
                    <Text type="secondary">策略版本：{run.strategyVersionId || '--'}</Text>
                    <Text type="secondary">创建时间：{formatCreatedAt(run.createdAt)}</Text>
                    <Text type="secondary">进度：{Number(run.progress || 0)}%</Text>
                  </Space>
                  <Progress percent={Math.max(0, Math.min(100, Number(run.progress || 0)))} showInfo={false} status={runStatus === 'failed' ? 'exception' : runStatus === 'succeeded' ? 'success' : 'active'} />
                </Space>
              </Card>
            );
          })}
          <Space style={{ justifyContent: 'flex-end', width: '100%' }}>
            <Button
              disabled={!page.page?.hasNext || loading}
              loading={loading}
              onClick={() => setCursor(page.page.nextCursor || '')}
            >
              下一页
            </Button>
          </Space>
        </Space>
      )}
    </Space>
  );
}
