import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { Alert, Button, Card, Col, Descriptions, Drawer, Empty, Row, Space, Statistic, Tag, Tooltip, Typography, message } from 'antd';
import Table from '../components/SkeletonTable';
import {
  CloudDownloadOutlined, DatabaseOutlined, ExperimentOutlined, HddOutlined, ReloadOutlined
} from '@ant-design/icons';
import { typedAdminClient } from '../services/typedHelixApi';
import { readPermissions } from '../utils/permissions';
import PolicyEditor from '../components/PolicyEditor';
import './AdminBackup.css';

const { Title, Text, Paragraph } = Typography;

const statusColor = (status) => ({
  SUCCEEDED: 'green', VERIFIED: 'green', HEALTHY: 'green', PASSED: 'green',
  RUNNING: 'blue', PENDING: 'gold', DEGRADED: 'orange', FAILED: 'red', UNKNOWN: 'default'
}[status] || 'default');

// 健康度色调：ok/warn/bad 三档，颜色走 CSS 变量以适配明暗主题。
const TONE_COLOR = { ok: 'var(--hx-success)', warn: 'var(--hx-wait)', bad: 'var(--hx-danger)' };

const formatDate = (value) => value ? new Date(value).toLocaleString() : '--';
const formatBytes = (value) => {
  if (value === null || value === undefined) return '--';
  if (value < 1024) return `${value} B`;
  if (value < 1024 * 1024) return `${(value / 1024).toFixed(1)} KB`;
  if (value < 1024 * 1024 * 1024) return `${(value / (1024 * 1024)).toFixed(1)} MB`;
  return `${(value / (1024 * 1024 * 1024)).toFixed(1)} GB`;
};

function minutesSince(value) {
  if (!value) return null;
  return Math.max(0, Math.round((Date.now() - new Date(value).getTime()) / 60000));
}

/** 快照的 dump 文件路径：storage 形如 `local:/var/backups/helix`，拼上快照 ID 即为文件名。 */
function dumpPathFor(snapshot) {
  const storage = snapshot?.storage || '';
  const dir = storage.startsWith('local:') ? storage.slice('local:'.length) : '';
  return `${dir || '<备份目录>'}/${snapshot?.id}.dump`;
}

/**
 * 生成该快照的恢复命令。连接参数刻意留占位符——前端不持有数据库连接信息，
 * 也不该把它复制一份到这里，运维照着 HELIX_DB_URL 填即可。
 */
function restoreCommands(snapshot) {
  return `# 1) 停应用：恢复期间必须没有写入
systemctl stop helix-api          # 或 docker compose stop helix-api

# 2) 先给现状留一份可回滚的备份
TS=$(date -u +%Y%m%d%H%M%S)
pg_dump -h <DB_HOST> -p <DB_PORT> -U <DB_USER> -Fc -f "<备份目录>/pre_restore_$TS.dump" <DB_NAME>

# 3) 删旧库、建空库
psql -h <DB_HOST> -p <DB_PORT> -U <DB_USER> -d postgres -c 'DROP DATABASE IF EXISTS <DB_NAME>;'
psql -h <DB_HOST> -p <DB_PORT> -U <DB_USER> -d postgres -c 'CREATE DATABASE <DB_NAME>;'

# 4) 恢复该快照
pg_restore -h <DB_HOST> -p <DB_PORT> -U <DB_USER> -d <DB_NAME> -j 4 "${dumpPathFor(snapshot)}"

# 5) 起应用（启动时自动补跑 Flyway 迁移），再抽查关键表
psql -h <DB_HOST> -p <DB_PORT> -U <DB_USER> -d <DB_NAME> -tAc "SELECT count(*) FROM strategies;"`;
}

function StatusTag({ value }) {
  return value ? <Tag color={statusColor(value)}>{value}</Tag> : <Text type="secondary">--</Text>;
}

// 三个手动动作：都是低风险运维操作，恢复生产库不在此列。
const OPERATIONS = [
  { key: 'backup', label: '立即备份', icon: <CloudDownloadOutlined />, run: () => typedAdminClient.runBackup() },
  { key: 'storage', label: '存储巡检', icon: <HddOutlined />, run: () => typedAdminClient.runBackupStorageCheck() },
  { key: 'drill', label: '恢复演练', icon: <ExperimentOutlined />, run: () => typedAdminClient.runBackupRecoveryDrill() }
];

// 备份策略的可编辑字段。ownerContact 允许留空，所以不标 required。
const BACKUP_POLICY_FIELDS = [
  { name: 'rpoMinutes', label: 'RPO 目标', suffix: '分钟', required: true, help: '允许丢失的最大数据时长；最近成功备份超过它就会变红。' },
  { name: 'rtoMinutes', label: 'RTO 目标', suffix: '分钟', required: true, help: '恢复最多允许花多久；恢复演练的实测 RTO 对的是它。' },
  { name: 'retentionDays', label: '备份保留期', suffix: '天', required: true, help: '超过这个天数的备份文件会被自动清理。' },
  { name: 'ownerTeam', label: '负责人团队', type: 'text', max: 120, required: true },
  { name: 'ownerContact', label: '联系方式', type: 'text', max: 240, placeholder: '邮箱 / 群 / 电话均可' }
];

// 模块级常量：PolicyEditor 内部把 load 放进了 useCallback 依赖，必须是稳定引用，
// 否则每次渲染都会重新拉取策略，形成死循环。
const loadBackupPolicy = () => typedAdminClient.getBackupPolicy();
const saveBackupPolicy = (values) => typedAdminClient.saveBackupPolicy(values);
const applyBackupPolicyVersion = (versionId, reason) => typedAdminClient.applyBackupPolicyVersion(versionId, reason);

export default function AdminBackup() {
  const [state, setState] = useState({ loading: true, data: null, error: null });
  const [runningKey, setRunningKey] = useState(null);
  const [guideSnapshot, setGuideSnapshot] = useState(null);
  const permissions = useMemo(readPermissions, []);
  const canOperate = permissions.has('ADMIN_BACKUP_OPERATE');
  const canManagePolicy = permissions.has('ADMIN_BACKUP_POLICY_MANAGE');

  const load = useCallback(async () => {
    setState(previous => ({ ...previous, loading: true, error: null }));
    try {
      setState({ loading: false, data: await typedAdminClient.getBackupOverview(), error: null });
    } catch (error) {
      setState({ loading: false, data: null, error });
    }
  }, []);

  useEffect(() => { load(); }, [load]);

  const runOperation = async (operation) => {
    setRunningKey(operation.key);
    try {
      const result = await operation.run();
      if (result?.status === 'SUCCEEDED') {
        message.success(`${operation.label}完成：${result.message}`);
      } else {
        message.error(`${operation.label}失败：${result.message}`);
      }
      await load();
    } catch (error) {
      // 409 = 后端已有操作在执行（全局互斥），这不是失败，提示稍后再试即可。
      if (error?.response?.status === 409) {
        message.warning(error.message || '已有备份操作正在执行，请稍后再试');
      } else {
        message.error(error?.message || `${operation.label}失败`);
      }
    } finally {
      setRunningKey(null);
    }
  };

  const copyCommands = async () => {
    const text = restoreCommands(guideSnapshot);
    try {
      await navigator.clipboard.writeText(text);
      message.success('恢复命令已复制');
    } catch {
      message.error('复制失败，请手动选中命令块复制');
    }
  };

  if (state.loading && !state.data) return <div aria-live="polite">正在加载备份状态</div>;
  if (state.error?.response?.status === 403) {
    return <Alert type="error" showIcon message="没有备份状态权限" description="请联系系统管理员开通 ADMIN_BACKUP_READ 权限。" action={<Button onClick={load}>重试</Button>} />;
  }
  if (state.error && !state.data) {
    return <Alert type="error" showIcon message="备份状态暂时不可用" description="备份投影服务未返回数据，请稍后重试。" action={<Button onClick={load}>重试</Button>} />;
  }
  if (!state.data) return <Empty description="暂无备份状态" />;

  const { policy, latestBackup, recentBackups = [], storage, latestRecoveryDrill, alerts = [] } = state.data;
  const columns = [
    { title: '备份 ID', dataIndex: 'id', key: 'id' },
    { title: '完成时间', dataIndex: 'completedAt', key: 'completedAt', render: formatDate },
    { title: '状态', dataIndex: 'status', key: 'status', render: value => <StatusTag value={value} /> },
    { title: '校验', dataIndex: 'checksumStatus', key: 'checksumStatus', render: value => <StatusTag value={value} /> },
    { title: '大小', dataIndex: 'sizeBytes', key: 'sizeBytes', render: formatBytes },
    { title: '存储', dataIndex: 'storage', key: 'storage' },
    { title: '操作', key: 'actions', render: (_, item) => <Button onClick={() => setGuideSnapshot(item)}>恢复指引</Button> }
  ];
  const alertColumns = [
    { title: '级别', dataIndex: 'severity', key: 'severity', render: value => <StatusTag value={value} /> },
    { title: '告警', dataIndex: 'title', key: 'title' },
    { title: '说明', dataIndex: 'description', key: 'description' },
    { title: '建议', dataIndex: 'recommendedAction', key: 'recommendedAction' }
  ];

  // 健康度派生：最近一次成功备份是否超 RPO、校验/存储/演练是否异常、当前告警数。
  const latestSuccess = recentBackups.find(item => item.status === 'SUCCEEDED')
    || (latestBackup && latestBackup.status === 'SUCCEEDED' ? latestBackup : null);
  const successAgeMinutes = minutesSince(latestSuccess?.completedAt);
  const rpoBreached = successAgeMinutes === null || (policy?.rpoMinutes ?? 0) < successAgeMinutes;
  const drillAgeDays = latestRecoveryDrill?.completedAt
    ? Math.max(0, Math.round((Date.now() - new Date(latestRecoveryDrill.completedAt).getTime()) / 86400000)) : null;
  const checksumTone = latestSuccess?.checksumStatus === 'VERIFIED' ? 'ok' : (latestSuccess?.checksumStatus === 'FAILED' ? 'bad' : 'warn');
  const storageTone = storage?.status === 'HEALTHY' ? 'ok' : (storage?.status === 'FAILED' ? 'bad' : 'warn');
  const drillTone = latestRecoveryDrill?.status === 'PASSED' ? 'ok' : (latestRecoveryDrill?.status === 'FAILED' ? 'bad' : 'warn');
  const emptyHint = canOperate
    ? '暂无记录，点上方「立即备份」生成第一条'
    : '暂无记录（自动备份未开启，且当前账号没有手动执行权限）';

  return (
    <Space direction="vertical" size="large" className="admin-backup-page" style={{ width: '100%' }}>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
        <div>
          <Title level={3} style={{ margin: 0 }}>数据备份与恢复</Title>
          <Text type="secondary">手动触发备份与巡检；恢复生产库需按指引停应用后人工执行</Text>
        </div>
        <Button icon={<ReloadOutlined />} onClick={load} loading={state.loading}>刷新</Button>
      </div>

      {canOperate ? (
        <Card title="手动操作" size="small">
          <Space direction="vertical" size="small" style={{ width: '100%' }}>
            <Space wrap>
              {OPERATIONS.map(operation => (
                <Button
                  key={operation.key}
                  icon={operation.icon}
                  loading={runningKey === operation.key}
                  disabled={runningKey !== null && runningKey !== operation.key}
                  onClick={() => runOperation(operation)}
                >
                  {operation.label}
                </Button>
              ))}
            </Space>
            <Text type="secondary">同步执行，可能需要数十秒；同一时刻只允许一个操作在执行。恢复演练只动临时库 helix_restore_verify，不触碰生产库。</Text>
          </Space>
        </Card>
      ) : (
        <Alert
          type="info" showIcon message="当前账号只有查看权限"
          description="手动执行备份、巡检、演练需要 ADMIN_BACKUP_OPERATE 权限；恢复生产库请按「恢复指引」人工执行。"
        />
      )}

      <Card title="备份健康度">
        <Row gutter={[16, 16]}>
          <Col xs={12} md={8} lg={4}>
            {/* 标题保持单行：写全「（RPO 60 分钟）」会换行，把这一格的值挤到比其他格低一行。 */}
            <Statistic
              title={<Tooltip title={`RPO 目标 ${policy?.rpoMinutes ?? '--'} 分钟，超过就会变红`}><span>最近成功备份</span></Tooltip>}
              value={successAgeMinutes === null ? '无成功备份' : `${successAgeMinutes} 分钟前`}
              valueStyle={{ color: TONE_COLOR[rpoBreached ? 'bad' : 'ok'] }}
            />
          </Col>
          <Col xs={12} md={8} lg={4}><Statistic title="最近校验" value={latestSuccess?.checksumStatus || '--'} valueStyle={{ color: TONE_COLOR[checksumTone] }} /></Col>
          <Col xs={12} md={8} lg={4}><Statistic title="存储状态" value={storage?.status || '--'} valueStyle={{ color: TONE_COLOR[storageTone] }} /></Col>
          <Col xs={12} md={8} lg={4}>
            {/* 年龄放标题里而不是 suffix：这一格只有 1/6 宽，suffix 会折到第二行把整行拉歪。 */}
            <Statistic
              title={`恢复演练${drillAgeDays === null ? '' : `（${drillAgeDays} 天前）`}`}
              value={latestRecoveryDrill?.status || '--'}
              valueStyle={{ color: TONE_COLOR[drillTone] }}
            />
          </Col>
          <Col xs={12} md={8} lg={4}>
            <Statistic title="当前告警" value={alerts.length} valueStyle={{ color: alerts.length ? TONE_COLOR.bad : TONE_COLOR.ok }} />
          </Col>
        </Row>
      </Card>

      {/* RPO/RTO/保留期不再单独铺三张只读卡——它们已经是下面「备份策略」里的可编辑字段。 */}
      <PolicyEditor
        title="备份策略"
        hint="这几项会真的影响系统行为：保留期驱动备份文件清理，RPO/RTO 是告警与演练的比对基准。"
        fields={BACKUP_POLICY_FIELDS}
        load={loadBackupPolicy}
        save={saveBackupPolicy}
        applyVersion={applyBackupPolicyVersion}
        canManage={canManagePolicy}
        onSaved={load}
      />

      <Card title="最近备份" extra={<DatabaseOutlined />}>
        {latestBackup ? (
          <Descriptions column={{ xs: 1, sm: 2, md: 3 }} bordered size="small">
            <Descriptions.Item label="备份 ID">{latestBackup.id}</Descriptions.Item>
            <Descriptions.Item label="完成时间">{formatDate(latestBackup.completedAt)}</Descriptions.Item>
            <Descriptions.Item label="状态"><StatusTag value={latestBackup.status} /></Descriptions.Item>
            <Descriptions.Item label="校验"><StatusTag value={latestBackup.checksumStatus} /></Descriptions.Item>
            <Descriptions.Item label="大小">{formatBytes(latestBackup.sizeBytes)}</Descriptions.Item>
            <Descriptions.Item label="存储">{latestBackup.storage || '--'}</Descriptions.Item>
          </Descriptions>
        ) : <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={emptyHint} />}
      </Card>

      <Card title="备份历史">
        <Table rowKey="id" size="small" pagination={{ pageSize: 8 }} dataSource={recentBackups} columns={columns} locale={{ emptyText: emptyHint }} />
      </Card>

      {/* align="stretch" + 卡片 height:100%：两张卡内容行数不同（恢复演练多一条"说明"），
          否则各自按内容撑高，底边会错开。 */}
      <Row gutter={[16, 16]} align="stretch">
        <Col xs={24} md={12}>
          <Card title="存储检查" style={{ height: '100%' }}>
            {storage ? <Descriptions column={1} size="small">
              <Descriptions.Item label="状态"><StatusTag value={storage.status} /></Descriptions.Item>
              <Descriptions.Item label="检查时间">{formatDate(storage.lastCheckedAt)}</Descriptions.Item>
              <Descriptions.Item label="已用空间">{formatBytes(storage.usedBytes)}</Descriptions.Item>
              <Descriptions.Item label="可用空间">{formatBytes(storage.availableBytes)}</Descriptions.Item>
              {storage.message && <Descriptions.Item label="说明">{storage.message}</Descriptions.Item>}
            </Descriptions> : <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无存储检查记录" />}
          </Card>
        </Col>
        <Col xs={24} md={12}>
          <Card title="最近恢复演练" style={{ height: '100%' }}>
            {latestRecoveryDrill ? <Descriptions column={1} size="small">
              <Descriptions.Item label="演练 ID">{latestRecoveryDrill.id}</Descriptions.Item>
              <Descriptions.Item label="完成时间">{formatDate(latestRecoveryDrill.completedAt)}</Descriptions.Item>
              <Descriptions.Item label="状态"><StatusTag value={latestRecoveryDrill.status} /></Descriptions.Item>
              <Descriptions.Item label="实际 RTO">{latestRecoveryDrill.rtoMinutes ?? '--'} 分钟</Descriptions.Item>
              {latestRecoveryDrill.message && <Descriptions.Item label="说明">{latestRecoveryDrill.message}</Descriptions.Item>}
            </Descriptions> : <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无恢复演练记录" />}
          </Card>
        </Col>
      </Row>

      <Card title="备份告警"><Table rowKey="code" size="small" pagination={false} dataSource={alerts} columns={alertColumns} locale={{ emptyText: '当前没有备份告警' }} /></Card>

      <Drawer
        title={guideSnapshot ? `恢复指引：${guideSnapshot.id}` : '恢复指引'}
        width={720} open={Boolean(guideSnapshot)} onClose={() => setGuideSnapshot(null)}
        extra={<Button onClick={copyCommands}>复制命令</Button>}
      >
        {guideSnapshot && <Space direction="vertical" size="middle" style={{ width: '100%' }}>
          <Alert
            type="warning" showIcon message="恢复是破坏性操作"
            description="会先删掉现有数据库再重建，且恢复期间必须停掉应用，否则恢复出的数据与内存态不一致。执行前务必先按第 2 步给现状留一份备份。"
          />
          <Descriptions column={1} size="small" bordered>
            <Descriptions.Item label="快照 ID">{guideSnapshot.id}</Descriptions.Item>
            <Descriptions.Item label="完成时间">{formatDate(guideSnapshot.completedAt)}</Descriptions.Item>
            <Descriptions.Item label="状态"><StatusTag value={guideSnapshot.status} /></Descriptions.Item>
            <Descriptions.Item label="校验"><StatusTag value={guideSnapshot.checksumStatus} /></Descriptions.Item>
            <Descriptions.Item label="dump 文件">{dumpPathFor(guideSnapshot)}</Descriptions.Item>
          </Descriptions>
          <div>
            <Paragraph type="secondary" style={{ marginBottom: 8 }}>
              连接参数（DB_HOST / DB_PORT / DB_USER / DB_NAME）与后端 <Text code>HELIX_DB_URL</Text> 一致，密码由 <Text code>PGPASSWORD</Text> 或 <Text code>~/.pgpass</Text> 提供。
            </Paragraph>
            <pre className="admin-backup-commands">{restoreCommands(guideSnapshot)}</pre>
          </div>
          <Text type="secondary">完整手册见仓库 <Text code>docs/Helix-设计文档.html</Text>（「数据库恢复手册」一节）。</Text>
        </Space>}
      </Drawer>
    </Space>
  );
}
