import React, { useCallback, useEffect, useState } from 'react';
import {
  Alert,
  Button,
  Card,
  Descriptions,
  Input,
  List,
  Select,
  Space,
  Spin,
  Tag,
  message
} from 'antd';
import { ArrowLeftOutlined, CopyOutlined } from '@ant-design/icons';
import { useNavigate } from 'react-router-dom';
import { typedTemplateClient } from '../services/typedHelixApi';
import './StrategyClone.css';

const { Search } = Input;

const riskLabels = {
  low: '低风险',
  medium: '中风险',
  high: '高风险'
};

const riskColor = {
  low: 'green',
  medium: 'orange',
  high: 'red'
};

const errorMessage = (error) => error?.message || '未知错误';

// 克隆按模板价格结算积分，所以必须带幂等键：同一次点击的重试要复用同一个键，
// 否则网络抖动重试一次就扣两次。换模板或克隆成功后重新生成。
const newIdempotencyKey = (templateId) =>
  `clone-${templateId}-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;

const StrategyClone = () => {
  const navigate = useNavigate();
  const [templates, setTemplates] = useState([]);
  const [loading, setLoading] = useState(false);
  const [listError, setListError] = useState(null);
  const [selectedTemplateId, setSelectedTemplateId] = useState(null);
  const [selectedTemplate, setSelectedTemplate] = useState(null);
  const [loadingDetail, setLoadingDetail] = useState(false);
  const [detailError, setDetailError] = useState(null);
  const [searchKeyword, setSearchKeyword] = useState('');
  const [riskLevel, setRiskLevel] = useState('all');
  const [cloning, setCloning] = useState(false);
  const [cloneError, setCloneError] = useState(null);
  const [cloneRequestKey, setCloneRequestKey] = useState(null);

  const fetchTemplates = useCallback(async (keyword = searchKeyword, risk = riskLevel) => {
    setLoading(true);
    setListError(null);
    const query = { pageSize: 50 };
    if (keyword) query.q = keyword;
    if (risk && risk !== 'all') query.riskLevel = risk;

    try {
      const response = await typedTemplateClient.list(query);
      setTemplates(Array.isArray(response?.items) ? response.items : []);
    } catch (error) {
      console.error('获取模板列表失败:', error);
      setTemplates([]);
      setListError(error);
    } finally {
      setLoading(false);
    }
  }, [riskLevel, searchKeyword]);

  const fetchTemplateDetail = useCallback(async (id) => {
    if (!id) return;
    setLoadingDetail(true);
    setDetailError(null);
    try {
      const detail = await typedTemplateClient.get(id);
      setSelectedTemplate(detail);
    } catch (error) {
      console.error('获取模板详情失败:', error);
      setSelectedTemplate(null);
      setDetailError(error);
    } finally {
      setLoadingDetail(false);
    }
  }, []);

  useEffect(() => {
    fetchTemplates();
  }, [fetchTemplates]);

  const onSelectTemplate = (id) => {
    setSelectedTemplateId(id);
    setCloneError(null);
    setCloneRequestKey(null);
    fetchTemplateDetail(id);
  };

  const handleClone = async () => {
    if (!selectedTemplateId) return;
    setCloning(true);
    setCloneError(null);
    const requestKey = cloneRequestKey || newIdempotencyKey(selectedTemplateId);
    setCloneRequestKey(requestKey);
    try {
      const created = await typedTemplateClient.clone(selectedTemplateId, requestKey);
      if (!created?.id) throw new Error('服务器未返回创建的策略');
      setCloneRequestKey(null);
      message.success('策略克隆成功');
      navigate('/my-strategies');
    } catch (error) {
      console.error('克隆策略失败:', error);
      setCloneError(error);
    } finally {
      setCloning(false);
    }
  };

  const renderRisk = (value) => (
    <Tag color={riskColor[value] || 'default'}>{riskLabels[value] || value || '-'}</Tag>
  );

  return (
    <div className="clone-page">
      <div style={{ display: 'flex', alignItems: 'center', marginBottom: 16 }}>
        <Button type="link" icon={<ArrowLeftOutlined />} onClick={() => navigate('/my-strategies')}>
          返回我的策略
        </Button>
        <h2 style={{ margin: 0, marginLeft: 8 }}>从模板克隆策略</h2>
      </div>

      <Card style={{ marginBottom: 16 }}>
        <Space wrap>
          <Search
            placeholder="搜索模板名称"
            allowClear
            enterButton
            onSearch={setSearchKeyword}
          />
          <Select
            aria-label="风险等级"
            placeholder="按风险等级筛选"
            style={{ width: 180 }}
            value={riskLevel}
            onChange={setRiskLevel}
            options={[
              { value: 'all', label: '全部风险等级' },
              { value: 'low', label: '低风险' },
              { value: 'medium', label: '中风险' },
              { value: 'high', label: '高风险' }
            ]}
          />
        </Space>
      </Card>

      <div style={{ display: 'flex', gap: 16, flexWrap: 'wrap' }}>
        <Card title="模板列表" style={{ flex: '1 1 360px' }}>
          {loading ? (
            <div style={{ padding: 24, textAlign: 'center' }}>
              <Spin />
            </div>
          ) : listError ? (
            <Alert
              type="error"
              showIcon
              message="模板列表加载失败"
              description={errorMessage(listError)}
              action={<Button aria-label="重试" onClick={() => fetchTemplates()}>重试</Button>}
            />
          ) : (
            <List
              itemLayout="horizontal"
              dataSource={templates}
              locale={{ emptyText: <span>暂无可用模板</span> }}
              renderItem={(item) => (
                <List.Item
                  key={item.id}
                  className={item.id === selectedTemplateId ? 'clone-item clone-item--selected' : 'clone-item'}
                  style={{
                    cursor: 'pointer',
                    paddingLeft: 0,
                    paddingRight: 0
                  }}
                  onClick={() => onSelectTemplate(item.id)}
                >
                  <List.Item.Meta
                    title={
                      <div style={{ display: 'flex', justifyContent: 'space-between', gap: 8 }}>
                        <span>{item.name}</span>
                        {renderRisk(item.riskLevel)}
                      </div>
                    }
                    description={`${item.language || '-'} / ${item.sdkType || '-'} / v${item.version}`}
                  />
                </List.Item>
              )}
            />
          )}
        </Card>

        <Card title="模板预览" style={{ flex: '1 1 360px' }}>
          {loadingDetail ? (
            <div style={{ padding: 24, textAlign: 'center' }}>
              <Spin />
            </div>
          ) : detailError ? (
            <Alert
              type="error"
              showIcon
              message="模板详情加载失败"
              description={errorMessage(detailError)}
              action={<Button aria-label="重试" onClick={() => fetchTemplateDetail(selectedTemplateId)}>重试</Button>}
            />
          ) : selectedTemplate ? (
            <>
              <Descriptions column={1} size="small" bordered>
                <Descriptions.Item label="名称">{selectedTemplate.name}</Descriptions.Item>
                <Descriptions.Item label="版本">{selectedTemplate.version}</Descriptions.Item>
                <Descriptions.Item label="风险等级">{renderRisk(selectedTemplate.riskLevel)}</Descriptions.Item>
                <Descriptions.Item label="开发语言">{selectedTemplate.language || '-'}</Descriptions.Item>
                <Descriptions.Item label="SDK 类型">{selectedTemplate.sdkType || '-'}</Descriptions.Item>
                <Descriptions.Item label="最低 SDK 版本">{selectedTemplate.minimumSdkVersion || '-'}</Descriptions.Item>
                <Descriptions.Item label="状态">{selectedTemplate.status}</Descriptions.Item>
              </Descriptions>
              {cloneError && (
                <Alert
                  style={{ marginTop: 16 }}
                  type="error"
                  showIcon
                  message="策略克隆失败"
                  description={errorMessage(cloneError)}
                />
              )}
              <div style={{ marginTop: 16, textAlign: 'right' }}>
                <Button
                  type="primary"
                  aria-label="克隆为策略"
                  icon={<CopyOutlined />}
                  loading={cloning}
                  onClick={handleClone}
                >
                  克隆为策略
                </Button>
              </div>
            </>
          ) : (
            <div className="clone-hint">请选择左侧列表中的模板，查看基本预览。</div>
          )}
        </Card>
      </div>
    </div>
  );
};

export default StrategyClone;
