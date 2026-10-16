// 入口契约：决定策略源码必须提供哪些入口函数（与后端 StrategyService.validateEntryPoint、
// BacktestRunService.normalizeStrategyEntryPoint 保持一致）。
//
// 脚本式只有一个入口——单口径/双口径已合并成 qwesdk_script：执行口径不再由入口承载，
// 而由策略源码是否调用成对读取面板（load_signal_and_raw_execution_panels）推导。
export const ENTRY_POINTS = [
  { value: 'qwesdk_callback_v1', label: '回调式（initialize / handle_data）' },
  { value: 'qwesdk_script', label: '脚本式（def main(runtime)）' }
];

export const DEFAULT_ENTRY_POINT = 'qwesdk_callback_v1';

/** 历史脚本入口值：存量策略的 parameters 与历史回测快照里存的可能是旧值，读入时必须归一。 */
export const LEGACY_SCRIPT_ENTRY_POINTS = ['qwesdk_script_v1', 'qwesdk_script_v2'];

/**
 * 把历史入口值归一到当前入口集合里的值。
 *
 * 认不出来的非空值**原样返回**，不退回默认入口：入口声明是策略的一部分，静默改成
 * 回调式会在用户保存时把声明悄悄改掉（正是入口合并要消灭的那类静默）。后端会明确
 * 拒绝未知入口，所以保留原值 = 保存时把问题暴露出来，而不是替用户做一个决定。
 * 只有真的没声明（空/undefined）才落到默认值。
 */
export function normalizeEntryPoint(value) {
  if (LEGACY_SCRIPT_ENTRY_POINTS.includes(value)) return 'qwesdk_script';
  if (ENTRY_POINTS.some((item) => item.value === value)) return value;
  return value || DEFAULT_ENTRY_POINT;
}
