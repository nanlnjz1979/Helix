import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { Alert, Button, Card, Descriptions, Drawer, Input, Modal, Select, Segmented, Space, Tag, Typography, message } from 'antd';
import Table from '../components/SkeletonTable';
import { EyeOutlined, ReloadOutlined } from '@ant-design/icons';
import { typedAdminClient } from '../services/typedHelixApi';
import './AdminTemplateReview.css';

const { Title, Text } = Typography;

const STATUS_TABS = [
  { label: '待审', value: 'reviewing' },
  { label: '已通过', value: 'published' },
  { label: '已驳回', value: 'rejected' },
  { label: '已下线', value: 'offline' }
];
const STATUS_LABELS = { reviewing: '待审', published: '已通过', rejected: '已驳回', offline: '已下线' };
const STATUS_COLORS = { reviewing: 'processing', published: 'success', rejected: 'error', offline: 'default' };
const RISK_LABELS = { low: '低风险', medium: '中风险', high: '高风险' };
const RISK_COLORS = { low: 'green', medium: 'orange', high: 'red' };

function formatDateTime(value) {
  if (!value) return '--';
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? '--' : date.toLocaleString('zh-CN');
}

/** 把提交时间换算成「已等待 X」；队列里最该关心的是谁等得最久。 */
function waitedFor(iso) {
  if (!iso) return '--';
  const started = new Date(iso).getTime();
  if (Number.isNaN(started)) return '--';
  const minutes = Math.floor((Date.now() - started) / 60000);
  if (minutes < 1) return '刚刚';
  if (minutes < 60) return `${minutes} 分钟`;
  const hours = Math.floor(minutes / 60);
  if (hours < 24) return `${hours} 小时`;
  return `${Math.floor(hours / 24)} 天`;
}

/** 代码 / JSON 都走同一套等宽块，颜色由 CSS 变量按主题给。 */
function CodeBlock({ children, short }) {
  return <pre className={short ? 'rev-code rev-code--short' : 'rev-code'}>{children}</pre>;
}

export default function AdminTemplateReview() {
  const [status, setStatus] = useState('reviewing');
  const [state, setState] = useState({ loading: true, rows: [], error: null });
  const [riskFilter, setRiskFilter] = useState([]);
  const [detail, setDetail] = useState({ open: false, loading: false, record: null, error: null });
  const [approving, setApproving] = useState(null);
  const [rejecting, setRejecting] = useState(null);
  const [reason, setReason] = useState('');
  const [reasonError, setReasonError] = useState('');
  const [submitting, setSubmitting] = useState(false);

  const load = useCallback(async (target) => {
    setState((previous) => ({ ...previous, loading: true, error: null }));
    try {
      const rows = await typedAdminClient.listTemplateReviews(target);
      setState({ loading: false, rows: Array.isArray(rows) ? rows : [], error: null });
    } catch (error) {
      setState({ loading: false, rows: [], error });
    }
  }, []);

  useEffect(() => { load(status); }, [status, load]);

  const openDetail = async (row) => {
    setDetail({ open: true, loading: true, record: null, error: null });
    try {
      const record = await typedAdminClient.getTemplateReview(row.templateId, row.templateVersionId);
      setDetail({ open: true, loading: false, record, error: null });
    } catch (error) {
      setDetail({ open: true, loading: false, record: null, error });
    }
  };

  const doApprove = async () => {
    if (!approving) return;
    setSubmitting(true);
    try {
      await typedAdminClient.approveTemplate(approving.templateId, approving.templateVersionId);
      message.success('审核通过，发布费已结算并已上架');
      setApproving(null);
      setDetail({ open: false, loading: false, record: null, error: null });
      await load(status);
    } catch (error) {
      message.error(error?.payload?.message || error.message || '审核通过失败');
    } finally {
      setSubmitting(false);
    }
  };

  const doReject = async () => {
    if (!rejecting) return;
    const trimmed = reason.trim();
    if (!trimmed) {
      setReasonError('请填写驳回原因，作者需要知道要改什么');
      return;
    }
    setSubmitting(true);
    try {
      await typedAdminClient.rejectTemplate(rejecting.templateId, rejecting.templateVersionId, trimmed);
      message.success('已驳回，发布费已退回作者');
      setRejecting(null);
      setReason('');
      setReasonError('');
      setDetail({ open: false, loading: false, record: null, error: null });
      await load(status);
    } catch (error) {
      message.error(error?.payload?.message || error.message || '驳回失败');
    } finally {
      setSubmitting(false);
    }
  };

  const rows = useMemo(() => state.rows.filter(
    (row) => riskFilter.length === 0 || riskFilter.includes(row.riskLevel)
  ), [state.rows, riskFilter]);

  const pending = status === 'reviewing';
  const oldest = useMemo(() => {
    if (!pending || state.rows.length === 0) return null;
    return state.rows.reduce((min, row) => (row.createdAt < min ? row.createdAt : min), state.rows[0].createdAt);
  }, [pending, state.rows]);
  const highRisk = state.rows.filter((row) => row.riskLevel === 'high').length;

  const columns = [
    {
      title: '模板',
      dataIndex: 'name',
      key: 'name',
      render: (value, row) => (
        <Space direction="vertical" size={2}>
          <Text strong>{value}</Text>
          {(row.tags || []).length > 0 && (
            <Space size={[4, 4]} wrap>{(row.tags || []).map((tag) => <Tag key={tag}>{tag}</Tag>)}</Space>
          )}
        </Space>
      )
    },
    { title: '作者', dataIndex: 'authorName', key: 'authorName', render: (value) => value || <Text type="secondary">已注销</Text> },
    {
      title: '风险',
      dataIndex: 'riskLevel',
      key: 'riskLevel',
      render: (value) => <Tag color={RISK_COLORS[value] || 'default'}>{RISK_LABELS[value] || value || '--'}</Tag>
    },
    { title: '版本', dataIndex: 'versionNo', key: 'versionNo', render: (value) => `v${value}` },
    { title: '发布费', dataIndex: 'publishFeePoints', key: 'publishFeePoints', render: (value) => `${value ?? 0} 积分` },
    pending
      ? { title: '已等待', dataIndex: 'createdAt', key: 'createdAt', render: (value) => waitedFor(value) }
      : { title: '决定时间', dataIndex: 'reviewedAt', key: 'reviewedAt', render: formatDateTime },
    pending
      ? { title: '提交时间', dataIndex: 'createdAt', key: 'submittedAt', render: formatDateTime }
      : { title: '审核人', dataIndex: 'reviewedByName', key: 'reviewedByName', render: (value) => value || '--' },
    ...(pending ? [] : [{
      title: '状态', dataIndex: 'status', key: 'status',
      render: (value) => <Tag color={STATUS_COLORS[value] || 'default'}>{STATUS_LABELS[value] || value}</Tag>
    }]),
    {
      title: '操作',
      key: 'action',
      render: (_, row) => (
        <Space size="small">
          <Button size="small" icon={<EyeOutlined />} onClick={() => openDetail(row)}>查看内容</Button>
          {pending && <Button size="small" type="primary" onClick={() => setApproving(row)}>通过</Button>}
          {pending && <Button size="small" danger onClick={() => { setRejecting(row); setReason(''); setReasonError(''); }}>驳回</Button>}
        </Space>
      )
    }
  ];

  const record = detail.record;

  return (
    <div className="template-review">
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 16, marginBottom: 16, flexWrap: 'wrap' }}>
        <div>
          <Title level={3} style={{ margin: 0 }}>模板审核</Title>
          <Text type="secondary">审核通过会结算发布费并立即上架；驳回会退回发布费。两种操作都不可撤销。</Text>
        </div>
        <Button icon={<ReloadOutlined />} onClick={() => load(status)} loading={state.loading}>刷新</Button>
      </div>

      {state.error && (
        <Alert
          type="error"
          showIcon
          style={{ marginBottom: 16 }}
          message="审核队列加载失败"
          description={state.error?.payload?.message || state.error.message || '请稍后重试'}
          action={<Button onClick={() => load(status)}>重试</Button>}
        />
      )}

      {pending && !state.error && (
        <div className="rev-stats">
          <div className="rev-stat">
            <div className="rev-stat-label">待审</div>
            <div className="rev-stat-value">{state.rows.length}</div>
            <div className="rev-stat-hint">按提交时间排序，先到先审</div>
          </div>
          <div className="rev-stat">
            <div className="rev-stat-label">最久已等待</div>
            <div className="rev-stat-value">{oldest ? waitedFor(oldest) : '--'}</div>
            <div className="rev-stat-hint">{oldest ? `最早提交于 ${formatDateTime(oldest)}` : '队列为空'}</div>
          </div>
          <div className="rev-stat">
            <div className="rev-stat-label">高风险</div>
            <div className="rev-stat-value">{highRisk}</div>
            <div className="rev-stat-hint">建议优先看</div>
          </div>
        </div>
      )}

      <Card
        title={
          <Space>
            <Segmented options={STATUS_TABS} value={status} onChange={setStatus} />
            <Select
              mode="multiple"
              allowClear
              placeholder="按风险筛选"
              style={{ minWidth: 180 }}
              value={riskFilter}
              onChange={setRiskFilter}
              options={[
                { label: '高风险', value: 'high' },
                { label: '中风险', value: 'medium' },
                { label: '低风险', value: 'low' }
              ]}
            />
          </Space>
        }
      >
        <Table
          loading={state.loading}
          rowKey="templateVersionId"
          columns={columns}
          dataSource={rows}
          pagination={{ pageSize: 10, hideOnSinglePage: true }}
          locale={{ emptyText: pending ? '暂无待审核模板' : '这个状态下还没有记录' }}
        />
      </Card>

      <Drawer
        title={record ? `审核内容：${record.name} v${record.versionNo}` : '审核内容'}
        width={780}
        open={detail.open}
        onClose={() => setDetail({ open: false, loading: false, record: null, error: null })}
        footer={record && record.status === 'reviewing' ? (
          <Space style={{ float: 'right' }}>
            <Button danger onClick={() => { setRejecting(record); setReason(''); setReasonError(''); }}>驳回</Button>
            <Button type="primary" onClick={() => setApproving(record)}>通过并上架</Button>
          </Space>
        ) : null}
      >
        {detail.loading && <Card loading />}
        {detail.error && <Alert type="error" showIcon message="详情加载失败" description="请关闭后重试。" />}
        {record && (
          <>
            <Descriptions bordered size="small" column={2}>
              <Descriptions.Item label="模板名称">{record.name}</Descriptions.Item>
              <Descriptions.Item label="作者">{record.authorName || record.authorId}</Descriptions.Item>
              <Descriptions.Item label="作者">{record.authorName || record.authorId || '--'}</Descriptions.Item>
              <Descriptions.Item label="风险等级">
                <Tag color={RISK_COLORS[record.riskLevel] || 'default'}>{RISK_LABELS[record.riskLevel] || record.riskLevel || '--'}</Tag>
              </Descriptions.Item>
              <Descriptions.Item label="语言">{record.language || '--'}</Descriptions.Item>
              <Descriptions.Item label="SDK">
                {record.sdkType || '--'}{record.minimumSdkVersion ? `（最低 ${record.minimumSdkVersion}）` : ''}
              </Descriptions.Item>
              <Descriptions.Item label="发布费">{record.publishFeePoints ?? 0} 积分</Descriptions.Item>
              <Descriptions.Item label="克隆价格">{record.clonePricePoints ?? 0} 积分</Descriptions.Item>
              <Descriptions.Item label="标签" span={2}>{(record.tags || []).join('、') || '--'}</Descriptions.Item>
              <Descriptions.Item label="说明" span={2}>{record.description || '--'}</Descriptions.Item>
              <Descriptions.Item label="风险提示" span={2}>{record.riskNotice || '--'}</Descriptions.Item>
              <Descriptions.Item label="数据要求" span={2}>{record.dataRequirements || '--'}</Descriptions.Item>
            </Descriptions>

            {record.rejectionReason && (
              <>
                <div className="rev-section-title">驳回原因</div>
                <div className="rev-reason">{record.rejectionReason}</div>
              </>
            )}

            <div className="rev-section-title">策略代码</div>
            <CodeBlock>{record.code || '未提交代码'}</CodeBlock>

            <div className="rev-section-title">参数 Schema</div>
            <CodeBlock short>{JSON.stringify(record.parameterSchema || {}, null, 2)}</CodeBlock>

            {record.qwesdkReportSummary && Object.keys(record.qwesdkReportSummary).length > 0 && (
              <>
                <div className="rev-section-title">SDK 检查摘要</div>
                <CodeBlock short>{JSON.stringify(record.qwesdkReportSummary, null, 2)}</CodeBlock>
              </>
            )}
          </>
        )}
      </Drawer>

      <Modal
        title="确认通过并上架"
        open={Boolean(approving)}
        onOk={doApprove}
        onCancel={() => setApproving(null)}
        okText="确认通过"
        cancelText="取消"
        confirmLoading={submitting}
      >
        {approving && (
          <Space direction="vertical" size="small">
            <Text>将通过「{approving.name} v{approving.versionNo}」。</Text>
            <Text>模板会立即上架，并向作者结算 <Text strong>{approving.publishFeePoints ?? 0} 积分</Text> 发布费。</Text>
            <Text type="secondary">该操作不可撤销，事后只能下线。</Text>
          </Space>
        )}
      </Modal>

      <Modal
        title="驳回模板"
        open={Boolean(rejecting)}
        onOk={doReject}
        onCancel={() => { setRejecting(null); setReason(''); setReasonError(''); }}
        okText="确认驳回并退回发布费"
        cancelText="取消"
        confirmLoading={submitting}
      >
        <Text type="secondary">作者会看到这段原因，请写清楚要改什么。</Text>
        <Input.TextArea
          rows={4}
          style={{ marginTop: 12 }}
          value={reason}
          status={reasonError ? 'error' : undefined}
          onChange={(event) => { setReason(event.target.value); if (reasonError) setReasonError(''); }}
          placeholder="例如：风险提示太笼统，请补充最大回撤与适用市场说明"
        />
        {reasonError && <Text type="danger" style={{ display: 'block', marginTop: 8 }}>{reasonError}</Text>}
      </Modal>
    </div>
  );
}
