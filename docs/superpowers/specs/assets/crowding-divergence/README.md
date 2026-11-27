# 拥挤背离设计稿

- 设计文档：`../../2026-11-22-crowding-divergence-design.md`
- 交互原型：`mockup.html`
- 预览图：`preview-light.png`、`preview-dark.png`、`preview-mobile.png`、`preview-drawer.png`

原型是单文件、零依赖的 HTML，直接双击打开即可。数据为固定种子生成的合成数据，仅用于验证信息层级、颜色语义和交互，不代表真实市场结论。

可用 URL 参数：

- `?theme=dark`：直接打开深色主题。
- `?focus=caution`：打开「今日重点」的警惕 Tab；可选 `risk`、`caution`、`potential`。
- `?drawer=医药生物`：直接打开指定行业详情抽屉。

原型覆盖 1440 / 1024 / 390 三个宽度；窄屏热力图横向滚动并默认定位到最新交易日。
