# 申万行业层级单选按钮设计

## 目标

将申万行业热度扫描页顶部的“申万1级”下拉框改为始终可见的“申万1级 / 申万2级”按钮型单选组，降低切换层级的操作成本，同时保留现有数据请求和展示语义。

## 范围

- 修改 `frontend/src/pages/SwCongestion.js` 的层级控件。
- 修改 `frontend/src/pages/SwCongestion.css`，补充单选组在页面顶部和窄屏下的布局约束。
- 修改 `frontend/src/pages/SwCongestion.test.js`，覆盖默认值、选项和切换后的请求参数。
- 不修改后端接口、请求参数、数据结构或默认层级。

## 交互与视觉

- 使用 Ant Design `Radio.Group` 的按钮样式，选项值继续使用字符串 `1` 和 `2`。
- 组标签为“行业层级”，满足可访问性；当前选项通过单选组自身的选中状态表达。
- 默认选中“申万1级”，与当前页面行为一致。
- 点击任一层级后复用现有 `setLevel` 状态更新逻辑，页面重新加载对应层级的数据。
- 保留指标、时间窗口和刷新控件，不调整它们的顺序或行为。
- 顶部控件容器允许换行；窄屏下层级单选组保持可点击尺寸，不与其他控件重叠。

## 数据流

```text
Radio.Group onChange
  -> setLevel(value)
  -> 现有 load / loadCycle effect
  -> typedCongestionClient 使用 level=1 或 level=2 请求
  -> 现有热力图、统计卡和成分股抽屉渲染
```

本次变更不引入新的状态，也不改变 `getSwCongestion`、`getSwCycle` 或 `getSwConstituents` 的调用契约。

## 测试与验收

- 渲染后存在“申万1级”和“申万2级”两个单选按钮。
- 默认选中“申万1级”。
- 点击“申万2级”后，热度和周期请求使用 `level: '2'`。
- 现有指标下拉相关测试改为通过指标控件的稳定标识定位，不再依赖层级控件仍是 `Select` 的索引。
- 运行 `npm test -- --runInBand frontend/src/pages/SwCongestion.test.js`（以仓库实际测试脚本为准）、`npm run typecheck`、`npm run build` 和 `git diff --check`。

## 非目标

- 不把指标或时间窗口改成单选按钮。
- 不新增“申万3级”选项。
- 不改变接口、缓存、默认日期窗口或热力图业务逻辑。
