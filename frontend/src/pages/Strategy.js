import React, { useCallback, useEffect, useState } from 'react';
import { Alert, Button, Card, Empty, Space, Tag } from 'antd';
import Table from '../components/SkeletonTable';
import { CopyOutlined, EditOutlined, FileAddOutlined, PlayCircleOutlined, PlusOutlined, ReloadOutlined } from '@ant-design/icons';
import { useNavigate } from 'react-router-dom';
import { typedStrategyClient } from '../services/typedHelixApi';

const statusLabels = {
  draft: '草稿',
  active: '已启用',
  archived: '已归档'
};

const formatDate = (value) => {
  if (!value) return '-';
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? '-' : date.toLocaleString('zh-CN');
};

const Strategy = () => {
  const navigate = useNavigate();
  const [strategies, setStrategies] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);

  const loadStrategies = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const response = await typedStrategyClient.list();
      setStrategies(Array.isArray(response?.items) ? response.items : []);
    } catch (requestError) {
      console.error('获取策略列表失败:', requestError);
      setStrategies([]);
      setError(requestError instanceof Error ? requestError.message : '暂时无法加载策略列表');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    loadStrategies();
  }, [loadStrategies]);

  const columns = [
    {
      title: '策略名称',
      dataIndex: 'name',
      key: 'name',
      render: (name, record) => (
        <div>
          <strong>{name}</strong>
          <div style={{ color: '#667085', fontSize: 12 }}>{record.currentVersionId || '暂无当前版本'}</div>
        </div>
      )
    },
    {
      title: '描述',
      dataIndex: 'description',
      key: 'description',
      render: (description) => description || '暂无策略描述'
    },
    {
      title: '分类',
      dataIndex: 'categories',
      key: 'categories',
      render: (categories) => (Array.isArray(categories) && categories.length > 0
        ? <Space size={[4, 4]} wrap>{categories.map((category) => <Tag key={category.id}>{category.name}</Tag>)}</Space>
        : '未分类')
    },
    {
      title: '状态',
      dataIndex: 'status',
      key: 'status',
      render: (status) => <Tag color={status === 'active' ? 'green' : status === 'archived' ? 'default' : 'gold'}>{statusLabels[status] || status || '未知'}</Tag>
    },
    {
      title: '更新时间',
      dataIndex: 'updatedAt',
      key: 'updatedAt',
      render: formatDate
    },
    {
      title: '操作',
      key: 'actions',
      render: (_, record) => (
        <Space>
          <Button icon={<EditOutlined />} onClick={() => navigate(`/strategy/edit/${record.id}`)}>
            编辑
          </Button>
          <Button icon={<PlayCircleOutlined />} onClick={() => navigate('/backtest', { state: { strategyId: record.id } })}>
            运行回测
          </Button>
          <Button icon={<FileAddOutlined />} onClick={() => navigate(`/my-templates/new?strategyId=${encodeURIComponent(record.id)}`)}>
            发布为模板
          </Button>
        </Space>
      )
    }
  ];

  return (
    <div>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 16, marginBottom: 24 }}>
        <div>
          <h1 style={{ margin: 0, fontSize: 28 }}>交易策略</h1>
          <p style={{ margin: '8px 0 0', color: '#667085' }}>管理当前账号拥有的策略和不可变版本。</p>
        </div>
        <Space wrap>
          <Button type="primary" icon={<PlusOutlined />} onClick={() => navigate('/strategy/create')}>
            新建策略
          </Button>
          <Button icon={<CopyOutlined />} onClick={() => navigate('/strategy/clone')}>
            从模板克隆策略
          </Button>
        </Space>
      </div>

      {error ? (
        <Alert
          type="error"
          showIcon
          message="策略列表加载失败"
          description={error}
          action={<Button icon={<ReloadOutlined />} onClick={loadStrategies}>重试</Button>}
        />
      ) : strategies.length === 0 && !loading ? (
        <Card>
          <Empty description="暂无策略">
            <Space>
              <Button type="primary" icon={<PlusOutlined />} onClick={() => navigate('/strategy/create')}>新建策略</Button>
              <Button icon={<CopyOutlined />} onClick={() => navigate('/strategy/clone')}>从模板克隆</Button>
            </Space>
          </Empty>
        </Card>
      ) : (
        <Card>
          <Table
            rowKey="id"
            loading={loading}
            columns={columns}
            dataSource={strategies}
            pagination={false}
          />
        </Card>
      )}
    </div>
  );
};

export default Strategy;
