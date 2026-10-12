import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Alert, Button, Progress, Skeleton, Space, Switch, Tag, Typography } from 'antd';
import { ReloadOutlined } from '@ant-design/icons';
import ReactECharts from 'echarts-for-react';
import { typedAdminClient } from '../services/typedHelixApi';
import useThemePreference from '../theme/useThemePreference';
import './AdminSystemMonitor.css';

const { Title, Text } = Typography;

const REFRESH_MS = 5000;

const MUTED = { opacity: 0.45 };
const MONO = { fontFamily: 'ui-monospace, SFMono-Regular, Menlo, monospace' };

function formatBytes(value) {
  if (value === null || value === undefined || value < 0) return '未知';
  const units = ['B', 'KB', 'MB', 'GB', 'TB'];
  let size = value;
  let unit = 0;
  while (size >= 1024 && unit < units.length - 1) {
    size /= 1024;
    unit += 1;
  }
  return `${size >= 100 || unit === 0 ? Math.round(size) : size.toFixed(1)} ${units[unit]}`;
}

/** 连接池计数（Micrometer 给的是 double）：null 表示该状态尚未被记录。 */
function formatGauge(value) {
  if (value === null || value === undefined) return '未知';
  return String(Math.round(value * 10) / 10);
}

/** 比率（0~1）转百分比；-1 视为未知。 */
function formatRatio(value) {
  if (value === null || value === undefined || value < 0) return '未知';
  return `${(value * 100).toFixed(1)}%`;
}

function formatUptime(seconds) {
  if (!Number.isFinite(seconds) || seconds < 0) return '未知';
  const days = Math.floor(seconds / 86400);
  const hours = Math.floor((seconds % 86400) / 3600);
  const minutes = Math.floor((seconds % 3600) / 60);
  if (days > 0) return `${days} 天 ${hours} 小时`;
  if (hours > 0) return `${hours} 小时 ${minutes} 分`;
  return `${minutes} 分`;
}

function formatDateTime(value) {
  if (!value) return '--';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return '--';
  const pad = (part) => String(part).padStart(2, '0');
  return `${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`;
}

/** 进度条状态：超 85% 标红、超 70% 走动态色。 */
function barStatus(ratio) {
  if (ratio >= 0.85) return 'exception';
  if (ratio >= 0.7) return 'active';
  return 'normal';
}

const SERVICE_COLORS = { UP: 'success', DOWN: 'error', DEGRADED: 'warning', UNKNOWN: 'default' };

function Metric({ label, value, hint, ratio }) {
  return (
    <div style={{ minWidth: 0 }}>
      <div style={{ color: 'inherit', opacity: 0.65, fontSize: 12 }}>{label}</div>
      <div style={{ fontSize: 18, fontWeight: 600, fontVariantNumeric: 'tabular-nums' }}>{value}</div>
      {Number.isFinite(ratio) ? <Progress percent={Math.round(ratio * 100)} size="small" status={barStatus(ratio)} showInfo={false} /> : null}
      {hint ? <div style={{ opacity: 0.65, fontSize: 12 }}>{hint}</div> : null}
    </div>
  );
}

function Panel({ title, hint, children, span }) {
  return (
    <section className={`sys-panel${span ? ' sys-span' : ''}`}>
      <header className="sys-panel-head">
        <h3>{title}</h3>
        {hint ? <span className="sys-panel-hint">{hint}</span> : null}
      </header>
      {children}
    </section>
  );
}

export default function AdminSystemMonitor() {
  const { theme } = useThemePreference();
  const dark = theme === 'dark';
  const [state, setState] = useState({ loading: true, metrics: null, overview: null, metricsError: null, overviewError: null });
  const [autoRefresh, setAutoRefresh] = useState(true);
  const [updatedAt, setUpdatedAt] = useState(null);
  const [heapSeries, setHeapSeries] = useState([]);
  const requestId = useRef(0);

  const load = useCallback(async () => {
    const current = requestId.current + 1;
    requestId.current = current;
    // 两个数据源分开取：任一失败仍能展示另一半，不再像旧版那样静默吞掉错误
    const [metricsResult, overviewResult] = await Promise.allSettled([
      typedAdminClient.getSystemMetrics(),
      typedAdminClient.getOverview()
    ]);
    if (current !== requestId.current) return;
    setState((previous) => ({
      loading: false,
      metrics: metricsResult.status === 'fulfilled' ? metricsResult.value : previous.metrics,
      overview: overviewResult.status === 'fulfilled' ? overviewResult.value : previous.overview,
      metricsError: metricsResult.status === 'rejected' ? metricsResult.reason : null,
      overviewError: overviewResult.status === 'rejected' ? overviewResult.reason : null
    }));
    setUpdatedAt(new Date());
    if (metricsResult.status === 'fulfilled' && metricsResult.value?.jvm) {
      const used = metricsResult.value.jvm.heapUsedBytes || 0;
      setHeapSeries((previous) => [...previous.slice(-59), used]);
    }
  }, []);

  useEffect(() => { load(); }, [load]);

  useEffect(() => {
    if (!autoRefresh) return undefined;
    const timer = setInterval(load, REFRESH_MS);
    return () => clearInterval(timer);
  }, [autoRefresh, load]);

  const metrics = state.metrics;
  const overview = state.overview;

  // 异常优先：只把「需要处理」的挑到最上面；UNKNOWN 属于已知的未接入状态，不在这里反复报警
  const issues = useMemo(() => {
    const list = [];
    if (metrics) {
      const { jvm, os, disks } = metrics;
      if (jvm.heapMaxBytes > 0) {
        const ratio = jvm.heapUsedBytes / jvm.heapMaxBytes;
        if (ratio >= 0.85) list.push({ level: 'critical', text: `堆内存已用 ${formatRatio(ratio)}，接近上限` });
      }
      if (os.systemCpuLoad >= 0 && os.systemCpuLoad >= 0.85) {
        list.push({ level: 'warning', text: `整机 CPU ${formatRatio(os.systemCpuLoad)}` });
      }
      (disks || []).forEach((disk) => {
        if (disk.totalBytes > 0) {
          const ratio = 1 - disk.usableBytes / disk.totalBytes;
          if (ratio >= 0.85) list.push({ level: 'critical', text: `磁盘 ${disk.path} 已用 ${formatRatio(ratio)}` });
        }
      });
    }
    if (overview) {
      if (overview.outbox?.failed > 0) list.push({ level: 'critical', text: `Outbox 有 ${overview.outbox.failed} 条事件发布失败` });
      (overview.services || []).forEach((service) => {
        if (service.status !== 'UP' && service.status !== 'UNKNOWN') {
          list.push({ level: 'critical', text: `${service.name} 状态 ${service.status}` });
        }
      });
    }
    // 连接池等待线程是实时值，最能反映数据库压力；超时/5xx 是累计值，不在这里报警（没有速率无法判断是不是刚刚发生的）
    if (metrics?.database?.pendingThreads > 0) {
      list.push({ level: 'warning', text: `连接池有 ${formatGauge(metrics.database.pendingThreads)} 个线程在等待连接` });
    }
    return list;
  }, [metrics, overview]);

  const heapOption = useMemo(() => {
    const axis = dark ? '#9AACAE' : '#5C6B7A';
    const split = dark ? '#1F2C31' : '#E7ECF1';
    const line = dark ? '#69b1ff' : '#1677ff';
    return {
      animationDuration: 300,
      grid: { left: 4, right: 8, top: 12, bottom: 2, containLabel: true },
      tooltip: { trigger: 'axis', valueFormatter: (value) => formatBytes(value) },
      xAxis: { type: 'category', show: false, data: heapSeries.map((_, index) => index) },
      yAxis: {
        type: 'value',
        axisLabel: { color: axis, fontSize: 11, formatter: (value) => formatBytes(value) },
        splitLine: { lineStyle: { color: split, type: 'dashed' } }
      },
      series: [{
        type: 'line',
        smooth: 0.2,
        showSymbol: false,
        lineStyle: { width: 2, color: line },
        itemStyle: { color: line },
        areaStyle: { color: dark ? 'rgba(105,177,255,0.18)' : 'rgba(22,119,255,0.12)' },
        data: heapSeries
      }]
    };
  }, [heapSeries, dark]);

  const heapRatio = metrics && metrics.jvm.heapMaxBytes > 0 ? metrics.jvm.heapUsedBytes / metrics.jvm.heapMaxBytes : null;
  const disk = metrics?.disks?.[0] || null;
  const diskUsedRatio = disk && disk.totalBytes > 0 ? 1 - disk.usableBytes / disk.totalBytes : null;

  return (
    <div className="system-monitor">
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 16, marginBottom: 16 }}>
        <div>
          <Title level={3} style={{ margin: 0 }}>系统监控</Title>
          <Text type="secondary">
            只读 JVM / 宿主机 / 依赖服务快照
            {updatedAt ? ` · 更新于 ${formatDateTime(updatedAt)}` : ''}
          </Text>
        </div>
        <Space>
          <Text type="secondary">自动刷新</Text>
          <Switch checked={autoRefresh} onChange={setAutoRefresh} size="small" />
          <Button icon={<ReloadOutlined />} onClick={load} loading={state.loading}>刷新</Button>
        </Space>
      </div>

      {state.metricsError && (
        <Alert
          type="error"
          showIcon
          style={{ marginBottom: 16 }}
          message="系统指标不可用"
          description="JVM / 宿主机指标未返回，可能是接口未部署或权限不足。"
        />
      )}

      {issues.length > 0 && (
        <Alert
          type="error"
          showIcon
          style={{ marginBottom: 16 }}
          message={`${issues.length} 项需要关注`}
          description={<ul style={{ margin: 0, paddingInlineStart: 20 }}>{issues.map((issue) => <li key={issue.text}>{issue.text}</li>)}</ul>}
        />
      )}

      <div className="sys-board">
        <Panel title="JVM 进程" hint={metrics?.jvm?.jvmName}>
          {state.loading && !metrics ? <Skeleton active title={false} paragraph={{ rows: 4 }} /> : !metrics ? (
            <div className="sys-empty">指标暂不可用</div>
          ) : (
            <>
              <div className="sys-grid-2">
                <Metric
                  label="堆内存"
                  value={`${formatBytes(metrics.jvm.heapUsedBytes)} / ${metrics.jvm.heapMaxBytes > 0 ? formatBytes(metrics.jvm.heapMaxBytes) : '无上限'}`}
                  hint={`已提交 ${formatBytes(metrics.jvm.heapCommittedBytes)}`}
                  ratio={heapRatio}
                />
                <Metric label="非堆内存" value={formatBytes(metrics.jvm.nonHeapUsedBytes)} />
                <Metric label="线程" value={`${metrics.jvm.threadCount} / 峰值 ${metrics.jvm.peakThreadCount}`} />
                <Metric label="运行时长" value={formatUptime(metrics.jvm.uptimeSeconds)} hint={`Java ${metrics.jvm.javaVersion}`} />
              </div>
              <div className="sys-subhead">垃圾收集器</div>
              {(metrics.jvm.garbageCollectors || []).length === 0 ? <div className="sys-empty">无数据</div> : (
                <ul className="sys-list">
                  {metrics.jvm.garbageCollectors.map((collector) => (
                    <li key={collector.name}>
                      <span style={MUTED} title={collector.name}>{collector.name}</span>
                      <span style={{ ...MONO, fontVariantNumeric: 'tabular-nums' }}>{collector.collectionCount} 次 · {collector.collectionTimeMs} ms</span>
                    </li>
                  ))}
                </ul>
              )}
            </>
          )}
        </Panel>

        <Panel title="宿主机" hint={metrics?.os ? `${metrics.os.name} ${metrics.os.version}` : null}>
          {state.loading && !metrics ? <Skeleton active title={false} paragraph={{ rows: 4 }} /> : !metrics ? (
            <div className="sys-empty">指标暂不可用</div>
          ) : (
            <div className="sys-grid-2">
              <Metric
                label="整机 CPU"
                value={formatRatio(metrics.os.systemCpuLoad)}
                hint={`${metrics.os.availableProcessors} 核`}
                ratio={metrics.os.systemCpuLoad >= 0 ? metrics.os.systemCpuLoad : undefined}
              />
              <Metric
                label="本进程 CPU"
                value={formatRatio(metrics.os.processCpuLoad)}
                ratio={metrics.os.processCpuLoad >= 0 ? metrics.os.processCpuLoad : undefined}
              />
              <Metric
                label="平均负载"
                value={metrics.os.loadAverage >= 0 ? metrics.os.loadAverage.toFixed(2) : '未知'}
                hint="1 分钟"
              />
              <Metric
                label="物理内存"
                value={metrics.os.physicalTotalBytes > 0
                  ? `${formatBytes(metrics.os.physicalTotalBytes - metrics.os.physicalFreeBytes)} / ${formatBytes(metrics.os.physicalTotalBytes)}`
                  : '未知'}
                ratio={metrics.os.physicalTotalBytes > 0 ? 1 - metrics.os.physicalFreeBytes / metrics.os.physicalTotalBytes : undefined}
              />
              {disk ? (
                <Metric
                  label={`磁盘 ${disk.path}`}
                  value={`${formatBytes(disk.totalBytes - disk.usableBytes)} / ${formatBytes(disk.totalBytes)}`}
                  ratio={diskUsedRatio}
                />
              ) : <Metric label="磁盘" value="未知" />}
            </div>
          )}
        </Panel>

        <Panel title="依赖服务" span hint={overview ? `${(overview.services || []).length} 个` : null}>
          {state.loading && !overview ? <Skeleton active title={false} paragraph={{ rows: 2 }} /> : state.overviewError && !overview ? (
            <div className="sys-empty">运营总览暂不可用</div>
          ) : (
            <ul className="sys-services">
              {(overview?.services || []).map((service) => (
                <li key={service.name}>
                  <span className="sys-service-name">{service.name}</span>
                  <Tag color={SERVICE_COLORS[service.status] || 'default'}>{service.status}</Tag>
                  {service.queuedTasks != null ? <span style={MUTED}>排队 {service.queuedTasks} · 运行 {service.runningTasks ?? 0}</span> : null}
                  {service.reason ? <span style={MUTED}>{service.reason}</span> : null}
                </li>
              ))}
              {(overview?.services || []).length === 0 ? <li><span style={MUTED}>无服务数据</span></li> : null}
            </ul>
          )}
        </Panel>

        <Panel title="队列与积压">
          {state.loading && !overview ? <Skeleton active title={false} paragraph={{ rows: 3 }} /> : state.overviewError && !overview ? (
            <div className="sys-empty">运营总览暂不可用</div>
          ) : (
            <div className="sys-grid-2">
              <Metric label="排队回测" value={overview?.runs?.queueWaiting ?? '--'} />
              <Metric label="近 24h 失败" value={overview?.runs?.failedLast24h ?? '--'} hint={`超时 ${overview?.runs?.timedOutLast24h ?? '--'}`} />
              <Metric label="Outbox 待发布" value={overview?.outbox?.pending ?? '--'} hint={overview?.outbox?.oldestPendingAt ? `最老 ${formatDateTime(overview.outbox.oldestPendingAt)}` : null} />
              <Metric label="Outbox 失败" value={overview?.outbox?.failed ?? '--'} />
              <Metric label="未对账结算" value={overview?.settlement?.unreconciledRuns ?? '--'} hint={`冻结积分 ${overview?.settlement?.heldPoints ?? '--'}`} />
            </div>
          )}
        </Panel>

        <Panel title="数据库连接池" hint={metrics?.database?.poolName}>
          {state.loading && !metrics ? <Skeleton active title={false} paragraph={{ rows: 2 }} /> : !metrics ? (
            <div className="sys-empty">指标暂不可用</div>
          ) : !metrics.database ? (
            <div className="sys-empty">未接入连接池</div>
          ) : (
            <div className="sys-grid-2">
              <Metric
                label="活跃连接"
                value={formatGauge(metrics.database.activeConnections)}
                hint={metrics.database.maxConnections != null ? `上限 ${formatGauge(metrics.database.maxConnections)}` : null}
              />
              <Metric label="空闲连接" value={formatGauge(metrics.database.idleConnections)} />
              <Metric label="等待线程" value={formatGauge(metrics.database.pendingThreads)} hint="取不到连接而阻塞的线程" />
              <Metric label="累计超时" value={metrics.database.timeouts} hint="进程启动以来" />
            </div>
          )}
        </Panel>

        <Panel title="HTTP 接口" hint="进程启动以来累计">
          {state.loading && !metrics ? <Skeleton active title={false} paragraph={{ rows: 2 }} /> : !metrics ? (
            <div className="sys-empty">指标暂不可用</div>
          ) : (
            <>
              <div className="sys-grid-2">
                <Metric label="累计请求" value={metrics.http.totalRequests} />
                <Metric label="平均耗时" value={`${metrics.http.averageMs.toFixed(1)} ms`} hint={`最慢 ${Math.round(metrics.http.maxMs)} ms`} />
                <Metric label="4xx 响应" value={metrics.http.clientErrors} />
                <Metric label="5xx 响应" value={metrics.http.serverErrors} />
              </div>
              {(metrics.http.slowest || []).length > 0 ? (
                <>
                  <div className="sys-subhead">最慢端点（按最大耗时）</div>
                  <ul className="sys-list">
                    {metrics.http.slowest.map((endpoint) => (
                      <li key={`${endpoint.method} ${endpoint.uri}`}>
                        <span title={`${endpoint.method} ${endpoint.uri}`}><code>{endpoint.method}</code> {endpoint.uri}</span>
                        <span style={{ ...MONO, fontVariantNumeric: 'tabular-nums' }}>
                          {endpoint.count} 次 · 均 {Math.round(endpoint.averageMs)} · 峰 {Math.round(endpoint.maxMs)} ms
                        </span>
                      </li>
                    ))}
                  </ul>
                </>
              ) : null}
            </>
          )}
        </Panel>

        <Panel title="堆内存趋势" hint="本次打开以来 · 每 5 秒采样">
          {heapSeries.length > 1 ? (
            <ReactECharts option={heapOption} style={{ height: 180, width: '100%' }} opts={{ renderer: 'canvas' }} />
          ) : (
            <div className="sys-empty">采样中，约 10 秒后出现曲线</div>
          )}
        </Panel>
      </div>
    </div>
  );
}
