import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { Alert, Button, Empty, Segmented, Skeleton, Space, Typography } from 'antd';
import { ReloadOutlined } from '@ant-design/icons';
import ReactECharts from 'echarts-for-react';
import { typedAdminClient } from '../services/typedHelixApi';
import useThemePreference from '../theme/useThemePreference';
import './AdminAnalytics.css';

const { Title, Text } = Typography;

const WINDOWS = [
  { label: '近 7 天', value: 7 },
  { label: '近 30 天', value: 30 },
  { label: '近 90 天', value: 90 },
  { label: '近 365 天', value: 365 }
];

// 后端返回功能键，中文名在这里映射，避免后端混入展示文案
const FEATURE_LABELS = { backtest: '回测', factor_research: '因子研究', simulator: '模拟盘' };

/** 浅色/深色两套坐标轴配色，跟随主题，避免深色模式下白底白字。 */
function palette(dark) {
  return {
    axis: dark ? '#9AACAE' : '#5C6B7A',
    split: dark ? '#1F2C31' : '#E7ECF1',
    ink: dark ? '#EDF5F3' : '#1A2332',
    success: dark ? '#3FB27F' : '#1F7A4D',
    failed: dark ? '#E86B63' : '#C7362F',
    timedOut: dark ? '#E0A458' : '#B7791F',
    total: dark ? '#69b1ff' : '#1677ff',
    newUsers: dark ? '#69b1ff' : '#1677ff',
    activeUsers: dark ? '#B39DDB' : '#7C4DFF',
    average: dark ? '#69b1ff' : '#1677ff',
    p95: dark ? '#E86B63' : '#C7362F',
    queue: dark ? '#E0A458' : '#B7791F'
  };
}

const integer = (value) => Number(value || 0).toLocaleString('zh-CN');

/** 耗时统一成「X ms / X.X s」，别把原始浮点直接吐给用户。 */
function formatMs(value) {
  if (value === null || value === undefined || Number.isNaN(value)) return '--';
  if (value >= 1000) return `${(value / 1000).toFixed(2)} s`;
  return `${Math.round(value)} ms`;
}

/** 日期轴标签：ISO 日期取 MM-DD。 */
function formatDay(iso) {
  if (!iso) return '';
  const parts = String(iso).split('-');
  return parts.length === 3 ? `${parts[1]}-${parts[2]}` : String(iso);
}

function Kpi({ label, value, hint }) {
  return (
    <div className="ana-kpi">
      <div className="ana-kpi-label">{label}</div>
      <div className="ana-kpi-value">{value}</div>
      {hint ? <div className="ana-kpi-hint">{hint}</div> : null}
    </div>
  );
}

function Panel({ title, hint, children, span }) {
  return (
    <section className={`ana-panel${span ? ' ana-span' : ''}`}>
      <header className="ana-panel-head">
        <h3>{title}</h3>
        {hint ? <span className="ana-panel-hint">{hint}</span> : null}
      </header>
      {children}
    </section>
  );
}

function ChartOrEmpty({ hasData, emptyText, option }) {
  if (!hasData) return <div className="ana-empty">{emptyText}</div>;
  return <ReactECharts option={option} style={{ height: 260, width: '100%' }} opts={{ renderer: 'canvas' }} notMerge />;
}

export default function AdminAnalytics() {
  const { theme } = useThemePreference();
  const dark = theme === 'dark';
  const colors = useMemo(() => palette(dark), [dark]);

  const [days, setDays] = useState(30);
  const [state, setState] = useState({ loading: true, data: null, error: null });

  const load = useCallback(async (windowDays) => {
    setState((previous) => ({ ...previous, loading: true, error: null }));
    try {
      const data = await typedAdminClient.getAdminAnalytics(windowDays);
      setState({ loading: false, data, error: null });
    } catch (error) {
      setState({ loading: false, data: null, error });
    }
  }, []);

  useEffect(() => { load(days); }, [days, load]);

  const axisBase = useMemo(() => ({
    axisLabel: { color: colors.axis, fontSize: 11 },
    axisLine: { lineStyle: { color: colors.split } },
    splitLine: { lineStyle: { color: colors.split, type: 'dashed' } }
  }), [colors]);

  const days0 = useMemo(
    () => state.data?.runs?.daily?.map((item) => formatDay(item.date)) || [],
    [state.data]
  );

  // A1 · 回测提交与结果：成功/失败/超时叠成面积，提交总量单独一条线（高出部分=仍在途）
  const runsOption = useMemo(() => ({
    animationDuration: 300,
    color: [colors.success, colors.failed, colors.timedOut, colors.total],
    grid: { left: 4, right: 12, top: 30, bottom: 4, containLabel: true },
    tooltip: { trigger: 'axis', valueFormatter: (value) => (value == null ? '--' : integer(value)) },
    legend: { top: 0, right: 0, itemWidth: 12, itemHeight: 8, textStyle: { color: colors.axis, fontSize: 11 } },
    xAxis: { type: 'category', boundaryGap: false, data: days0, ...axisBase },
    yAxis: { type: 'value', minInterval: 1, ...axisBase },
    series: [
      { name: '成功', type: 'line', stack: 'outcome', showSymbol: false, areaStyle: { opacity: 0.25 }, lineStyle: { width: 1 }, data: state.data?.runs?.daily?.map((item) => item.succeeded) || [] },
      { name: '失败', type: 'line', stack: 'outcome', showSymbol: false, areaStyle: { opacity: 0.25 }, lineStyle: { width: 1 }, data: state.data?.runs?.daily?.map((item) => item.failed) || [] },
      { name: '超时', type: 'line', stack: 'outcome', showSymbol: false, areaStyle: { opacity: 0.25 }, lineStyle: { width: 1 }, data: state.data?.runs?.daily?.map((item) => item.timedOut) || [] },
      { name: '提交总量', type: 'line', showSymbol: false, lineStyle: { width: 2, type: 'dashed' }, data: state.data?.runs?.daily?.map((item) => item.total) || [] }
    ]
  }), [days0, state.data, colors, axisBase]);

  // A2 · 用户新增与活跃
  const usersOption = useMemo(() => ({
    animationDuration: 300,
    color: [colors.newUsers, colors.activeUsers],
    grid: { left: 4, right: 12, top: 30, bottom: 4, containLabel: true },
    tooltip: { trigger: 'axis', valueFormatter: (value) => (value == null ? '--' : integer(value)) },
    legend: { top: 0, right: 0, itemWidth: 12, itemHeight: 8, textStyle: { color: colors.axis, fontSize: 11 } },
    xAxis: { type: 'category', boundaryGap: false, data: days0, ...axisBase },
    yAxis: { type: 'value', minInterval: 1, ...axisBase },
    series: [
      { name: '新增用户', type: 'line', showSymbol: false, lineStyle: { width: 2 }, areaStyle: { opacity: 0.15 }, data: state.data?.users?.daily?.map((item) => item.newUsers) || [] },
      { name: '活跃用户', type: 'line', showSymbol: false, lineStyle: { width: 2 }, areaStyle: { opacity: 0.1 }, data: state.data?.users?.daily?.map((item) => item.activeUsers) || [] }
    ]
  }), [days0, state.data, colors, axisBase]);

  // A3 · 回测耗时：平均/P95/排队，无样本的日期断线（connectNulls=false）
  const durationOption = useMemo(() => ({
    animationDuration: 300,
    color: [colors.average, colors.p95, colors.queue],
    grid: { left: 4, right: 12, top: 30, bottom: 4, containLabel: true },
    tooltip: { trigger: 'axis', valueFormatter: (value) => formatMs(value) },
    legend: { top: 0, right: 0, itemWidth: 12, itemHeight: 8, textStyle: { color: colors.axis, fontSize: 11 } },
    xAxis: { type: 'category', boundaryGap: false, data: days0, ...axisBase },
    yAxis: { type: 'value', axisLabel: { color: colors.axis, fontSize: 11, formatter: (value) => formatMs(value) }, splitLine: { lineStyle: { color: colors.split, type: 'dashed' } } },
    series: [
      { name: '平均执行耗时', type: 'line', showSymbol: false, connectNulls: false, lineStyle: { width: 2 }, data: state.data?.duration?.daily?.map((item) => item.averageMs) || [] },
      { name: 'P95 执行耗时', type: 'line', showSymbol: false, connectNulls: false, lineStyle: { width: 2 }, data: state.data?.duration?.daily?.map((item) => item.p95Ms) || [] },
      { name: '平均排队时长', type: 'line', showSymbol: false, connectNulls: false, lineStyle: { width: 2, type: 'dashed' }, data: state.data?.duration?.daily?.map((item) => item.averageQueueMs) || [] }
    ]
  }), [days0, state.data, colors, axisBase]);

  // B1 · 功能使用构成（横向条形，按次数倒序，与后端顺序一致）
  const usage = useMemo(() => state.data?.usage || [], [state.data]);
  const usageOption = useMemo(() => ({
    animationDuration: 300,
    grid: { left: 4, right: 24, top: 8, bottom: 4, containLabel: true },
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' }, valueFormatter: (value) => integer(value) },
    xAxis: { type: 'value', minInterval: 1, ...axisBase },
    yAxis: { type: 'category', inverse: true, data: usage.map((item) => FEATURE_LABELS[item.feature] || item.feature), ...axisBase },
    series: [{ type: 'bar', barWidth: '50%', itemStyle: { color: colors.total }, label: { show: true, position: 'right', color: colors.axis, fontSize: 11 }, data: usage.map((item) => item.count) }]
  }), [usage, colors, axisBase]);

  // B2 · 失败原因分布（横向条形）
  const failures = useMemo(() => state.data?.failures || [], [state.data]);
  const failuresOption = useMemo(() => ({
    animationDuration: 300,
    grid: { left: 4, right: 24, top: 8, bottom: 4, containLabel: true },
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' }, valueFormatter: (value) => integer(value) },
    xAxis: { type: 'value', minInterval: 1, ...axisBase },
    yAxis: { type: 'category', inverse: true, data: failures.map((item) => item.reason), ...axisBase },
    series: [{ type: 'bar', barWidth: '50%', itemStyle: { color: colors.failed }, label: { show: true, position: 'right', color: colors.axis, fontSize: 11 }, data: failures.map((item) => item.count) }]
  }), [failures, colors, axisBase]);

  const header = (
    <div className="ana-header">
      <div>
        <Title level={3} style={{ margin: 0 }}>数据分析</Title>
        <Text type="secondary">对已有事实表的时间维度聚合与结构分布 · 窗口内按 UTC 自然日</Text>
      </div>
      <Space>
        <Segmented options={WINDOWS} value={days} onChange={setDays} />
        <Button icon={<ReloadOutlined />} onClick={() => load(days)} loading={state.loading}>刷新</Button>
      </Space>
    </div>
  );

  if (state.error?.response?.status === 403) {
    return (
      <div className="analytics">
        {header}
        <Alert type="error" showIcon message="没有数据分析权限" description="请联系系统管理员开通 ADMIN_OVERVIEW_READ 权限。" action={<Button onClick={() => load(days)}>重试</Button>} />
      </div>
    );
  }

  if (state.error && !state.data) {
    return (
      <div className="analytics">
        {header}
        <Alert type="error" showIcon message="数据分析暂时不可用" description="聚合服务未返回数据，请稍后重试。" action={<Button onClick={() => load(days)}>重试</Button>} />
      </div>
    );
  }

  if (state.loading && !state.data) {
    return (
      <div className="analytics">
        {header}
        <Skeleton active paragraph={{ rows: 8 }} />
      </div>
    );
  }

  if (!state.data) {
    return (
      <div className="analytics">
        {header}
        <Empty description="暂无分析数据" />
      </div>
    );
  }

  const { range, runs, users, duration } = state.data;
  const durationSamples = (duration?.daily || []).filter((item) => item.averageMs != null || item.p95Ms != null || item.averageQueueMs != null);
  const rangeLabel = range ? `${range.from} ~ ${range.to} · 共 ${range.days} 天` : null;

  return (
    <div className="analytics">
      {header}

      <div className="ana-kpis">
        <Kpi label="窗口内提交回测" value={integer(runs.total)} hint={rangeLabel} />
        <Kpi label="成功率" value={`${(runs.successRate * 100).toFixed(1)}%`} hint={`成功 ${integer(runs.succeeded)} · 仅按已出终态计算`} />
        <Kpi label="失败 / 超时" value={integer(runs.failed + runs.timedOut)} hint={`失败 ${integer(runs.failed)} · 超时 ${integer(runs.timedOut)}`} />
        <Kpi label="窗口内新增用户" value={integer(users.newInRange)} hint={`累计用户 ${integer(users.total)}`} />
      </div>

      <div className="ana-board">
        <Panel title="回测提交与结果" span hint="堆叠为终态，虚线为提交总量；高出部分为仍在途">
          <ChartOrEmpty hasData={runs.total > 0} emptyText="窗口内没有回测提交" option={runsOption} />
        </Panel>

        <Panel title="用户新增与活跃" hint="活跃=当日提交过回测的去重用户">
          <ChartOrEmpty hasData={users.newInRange > 0 || (users.daily || []).some((item) => item.activeUsers > 0)} emptyText="窗口内没有用户活动" option={usersOption} />
        </Panel>

        <Panel title="回测耗时" hint="平均 / P95 执行耗时与平均排队时长">
          <ChartOrEmpty hasData={durationSamples.length > 0} emptyText="窗口内没有耗时样本" option={durationOption} />
        </Panel>

        <Panel title="功能使用构成" hint="窗口内提交次数">
          <ChartOrEmpty hasData={usage.length > 0} emptyText="窗口内没有功能使用记录" option={usageOption} />
        </Panel>

        <Panel title="失败原因分布" hint="窗口内失败/超时回测的错误码">
          <ChartOrEmpty hasData={failures.length > 0} emptyText="窗口内没有失败记录" option={failuresOption} />
        </Panel>
      </div>
    </div>
  );
}
