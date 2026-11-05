import React, { useMemo, useRef, useState } from 'react';
import { Alert, Button, Checkbox, Input, Radio, Space, Tag, Typography } from 'antd';
import {
  CheckCircleFilled,
  FileTextOutlined,
  SafetyCertificateOutlined,
  WarningOutlined
} from '@ant-design/icons';
import {
  COMPONENT_LABELS,
  QUALITY_DISPLAY,
  validateRegistrationPackage
} from './datasetRegistrationPackage';

const ROLE_GROUPS = [
  { key: 'daily', label: '日线行情', matches: (role) => role === 'daily_market_data' },
  { key: 'security', label: '证券与权益', matches: (role) => /security|constituent/.test(role) },
  { key: 'industry', label: '行业', matches: (role) => /industry/.test(role) },
  { key: 'calendar', label: '交易日历', matches: (role) => /calendar/.test(role) },
  { key: 'financial', label: '财务', matches: (role) => /financial/.test(role) },
  { key: 'index', label: '指数', matches: (role) => /index/.test(role) },
  { key: 'other', label: '其他', matches: () => true }
];

function roleGroup(role) {
  return ROLE_GROUPS.find((group) => group.matches(role || ''));
}

function readFile(file) {
  if (typeof file.text === 'function') return file.text();
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(String(reader.result || ''));
    reader.onerror = () => reject(reader.error || new Error('登记包读取失败'));
    reader.readAsText(file);
  });
}

function shortHash(value) {
  if (!value) return '--';
  return value.length > 26 ? `${value.slice(0, 18)}…${value.slice(-8)}` : value;
}

function ComponentTables({ result }) {
  if (!result) return null;
  const entries = Object.entries(result.components || {});
  return <section className="admin-dataset-import__section">
    <div className="admin-dataset-import__section-head">
      <div>
        <span className="admin-dataset-import__step">03</span>
        <Typography.Title level={5}>数据集能力与组件成员</Typography.Title>
      </div>
      <Tag color={result.execution ? 'cyan' : 'gold'}>{result.execution ? '可执行' : '目录型'}</Tag>
    </div>
    <div className={`admin-dataset-capability-card ${result.execution ? 'is-execution' : 'is-catalog'}`}>
      {result.execution ? <>
        <CheckCircleFilled />
        <div>
          <strong>可执行日线数据集</strong>
          <span>声明完整 none / qfq / hfq 三口径，可进入回测与因子研究。</span>
        </div>
      </> : <>
        <SafetyCertificateOutlined />
        <div>
          <strong>目录型数据集</strong>
          <span>当前不能进入回测或因子研究；可登记、授权、审计并供平台发现。</span>
        </div>
      </>}
    </div>
    <div className="admin-dataset-component-grid">
      {entries.map(([name, component]) => (
        <div className="admin-dataset-component-card" key={name}>
          <div className="admin-dataset-component-card__head">
            <Typography.Title level={5}>{COMPONENT_LABELS[name] || name}</Typography.Title>
            <span>{component?.database || 'default'}</span>
          </div>
          {name === 'daily' ? (
            <table className="admin-dataset-mini-table">
              <thead><tr><th>复权口径</th><th>ClickHouse 对象</th><th>对象类型</th></tr></thead>
              <tbody>
                {['none', 'qfq', 'hfq'].map((mode) => {
                  const tableName = component?.tables?.[mode];
                  const object = result.objects.find((item) => item.name === tableName);
                  return <tr key={mode}>
                    <td>{{ none: '不复权', qfq: '前复权', hfq: '后复权' }[mode]}</td>
                    <td><code>{tableName || '--'}</code></td>
                    <td>{object?.objectType || '--'}</td>
                  </tr>;
                })}
              </tbody>
            </table>
          ) : (
            <div className="admin-dataset-component-card__tables">
              {(component?.tables || []).map((table) => <Tag key={table}>{table}</Tag>)}
            </div>
          )}
        </div>
      ))}
    </div>
  </section>;
}

const BUNDLE_ROLE_LABELS = {
  primaryStockDaily: 'A 股主行情',
  primaryEtfDaily: 'ETF 主行情',
  dimensions: '基础维度',
  industry: '行业数据',
  indexDaily: '指数数据',
  financials: '财务数据'
};

/** 组合数据集的成员表：组合包只冻结成员引用，没有 ClickHouse 结构目录。 */
function BundleMembers({ result }) {
  const members = result.members || [];
  if (!members.length) return null;
  return <section className="admin-dataset-import__section">
    <div className="admin-dataset-import__section-head">
      <div>
        <span className="admin-dataset-import__step">03</span>
        <Typography.Title level={5}>组合成员</Typography.Title>
      </div>
      <Tag color="geekblue">组合数据集</Tag>
    </div>
    <div className="admin-dataset-capability-card is-catalog">
      <SafetyCertificateOutlined />
      <div>
        <strong>组合数据集</strong>
        <span>不复制任何行情表，只冻结下面这些成员的版本与 hash。回测时按策略股票池展开为主行情与辅助数据集。</span>
      </div>
    </div>
    <div className="admin-dataset-component-grid">
      {members.map((member) => (
        <div className="admin-dataset-component-card" key={member.datasetId}>
          <div className="admin-dataset-component-card__head">
            <Typography.Title level={5}>{member.datasetId}</Typography.Title>
            <span>{member.storageMode || '--'}</span>
          </div>
          <div className="admin-dataset-component-card__tables">
            <Tag color="blue">{BUNDLE_ROLE_LABELS[member.role] || member.role}</Tag>
            <Tag>{member.version}</Tag>
            {member.market && <Tag color="green">{member.market}</Tag>}
          </div>
          <div className="admin-dataset-component-card__tables">
            <code title={member.manifestHash}>{shortHash(member.manifestHash)}</code>
          </div>
          <div className="admin-dataset-component-card__tables">
            <span>{member.coverage?.start} → {member.coverage?.end}</span>
          </div>
        </div>
      ))}
    </div>
  </section>;
}

function StructureCatalog({ result, expanded, onToggle }) {
  const [group, setGroup] = useState('all');
  const grouped = useMemo(() => {
    const counts = new Map(ROLE_GROUPS.map((item) => [item.key, 0]));
    for (const object of result?.objects || []) {
      const key = roleGroup(object.semanticRole)?.key || 'other';
      counts.set(key, (counts.get(key) || 0) + 1);
    }
    return counts;
  }, [result]);
  const visibleObjects = (result?.objects || []).filter((object) => (
    group === 'all' || roleGroup(object.semanticRole)?.key === group
  ));

  return <section className="admin-dataset-import__section admin-dataset-catalog">
    <div className="admin-dataset-import__section-head">
      <div>
        <span className="admin-dataset-import__step">04</span>
        <Typography.Title level={5}>完整结构目录</Typography.Title>
      </div>
      <Tag color="cyan">{result.objects.length} 个 ClickHouse 对象</Tag>
    </div>
    {!expanded ? (
      <div className="admin-dataset-catalog__preview">
        <div className="admin-dataset-catalog__preview-copy">
          <strong>登记包已包含整个 default 库的结构快照</strong>
          <span>对象、字段、DDL、语义角色、时点安全性与限制均随 Manifest 冻结。</span>
        </div>
        <div className="admin-dataset-catalog__preview-table">
          <div><span>对象名称</span><span>类型</span><span>语义角色</span><span>时点安全</span></div>
          {result.objects.slice(0, 5).map((object) => <div key={object.name}>
            <code>{object.name}</code>
            <span>{object.objectType}</span>
            <span>{object.semanticRole}</span>
            <span className={object.pointInTimeSafe ? 'is-safe' : 'is-limited'}>
              {object.pointInTimeSafe ? '安全' : '需限制'}
            </span>
          </div>)}
        </div>
        <Button aria-label={`展开 ${result.objects.length} 个 ClickHouse 对象`} onClick={onToggle}>
          展开 {result.objects.length} 个 ClickHouse 对象
        </Button>
      </div>
    ) : <>
      <div className="admin-dataset-catalog__filters" aria-label="结构目录分组">
        <button type="button" className={group === 'all' ? 'is-active' : ''} onClick={() => setGroup('all')}>
          全部 <span>{result.objects.length}</span>
        </button>
        {ROLE_GROUPS.filter((item) => grouped.get(item.key)).map((item) => (
          <button type="button" key={item.key} className={group === item.key ? 'is-active' : ''} onClick={() => setGroup(item.key)}>
            {item.label} <span>{grouped.get(item.key)}</span>
          </button>
        ))}
        <Button type="link" onClick={onToggle}>收起目录</Button>
      </div>
      <div className="admin-dataset-catalog__objects">
        {visibleObjects.map((object) => (
          <details className="admin-dataset-catalog__object" key={object.name}>
            <summary>
              <code>{object.name}</code>
              <Tag>{object.objectType}</Tag>
              <span>{object.semanticRole}</span>
              <span className={object.pointInTimeSafe ? 'is-safe' : 'is-limited'}>
                {object.pointInTimeSafe ? '时点安全' : '需限制使用时点'}
              </span>
            </summary>
            <div className="admin-dataset-catalog__details">
              <div className="admin-dataset-catalog__meta">
                <span>ENGINE <code>{object.engine}</code></span>
                <span>DDL HASH <code title={object.ddlHash}>{shortHash(object.ddlHash)}</code></span>
              </div>
              <div className="admin-dataset-catalog__columns">
                <table className="admin-dataset-mini-table">
                  <thead><tr><th>#</th><th>字段</th><th>类型</th><th>默认值</th><th>注释</th></tr></thead>
                  <tbody>
                    {(object.columns || []).map((column) => (
                      <tr key={`${object.name}-${column.position}-${column.name}`}>
                        <td>{column.position}</td>
                        <td><code>{column.name}</code></td>
                        <td><code>{column.type}</code></td>
                        <td>{[column.defaultKind, column.defaultExpression].filter(Boolean).join(' ') || '--'}</td>
                        <td>{column.comment || '--'}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              <pre>{object.ddl}</pre>
              {object.limitations?.length > 0 && (
                <Alert type="warning" showIcon message="使用限制" description={object.limitations.join('；')} />
              )}
            </div>
          </details>
        ))}
      </div>
    </>}
  </section>;
}

export default function DatasetRegistrationImport({
  firstFieldRef,
  submitting,
  error,
  onSubmit,
  onManual
}) {
  const fileInputRef = useRef(null);
  const [sourceMode, setSourceMode] = useState('file');
  const [actionMode, setActionMode] = useState('publish');
  const [fileName, setFileName] = useState('');
  const [jsonText, setJsonText] = useState('');
  const [validation, setValidation] = useState(null);
  const [validationError, setValidationError] = useState('');
  const [validating, setValidating] = useState(false);
  const [qualityConfirmed, setQualityConfirmed] = useState(false);
  const [catalogExpanded, setCatalogExpanded] = useState(false);

  const processText = async (text, name) => {
    setValidating(true);
    setValidation(null);
    setValidationError('');
    setQualityConfirmed(false);
    setCatalogExpanded(false);
    setFileName(name);
    try {
      const parsed = JSON.parse(text);
      const result = await validateRegistrationPackage(parsed);
      setValidation(result);
      if (!result.valid) setValidationError(result.errors[0] || '登记包校验失败');
    } catch (parseError) {
      setValidationError(`登记包校验失败：${parseError.message || 'JSON 解析失败'}`);
    } finally {
      setValidating(false);
    }
  };

  const selectFile = async (event) => {
    const file = event.target.files?.[0];
    if (!file) return;
    try {
      await processText(await readFile(file), file.name);
    } catch (readError) {
      setValidationError(`登记包读取失败：${readError.message}`);
    }
  };

  const result = validation?.valid ? validation : null;
  const warning = result?.quality === 'warning';
  const blocked = result?.quality === 'blocked' || result?.quality === 'withdrawn';
  const requiresWarningConfirmation = actionMode === 'publish' && warning;
  const actionDisabled = !result || validating || submitting ||
    (requiresWarningConfirmation && !qualityConfirmed) ||
    (actionMode === 'publish' && blocked);
  const passedChecks = validation?.checks?.filter((check) => check.ok).length || 0;
  const totalChecks = validation?.checks?.length || 0;
  const quality = result ? (QUALITY_DISPLAY[result.request.qualityStatus] || { label: result.request.qualityStatus, color: 'default' }) : null;

  const submit = () => {
    if (!result || actionDisabled) return;
    onSubmit(result.request, actionMode);
  };

  return <div className="admin-dataset-import">
    <div className="admin-dataset-import__intro">
      <div>
        <span className="admin-dataset-import__eyebrow">IMPORT REGISTRATION PACKAGE</span>
        <Typography.Title level={4}>导入登记包</Typography.Title>
        <Typography.Paragraph type="secondary">
          导入 stockdata 生成的登记请求。浏览器先重算 Manifest、结构目录和 DDL Hash（或组合包的 Bundle Hash 与成员引用），通过后再提交 Helix 服务端复核。
        </Typography.Paragraph>
      </div>
      <Space wrap>
        <Tag color="cyan">推荐方式</Tag>
        <Button type="link" onClick={onManual}>旧版兼容登记（高级）</Button>
      </Space>
    </div>

    <div className="admin-dataset-import__source-switch">
      <Radio.Group value={sourceMode} onChange={(event) => setSourceMode(event.target.value)} optionType="button" buttonStyle="solid">
        <Radio.Button value="file">文件导入</Radio.Button>
        <Radio.Button value="paste">粘贴 JSON</Radio.Button>
      </Radio.Group>
      <span>自动识别 v2 与组合包 · 不信任包内摘要，全部在浏览器重算</span>
    </div>

    {!result && <div className="admin-dataset-import__presubmit">
      <Radio.Group className="admin-dataset-action-mode" value={actionMode} onChange={(event) => setActionMode(event.target.value)}>
        <Radio value="publish">登记并发布</Radio>
        <Radio value="register">仅登记</Radio>
      </Radio.Group>
      <Checkbox aria-label="确认质量告警并发布" disabled>确认质量告警并发布</Checkbox>
      <Button type="primary" disabled>
        {actionMode === 'publish' ? '登记并发布' : '仅登记'}
      </Button>
      <span>选择并校验登记包后启用</span>
    </div>}

    {sourceMode === 'file' ? (
      <div className="admin-dataset-dropzone">
        <input
          ref={fileInputRef}
          className="admin-dataset-dropzone__input"
          aria-label="选择登记包"
          type="file"
          accept=".json,application/json"
          onChange={selectFile}
        />
        <FileTextOutlined />
        <div>
          <strong>{fileName || '选择 stockdata registration JSON'}</strong>
          <span>{validating ? '正在解析并校验…' : fileName ? '可重新选择文件；选择后立即校验全部摘要' : '单个文件 · JSON · 支持 v2 Manifest 与组合包'}</span>
        </div>
        <Button ref={firstFieldRef} aria-label="打开登记包" onClick={() => fileInputRef.current?.click()} loading={validating}>
          {fileName ? '重新选择文件' : '打开登记包'}
        </Button>
      </div>
    ) : (
      <div className="admin-dataset-import__paste">
        <Input.TextArea
          aria-label="粘贴登记包 JSON"
          rows={8}
          value={jsonText}
          onChange={(event) => setJsonText(event.target.value)}
          placeholder="粘贴 stockdata 导出的完整登记请求 JSON"
        />
        <Button type="primary" disabled={!jsonText.trim()} loading={validating} onClick={() => processText(jsonText, 'pasted.registration.json')}>
          校验粘贴内容
        </Button>
      </div>
    )}

    {(validationError || error) && <Alert
      className="admin-dataset-import__alert"
      type="error"
      showIcon
      message={validationError ? '登记包校验失败' : '登记失败'}
      description={validationError || error?.response?.data?.message || error?.message}
    />}

    {result && <div className="admin-dataset-import__workspace">
      <main className="admin-dataset-import__main">
        <section className="admin-dataset-import__section">
          <div className="admin-dataset-import__section-head">
            <div>
              <span className="admin-dataset-import__step">02</span>
              <Typography.Title level={5}>数据集摘要</Typography.Title>
            </div>
            <Tag color="green">已解析</Tag>
          </div>
          <div className="admin-dataset-summary-grid">
            <div><span>数据集 ID</span><strong>{result.request.id}</strong><small>{result.request.version}</small></div>
            <div><span>市场 / 频率</span><strong>{result.request.market || '--'}</strong><small>{result.request.frequency || '--'} · {result.request.timeZone || '--'}</small></div>
            <div><span>覆盖范围</span><strong>{result.request.coverageStart} 至 {result.request.coverageEnd}</strong><small>最新完整交易日 {result.request.latestCompleteTradingDate || '--'}</small></div>
            <div><span>质量状态</span><strong><Tag color={quality?.color}>{quality?.label}</Tag></strong><small>{result.request.qualityStatus}</small></div>
          </div>
        </section>

        {result.bundle ? <BundleMembers result={result} /> : <>
          <ComponentTables result={result} />
          <StructureCatalog result={result} expanded={catalogExpanded} onToggle={() => setCatalogExpanded((value) => !value)} />
        </>}
      </main>

      <aside className="admin-dataset-validation" aria-label="登记前校验">
        <div className="admin-dataset-validation__head">
          <div>
            <span>REGISTRATION PREFLIGHT</span>
            <strong>登记前校验</strong>
          </div>
          <Tag color={passedChecks === totalChecks ? 'success' : 'error'}>{passedChecks}/{totalChecks}</Tag>
        </div>
        <div className="admin-dataset-validation__result">
          <span className="admin-dataset-validation__ring">{passedChecks}/{totalChecks}</span>
          <div><strong>结构完整</strong><span>{result.bundle ? 'Bundle Hash、成员集合与覆盖区间已逐项重算。' : 'Manifest、对象 DDL、目录与组件 Hash 已逐项重算。'}</span></div>
        </div>
        <div className="admin-dataset-validation__checks">
          {validation.checks.map((check) => <div key={check.key} className={check.ok ? 'is-ok' : 'is-error'}>
            {check.ok ? <CheckCircleFilled /> : <WarningOutlined />}
            <span>{check.label}</span>
            <small>{check.detail || (check.ok ? '一致' : '失败')}</small>
          </div>)}
        </div>
        <div className="admin-dataset-validation__hashes">
          <div><span>{result.bundle ? 'BUNDLE HASH' : 'MANIFEST HASH'}</span><code title={result.request.manifestHash}>{shortHash(result.request.manifestHash)}</code></div>
          {result.bundle ? <>
            <div><span>BUNDLE MEMBERS</span><code>{result.members.length} 个</code></div>
          </> : <>
            <div><span>CATALOG HASH</span><code title={result.catalog.catalogHash}>{shortHash(result.catalog.catalogHash)}</code></div>
            <div><span>STRUCTURE OBJECTS</span><code>{result.objects.length} 个</code></div>
          </>}
          <div><span>STORAGE MODE</span><code>{result.request.storageMode}</code></div>
          <div><span>GENERATED AT</span><code>{result.request.generatedAt || '--'}</code></div>
        </div>
        {warning && <div className="admin-dataset-validation__warning">
          <WarningOutlined />
          <div><strong>质量告警需要显式确认</strong><span>发布前确认会随管理员操作写入审计。未确认时只能登记，不能发布。</span></div>
        </div>}
        {blocked && <Alert type="error" showIcon message="该版本质量已阻断" description="只能登记；需修复数据并生成新版本后再发布。" />}

        <div className="admin-dataset-lifecycle">
          <strong>登记后生命周期</strong>
          <div><span className="is-active">1<small>登记</small></span><i /><span>2<small>发布</small></span><i /><span>3<small>可回测</small></span></div>
        </div>

        <Radio.Group className="admin-dataset-action-mode" value={actionMode} onChange={(event) => setActionMode(event.target.value)}>
          <Radio value="publish">登记并发布</Radio>
          <Radio value="register">仅登记</Radio>
        </Radio.Group>
        <Checkbox
          className="admin-dataset-warning-confirm"
          aria-label="确认质量告警并发布"
          checked={qualityConfirmed}
          disabled={!warning}
          onChange={(event) => setQualityConfirmed(event.target.checked)}
        >
          确认质量告警并发布
        </Checkbox>
        <Button
          className="admin-dataset-import__submit"
          type="primary"
          size="large"
          loading={submitting}
          disabled={actionDisabled}
          onClick={submit}
        >
          {actionMode === 'publish' ? '登记并发布' : '仅登记'}
        </Button>
        <small className="admin-dataset-validation__audit">所有登记、发布与质量确认均写入管理员审计日志</small>
      </aside>
    </div>}
  </div>;
}
