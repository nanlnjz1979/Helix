import React, { useEffect, useMemo, useState } from 'react';
import { Alert, Button, Card, Form, Input, InputNumber, Select, Space, Spin, Typography, message } from 'antd';
import { ArrowLeftOutlined, SaveOutlined, SendOutlined } from '@ant-design/icons';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { typedMyTemplateClient, typedStrategyClient } from '../services/typedHelixApi';

const initial = {
  name: '', description: '', typeId: undefined, tags: [], riskLevel: 'medium', language: 'python',
  sdkType: 'qwesdk', minimumSdkVersion: '2.1.0', code: '', parameterSchema: {}, clonePricePoints: 0
};

export default function TemplateSubmit() {
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const sourceTemplateId = searchParams.get('templateId');
  const sourceStrategyId = searchParams.get('strategyId');
  const sourceTemplateName = searchParams.get('name') || '';
  const [form] = Form.useForm();
  const [types, setTypes] = useState([]);
  const [sourceStrategy, setSourceStrategy] = useState(null);
  const [sourceStrategyError, setSourceStrategyError] = useState(null);
  const [loadingSourceStrategy, setLoadingSourceStrategy] = useState(false);
  const [loadingTypes, setLoadingTypes] = useState(true);
  const [submitting, setSubmitting] = useState(false);
  const [policyHint] = useState('发布费由管理员统一配置，提交审核时冻结；审核不通过会全额退回。克隆价格需符合管理员设置的范围。');

  useEffect(() => {
    typedMyTemplateClient.listTypes().then(setTypes).catch(() => message.error('模板类型加载失败')).finally(() => setLoadingTypes(false));
  }, []);

  useEffect(() => {
    if (!sourceStrategyId) return undefined;
    let cancelled = false;
    setLoadingSourceStrategy(true);
    setSourceStrategyError(null);
    typedStrategyClient.get(sourceStrategyId)
      .then((strategy) => {
        if (!cancelled) setSourceStrategy(strategy);
      })
      .catch((error) => {
        if (!cancelled) {
          setSourceStrategy(null);
          setSourceStrategyError(error instanceof Error ? error.message : '暂时无法加载策略内容');
        }
      })
      .finally(() => {
        if (!cancelled) setLoadingSourceStrategy(false);
      });
    return () => { cancelled = true; };
  }, [sourceStrategyId]);

  useEffect(() => {
    if (sourceTemplateName && !sourceStrategyId) form.setFieldsValue({ name: sourceTemplateName });
  }, [form, sourceStrategyId, sourceTemplateName]);

  useEffect(() => {
    if (!sourceStrategy) return;
    const strategyType = String(sourceStrategy.strategyType || '').trim().toLowerCase();
    const matchedType = types.find((item) => [item.id, item.code, item.name]
      .filter(Boolean)
      .some((value) => String(value).trim().toLowerCase() === strategyType));
    form.setFieldsValue({
      name: sourceStrategy.name || '',
      description: sourceStrategy.description || '',
      code: sourceStrategy.code || '',
      parameterSchema: sourceStrategy.parameters || {},
      ...(matchedType ? { typeId: matchedType.id } : {})
    });
  }, [form, sourceStrategy, types]);

  const typeOptions = useMemo(() => types.map((item) => ({ value: item.id, label: item.name })), [types]);
  const buildRequest = (values) => ({
    ...initial,
    ...values,
    parameterSchema: values.parameterSchema || sourceStrategy?.parameters || {},
    tags: Array.isArray(values.tags) ? values.tags : String(values.tags || '').split(',').map((item) => item.trim()).filter(Boolean)
  });
  const save = async (submitReview) => {
    try {
      const values = await form.validateFields();
      setSubmitting(true);
      const draft = sourceTemplateId
        ? await typedMyTemplateClient.createVersion(sourceTemplateId, buildRequest(values))
        : await typedMyTemplateClient.create(buildRequest(values));
      if (submitReview) await typedMyTemplateClient.submitReview(draft.templateId, draft.templateVersionId);
      message.success(submitReview ? '模板已提交审核，发布费已冻结' : '模板草稿已保存');
      navigate('/my-templates');
    } catch (error) {
      if (error?.errorFields) return;
      message.error(error?.message || '模板保存失败');
    } finally { setSubmitting(false); }
  };

  return <div>
    <Button type="link" icon={<ArrowLeftOutlined />} onClick={() => navigate('/my-templates')} style={{ paddingLeft: 0 }}>返回我的模板</Button>
    <Typography.Title level={2}>{sourceTemplateId ? '创建模板新版本' : '发布策略模板'}</Typography.Title>
    {sourceStrategyId && loadingSourceStrategy && <Alert type="info" showIcon message="正在加载策略内容" style={{ marginBottom: 16 }} />}
    {sourceStrategy && <Alert type="success" showIcon message={`已从策略“${sourceStrategy.name}”带入内容，可继续修改后提交审核`} style={{ marginBottom: 16 }} />}
    {sourceStrategyError && <Alert type="error" showIcon message="策略内容加载失败" description={sourceStrategyError} style={{ marginBottom: 16 }} />}
    <Alert type="info" showIcon message={policyHint} style={{ marginBottom: 16 }} />
    <Card>
      <Form form={form} layout="vertical" initialValues={initial}>
        <Form.Item label="模板名称" name="name" rules={[{ required: true, message: '请输入模板名称' }]}><Input maxLength={160} /></Form.Item>
        <Form.Item label="模板类型" name="typeId" rules={[{ required: true, message: '请选择模板类型' }]}>{loadingTypes ? <Spin /> : <Select options={typeOptions} placeholder="请选择管理员维护的类型" />}</Form.Item>
        <Form.Item label="标签" name="tags" extra="多个标签用逗号分隔"><Select mode="tags" tokenSeparators={[',']} maxTagCount={8} /></Form.Item>
        <Space wrap style={{ display: 'flex' }}>
          <Form.Item label="风险等级" name="riskLevel" rules={[{ required: true }]}><Select style={{ width: 160 }} options={[{ value: 'low', label: '低风险' }, { value: 'medium', label: '中风险' }, { value: 'high', label: '高风险' }]} /></Form.Item>
          <Form.Item label="克隆价格（积分）" name="clonePricePoints" rules={[{ required: true, message: '请输入克隆价格' }]}><InputNumber min={0} precision={2} /></Form.Item>
        </Space>
        <Form.Item label="说明" name="description"><Input.TextArea rows={3} maxLength={2000} /></Form.Item>
        <Form.Item label="策略代码" name="code" rules={[{ required: true, message: '请输入策略代码' }]}><Input.TextArea rows={16} style={{ fontFamily: 'monospace' }} placeholder="请输入可公开发布的策略代码" /></Form.Item>
        <Space>
          <Button icon={<SaveOutlined />} loading={submitting} onClick={() => save(false)}>保存草稿</Button>
          <Button type="primary" icon={<SendOutlined />} loading={submitting} onClick={() => save(true)}>{sourceTemplateId ? '提交新版本并冻结发布费' : '提交审核并冻结发布费'}</Button>
        </Space>
      </Form>
    </Card>
  </div>;
}
