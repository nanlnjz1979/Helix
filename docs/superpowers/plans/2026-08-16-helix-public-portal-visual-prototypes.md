# Helix 公开首页视觉原型实施计划

目标：交付两套未登录公开首页静态原型，并将 Evidence First 落到生产公开首页；管理后台默认浅色，同时支持用户偏好切换深色。

## 约束

- 原型位于 `frontend/public/design-prototypes/portal/`，由 Vite 静态服务。
- 不调用网络、不提交登录、不执行回测、不扣积分、不下载产物。
- 公开收益必须有历史示例免责声明。
- 卡片圆角不超过 8px；禁止渐变、玻璃拟态、紫色主题、装饰圆球和虚构品牌素材。

## 任务 1：建立两套静态入口

- [x] 创建 `evidence-first.html` 和 `open-lab.html`。
- [x] 共享 `portal-prototypes.css` 和 `portal-prototypes.js`。
- [x] 引用真实 Helix 工作台截图作为产品证据素材。
- [x] 为公开模板、方法、登录引导和注册提示提供稳定选择器。

## 任务 2：完成交互与响应式验收

- [x] 模板行打开登录引导，支持关闭和 Esc。
- [x] 顶部导航和方法入口滚动到对应区块。
- [x] 注册/登录/公开动作显示非破坏性原型提示。
- [x] 在 1440px 和 390px 视口检查无横向溢出。
- [x] 添加 `frontend/e2e/public-portal-visual-prototypes.spec.js`。

## 任务 3：同步产品设计资料

- [x] 新增公开首页视觉方向设计说明。
- [x] 新增本实施计划，记录完成项和生产前置决策。
- [x] 在 `docs/current/Helix-Figma原型任务包.md` 增加两个浏览器原型入口、Figma 分解提示和验收边界。
- [x] 产品选择 Evidence First 作为 `/` 正式基线。

## 任务 4：生产主题与用户偏好

- [x] 将 Evidence First 方向拆成公开首页设计 token，不直接复制静态原型 DOM。
- [x] 管理后台默认浅色，支持深色 ConfigProvider 和后台 token。
- [x] 在个人资料增加主题选择，并持久化 `helix-theme`。
- [x] 主题偏好同步到登录后的研究工作台和管理后台。
- [ ] 将用户主题偏好接入后端 `/api/v1/me` 更新接口（当前后端尚无该接口）。

## 任务 5：公开首页业务接入

- [ ] 接入公开模板只读 API，并实现加载、空、错误和降级状态。
- [ ] 将登录/注册引导接入现有认证路由，保留未登录可读内容。
- [x] 增加公开首页、后台主题和主题偏好的单元测试与 Playwright 回归。
- [ ] 通过视觉验收后再将根路径切换到正式公开首页。

验收命令：

```bash
npm --prefix frontend run test:e2e -- e2e/public-portal-visual-prototypes.spec.js --reporter=line
CI=true npm --prefix frontend test -- --watchAll=false --runInBand
npm --prefix frontend run typecheck
npm --prefix frontend run build
git diff --check
```
