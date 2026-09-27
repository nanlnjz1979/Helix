import React, { useCallback, useEffect, useState } from 'react';
import { Alert, Card, Button, Row, Col, Empty, Space, Tag } from 'antd';
import { LineChartOutlined, BarChartOutlined, TrophyOutlined, ArrowUpOutlined, PlusOutlined, CopyOutlined, TableOutlined, ReloadOutlined, FileAddOutlined } from '@ant-design/icons';
import { typedStrategyClient } from '../services/typedHelixApi';
import { useNavigate } from 'react-router-dom';

const statusLabels = {
  draft: '草稿',
  active: '已启用',
  archived: '已归档'
};

const statusColors = {
  draft: 'gold',
  active: 'green',
  archived: 'default'
};

const formatDate = (dateString) => {
  if (!dateString) return '--';
  const date = new Date(dateString);
  return Number.isNaN(date.getTime()) ? '--' : date.toLocaleDateString('zh-CN');
};

const formatBacktestTime = (dateString) => {
  if (!dateString) return '--';
  const date = new Date(dateString);
  if (Number.isNaN(date.getTime())) return '--';
  return date.toLocaleString('zh-CN', {
    year: 'numeric',
    month: 'numeric',
    day: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false
  });
};

const formatPercent = (value) => {
  if (value === null || value === undefined || Number.isNaN(Number(value))) return '--';
  return `${(Number(value) * 100).toFixed(2)}%`;
};

const MyStrategies = () => {
  const [strategies, setStrategies] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const navigate = useNavigate();

  const loadStrategies = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const response = await typedStrategyClient.list();
      setStrategies(Array.isArray(response?.items) ? response.items : []);
    } catch (requestError) {
      console.error('获取策略列表失败:', requestError);
      setError(requestError instanceof Error ? requestError.message : '暂时无法加载策略列表');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    loadStrategies();
  }, [loadStrategies]);

  const handleRunBacktest = (strategyId) => {
    navigate('/backtest', { state: { strategyId } });
  };

  const getStrategyIcon = (strategyType) => {
    const iconMap = {
      movingAverage: <LineChartOutlined />,
      multiFactor: <BarChartOutlined />,
      meanReversion: <ArrowUpOutlined />,
      eventDriven: <TrophyOutlined />
    };
    return iconMap[strategyType] || <LineChartOutlined />;
  };

  return (
    <div>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 24 }}>
        <h1 style={{ margin: 0, fontSize: 28 }}>我的策略</h1>
        <div style={{ display: 'flex', gap: 12 }}>
          <Button type="primary" icon={<PlusOutlined />} onClick={() => navigate('/strategy/create')}>
            新建策略
          </Button>
          <Button type="default" icon={<CopyOutlined />} onClick={() => navigate('/strategy/clone')}>
            从模板克隆策略
          </Button>
          <Button type="default" icon={<TableOutlined />} onClick={() => navigate('/strategy')}>
            交易策略总览
          </Button>
        </div>
      </div>

      {error ? (
        <Alert
          type="error"
          showIcon
          message="策略列表加载失败"
          description={error}
          action={<Button icon={<ReloadOutlined />} onClick={loadStrategies}>重试</Button>}
        />
      ) : loading ? (
        <Card loading />
      ) : strategies.length === 0 ? (
        <Card>
          <Empty description="暂无策略">
            <Space>
              <Button type="primary" icon={<PlusOutlined />} onClick={() => navigate('/strategy/create')}>新建策略</Button>
              <Button icon={<CopyOutlined />} onClick={() => navigate('/strategy/clone')}>从模板克隆</Button>
            </Space>
          </Empty>
        </Card>
      ) : (
        <Row gutter={[24, 24]} align="stretch">
          {strategies.slice(0, 9).map((strategy) => (
            <Col xs={24} sm={12} lg={8} key={strategy.id}>
              <Card
                hoverable
                style={{
                  borderRadius: 8,
                  boxShadow: '0 2px 8px rgba(0,0,0,0.08)',
                  transition: 'all 0.3s ease',
                  height: '100%',
                  display: 'flex',
                  flexDirection: 'column'
                }}
              >
                <div style={{ marginBottom: 12 }}>
                  <div style={{
                    display: 'flex',
                    alignItems: 'center',
                    backgroundColor: '#e6f7ff',
                    padding: '8px 12px',
                    borderRadius: 8,
                    marginBottom: 12
                  }}>
                    <div style={{
                      width: 32,
                      height: 32,
                      borderRadius: '50%',
                      backgroundColor: '#fff',
                      display: 'flex',
                      alignItems: 'center',
                      justifyContent: 'center',
                      marginRight: 12,
                      fontSize: 16,
                      color: '#1890ff',
                      flexShrink: 0,
                      boxShadow: '0 2px 4px rgba(0,0,0,0.1)'
                    }}>
                      {getStrategyIcon(strategy.strategyType)}
                    </div>
                    <div style={{ flex: 1, minWidth: 0 }}>
                      <h3 style={{ margin: 0, fontSize: 16, lineHeight: 1.5, fontWeight: 600 }}>{strategy.name}</h3>
                      <div style={{ color: '#667085', fontSize: 12 }}>{strategy.currentVersionId || '暂无当前版本'}</div>
                    </div>
                  </div>

                  <p style={{
                    margin: 0,
                    color: '#666',
                    fontSize: 14,
                    lineHeight: 1.5,
                    overflow: 'hidden',
                    display: '-webkit-box',
                    WebkitLineClamp: 4,
                    WebkitBoxOrient: 'vertical',
                    minHeight: '6em'
                  }}>{strategy.description || '暂无策略描述'}</p>
                </div>

                <div aria-label="回测指标" style={{ margin: '16px 0', display: 'grid', gridTemplateColumns: '1fr 1fr 1fr', gap: 8 }}>
                  {[
                    ['回测收益', formatPercent(strategy.lastTotalReturn)],
                    ['最大回撤', formatPercent(strategy.lastMaxDrawdown)],
                    ['年化收益', formatPercent(strategy.lastAnnualizedReturn)]
                  ].map(([label, value]) => (
                    <div style={{ textAlign: 'center' }} key={label}>
                      <p style={{ margin: 0, color: '#667085', fontWeight: 'bold', fontSize: 18 }}>{value}</p>
                      <span style={{ color: '#666', fontSize: 12 }}>{label}</span>
                    </div>
                  ))}
                </div>

                <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr 1fr', gap: 8, marginBottom: 20 }}>
                  <div style={{ textAlign: 'center' }}>
                    <span style={{ color: '#666', fontSize: 12 }}>上次回测</span>
                    <p style={{ margin: 0, fontWeight: '500', fontSize: 14 }}>{formatBacktestTime(strategy.lastBacktestAt)}</p>
                  </div>
                  <div style={{ textAlign: 'center' }}>
                    <span style={{ color: '#666', fontSize: 12 }}>更新时间</span>
                    <p style={{ margin: 0, fontWeight: '500', fontSize: 14 }}>{formatDate(strategy.updatedAt)}</p>
                  </div>
                  <div style={{ textAlign: 'center' }}>
                    <span style={{ color: '#666', fontSize: 12, marginBottom: 4 }}>状态</span>
                    <div><Tag color={statusColors[strategy.status] || 'default'}>{statusLabels[strategy.status] || '未知状态'}</Tag></div>
                  </div>
                </div>

                <div style={{ display: 'flex', justifyContent: 'center', gap: 12, marginTop: 'auto', paddingTop: 16 }}>
                  <Button type="primary" onClick={() => handleRunBacktest(strategy.id)}>
                    运行回测
                  </Button>
                  <Button type="default" onClick={() => navigate(`/strategy/edit/${strategy.id}`)}>
                    查看策略
                  </Button>
                  <Button type="default" icon={<FileAddOutlined />} onClick={() => navigate(`/my-templates/new?strategyId=${encodeURIComponent(strategy.id)}`)}>
                    发布为模板
                  </Button>
                </div>
              </Card>
            </Col>
          ))}
        </Row>
      )}
    </div>
  );
};

export default MyStrategies;
