import React, { useCallback, useEffect, useRef, useState } from 'react';
import dayjs from 'dayjs';
import { Alert, Button, Card, DatePicker, Form, Input, Modal, Select, Space, Tag, Typography } from 'antd';
import Table from '../components/SkeletonTable';
import { PlusOutlined, ReloadOutlined } from '@ant-design/icons';
import { typedAdminClient } from '../services/typedHelixApi';
import DatasetRegistrationImport from './DatasetRegistrationImport';
import './AdminDatasets.css';

// 生命周期只表示发布状态；能否回测由 Manifest 能力单独判断。
const labels = { registered: ['已登记', 'processing'], ready: ['已发布', 'success'], blocked: ['已阻断', 'error'], withdrawn: ['已撤回', 'warning'] };
// 质量状态中文映射；后端取值只有 ready/warning/blocked（见 JdbcAdminDatasetRepository.normalizeQualityStatus），没有 failed。
const qualityLabels = {
  ready: ['可用', 'success'],
  passed: ['可用', 'success'],
  warning: ['告警', 'warning'],
  passed_with_warnings: ['告警', 'warning'],
  blocked: ['阻断', 'error'],
  withdrawn: ['撤回', 'default']
};
const storageModeLabels = {
  immutable_table: ['不可变发布表', 'blue'],
  current_view: ['滚动视图', 'orange'],
  versioned_view: ['固定版本视图', 'green'],
  versioned_base: ['冻结基表', 'cyan'],
  bundle: ['组合包', 'geekblue']
};
const compatibilityPresets = {
  stock: {
    label: '个股日线',
    values: {
      noneTable: 'stock_daily', qfqTable: 'stock_daily_qfq_v', hfqTable: 'stock_daily_hfq_v',
      market: 'CN_A_SHARE', displayName: 'A股日线'
    }
  },
  etf: {
    label: 'ETF 日线',
    values: {
      noneTable: 'etf_daily_v', qfqTable: 'etf_daily_qfq_v', hfqTable: 'etf_daily_hfq_v',
      market: 'CN_A_ETF', displayName: 'ETF 日线'
    }
  },
  custom: {
    label: '自定义',
    values: { noneTable: '', qfqTable: '', hfqTable: '', market: '', displayName: '' }
  }
};
const compatibilityPresetOptions = Object.entries(compatibilityPresets).map(([value, preset]) => ({
  value, label: preset.label
}));
// 数据集默认读取/信号口径。Manifest 永远映射三张表，这里决定回测时用哪张做信号面板
// （双口径策略要求 hfq/qfq，所以登记表单必须能选，不能写死 none）。
const adjustmentModeLabels = { none: '不复权', qfq: '前复权', hfq: '后复权' };
const adjustmentModeOptions = Object.entries(adjustmentModeLabels).map(([value, label]) => ({ value, label }));
// 生命周期操作弹窗标题；delete 与 publish/block/withdraw 共用同一个「填原因」弹窗。
const ACTION_LABELS = { publish: '发布', block: '阻断', withdraw: '撤回', delete: '删除' };

function canonicalizeManifest(value) {
  if (Array.isArray(value)) return value.map(canonicalizeManifest);
  if (value && typeof value === 'object') {
    return Object.keys(value).sort().reduce((result, key) => {
      result[key] = canonicalizeManifest(value[key]);
      return result;
    }, {});
  }
  return value;
}

async function calculateManifestHash(manifest) {
  const cryptoApi = globalThis.crypto;
  if (!cryptoApi?.subtle || typeof TextEncoder === 'undefined') {
    throw new Error('当前浏览器不支持 Manifest Hash 计算，请升级浏览器');
  }
  const canonicalJson = JSON.stringify(canonicalizeManifest(manifest));
  const digest = await cryptoApi.subtle.digest('SHA-256', new TextEncoder().encode(canonicalJson));
  const hex = Array.from(new Uint8Array(digest), (byte) => byte.toString(16).padStart(2, '0')).join('');
  return `sha256:${hex}`;
}

function lifecycleTag(value) {
  const [label, color] = labels[value] || [value || '未知', 'default'];
  return <Tag color={color}>{label}</Tag>;
}

function qualityTag(value) {
  const [label, color] = qualityLabels[value] || [value || '未知', 'default'];
  return <Tag color={color}>{label}</Tag>;
}

function executionCapabilityTag(item) {
  const schemaVersion = item.schemaVersion || item.manifestJson?.schemaVersion;
  const capabilities = item.manifestJson?.capabilities;
  // 组合包本身没有执行能力，回测时按策略市场展开为具体的主数据集
  if (schemaVersion === 'dataset-bundle-v1') {
    return <Tag color="geekblue">组合数据集</Tag>;
  }
  if (schemaVersion === 'v2') {
    if (capabilities?.backtestDailyExecution === true && capabilities?.catalogOnly === false) {
      return <Tag color="green">可执行回测</Tag>;
    }
    if (capabilities?.backtestDailyExecution === false && capabilities?.catalogOnly === true) {
      return <Tag color="gold">仅目录 / 研究辅助</Tag>;
    }
    return <Tag color="default">能力未知</Tag>;
  }
  return <Tag color="blue">旧版可执行</Tag>;
}

export default function AdminDatasets() {
  const [form] = Form.useForm();
  // 登记按钮与首个字段的引用，用于内联面板的焦点管理。
  const registerButtonRef = useRef(null);
  const firstFieldRef = useRef(null);
  const [items, setItems] = useState([]);
  const [state, setState] = useState({ loading: true, error: null });
  // 服务端筛选 + 分页：query 即请求参数，pageInfo 保存服务端返回的总数与页码。
  const [query, setQuery] = useState({ q: '', datasetId: undefined, lifecycleStatus: undefined, qualityStatus: undefined, storageMode: undefined, adjustmentMode: undefined, groupBy: undefined, executionCapability: undefined, page: 1, pageSize: 50 });
  const [pageInfo, setPageInfo] = useState({ total: 0, page: 1, pageSize: 50 });
  const [qInput, setQInput] = useState('');
  const [registerOpen, setRegisterOpen] = useState(false);
  const [registrationEntryMode, setRegistrationEntryMode] = useState('package');
  const [compatibilityPreset, setCompatibilityPreset] = useState('stock');
  const [submitting, setSubmitting] = useState(false);
  const [action, setAction] = useState(null);
  const [actionReason, setActionReason] = useState('');
  const [actionError, setActionError] = useState(null);
  // 元数据编辑走独立弹窗（字段与登记不同），与生命周期操作的原因弹窗分开。
  const [editForm] = Form.useForm();
  const [editTarget, setEditTarget] = useState(null);
  const [editError, setEditError] = useState(null);

  const listRequest = useRef(0);
  const load = useCallback((nextQuery) => {
    // 查询序号：改筛选或翻页很快时，先发出的慢响应不能覆盖后发的结果。
    const requestId = ++listRequest.current;
    const isCurrent = () => requestId === listRequest.current;
    setState({ loading: true, error: null });
    const params = {
      q: nextQuery.q?.trim() || undefined,
      datasetId: nextQuery.datasetId,
      lifecycleStatus: nextQuery.lifecycleStatus,
      qualityStatus: nextQuery.qualityStatus,
      storageMode: nextQuery.storageMode,
      adjustmentMode: nextQuery.adjustmentMode,
      groupBy: nextQuery.groupBy,
      executionCapability: nextQuery.executionCapability,
      page: nextQuery.page,
      pageSize: nextQuery.pageSize
    };
    return typedAdminClient.listDatasets(params).then((response) => {
      if (!isCurrent()) return;
      setItems(Array.isArray(response?.items) ? response.items : []);
      setPageInfo({
        total: response?.total ?? 0,
        page: response?.page ?? nextQuery.page,
        pageSize: response?.pageSize ?? nextQuery.pageSize
      });
      setState({ loading: false, error: null });
    }).catch((error) => {
      if (!isCurrent()) return;
      setItems([]);
      setState({ loading: false, error });
    });
  }, []);

  useEffect(() => { load(query); }, [load, query]);

  // 筛选/搜索变更后回到第 1 页，避免停留在越界页。
  const updateFilter = (patch) => setQuery((current) => ({ ...current, ...patch, page: 1 }));
  // 「仅可回测版本」同时约束发布、质量和 Manifest 执行能力；能力条件由服务端在分页前判断。
  const runnableOnly = query.lifecycleStatus === 'ready' && query.qualityStatus === 'ready' &&
    query.executionCapability === 'backtest_executable';
  // 面板展开后把焦点移到第一个字段，收起由关闭按钮显式归还焦点。
  useEffect(() => {
    if (registerOpen) firstFieldRef.current?.focus();
  }, [registerOpen, registrationEntryMode]);

  const openRegister = () => {
    setActionError(null);
    setRegistrationEntryMode('package');
    setRegisterOpen(true);
  };
  const closeRegister = () => {
    setActionError(null);
    form.resetFields();
    setRegistrationEntryMode('package');
    setCompatibilityPreset('stock');
    setRegisterOpen(false);
  };

  const openCompatibilityManual = () => {
    setActionError(null);
    setCompatibilityPreset('stock');
    form.setFieldsValue(compatibilityPresets.stock.values);
    setRegistrationEntryMode('manual');
  };

  const applyCompatibilityPreset = (value) => {
    setCompatibilityPreset(value);
    form.setFieldsValue(compatibilityPresets[value].values);
  };

  const registerImported = async (request, actionMode) => {
    setSubmitting(true);
    try {
      await typedAdminClient.registerDataset(request);
      if (actionMode === 'publish') {
        const qualityConfirmation = request.qualityStatus === 'passed_with_warnings'
          ? '管理员已确认质量告警；'
          : '';
        const validationSummary = request.storageMode === 'bundle'
          ? 'Bundle Hash、成员引用与覆盖交集校验通过'
          : 'Manifest、结构目录与 DDL Hash 校验通过';
        await typedAdminClient.publishDataset(
          request.id,
          request.version,
          `登记包登记并发布：${qualityConfirmation}${validationSummary}`
        );
      }
      setActionError(null);
      form.resetFields();
      setRegistrationEntryMode('package');
      setRegisterOpen(false);
      await load(query);
    } catch (error) {
      setActionError(error);
    } finally {
      setSubmitting(false);
    }
  };

  const register = async (values) => {
    setSubmitting(true);
    try {
      const {
        noneTable,
        qfqTable,
        hfqTable,
        ...requestValues
      } = values;
      const coverageStart = values.coverageStart?.format('YYYY-MM-DD');
      const coverageEnd = values.coverageEnd?.format('YYYY-MM-DD');
      const componentCoverage = {
        daily: {
          database: 'default',
          tables: { none: noneTable?.trim(), qfq: qfqTable?.trim(), hfq: hfqTable?.trim() }
        }
      };
      // ClickHouse and the fixed daily protocol are platform-owned; the form only defines tables and coverage.
      const generatedManifest = {
        datasetId: values.id?.trim(),
        releaseVersion: values.version?.trim(),
        sourceType: 'clickhouse',
        schemaVersion: 'v1',
        storageMode: 'immutable_table',
        coverage: { start: coverageStart, end: coverageEnd },
        components: componentCoverage
      };
      const manifestJson = generatedManifest;
      const manifestHash = await calculateManifestHash(manifestJson);
      await typedAdminClient.registerDataset({
        ...requestValues,
        manifestHash,
        sourceProvider: values.sourceProvider || 'stockdata',
        serviceStatus: values.serviceStatus || 'available',
        storageMode: 'immutable_table',
        adjustmentMode: values.adjustmentMode,
        qualityStatus: 'ready',
        schemaVersion: 'v1',
        componentCoverage,
        manifestJson,
        coverageStart,
        coverageEnd,
        latestCompleteTradingDate: coverageEnd,
        pointInTimeSupport: false
      });
      // 成功：清错误、收起面板、重置表单、刷新列表。
      setActionError(null);
      form.resetFields();
      setRegisterOpen(false);
      await load(query);
    } catch (error) {
      // 失败：保留错误、面板保持展开。
      setActionError(error);
    } finally {
      setSubmitting(false);
    }
  };

  const runAction = async () => {
    if (!actionReason.trim()) return;
    setSubmitting(true);
    try {
      await typedAdminClient[`${action.operation}Dataset`](action.id, action.version, actionReason.trim());
      setAction(null);
      setActionReason('');
      setActionError(null);
      await load(query);
    } catch (error) {
      setActionError(error);
    } finally {
      setSubmitting(false);
    }
  };

  const openAction = (operation, item) => {
    setActionError(null);
    setAction({ operation, ...item });
  };

  // 编辑弹窗打开时把当前值灌进表单；空值用空串，提交时空串即「清空该字段」。
  useEffect(() => {
    if (!editTarget) return;
    editForm.setFieldsValue({
      displayName: editTarget.displayName ?? '',
      market: editTarget.market ?? '',
      frequency: editTarget.frequency ?? ''
    });
  }, [editTarget, editForm]);

  const openEdit = (item) => { setEditError(null); setEditTarget(item); };
  const closeEdit = () => { setEditError(null); setEditTarget(null); editForm.resetFields(); };

  const submitEdit = async (values) => {
    if (!editTarget) return;
    setSubmitting(true);
    try {
      await typedAdminClient.updateDatasetMetadata(editTarget.id, editTarget.version, {
        displayName: values.displayName ?? '',
        market: values.market ?? '',
        frequency: values.frequency ?? ''
      });
      setEditTarget(null);
      editForm.resetFields();
      await load(query);
    } catch (error) {
      setEditError(error);
    } finally {
      setSubmitting(false);
    }
  };

  const columns = [
    {
      title: '数据集 / 版本', key: 'identity',
      render: (_, item) => (
        <div className="admin-dataset-identity">
          <span className="admin-dataset-identity__id">
            {item.id}
            {item.versionCount > 1 ? (
              <button
                type="button"
                className="admin-dataset-identity__count"
                onClick={() => updateFilter({ datasetId: item.id, groupBy: undefined })}
              >
                共 {item.versionCount} 个版本 · 查看
              </button>
            ) : null}
          </span>
          <span className="admin-dataset-identity__version">{item.version}</span>
          {(item.sourceProvider || item.market || item.frequency) && (
            <span className="admin-dataset-identity__meta">
              {[item.sourceProvider, [item.market, item.frequency].filter(Boolean).join(' / ')].filter(Boolean).join(' · ')}
            </span>
          )}
        </div>
      )
    },
    { title: '类型', dataIndex: 'storageMode', key: 'storageMode', width: 100, render: (value) => {
      const [label, color] = storageModeLabels[value] || storageModeLabels.immutable_table;
      return <Tag color={color}>{label}</Tag>;
    } },
    { title: '能力', key: 'executionCapability', width: 132, render: (_, item) => executionCapabilityTag(item) },
    { title: '复权方式', dataIndex: 'adjustmentMode', key: 'adjustmentMode', width: 88, render: (value) => adjustmentModeLabels[value] || '--' },
    { title: '覆盖范围', key: 'coverage', width: 220, render: (_, item) => (
      item.coverageStart === item.coverageEnd
        ? `单日 ${item.coverageStart}`
        : `${item.coverageStart} 至 ${item.coverageEnd}`
    ) },
    { title: '质量', dataIndex: 'qualityStatus', key: 'qualityStatus', width: 72, render: qualityTag },
    { title: '生命周期', dataIndex: 'lifecycleStatus', key: 'lifecycleStatus', width: 88, render: lifecycleTag },
    { title: '操作', key: 'actions', width: 200, render: (_, item) => <Space wrap>
      {item.lifecycleStatus === 'registered' && <Button aria-label="发布" type="primary" onClick={() => openAction('publish', item)}>发布</Button>}
      {item.lifecycleStatus !== 'blocked' && item.lifecycleStatus !== 'withdrawn' && <Button aria-label="阻断" onClick={() => openAction('block', item)}>阻断</Button>}
      {item.lifecycleStatus !== 'withdrawn' && <Button aria-label="撤回" danger onClick={() => openAction('withdraw', item)}>撤回</Button>}
      <Button aria-label="编辑" onClick={() => openEdit(item)}>编辑</Button>
      <Button aria-label="删除" danger onClick={() => openAction('delete', item)}>删除</Button>
    </Space> }
  ];

  return <div className="admin-dataset-page">
    <Space style={{ width: '100%', justifyContent: 'space-between', marginBottom: 16 }}>
      <div><Typography.Title level={3} style={{ margin: 0 }}>数据集管理</Typography.Title><Typography.Text type="secondary">登记 stockdata 已生成的版本，管理平台可用状态 · 仅登记 Manifest 或组合包，不上传原始数据、不写入 ClickHouse</Typography.Text></div>
      <Space>
        <Button ref={registerButtonRef} aria-label="登记版本" aria-expanded={registerOpen} icon={<PlusOutlined />} type="primary" onClick={() => (registerOpen ? closeRegister() : openRegister())}>登记版本</Button>
        <Button aria-label="刷新" icon={<ReloadOutlined />} onClick={() => load(query)} loading={state.loading}>刷新</Button>
      </Space>
    </Space>
    {registerOpen && (
      <Card
        className="admin-dataset-register-panel"
        title="登记数据集版本"
        style={{ marginBottom: 16 }}
        extra={<Button type="link" onClick={() => { closeRegister(); registerButtonRef.current?.focus(); }}>收起</Button>}
      >
        {registrationEntryMode === 'package' ? (
          <DatasetRegistrationImport
            firstFieldRef={firstFieldRef}
            submitting={submitting}
            error={actionError}
            onSubmit={registerImported}
            onManual={openCompatibilityManual}
          />
        ) : (
          <Form
            form={form}
            layout="vertical"
            onFinish={register}
            initialValues={{
              sourceProvider: 'stockdata',
              serviceStatus: 'available',
              qualityStatus: 'ready',
              adjustmentMode: 'none',
              ...compatibilityPresets.stock.values
            }}
          >
            <Button type="link" onClick={() => { setActionError(null); setRegistrationEntryMode('package'); }} style={{ paddingInline: 0, marginBottom: 8 }}>
              返回登记包导入
            </Button>
          <Alert
            type="warning"
            showIcon
            message="旧版兼容登记（高级）"
            description="v1 不包含 structureCatalog、全库对象字段和 DDL 摘要，仅用于历史兼容。新数据集请使用 stockdata 生成的 v2 登记包。"
            style={{ marginBottom: 16 }}
          />
          <div className="admin-dataset-compatibility-preset">
            <Typography.Title level={5}>兼容数据包</Typography.Title>
            <Typography.Paragraph type="secondary">
              选择预设会填入对应三张日线表和市场；自定义会清空默认表名，避免把 ETF 或其他对象误登记成个股日线。
            </Typography.Paragraph>
            <Select
              aria-label="旧版兼容数据包"
              value={compatibilityPreset}
              onChange={applyCompatibilityPreset}
              options={compatibilityPresetOptions}
              style={{ width: 220 }}
            />
          </div>
          <div className="admin-dataset-core-grid">
            <Form.Item name="id" label="数据集 ID" rules={[{ required: true, message: '请输入数据集 ID' }]}><Input ref={firstFieldRef} /></Form.Item>
            <Form.Item name="version" label="版本" rules={[{ required: true, message: '请输入版本' }]}><Input /></Form.Item>
            <Form.Item name="coverageStart" label="覆盖开始" rules={[{ required: true, message: '请选择开始日期' }]}>
              <DatePicker inputReadOnly format="YYYY-MM-DD" placeholder="请选择日期" />
            </Form.Item>
            <Form.Item
              name="coverageEnd"
              label="覆盖结束"
              dependencies={['coverageStart']}
              rules={[
                { required: true, message: '请选择结束日期' },
                ({ getFieldValue }) => ({
                  validator(_, value) {
                    const start = getFieldValue('coverageStart');
                    if (!start || !value || !dayjs.isDayjs(start) || !dayjs.isDayjs(value) || !value.isBefore(start, 'day')) {
                      return Promise.resolve();
                    }
                    return Promise.reject(new Error('结束日期不能早于开始日期'));
                  }
                })
              ]}
            >
              <DatePicker
                inputReadOnly
                format="YYYY-MM-DD"
                placeholder="请选择日期"
                disabledDate={(current) => {
                  const start = form.getFieldValue('coverageStart');
                  return Boolean(start && current && current.isBefore(start, 'day'));
                }}
              />
            </Form.Item>
            <Form.Item name="market" label="市场"><Input placeholder="如 CN_A_SHARE" /></Form.Item>
            <Form.Item name="frequency" label="频率"><Input placeholder="如 1d" /></Form.Item>
            <Form.Item name="displayName" label="显示名"><Input placeholder="如 A股日线" /></Form.Item>
            <Form.Item name="adjustmentMode" label="复权方式" rules={[{ required: true, message: '请选择复权方式' }]}>
              <Select options={adjustmentModeOptions} />
            </Form.Item>
          </div>
          <div className="admin-dataset-storage-panel">
            <Typography.Title level={5}>ClickHouse 日线表</Typography.Title>
            <Typography.Paragraph type="secondary">系统固定使用 default 数据库和日线协议字段；登记只需要提供三种复权表名。</Typography.Paragraph>
            <div className="admin-dataset-storage-grid">
              <Form.Item name="noneTable" label="不复权表名" rules={[{ required: true, message: '请输入不复权表名' }]}><Input /></Form.Item>
              <Form.Item name="qfqTable" label="前复权表名" rules={[{ required: true, message: '请输入前复权表名' }]}><Input /></Form.Item>
              <Form.Item name="hfqTable" label="后复权表名" rules={[{ required: true, message: '请输入后复权表名' }]}><Input /></Form.Item>
            </div>
          </div>
          {actionError && <Alert type="error" showIcon message="登记失败" description={actionError?.response?.data?.message || actionError.message} style={{ marginBottom: 16 }} />}
            <div className="admin-dataset-form-actions"><Button aria-label="登记" type="primary" htmlType="submit" loading={submitting}>登记</Button></div>
          </Form>
        )}
      </Card>
    )}
    {state.error && <Alert type="error" showIcon message="数据集管理加载失败" description={state.error?.response?.data?.message || state.error.message || '请稍后重试'} action={<Button onClick={() => load(query)}>重试</Button>} style={{ marginBottom: 16 }} />}
    <Card>
      <Space wrap style={{ marginBottom: 16 }}>
        <Input.Search
          allowClear
          placeholder="搜索数据集 ID"
          value={qInput}
          onChange={(event) => {
            setQInput(event.target.value);
            if (event.target.value === '') updateFilter({ q: '' });
          }}
          onSearch={(value) => updateFilter({ q: value })}
          style={{ width: 240 }}
        />
        <Select
          allowClear
          placeholder="生命周期"
          style={{ width: 140 }}
          value={query.lifecycleStatus ?? 'all'}
          onChange={(value) => updateFilter({ lifecycleStatus: value === 'all' ? undefined : value })}
          options={[
            { value: 'all', label: '全部' },
            { value: 'ready', label: '已发布' },
            { value: 'registered', label: '已登记' },
            { value: 'blocked', label: '已阻断' },
            { value: 'withdrawn', label: '已撤回' }
          ]}
        />
        <Select
          allowClear
          placeholder="质量"
          style={{ width: 120 }}
          value={query.qualityStatus ?? 'all'}
          onChange={(value) => updateFilter({ qualityStatus: value === 'all' ? undefined : value })}
          options={[
            { value: 'all', label: '全部' },
            { value: 'ready', label: '可用' },
            { value: 'warning', label: '告警' },
            { value: 'blocked', label: '阻断' }
          ]}
        />
        <Select
          allowClear
          placeholder="存储类型"
          style={{ width: 150 }}
          value={query.storageMode ?? 'all'}
          onChange={(value) => updateFilter({ storageMode: value === 'all' ? undefined : value })}
          options={[
            { value: 'all', label: '全部' },
            { value: 'immutable_table', label: '不可变发布表' },
            { value: 'current_view', label: '滚动视图' },
            { value: 'versioned_view', label: '固定版本视图' },
            { value: 'versioned_base', label: '冻结基表' }
          ]}
        />
        <Select
          allowClear
          aria-label="复权方式筛选"
          placeholder="复权方式"
          style={{ width: 130 }}
          value={query.adjustmentMode ?? 'all'}
          onChange={(value) => updateFilter({ adjustmentMode: value === 'all' ? undefined : value })}
          options={[{ value: 'all', label: '全部' }, ...adjustmentModeOptions]}
        />
        <Button
          type={runnableOnly ? 'primary' : 'default'}
          onClick={() => updateFilter(runnableOnly
            ? { lifecycleStatus: undefined, qualityStatus: undefined, executionCapability: undefined }
            : { lifecycleStatus: 'ready', qualityStatus: 'ready', executionCapability: 'backtest_executable' })}
        >
          仅可回测版本
        </Button>
        <Button
          type={query.groupBy === 'dataset' ? 'primary' : 'default'}
          onClick={() => updateFilter({ groupBy: query.groupBy === 'dataset' ? undefined : 'dataset' })}
        >
          按数据集聚合
        </Button>
        {query.datasetId && (
          <Tag closable onClose={() => updateFilter({ datasetId: undefined })} color="blue">
            数据集：{query.datasetId}
          </Tag>
        )}
      </Space>
      <Table
        loading={state.loading}
        rowKey={(item) => `${item.id}:${item.version}`}
        columns={columns}
        dataSource={items}
        // 固定布局：操作列按钮多，auto 布局会抢走相邻列的宽度导致覆盖区间折行。
        // 1080 按内容区实际宽度取值，窄屏时横向滚动而不是把列压扁。
        scroll={{ x: 1080 }}
        pagination={{
          current: pageInfo.page,
          pageSize: pageInfo.pageSize,
          total: pageInfo.total,
          showSizeChanger: true,
          pageSizeOptions: [20, 50, 100],
          showTotal: (total) => `共 ${total} 条`
        }}
        onChange={(pagination) => setQuery((current) => ({ ...current, page: pagination.current, pageSize: pagination.pageSize }))}
        locale={{ emptyText: '暂无登记的数据集版本' }}
      />
    </Card>
    <Modal title={`${ACTION_LABELS[action?.operation] || ''}数据集版本`} open={Boolean(action)} onCancel={() => { setAction(null); setActionReason(''); setActionError(null); }} onOk={runAction} okText="确定" cancelText="取消" okButtonProps={{ 'aria-label': '确定', loading: submitting, disabled: !actionReason.trim() }} destroyOnHidden>
      <Typography.Paragraph>{action ? `${action.id} / ${action.version}` : ''}</Typography.Paragraph>
      {action?.operation === 'delete' && (
        <Alert type="warning" showIcon message="删除不可恢复" description="该版本及其授权会被永久删除。已提交的回测/因子运行仍保留自己的请求快照，但目录里不再有对应版本。" style={{ marginBottom: 16 }} />
      )}
      <Input.TextArea rows={4} value={actionReason} onChange={(event) => setActionReason(event.target.value)} placeholder="请输入操作原因" />
      {actionError && <Alert type="error" showIcon message="操作失败" description={actionError?.response?.data?.message || actionError.message} style={{ marginTop: 16 }} />}
    </Modal>
    <Modal title="编辑数据集元数据" open={Boolean(editTarget)} onCancel={closeEdit} onOk={() => editForm.submit()} okText="保存" cancelText="取消" okButtonProps={{ 'aria-label': '保存', loading: submitting }} destroyOnHidden>
      <Typography.Paragraph type="secondary">
        {editTarget ? `${editTarget.id} / ${editTarget.version}` : ''} · 数据集 ID、版本、复权方式、表名与覆盖区间不可修改，改了就是另一个版本
      </Typography.Paragraph>
      <Form form={editForm} layout="vertical" onFinish={submitEdit}>
        <Form.Item name="displayName" label="显示名"><Input placeholder="如 A股日线；留空即清除" /></Form.Item>
        <Form.Item name="market" label="市场"><Input placeholder="如 CN_A_SHARE；留空即清除" /></Form.Item>
        <Form.Item name="frequency" label="频率"><Input placeholder="如 1d；留空即清除" /></Form.Item>
      </Form>
      {editError && <Alert type="error" showIcon message="保存失败" description={editError?.response?.data?.message || editError.message} style={{ marginTop: 16 }} />}
    </Modal>
  </div>;
}
