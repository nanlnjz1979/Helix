import React, { useState } from 'react';
import { Link } from 'react-router-dom';
import strategyShot from '../../assets/help/help-1-strategy.png';
import backtestShot from '../../assets/help/help-2-backtest.png';
import runsShot from '../../assets/help/help-3-runs.png';

// 内容依据：
//   策略/回测字段、提交行为 -> docs/Helix-设计文档.html（Helix量化管理需求文档）§6.1、§6.3
//   状态机                 -> docs/Helix-设计文档.html（术语与错误码字典）§2
//   积分报价/冻结/结算      -> 同需求文档 §6.7.4
// 只写有依据的内容，不承诺数据时效、不描述未实现的功能。
const CHECKLIST = [
  '我有一个策略，里面写了 Python 代码和参数定义。',
  '我看过积分余额，够这次回测的预估用量。',
  '我确认所选数据集覆盖了要回测的区间。',
  '我知道回测用的是发起那一刻的版本快照，之后再改策略不影响它。'
];

// 自查清单：纯本地勾选状态，不落盘——它是一次性的「提交前过一遍」，不需要记住。
function Checklist() {
  const [done, setDone] = useState(() => CHECKLIST.map(() => false));
  const remaining = done.filter((value) => !value).length;
  const toggle = (index) => setDone((current) => current.map((value, i) => (i === index ? !value : value)));

  return (
    <section className="help-checklist" aria-label="回测前自查清单">
      <h2>提交前自查</h2>
      <p>点一下勾掉。四项都确认了再提交，能少踩大部分坑。</p>
      <ul>
        {CHECKLIST.map((text, index) => (
          <li key={text}>
            <label>
              <input type="checkbox" checked={done[index]} onChange={() => toggle(index)} />
              <span>{text}</span>
            </label>
          </li>
        ))}
      </ul>
      <p className="help-checklist-count" aria-live="polite">
        {remaining === 0 ? '都确认了，可以提交。' : `还有 ${remaining} 项没确认。`}
      </p>
    </section>
  );
}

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
            进入 <Link to="/my-strategies">策略</Link> 新建策略。策略包含名称、描述、分类、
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

      {/* 三张界面截图对应上面三步。刻意选表单/状态页——不带业绩数字，帮助页不编造数字。 */}
      <div className="help-figures">
        <figure>
          <img src={strategyShot} alt="新建策略页：填写名称、描述、分类和 Python 代码" />
          <figcaption>① 在「策略」里新建策略，写好代码与参数。</figcaption>
        </figure>
        <figure>
          <img src={backtestShot} alt="创建回测页：选择策略、数据集、回测区间和初始资金" />
          <figcaption>② 在「回测」里选好数据集与区间后提交。</figcaption>
        </figure>
        <figure>
          <img src={runsShot} alt="回测列表页：跟踪任务状态" />
          <figcaption>③ 在回测列表里跟踪状态，完成后看结果。</figcaption>
        </figure>
      </div>

      <h2>开始前先确认两件事</h2>
      <p>
        <b>积分够不够。</b>回测按资源用量计费。积分不足时任务会在提交阶段被拒绝，
        不会进入队列。可用、冻结和即将过期的积分在 <Link to="/credits">积分与权益</Link> 里看。
      </p>
      <p>
        <b>数据集有没有覆盖你的区间。</b>可选数据集在 <Link to="/data">数据中心</Link> 里列，
        包含覆盖范围和质量状态。所选数据集未覆盖回测区间时，任务同样会被拒绝。
      </p>

      <Checklist />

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
