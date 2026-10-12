import React, { useCallback, useEffect, useState } from 'react';
import { Alert, Button, Card, Descriptions, Drawer, Input, Modal, Select, Space, Tag, Tooltip, Typography, message } from 'antd';
import Table from '../components/SkeletonTable';
import { EyeOutlined, FileSearchOutlined, ReloadOutlined, StopOutlined } from '@ant-design/icons';
import { useNavigate } from 'react-router-dom';
import { typedAdminClient, typedTemplateClient } from '../services/typedHelixApi';

const riskLabels = { low: '低风险', medium: '中风险', high: '高风险' };
const statusLabels = { published: ['已发布', 'success'], offline: ['已下线', 'warning'] };
// 运行环境是后端枚举值（python / qwesdk），直接展示成裸串对运营不友好，这里做一层展示名映射。
const languageLabels = { python: 'Python', javascript: 'JavaScript', java: 'Java' };
const sdkLabels = { qwesdk: 'QWeSDK' };

/** 展示用运行环境名，例如「Python · QWeSDK 2.1.0」；未知枚举回落到原值。 */
function runtimeLabel(item) {
    const language = languageLabels[item.language] || item.language || '-';
    const sdk = sdkLabels[item.sdkType] || item.sdkType || '-';
    return item.minimumSdkVersion ? `${language} · ${sdk} ${item.minimumSdkVersion}` : `${language} · ${sdk}`;
}

/** 代码摘要是一长串哈希，列里只展示前缀，完整值放进 Tooltip。 */
function shortHash(hash) {
    if (!hash) return '-';
    return hash.length > 20 ? `${hash.slice(0, 16)}…` : hash;
}

/** ISO 时间转本地可读文本；缺失或非法时回落到 '-'。 */
function formatTime(value) {
    if (!value) return '-';
    const date = new Date(value);
    return Number.isNaN(date.getTime()) ? '-' : date.toLocaleString('zh-CN', { dateStyle: 'medium', timeStyle: 'short' });
}

export default function AdminTemplates() {
    const navigate = useNavigate();
    const [items, setItems] = useState([]);
    const [summary, setSummary] = useState(null);
    const [selected, setSelected] = useState(null);
    const [search, setSearch] = useState('');
    const [riskLevel, setRiskLevel] = useState();
    const [status, setStatus] = useState();
    const [state, setState] = useState({ loading: true, error: null });
    const [offlining, setOfflining] = useState(null);
    const [offlineReason, setOfflineReason] = useState('');
    const [offlineBusy, setOfflineBusy] = useState(false);

    const load = useCallback(() => {
        setState({ loading: true, error: null });
        const query = { pageSize: 50 };
        if (search.trim()) query.q = search.trim();
        if (riskLevel) query.riskLevel = riskLevel;
        if (status) query.status = status;
        return typedTemplateClient.list(query).then((value) => {
            setItems(Array.isArray(value?.items) ? value.items : []);
            // 汇总计数由服务端在应用同一过滤条件后给出，前端不再用当前页自行累加。
            setSummary(value?.summary || null);
            setState({ loading: false, error: null });
        }).catch((error) => {
            setItems([]);
            setSummary(null);
            setState({ loading: false, error });
        });
    }, [riskLevel, search, status]);

    useEffect(() => { load(); }, [load]);

    const filtered = Boolean(search.trim() || riskLevel || status);

    const confirmOffline = async () => {
        if (!offlining) return;
        setOfflineBusy(true);
        try {
            await typedAdminClient.offlineTemplate(offlining.id, offlining.templateVersionId, offlineReason.trim() || undefined);
            message.success(`已下线「${offlining.name}」v${offlining.version}`);
            setOfflining(null);
            setOfflineReason('');
            load();
        } catch (error) {
            message.error(error.message || '下架失败，请稍后重试');
        } finally {
            setOfflineBusy(false);
        }
    };

    const columns = [
        { title: '模板名称', dataIndex: 'name', key: 'name' },
        { title: '版本', dataIndex: 'version', key: 'version', render: (value) => `v${value}` },
        { title: '风险等级', dataIndex: 'riskLevel', key: 'riskLevel', render: (value) => <Tag color={value === 'high' ? 'error' : value === 'medium' ? 'warning' : 'success'}>{riskLabels[value] || value || '-'}</Tag> },
        { title: '运行环境', key: 'runtime', render: (_, item) => runtimeLabel(item) },
        { title: '状态', dataIndex: 'status', key: 'status', render: (value) => { const [label, color] = statusLabels[value] || [value, 'default']; return <Tag color={color}>{label}</Tag>; } },
        { title: '创建时间', dataIndex: 'createdAt', key: 'createdAt', render: formatTime },
        {
            title: '操作', key: 'actions', render: (_, item) => <Space>
                <Button icon={<EyeOutlined />} onClick={() => setSelected(item)}>查看详情</Button>
                {item.status === 'published' && item.templateVersionId && (
                    <Button danger icon={<StopOutlined />} onClick={() => { setOfflining(item); setOfflineReason(''); }}>下架</Button>
                )}
            </Space>
        }
    ];

    return <div>
        <Space style={{ width: '100%', justifyContent: 'space-between', marginBottom: 16 }}>
            <div><Typography.Title level={2} style={{ margin: 0 }}>模板管理</Typography.Title><Typography.Text type="secondary">管理已进入模板目录的公开版本。</Typography.Text></div>
            <Space><Button icon={<FileSearchOutlined />} onClick={() => navigate('/admin/templates/reviews')}>模板审核</Button><Button icon={<ReloadOutlined />} onClick={load}>刷新</Button></Space>
        </Space>
        {state.error && <Alert type="error" showIcon message="模板目录加载失败" description={state.error.message || '请稍后重试'} action={<Button onClick={load}>重试</Button>} style={{ marginBottom: 16 }} />}
        <Space wrap style={{ marginBottom: 16 }}>
            <Input.Search allowClear placeholder="搜索模板名称" onSearch={setSearch} style={{ width: 280 }} />
            <Select allowClear placeholder="风险等级" value={riskLevel} onChange={setRiskLevel} style={{ width: 140 }} options={[
                { value: 'low', label: '低风险' }, { value: 'medium', label: '中风险' }, { value: 'high', label: '高风险' }
            ]} />
            <Select allowClear placeholder="状态" value={status} onChange={setStatus} style={{ width: 140 }} options={[
                { value: 'published', label: '已发布' }, { value: 'offline', label: '已下线' }
            ]} />
        </Space>
        <Space size="large" style={{ marginBottom: 16 }} wrap>
            <Typography.Text>目录总数：{summary ? summary.total : items.length}</Typography.Text>
            <Typography.Text>已发布：{summary ? summary.published : '-'}</Typography.Text>
            <Typography.Text>已下线：{summary ? summary.offline : '-'}</Typography.Text>
            {filtered && <Typography.Text type="secondary">（按当前筛选条件统计）</Typography.Text>}
        </Space>
        <Card><Table loading={state.loading} rowKey="id" columns={columns} dataSource={items} pagination={false} locale={{ emptyText: '暂无模板目录记录' }} /></Card>
        <Drawer title={selected ? `模板详情：${selected.name}` : '模板详情'} width={560} open={Boolean(selected)} onClose={() => setSelected(null)}>
            {selected && <Descriptions bordered size="small" column={1}>
                <Descriptions.Item label="模板名称">{selected.name}</Descriptions.Item>
                <Descriptions.Item label="版本">v{selected.version}</Descriptions.Item>
                <Descriptions.Item label="状态">{statusLabels[selected.status]?.[0] || selected.status}</Descriptions.Item>
                <Descriptions.Item label="风险等级">{riskLabels[selected.riskLevel] || selected.riskLevel || '-'}</Descriptions.Item>
                <Descriptions.Item label="运行环境">{runtimeLabel(selected)}</Descriptions.Item>
                <Descriptions.Item label="创建时间">{formatTime(selected.createdAt)}</Descriptions.Item>
                <Descriptions.Item label="代码摘要"><Tooltip title={selected.codeHash || '-'}><Typography.Text style={{ fontFamily: 'monospace' }} copyable={{ text: selected.codeHash || '' }}>{shortHash(selected.codeHash)}</Typography.Text></Tooltip></Descriptions.Item>
            </Descriptions>}
        </Drawer>
        <Modal open={Boolean(offlining)} title="下架模板版本" okText="确认下架" cancelText="取消" confirmLoading={offlineBusy} onOk={confirmOffline} onCancel={() => { setOfflining(null); setOfflineReason(''); }}>
            <Typography.Paragraph>下架后「{offlining?.name}」v{offlining?.version} 将从模板目录的公开列表中移除，用户无法再克隆该版本。</Typography.Paragraph>
            <Input.TextArea rows={4} value={offlineReason} onChange={(event) => setOfflineReason(event.target.value)} placeholder="下架原因（可选，会记录在审核流水）" />
        </Modal>
    </div>;
}
