import React, { useState, useEffect, useRef, useMemo } from 'react';
import { Alert, Form, Input, Button, message, Select, TreeSelect, InputNumber, Switch } from 'antd';
import {
  ArrowLeftOutlined,
  CheckCircleOutlined,
  CloseCircleOutlined,
  CodeOutlined,
  EyeOutlined,
  FileSearchOutlined,
  PlayCircleOutlined,
  ProfileOutlined,
  SaveOutlined,
  SlidersOutlined,
  StopOutlined
} from '@ant-design/icons';
import Editor from '@monaco-editor/react';
import { useNavigate } from 'react-router-dom';
import { typedStrategyClient, typedStrategyCategoryClient } from '../services/typedHelixApi';
import { parseStrategyParams } from '../utils/strategyParams';
import { compileArtifact as toCompileArtifact, compileLogLines, compileDraft } from '../services/strategyCompile';
import { buildCategoryTree } from '../utils/categoryTree';
import { DEFAULT_ENTRY_POINT, ENTRY_POINTS, normalizeEntryPoint } from '../utils/strategyEntryPoint';
import useThemePreference from '../theme/useThemePreference';
import './StrategyEditor.css';

const { TextArea } = Input;

const editorSections = [
  { key: 'basic', label: '基本信息', detail: '名称、描述与入口', icon: <ProfileOutlined /> },
  { key: 'code', label: '代码', detail: '编写并编译策略', icon: <CodeOutlined /> },
  { key: 'params', label: '参数', detail: '调整策略参数', icon: <SlidersOutlined /> },
  { key: 'preview', label: '预览', detail: '检查保存内容', icon: <FileSearchOutlined /> }
];

/**
 * 策略编辑器：新建（`mode="create"`）与编辑（`mode="edit"`）共用一套界面。
 *
 * <p>两种模式只有三处不同——标题/按钮文案、是否加载已有策略、保存走 create 还是 update；
 * 其余（分类选择、Monaco、参数解析、草稿编译、预览）完全共用。</p>
 */
const StrategyEditor = ({ mode = 'edit', strategyId }) => {
  const navigate = useNavigate();
  const isCreate = mode === 'create';
  // Monaco 编辑器主题跟随应用深浅色：暗色用 vs-dark，浅色用 vs（否则暗色下代码区会是一块白）。
  const { theme: themePreference } = useThemePreference();
  const monacoTheme = themePreference === 'dark' ? 'vs-dark' : 'vs';
  const [activeTab, setActiveTab] = useState(isCreate ? 'basic' : 'code');
  const [compileOutputTab, setCompileOutputTab] = useState('logs');
  const [form] = Form.useForm();
  const [code, setCode] = useState('');
  const [saving, setSaving] = useState(false);
  const [loading, setLoading] = useState(!isCreate);
  const [parsedParams, setParsedParams] = useState([]);
  const [entryPoint, setEntryPoint] = useState(DEFAULT_ENTRY_POINT);

  // 现有策略（仅编辑模式）
  const [existingStrategy, setExistingStrategy] = useState(null);

  // 平台可见分类 + 当前选择的分类（可编辑；分类由管理员维护）。
  const [categories, setCategories] = useState([]);
  const [loadingCategories, setLoadingCategories] = useState(true);
  const [selectedCategoryIds, setSelectedCategoryIds] = useState([]);

  // 编译相关状态
  const [compiling, setCompiling] = useState(false);
  const [compileStatus, setCompileStatus] = useState('idle'); // idle | running | success | error | cancelled
  const [compileLogs, setCompileLogs] = useState([]);
  const [compileArtifact, setCompileArtifact] = useState(null);
  const compileSourceRef = useRef(null);
  const compileTabRefs = useRef({});

  // 分类由管理员维护：拉取平台可见分类，用于选择/展示（见《Helix策略类型统一方案》§6-1）。
  useEffect(() => {
    typedStrategyCategoryClient.list()
      .then((data) => setCategories(Array.isArray(data?.items) ? data.items : []))
      .catch(() => setCategories([]))
      .finally(() => setLoadingCategories(false));
  }, []);

  const categoryTreeData = useMemo(() => buildCategoryTree(categories), [categories]);

  // 参数解析规则与回测创建页共用（utils/strategyParams），免得两处各写一套正则慢慢跑偏。
  const parseParamsFromCode = (codeStr) => {
    setParsedParams(parseStrategyParams(codeStr));
  };

  // 编辑模式加载现有策略（新建模式直接空表单 + 空代码）。
  useEffect(() => {
    if (isCreate || !strategyId) return undefined;
    let cancelled = false;
    const loadStrategy = async () => {
      try {
        const s = await typedStrategyClient.get(strategyId);
        if (cancelled) return;
        if (!s || !s.id) {
          throw new Error('未找到策略或无权限');
        }
        setExistingStrategy(s);
        form.setFieldsValue({ name: s.name, description: s.description });
        const initCode = s.code || '';
        setCode(initCode);
        parseParamsFromCode(initCode);
        setSelectedCategoryIds((s.categories || []).map((category) => category.id));
        setEntryPoint(normalizeEntryPoint(s.parameters?.strategyEntryPoint));
      } catch (e) {
        if (cancelled) return;
        console.error('加载策略失败:', e);
        const msg = e?.response?.data?.message || e?.message || '未知错误';
        message.error('加载策略失败：' + msg);
      } finally {
        if (!cancelled) setLoading(false);
      }
    };
    loadStrategy();
    return () => { cancelled = true; };
  }, [isCreate, strategyId, form]);

  const updateParamValue = (index, newValue) => {
    setParsedParams(prev => {
      const next = [...prev];
      next[index] = { ...next[index], value: newValue };
      return next;
    });
  };

  const handleSave = async () => {
    try {
      const values = await form.validateFields();

      if (!code || code.trim() === '') {
        message.error('请在代码编辑页填写策略代码');
        setActiveTab('code');
        return;
      }

      // 参数 = 已有参数（保留 factorBacktest 等元数据）+ 从代码解析出的值 + 入口契约。
      // 注意别整份替换：早先那样会把 strategyEntryPoint 一起冲掉。
      const parsedObj = parsedParams.reduce((acc, p) => { acc[p.name] = p.value; return acc; }, {});
      const parameters = {
        ...(existingStrategy?.parameters || {}),
        ...(parsedParams.length > 0 ? parsedObj : {}),
        strategyEntryPoint: entryPoint
      };
      const payload = {
        name: values.name,
        description: values.description,
        code,
        parameters,
        categoryIds: selectedCategoryIds
      };

      setSaving(true);
      if (isCreate) {
        await typedStrategyClient.create(payload);
        message.success('策略创建成功');
      } else {
        await typedStrategyClient.update(strategyId, payload);
        message.success('策略更新成功');
      }
      navigate('/my-strategies');
    } catch (error) {
      if (error && error.errorFields) {
        // 表单校验错误
        return;
      }
      const msg = error?.response?.data?.message || error?.message || '未知错误';
      message.error((isCreate ? '策略创建失败：' : '策略更新失败：') + msg);
    } finally {
      setSaving(false);
    }
  };

  // 编译当前编辑器里的代码，不执行策略、不落库（草稿编译，新建时也能用）。
  const startCompile = async () => {
    const controller = new AbortController();
    compileSourceRef.current = controller;
    setCompileLogs(['开始编译当前编辑器中的代码...']);
    setCompileArtifact(null);
    setCompileStatus('running');
    setCompileOutputTab('logs');
    setCompiling(true);

    try {
      const result = await compileDraft(code, { entryPoint, signal: controller.signal });
      if (compileSourceRef.current !== controller) return;
      const lines = compileLogLines(result);
      setCompileLogs(lines.length > 0 ? lines : ['编译完成']);
      if (result.status === 'success') {
        setCompileStatus('success');
        setCompileArtifact(toCompileArtifact(result));
        message.success('编译成功');
      } else {
        setCompileStatus('error');
        message.error(result.message || '编译失败');
      }
    } catch (error) {
      if (error?.name === 'CanceledError' || error?.name === 'AbortError' || error?.code === 'ERR_CANCELED') return;
      if (compileSourceRef.current !== controller) return;
      const msg = error?.response?.data?.message || error?.message || '未知错误';
      setCompileStatus('error');
      setCompileLogs(prev => [...prev, `编译失败: ${msg}`]);
      message.error('编译失败：' + msg);
    } finally {
      if (compileSourceRef.current === controller) {
        compileSourceRef.current = null;
        setCompiling(false);
      }
    }
  };

  const stopCompile = () => {
    const controller = compileSourceRef.current;
    if (controller) {
      controller.abort();
      compileSourceRef.current = null;
      setCompiling(false);
      setCompileStatus('cancelled');
      setCompileLogs(prev => [...prev, '已停止编译']);
    }
  };

  const handleCompileTabKeyDown = (event) => {
    const keys = ['logs', 'artifact'];
    const currentIndex = keys.indexOf(compileOutputTab);
    let nextIndex = currentIndex;
    if (event.key === 'ArrowRight') nextIndex = (currentIndex + 1) % keys.length;
    else if (event.key === 'ArrowLeft') nextIndex = (currentIndex - 1 + keys.length) % keys.length;
    else if (event.key === 'Home') nextIndex = 0;
    else if (event.key === 'End') nextIndex = keys.length - 1;
    else return;

    event.preventDefault();
    const nextTab = keys[nextIndex];
    setCompileOutputTab(nextTab);
    compileTabRefs.current[nextTab]?.focus();
  };

  if (loading) {
    return <div className="se-loading" role="status">加载策略中...</div>;
  }

  return (
    <div className="se-page">
      <header className="se-header">
        <div className="se-header-main">
          <Button
            aria-label="返回我的策略"
            className="se-back-button"
            icon={<ArrowLeftOutlined />}
            onClick={() => navigate('/my-strategies')}
          />
          <div className="se-title-block">
            <h1>{isCreate ? '创建新策略' : '编辑策略'}</h1>
            <span title={isCreate ? undefined : existingStrategy?.name}>
              {isCreate ? '填写基本信息并编写代码' : (existingStrategy?.name || '未命名策略')}
            </span>
          </div>
        </div>
        <Button type="primary" icon={<SaveOutlined />} onClick={handleSave} loading={saving}>
          {isCreate ? '保存策略' : '保存修改'}
        </Button>
      </header>

      <div className="se-workbench">
        <nav className="se-navigation" aria-label="策略编辑">
          {editorSections.map((section) => (
            <button
              aria-current={activeTab === section.key ? 'page' : undefined}
              className={`se-navigation-item${activeTab === section.key ? ' is-active' : ''}`}
              key={section.key}
              onClick={() => setActiveTab(section.key)}
              type="button"
            >
              <span className="se-navigation-icon" aria-hidden="true">{section.icon}</span>
              <span className="se-navigation-copy">
                <strong>{section.label}</strong>
                <small>{section.detail}</small>
              </span>
            </button>
          ))}
        </nav>

        <main className="se-main">
          {/* 基本信息始终挂载、离开时只隐藏：条件渲染会卸载表单字段，导致切到别的页签再保存时
              validateFields 读不到 name/description（空值）。 */}
          <section
            className="se-section"
            aria-labelledby="se-basic-heading"
            style={{ display: activeTab === 'basic' ? undefined : 'none' }}
          >
            <div className="se-section-heading">
              <h2 id="se-basic-heading">基本信息</h2>
              <p>维护策略的名称、说明与入口；分类由管理员维护。</p>
            </div>
            {!isCreate && existingStrategy?.executionCapabilities?.simulation ? (
              <Alert
                type={existingStrategy.executionCapabilities.simulation.supported ? 'success' : 'warning'}
                showIcon
                style={{ marginBottom: 16 }}
                message={existingStrategy.executionCapabilities.simulation.supported
                  ? '该版本支持模拟盘'
                  : '该版本仅支持回测，不能直接创建模拟会话'}
                description={existingStrategy.executionCapabilities.simulation.supported
                  ? '逐日状态契约已声明。'
                  : (
                    <div>
                      <div>模拟盘按交易日逐次执行，需要策略声明跨日状态。补齐后请发布新版本并重跑回测；旧回测不会自动变为可模拟。</div>
                      <ul style={{ margin: '6px 0 0', paddingLeft: 18 }}>
                        {(existingStrategy.executionCapabilities.simulation.blockers || []).map((item) => (
                          <li key={item.code || item.message}>{item.message || item.code}</li>
                        ))}
                      </ul>
                    </div>
                  )}
              />
            ) : null}
            <Form className="se-form se-basic-form" form={form} layout="vertical">
              <Form.Item name="name" label="策略名称" rules={[{ required: true, message: '请输入策略名称' }]}>
                <Input placeholder="请输入策略名称" maxLength={160} />
              </Form.Item>
              <Form.Item label="策略分类" extra="可多选；分类由管理员维护，如列表中没有合适的可稍后请管理员补充。">
                <TreeSelect
                  multiple
                  allowClear
                  treeDefaultExpandAll
                  showSearch
                  treeNodeFilterProp="title"
                  loading={loadingCategories}
                  treeData={categoryTreeData}
                  value={selectedCategoryIds}
                  onChange={setSelectedCategoryIds}
                  placeholder="选择策略分类（可选）"
                  style={{ width: '100%' }}
                />
              </Form.Item>
              <Form.Item label="入口契约" extra="决定源码必须提供哪些入口函数：回调式要 initialize 和 handle_data，脚本式要 def main(runtime)。两种模式的实质差别是预热行情——回调式只加载回测区间本身，拿不到区间前的历史，需要均线、动量等指标的策略应选脚本式（可在 main 里加载含预热期的完整行情）。">
                <Select
                  value={entryPoint}
                  onChange={setEntryPoint}
                  options={ENTRY_POINTS}
                  style={{ width: '100%' }}
                />
              </Form.Item>
              <Form.Item name="description" label="策略描述" rules={[{ required: true, message: '请输入策略描述' }]}>
                <TextArea rows={5} placeholder="描述策略逻辑和适用场景" maxLength={2000} showCount />
              </Form.Item>
            </Form>
          </section>

          {activeTab === 'code' && (
            <section className="se-section se-code-section" aria-labelledby="se-code-heading">
              <div className="se-section-heading se-code-heading">
                <div>
                  <h2 id="se-code-heading">策略代码</h2>
                  <p>编辑 Python 策略，并在保存前运行编译检查。</p>
                </div>
                <div className="se-code-actions">
                  <span className="se-language-label">Python</span>
                  <Button
                    type="primary"
                    aria-label="编译代码"
                    icon={<PlayCircleOutlined />}
                    onClick={startCompile}
                    disabled={compiling}
                  >
                    编译
                  </Button>
                  <Button danger icon={<StopOutlined />} onClick={stopCompile} disabled={!compiling}>
                    停止
                  </Button>
                </div>
              </div>

              <div className="se-editor-frame">
                <Editor
                  height="min(54vh, 520px)"
                  defaultLanguage="python"
                  theme={monacoTheme}
                  value={code}
                  onChange={(value) => {
                    const nextCode = value || '';
                    setCode(nextCode);
                    parseParamsFromCode(nextCode);
                  }}
                  options={{
                    automaticLayout: true,
                    minimap: { enabled: false },
                    fontSize: 13,
                    scrollBeyondLastLine: false,
                    wordWrap: 'on',
                    lineNumbers: 'on',
                    folding: true,
                    tabSize: 4,
                    padding: { top: 12, bottom: 12 }
                  }}
                />
              </div>

              <section className="se-output-panel" aria-label="编译输出">
                <div className="se-output-toolbar">
                  <div className="se-output-tabs" role="tablist" aria-label="编译结果视图">
                    <button
                      id="se-logs-tab"
                      aria-selected={compileOutputTab === 'logs'}
                      aria-controls="se-output-panel"
                      ref={(element) => { compileTabRefs.current.logs = element; }}
                      tabIndex={compileOutputTab === 'logs' ? 0 : -1}
                      onClick={() => setCompileOutputTab('logs')}
                      onKeyDown={handleCompileTabKeyDown}
                      role="tab"
                      type="button"
                    >
                      日志
                    </button>
                    <button
                      id="se-artifact-tab"
                      aria-selected={compileOutputTab === 'artifact'}
                      aria-controls="se-output-panel"
                      ref={(element) => { compileTabRefs.current.artifact = element; }}
                      tabIndex={compileOutputTab === 'artifact' ? 0 : -1}
                      onClick={() => setCompileOutputTab('artifact')}
                      onKeyDown={handleCompileTabKeyDown}
                      role="tab"
                      type="button"
                    >
                      产物
                    </button>
                  </div>
                  <span className={`se-compile-status is-${compileStatus}`} role="status" aria-live="polite">
                    {compileStatus === 'running' && <><PlayCircleOutlined /> 编译中</>}
                    {compileStatus === 'success' && <><CheckCircleOutlined /> 编译成功</>}
                    {compileStatus === 'error' && <><CloseCircleOutlined /> 编译失败</>}
                    {compileStatus === 'cancelled' && <><StopOutlined /> 已停止</>}
                    {compileStatus === 'idle' && '尚未编译'}
                  </span>
                </div>
                <div
                  className="se-output-content"
                  id="se-output-panel"
                  aria-labelledby={compileOutputTab === 'logs' ? 'se-logs-tab' : 'se-artifact-tab'}
                  role="tabpanel"
                  tabIndex={0}
                >
                  {compileOutputTab === 'logs' ? (
                    <pre>{compileLogs.length > 0 ? compileLogs.join('\n') : '编译日志将在这里显示。'}</pre>
                  ) : compileArtifact ? (
                    <pre>{JSON.stringify(compileArtifact, null, 2)}</pre>
                  ) : (
                    <p>编译成功后，结构化产物会显示在这里。</p>
                  )}
                </div>
              </section>
            </section>
          )}

          {activeTab === 'params' && (
            <section className="se-section" aria-labelledby="se-params-heading">
              <div className="se-section-heading">
                <h2 id="se-params-heading">参数配置</h2>
                <p>参数从策略代码中的 StrategyParams 自动解析。</p>
              </div>
              {parsedParams.length > 0 ? (
                <Form className="se-form se-params-form" layout="vertical">
                  {parsedParams.map((parameter, index) => (
                    <Form.Item key={parameter.name} label={parameter.description ? `${parameter.name} · ${parameter.description}` : parameter.name}>
                      {parameter.type === 'number' ? (
                        <InputNumber style={{ width: '100%' }} value={parameter.value} onChange={(value) => updateParamValue(index, value)} />
                      ) : parameter.type === 'boolean' ? (
                        <Switch checked={!!parameter.value} onChange={(checked) => updateParamValue(index, checked)} />
                      ) : (
                        <Input value={String(parameter.value)} onChange={(event) => updateParamValue(index, event.target.value)} />
                      )}
                    </Form.Item>
                  ))}
                </Form>
              ) : (
                <div className="se-empty-state">
                  <p>未解析到参数</p>
                  <span>在代码中定义 StrategyParams，并按 `self.name = value # 描述` 声明参数。</span>
                  <Button type="link" onClick={() => setActiveTab('code')}>转到代码编辑</Button>
                </div>
              )}
            </section>
          )}

          {activeTab === 'preview' && (
            <section className="se-section" aria-labelledby="se-preview-heading">
              <div className="se-section-heading">
                <h2 id="se-preview-heading">保存预览</h2>
                <p>{isCreate ? '确认策略信息与代码后保存。' : '确认策略信息与代码后保存修改。'}</p>
              </div>
              <dl className="se-preview-details">
                <div><dt>策略名称</dt><dd>{form.getFieldValue('name') || '-'}</dd></div>
                <div><dt>策略分类</dt><dd>{selectedCategoryIds.length > 0
                  ? selectedCategoryIds.map((categoryId) => categories.find((category) => category.id === categoryId)?.name || categoryId).join('、')
                  : '未分类'}</dd></div>
                <div><dt>入口契约</dt><dd>{ENTRY_POINTS.find((option) => option.value === entryPoint)?.label || entryPoint}</dd></div>
                <div><dt>状态</dt><dd>{isCreate ? '未启用' : (existingStrategy?.status || '未启用')}</dd></div>
                <div className="se-preview-description"><dt>策略描述</dt><dd>{form.getFieldValue('description') || '-'}</dd></div>
              </dl>
              <div className="se-preview-code">
                <div className="se-preview-code-heading"><EyeOutlined /> 代码预览</div>
                <pre>{code || '暂无策略代码'}</pre>
              </div>
            </section>
          )}
        </main>
      </div>
    </div>
  );
};

export default StrategyEditor;
