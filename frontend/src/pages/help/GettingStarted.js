import React from 'react';
import { Link } from 'react-router-dom';

// 内容依据：
//   策略/回测字段、提交行为 -> docs/current/Helix量化管理需求文档.md §6.1、§6.3
//   状态机                 -> docs/current/术语与错误码字典.md §2
//   积分报价/冻结/结算      -> 同需求文档 §6.7.4
// 只写有依据的内容，不承诺数据时效、不描述未实现的功能。
export default function GettingStarted() {
  return (
    <article>
      <h1>快速开始</h1>
      <p className="help-lead">
        Helix 是量化研究工作台：写策略、跑回测、看结果。第一次用按下面三步走一遍，
        后面就都在同一个流程里循环。
      </p>

      <ol className="help-steps">
        <li>
          <strong>准备一个策略</strong>
          <p>
            进入 <Link to="/my-strategies">策略</Link> 新建策略。策略包含名称、描述、类型、
            <b>Python 代码</b>和参数定义。每次保存都会生成一个不可变的策略版本和代码哈希，
            回测用的是发起那一刻的版本快照，之后改策略不影响已经跑过的回测。
          </p>
        </li>
        <li>
          <strong>发起一次回测</strong>
          <p>
            进入 <Link to="/backtest">回测</Link>，选择策略和参数、数据集、回测区间、
            初始资金和基准后提交。提交时后端会按你的权益生成报价并冻结相应积分，
            成功返回一个 runId 用于跟踪。
          </p>
        </li>
        <li>
          <strong>看状态和结果</strong>
          <p>
            在 <Link to="/backtest">回测</Link> 列表里跟踪状态：已创建 → 提交中 → 排队中 →
            运行中 → 正在保存结果 → 成功。完成后可查看结果与产物（报告、日志、导出）。
            任务失败或超时，可以按发起时的快照重试。
          </p>
        </li>
      </ol>

      <h2>开始前先确认两件事</h2>
      <p>
        <b>积分够不够。</b>回测按资源用量计费。积分不足时任务会在提交阶段被拒绝，
        不会进入队列。可用、冻结和即将过期的积分在 <Link to="/credits">积分与权益</Link> 里看。
      </p>
      <p>
        <b>数据集有没有覆盖你的区间。</b>可选数据集在 <Link to="/data">数据中心</Link> 里列，
        包含覆盖范围和质量状态。所选数据集未覆盖回测区间时，任务同样会被拒绝。
      </p>

      <h2>常用入口</h2>
      <ul>
        <li><Link to="/my-strategies">策略</Link>：创建、编辑、管理自己的策略与版本。</li>
        <li><Link to="/templates">模板库</Link>：浏览已发布模板，可克隆成自己的策略。</li>
        <li><Link to="/backtest">回测</Link>：发起回测、跟踪状态、查看结果。</li>
        <li><Link to="/backtest-comparison">回测比较</Link>：把多次回测放在一起对照。</li>
        <li><Link to="/factors">因子研究</Link>：因子相关的分析工作。</li>
        <li><Link to="/data">数据中心</Link>：查看已授权的数据集版本与质量。</li>
        <li><Link to="/credits">积分与权益</Link>：积分余额、流水，以及当前人员类别的权限额度。</li>
        <li><Link to="/security">安全与设备</Link>：开启两步验证、查看活跃会话和已登记设备。</li>
      </ul>

      <h2>遇到问题</h2>
      <p>
        先到<Link to="/faq">常见问题</Link>找一找。策略表达式里的函数怎么写，
        见<Link to="/faq/indicators">指标函数</Link>。如果页面给出了 traceId，
        把它一并提供给平台管理员，能更快定位。
      </p>
    </article>
  );
}
