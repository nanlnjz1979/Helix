// R2 策略 API 的 strategyType 是稳定的顶层类型枚举；分类管理接口迁移完成前，页面使用此契约数据。
export const STRATEGY_TYPES = [
  { id: 'technical', name: '技术指标' },
  { id: 'machine-learning', name: '机器学习' },
  { id: 'statistical-arbitrage', name: '统计套利' },
  { id: 'event-driven', name: '事件驱动' }
];

export default STRATEGY_TYPES;
