import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { Alert, Button, Card, Col, Empty, Form, Input, InputNumber, Popconfirm, Row, Select, Space, Tag, Typography } from 'antd';
import { ReloadOutlined, SaveOutlined, UploadOutlined } from '@ant-design/icons';
import { typedAdminClient } from '../services/typedHelixApi';

const { Title, Text } = Typography;

const EMPTY_RULE = {
  basePoints: '0.0000',
  perDateDayPoints: '0.0000',
  perMillionCapitalPoints: '0.0000',
  minimumPoints: '0.0000',
  quoteTtlSeconds: 300
};

const FUTURE_BEHAVIORS = ['参数优化', '因子研究', 'Alpha 实验室', '运行任务'];
const EXAMPLE_DATE_DAYS = 3n;
const EXAMPLE_CAPITAL_MILLIONS = 1n;
const POINT_SCALE = 10000n;

function normalizedRule(rule) {
  return {
    basePoints: String(rule?.basePoints ?? EMPTY_RULE.basePoints),
    perDateDayPoints: String(rule?.perDateDayPoints ?? EMPTY_RULE.perDateDayPoints),
    perMillionCapitalPoints: String(rule?.perMillionCapitalPoints ?? EMPTY_RULE.perMillionCapitalPoints),
    minimumPoints: String(rule?.minimumPoints ?? EMPTY_RULE.minimumPoints),
    quoteTtlSeconds: Number(rule?.quoteTtlSeconds ?? EMPTY_RULE.quoteTtlSeconds)
  };
}

function idempotencyKey(prefix) {
  return `${prefix}-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;
}

function toScaledPoints(value) {
  const match = String(value ?? '').trim().match(/^(\d+)(?:\.(\d{0,4}))?$/);
  if (!match) return 0n;
  const fractional = (match[2] || '').padEnd(4, '0');
  return BigInt(match[1]) * POINT_SCALE + BigInt(fractional);
}

function formatScaledPoints(value) {
  return `${value / POINT_SCALE}.${String(value % POINT_SCALE).padStart(4, '0')}`;
}

function exampleQuote(values) {
  const base = toScaledPoints(values?.basePoints);
  const perDay = toScaledPoints(values?.perDateDayPoints);
  const perMillion = toScaledPoints(values?.perMillionCapitalPoints);
  const minimum = toScaledPoints(values?.minimumPoints);
  return formatScaledPoints([minimum, base + perDay * EXAMPLE_DATE_DAYS + perMillion * EXAMPLE_CAPITAL_MILLIONS]
    .reduce((maximum, value) => value > maximum ? value : maximum));
}

export default function AdminPointsPricing() {
  const [form] = Form.useForm();
  const formValues = Form.useWatch([], form);
  const [state, setState] = useState({ loading: true, data: null, error: null });
  const [selectedCategoryId, setSelectedCategoryId] = useState(null);
  const [saving, setSaving] = useState(false);
  const [publishing, setPublishing] = useState(false);
  const [notice, setNotice] = useState(null);

  const load = useCallback(async () => {
    setState(previous => ({ ...previous, loading: true, error: null }));
    try {
      const data = await typedAdminClient.getPointsPricing();
      setState({ loading: false, data, error: null });
      setSelectedCategoryId(previous => previous || data[0]?.categoryId || null);
    } catch (error) {
      setState({ loading: false, data: null, error });
    }
  }, []);

  useEffect(() => { load(); }, [load]);

  const summary = useMemo(
    () => state.data?.find(item => item.categoryId === selectedCategoryId) || state.data?.[0],
    [state.data, selectedCategoryId]
  );

  useEffect(() => {
    if (summary) form.setFieldsValue(normalizedRule(summary.drafts?.[0]?.rule || summary.current?.rule));
  }, [form, summary]);

  const saveDraft = async () => {
    try {
      const values = await form.validateFields();
      setSaving(true); setNotice(null);
      const draft = await typedAdminClient.createPointsPricingVersion(
        summary.categoryId,
        values,
        idempotencyKey('points-pricing-draft')
      );
      setState(previous => ({
        ...previous,
        data: previous.data.map(item => item.categoryId === summary.categoryId
          ? { ...item, drafts: [draft, ...(item.drafts || []).filter(value => value.policyVersionId !== draft.policyVersionId)] }
          : item)
      }));
      setNotice({ type: 'success', message: `草稿 v${draft.versionNo} 已保存` });
    } catch (error) {
      if (!error?.errorFields) setNotice({ type: 'error', message: error?.response?.data?.message || error?.message || '保存规则草稿失败' });
    } finally {
      setSaving(false);
    }
  };

  const publishDraft = async () => {
    const draft = summary?.drafts?.[0];
    if (!draft) return;
    setPublishing(true); setNotice(null);
    try {
      await typedAdminClient.publishPointsPricingVersion(
        summary.categoryId, draft.policyVersionId, form.getFieldValue('reason') || '发布回测积分规则', idempotencyKey('points-pricing-publish')
      );
      const published = { ...draft, status: 'published', effectiveAt: new Date().toISOString() };
      setState(previous => ({
        ...previous,
        data: previous.data.map(item => item.categoryId === summary.categoryId
          ? { ...item, current: published, drafts: (item.drafts || []).filter(value => value.policyVersionId !== draft.policyVersionId) }
          : item)
      }));
      setNotice({ type: 'success', message: '规则已发布' });
    } catch (error) {
      setNotice({ type: 'error', message: error?.response?.data?.message || error?.message || '发布规则失败' });
    } finally {
      setPublishing(false);
    }
  };

  if (state.loading && !state.data) return <div aria-live="polite">正在加载积分计费规则</div>;
  if (state.error && !state.data) {
    const forbidden = state.error.response?.status === 403;
    return <Alert
      type="error"
      showIcon
      message={forbidden ? '没有积分计费规则权限' : '积分计费规则暂时不可用'}
      description={forbidden ? '请联系系统管理员开通 ADMIN_POINTS_PRICING_MANAGE 权限。' : '规则服务未返回数据，请稍后重试。'}
      action={<Button icon={<ReloadOutlined />} onClick={load}>重试</Button>}
    />;
  }
  if (!summary) return <Empty description="暂无人员类别规则" />;

  const current = summary.current;
  const draft = summary.drafts?.[0];
  const ruleVersion = draft || current;
  const previewPoints = exampleQuote(formValues);

  return (
    <Space direction="vertical" size="large" style={{ width: '100%' }}>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 16 }}>
        <div>
          <Title level={3} style={{ margin: 0 }}>积分计费规则</Title>
          <Text type="secondary">按人员类别配置回测报价规则；积分调整是独立功能。</Text>
        </div>
        <Button icon={<ReloadOutlined />} onClick={load} loading={state.loading}>刷新</Button>
      </div>

      {notice && <Alert type={notice.type} showIcon message={notice.message} />}

      <Card title="人员类别">
        <Select
          aria-label="人员类别"
          value={summary.categoryId}
          style={{ minWidth: 280 }}
          onChange={setSelectedCategoryId}
          options={(state.data || []).map(item => ({ value: item.categoryId, label: `${item.categoryName}（${item.categoryCode}）` }))}
        />
        <Space style={{ marginLeft: 16 }}>
          <Tag color="blue">当前版本 v{current?.versionNo ?? '--'}</Tag>
          {draft && <Tag color="orange">待发布草稿 v{draft.versionNo}</Tag>}
        </Space>
      </Card>

      <Card title="回测计费规则" extra={<Text type="secondary">规则版本：{ruleVersion?.versionNo ?? '--'}</Text>}>
        <Form form={form} layout="vertical">
          <Row gutter={[16, 0]}>
            <Col xs={24} sm={12} lg={6}><Form.Item label="基础积分" name="basePoints" rules={[{ required: true, pattern: /^(0|[1-9]\d*)(\.\d{1,4})?$/, message: '请输入非负数字，最多 4 位小数' }]}><Input /></Form.Item></Col>
            <Col xs={24} sm={12} lg={6}><Form.Item label="按日期计费积分" name="perDateDayPoints" rules={[{ required: true, pattern: /^(0|[1-9]\d*)(\.\d{1,4})?$/, message: '请输入非负数字，最多 4 位小数' }]}><Input /></Form.Item></Col>
            <Col xs={24} sm={12} lg={6}><Form.Item label="每百万资金积分" name="perMillionCapitalPoints" rules={[{ required: true, pattern: /^(0|[1-9]\d*)(\.\d{1,4})?$/, message: '请输入非负数字，最多 4 位小数' }]}><Input /></Form.Item></Col>
            <Col xs={24} sm={12} lg={6}><Form.Item label="最低积分" name="minimumPoints" rules={[{ required: true, pattern: /^(0|[1-9]\d*)(\.\d{1,4})?$/, message: '请输入非负数字，最多 4 位小数' }]}><Input /></Form.Item></Col>
            <Col xs={24} sm={12} lg={6}><Form.Item label="报价有效期（秒）" name="quoteTtlSeconds" rules={[{ required: true, type: 'number', min: 1, max: 86400 }]}><InputNumber min={1} max={86400} precision={0} style={{ width: '100%' }} /></Form.Item></Col>
            <Col xs={24} sm={12} lg={18}><Form.Item label="调整理由" name="reason" rules={[{ required: true, whitespace: true, max: 500, message: '请输入调整理由' }]}><Input /></Form.Item></Col>
          </Row>
          <Text type="secondary" aria-live="polite">示例报价：{previewPoints} 积分（3 个自然日、100 万初始资金）</Text>
          <Space>
            <Button type="primary" icon={<SaveOutlined />} onClick={saveDraft} loading={saving}>保存规则草稿</Button>
            {draft && <Popconfirm title="发布后将影响新回测报价，确认发布吗？" okText="确认发布" cancelText="取消" onConfirm={publishDraft}>
              <Button icon={<UploadOutlined />} loading={publishing}>发布草稿 v{draft.versionNo}</Button>
            </Popconfirm>}
          </Space>
        </Form>
      </Card>

      <Card title="其他行为计费">
        <Row gutter={[16, 16]}>
          {FUTURE_BEHAVIORS.map(behavior => <Col xs={24} sm={12} lg={6} key={behavior}>
            <Card size="small" title={behavior}><Tag>尚未接入收费</Tag></Card>
          </Col>)}
        </Row>
      </Card>
    </Space>
  );
}
