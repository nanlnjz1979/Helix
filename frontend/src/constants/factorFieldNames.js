// 因子表达式允许引用的字段。
//
// 本文件由跨仓库契约 factor-research/1.1.0 派生 —— 契约是字段白名单的唯一来源，
// Helix 后端（backend/src/main/resources/contracts/）、Helix 前端与 QWeSDK 三处读的是
// 同一份契约内容，任一侧新增字段时三处同时生效。
//
// 手工修改本文件会在契约升级后失效；改字段请改契约再重新派生。

export const FACTOR_FIELD_NAMES = [
  'open',
  'high',
  'low',
  'close',
  'volume',
  'amount',
  'turnover',
  'returns',
  'fin_revenue_ytd',
  'fin_net_profit_ytd',
  'fin_parent_net_profit_ytd',
  'fin_operating_cash_flow_ytd',
  'fin_basic_eps',
  'fin_bvps',
  'fin_roe_ytd',
  'fin_gross_margin_ytd',
  'fin_net_margin_ytd',
  'fin_debt_ratio',
];

export const MARKET_FIELD_NAMES = FACTOR_FIELD_NAMES.filter((name) => !name.startsWith('fin_'));
