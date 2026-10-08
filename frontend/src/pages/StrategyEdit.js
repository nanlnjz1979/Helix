import React, { useState, useEffect, useRef } from 'react';
import { Form, Input, Button, message, TreeSelect, InputNumber, Switch } from 'antd';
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
import { useNavigate, useParams } from 'react-router-dom';
import { typedStrategyClient } from '../services/typedHelixApi';
import { compileArtifact as toCompileArtifact, compileLogLines, compileStrategy } from '../services/strategyCompile';
import STRATEGY_TYPES from '../constants/strategyTypes';
import './StrategyEdit.css';

const { TextArea } = Input;
const { TreeNode } = TreeSelect;

const editorSections = [
  { key: 'basic', label: '基本信息', detail: '名称、描述与类型', icon: <ProfileOutlined /> },
  { key: 'code', label: '代码', detail: '编写并编译策略', icon: <CodeOutlined /> },
  { key: 'params', label: '参数', detail: '调整策略参数', icon: <SlidersOutlined /> },
  { key: 'preview', label: '预览', detail: '检查保存内容', icon: <FileSearchOutlined /> }
];

const StrategyEdit = () => {
  const navigate = useNavigate();
  const { id } = useParams();
  const [activeTab, setActiveTab] = useState('code');
  const [compileOutputTab, setCompileOutputTab] = useState('logs');
  const [form] = Form.useForm();
  const [code, setCode] = useState('');
  const [saving, setSaving] = useState(false);
  const [loading, setLoading] = useState(true);
  const [parsedParams, setParsedParams] = useState([]);

  // 现有策略
  const [existingStrategy, setExistingStrategy] = useState(null);

  // 类别树相关状态（与创建页一致）
  const [allCategories, setAllCategories] = useState([]);
  const [loadingCategories, setLoadingCategories] = useState(false);
  const [selectedCategoryId, setSelectedCategoryId] = useState(null);
  const [selectedRootType, setSelectedRootType] = useState('');

  // 编译相关状态
  const [compiling, setCompiling] = useState(false);
  const [compileStatus, setCompileStatus] = useState('idle'); // idle | running | success | error | cancelled
  const [compileLogs, setCompileLogs] = useState([]);
  const [compileArtifact, setCompileArtifact] = useState(null);
  const compileSourceRef = useRef(null);
  const compileTabRefs = useRef({});

  // 策略类型来自 Java API 契约，避免依赖已下线的旧分类接口。
  useEffect(() => {
    setAllCategories(STRATEGY_TYPES);
    setLoadingCategories(false);
  }, []);

  // 从代码中解析参数（简化解析器，与模板页一致模式）
  const parseParamsFromCode = (codeStr) => {
    const params = [];
    const paramClassRegex = /class\s+StrategyParams[\s\S]*?def\s+__init__\(self\):([\s\S]*?)(?=\n\S|$)/;
    const match = (codeStr || '').match(paramClassRegex);
    if (match && match[1]) {
      const lines = match[1].split('\n');
      lines.forEach(line => {
        const paramRegex = /self\.(\w+)\s*=\s*([^#]+)\s*#\s*(.+)/;
        const m = line.match(paramRegex);
        if (m) {
          const [, name, valueRaw, description] = m;
          let parsedValue;
          const v = (valueRaw || '').trim();
          if (v === 'true') parsedValue = true;
          else if (v === 'false') parsedValue = false;
          else if (!isNaN(v)) parsedValue = Number(v);
          else parsedValue = v.replace(/'/g, '');
          params.push({
            name,
            value: parsedValue,
            description,
            type: typeof parsedValue
          });
        }
      });
    }
    setParsedParams(params);
  };

  // 加载现有策略数据
  useEffect(() => {
    const loadStrategy = async () => {
      try {
        const s = await typedStrategyClient.get(id);
        if (!s || !s.id) {
          throw new Error('未找到策略或无权限');
        }
        setExistingStrategy(s);
        // 预填表单
        form.setFieldsValue({
          name: s.name,
          description: s.description,
          categoryId: s.strategyType || null, // 无直接类别关联，保持为空
        });
        const initCode = s.code || '';
        setCode(initCode);
        parseParamsFromCode(initCode);
        setSelectedRootType(s.strategyType || '');
      } catch (e) {
        console.error('加载策略失败:', e);
        const msg = e?.response?.data?.message || e?.message || '未知错误';
        message.error('加载策略失败：' + msg);
      } finally {
        setLoading(false);
      }
    };
    loadStrategy();
  }, [id]);

  const findNodeAndRoot = (nodes, targetId, rootName = null) => {
    for (const node of nodes) {
      const currentRoot = rootName || node.name;
      if ((node.id || node._id) === targetId) {
        return { node, rootName: rootName || node.name };
      }
      if (node.children && node.children.length > 0) {
        const result = findNodeAndRoot(node.children, targetId, currentRoot);
        if (result) return result;
      }
    }
    return null;
  };

  const renderTreeNodes = (data) => (
    data.map(item => (
      <TreeNode value={item._id || item.id} title={item.name} key={item._id || item.id}>
        {item.children && item.children.length > 0 ? renderTreeNodes(item.children) : null}
      </TreeNode>
    ))
  );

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
      // 在编辑模式下，类别选择可选；优先使用选择的类别映射类型，否则回退到现有策略类型
      let mappedType = existingStrategy?.strategyType || '技术指标';
      if (selectedCategoryId) {
        const found = findNodeAndRoot(allCategories, selectedCategoryId, null);
        const rootTypeName = found?.rootName || selectedRootType;
        const allowedTypes = ['技术指标', '机器学习', '统计套利', '事件驱动'];
        mappedType = allowedTypes.includes(rootTypeName) ? rootTypeName : mappedType;
      }

      if (!code || code.trim() === '') {
        message.error('请在代码编辑页填写策略代码');
        setActiveTab('code');
        return;
      }

      // 将解析到的参数组装为对象 {name: value}
      const parametersObj = parsedParams && parsedParams.length > 0
        ? parsedParams.reduce((acc, p) => { acc[p.name] = p.value; return acc; }, {})
        : (existingStrategy?.parameters || {});

      setSaving(true);
      const payload = {
        name: values.name,
        description: values.description,
        type: mappedType,
        code,
        parameters: parametersObj,
        status: existingStrategy?.status || '未启用'
      };

      await typedStrategyClient.update(id, {
        name: payload.name,
        description: payload.description,
        strategyType: payload.type,
        code: payload.code,
        parameters: payload.parameters
      });
      message.success('策略更新成功');
      navigate('/my-strategies');
    } catch (error) {
      if (error && error.errorFields) {
        // 表单校验错误
        return;
      }
      const msg = error?.response?.data?.message || error?.message || '未知错误';
      message.error('策略更新失败：' + msg);
    } finally {
      setSaving(false);
    }
  };

  // 编译当前编辑器里的代码，不执行策略。
  const startCompile = async () => {
    if (!id) return;
    const controller = new AbortController();
    compileSourceRef.current = controller;
    setCompileLogs(['开始编译当前编辑器中的代码...']);
    setCompileArtifact(null);
    setCompileStatus('running');
    setCompileOutputTab('logs');
    setCompiling(true);

    try {
      const entryPoint = existingStrategy?.parameters?.strategyEntryPoint === 'qwesdk_script_v1'
        ? 'qwesdk_script_v1'
        : 'qwesdk_callback_v1';
      const result = await compileStrategy(id, code, { entryPoint, signal: controller.signal });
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
            <h1>编辑策略</h1>
            <span title={existingStrategy?.name}>{existingStrategy?.name || '未命名策略'}</span>
          </div>
        </div>
        <Button type="primary" icon={<SaveOutlined />} onClick={handleSave} loading={saving}>
          保存修改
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
          {activeTab === 'basic' && (
            <section className="se-section" aria-labelledby="se-basic-heading">
              <div className="se-section-heading">
                <h2 id="se-basic-heading">基本信息</h2>
                <p>维护策略的名称、说明和所属类型。</p>
              </div>
              <Form className="se-form se-basic-form" form={form} layout="vertical">
                <Form.Item name="name" label="策略名称" rules={[{ required: true, message: '请输入策略名称' }]}>
                  <Input placeholder="请输入策略名称" maxLength={100} />
                </Form.Item>
                <Form.Item name="categoryId" label="策略类型">
                  <TreeSelect
                    placeholder="请选择策略类型（可选）"
                    allowClear
                    treeDefaultExpandAll
                    loading={loadingCategories}
                    value={selectedCategoryId}
                    onChange={(value) => {
                      setSelectedCategoryId(value);
                      const found = findNodeAndRoot(allCategories, value, null);
                      setSelectedRootType(found?.rootName || '');
                    }}
                  >
                    {renderTreeNodes(allCategories)}
                  </TreeSelect>
                </Form.Item>
                <Form.Item name="description" label="策略描述" rules={[{ required: true, message: '请输入策略描述' }]}>
                  <TextArea rows={5} placeholder="描述策略逻辑和适用场景" maxLength={1000} showCount />
                </Form.Item>
              </Form>
            </section>
          )}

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
                  theme="vs"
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
                <p>确认策略信息与代码后保存修改。</p>
              </div>
              <dl className="se-preview-details">
                <div><dt>策略名称</dt><dd>{form.getFieldValue('name') || '-'}</dd></div>
                <div><dt>策略类型</dt><dd>{(['技术指标', '机器学习', '统计套利', '事件驱动'].includes(selectedRootType) ? selectedRootType : (existingStrategy?.strategyType || '技术指标'))}</dd></div>
                <div><dt>状态</dt><dd>{existingStrategy?.status || '未启用'}</dd></div>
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

export default StrategyEdit;
