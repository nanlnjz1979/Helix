import React, { useEffect, useMemo, useState } from 'react';
import { Collapse } from 'antd';
import { Link, useLocation } from 'react-router-dom';
import './FAQ.css';

const { Panel } = Collapse;

// 文案依据：
//   账户/登录/MFA/设备  -> frontend/src/pages/SecurityCenter.js、Register.js、Login.js
//   策略/模板/版本       -> docs/Helix-设计文档.html（Helix量化管理需求文档）§6.1、§6.2
//   回测状态与拒绝原因   -> docs/Helix-设计文档.html（术语与错误码字典）§2、§3
//   积分报价/冻结/结算   -> 同需求文档 §6.7.3、§6.7.4
//   数据中心             -> frontend/src/pages/DataCenter.js
// 原则：每条都要能在代码或文档里找到依据。不写行情时效、实盘自动交易、
// 付费套餐/退款等未验证内容（PRODUCT.md 明确要求不得作无据承诺，原文见整合文档）。
// 导出供测试直接检查文案（渲染后的 DOM 只包含展开项，检查不到收起的内容）
export const SECTIONS = [
  {
    key: 'account',
    title: '账户与登录',
    items: [
      {
        id: 'q-register',
        question: '如何注册 Helix 账号？',
        answer: '在登录页点击「注册」，填写邮箱和密码，完成邮箱验证后即可登录。如果没收到验证邮件，先检查垃圾邮件文件夹。',
      },
      {
        id: 'q-forgot-password',
        question: '忘记密码怎么办？',
        answer: '在登录页点击「忘记密码」，输入注册邮箱，系统会发送一次性重置链接。为安全起见，密码重置成功后该账号的全部活跃会话会被撤销，需要重新登录。',
        links: [{ to: '/security', label: '安全与设备' }],
      },
      {
        id: 'q-mfa',
        question: '如何开启两步验证（MFA）？',
        answer: '进入「账户与支持 → 安全与设备」，点击「启用 MFA」，用认证器应用扫描二维码（或手动输入给出的 otpauth 地址），再填入 6 位验证码确认。开启后每次登录需要额外输入一次验证码。',
        links: [{ to: '/security', label: '安全与设备' }],
      },
      {
        id: 'q-devices',
        question: '怎么查看我的账号在哪些设备登录过？',
        answer: '「安全与设备」页会列出当前浏览器、活跃会话和已登记设备。可以逐个「撤销设备」或「撤销会话」，也可以「退出全部设备」——注意这会把当前设备一起退出。',
        links: [{ to: '/security', label: '安全与设备' }],
      },
      {
        id: 'q-multi-login',
        question: '可以同时在多台设备上登录吗？',
        answer: '可以。每次登录会登记为一个独立会话，你可以在「安全与设备」里查看每个会话的过期时间，并单独撤销不需要的那些。',
        links: [{ to: '/security', label: '安全与设备' }],
      },
    ],
  },
  {
    key: 'strategy',
    title: '策略与模板',
    items: [
      {
        id: 'q-strategy-language',
        question: '策略用什么语言写？',
        answer: 'Python。每个策略包含名称、描述、策略类型、Python 代码和参数定义。代码校验在 QWeSDK Worker 环境里执行，不在浏览器里跑。',
        links: [{ to: '/my-strategies', label: '策略' }],
      },
      {
        id: 'q-strategy-version',
        question: '策略版本是什么意思？改了策略会影响以前的回测吗？',
        answer: '不会。每次保存策略都会生成一个不可变版本和代码哈希。回测使用的是发起那一刻的版本快照，之后继续修改策略，已经跑过的回测结果不受影响，仍然可以复现。',
      },
      {
        id: 'q-template-clone',
        question: '从模板创建策略后，模板更新会影响我吗？',
        answer: '不会。从模板创建策略时会复制代码和参数，之后模板发布新版本与你的策略无关；反过来，你修改策略也不影响模板。模板版本本身是不可变的。',
        links: [{ to: '/templates', label: '模板库' }],
      },
      {
        id: 'q-clone-price',
        question: '克隆别人的模板要花积分吗？',
        answer: '个人模板如果由作者设置了克隆价格，克隆时按该版本的价格扣除积分，同额积分给到模板作者；作者克隆自己的模板不扣积分。积分只是平台内部额度。',
        links: [{ to: '/templates', label: '模板库' }],
      },
    ],
  },
  {
    key: 'backtest',
    title: '回测',
    items: [
      {
        id: 'q-run-create',
        question: '怎么发起一次回测？',
        answer: '进入「回测」，选择策略和参数、数据集、回测区间、初始资金和基准后提交。提交时后端会按你的权益生成报价并冻结相应积分，成功后返回一个 runId 用于跟踪。',
        links: [{ to: '/backtest', label: '回测' }],
      },
      {
        id: 'q-run-status',
        question: '回测有哪些状态？',
        answer: '依次为：已创建、提交中、排队中、运行中、正在保存结果、成功；此外还有取消中、已取消、失败、已超时。回测列表里能看到当前状态，运行详情里能看到更细的进展。',
        links: [{ to: '/backtest', label: '回测' }],
      },
      {
        id: 'q-run-rejected',
        question: '提交回测被拒绝了，是什么原因？',
        answer: '常见原因有六类：可用积分不足；今日回测次数已达上限；正在运行的回测数量已达上限；所选数据集未覆盖回测区间；数据质量问题阻止本次回测；当前权益不包含所选数据集。页面提示会写明具体是哪一种。',
        links: [{ to: '/credits', label: '积分与权益' }],
      },
      {
        id: 'q-run-retry',
        question: '失败的回测能重试吗？',
        answer: '失败和已超时的任务可以按发起时的快照重试。运行中、成功等状态不能重试；能否取消同样取决于当前状态。',
      },
      {
        id: 'q-run-time',
        question: '回测要跑多久？',
        answer: '取决于回测区间、标的数量和策略复杂度。任务在队列中等待的时长和实际执行的时长，都能在运行详情里看到。',
      },
    ],
  },
  {
    key: 'data',
    title: '数据',
    items: [
      {
        id: 'q-dataset-where',
        question: '在哪里查看我能用哪些数据？',
        answer: '「数据 → 数据中心」会列出当前账号已授权的数据集版本，包含覆盖范围和质量状态。没有可用的数据集时，页面会提示当前账号没有可用于回测的数据集版本。',
        links: [{ to: '/data', label: '数据中心' }],
      },
      {
        id: 'q-dataset-missing',
        question: '为什么我看不到某个数据集？',
        answer: '数据集的可见范围由你的人员类别默认策略，以及针对你个人的数据授权共同决定。如果确认自己应该有权限却看不到，请联系平台管理员核对授权。',
        links: [{ to: '/credits', label: '积分与权益' }],
      },
      {
        id: 'q-dataset-quality',
        question: '数据质量有问题会怎样？',
        answer: '分两种：一般质量告警只做提示，不影响执行；会影响回测正确性的质量问题会阻断本次回测，任务在提交阶段就被拒绝，并给出质量详情。',
      },
    ],
  },
  {
    key: 'points',
    title: '积分与权益',
    items: [
      {
        id: 'q-points-what',
        question: '积分是什么？可以提现吗？',
        answer: '积分是平台内部的使用额度，不代表现金、充值资金或投资收益，不支持提现或现金兑换。',
        links: [{ to: '/credits', label: '积分与权益' }],
      },
      {
        id: 'q-points-hold',
        question: '为什么会有「冻结积分」？',
        answer: '发起需要计分的回测时，系统会按报价预留（冻结）相应积分。任务完成后按实际用量结算，没用掉的部分会释放回可用余额。',
        links: [{ to: '/credits', label: '积分与权益' }],
      },
      {
        id: 'q-points-refund',
        question: '回测失败了会退积分吗？',
        answer: '平台、Worker 或数据服务故障导致的失败，默认全额退款。用户主动取消、超时或策略自身报错，按发起时冻结的那一版类别策略处理。所有结算和退款都是幂等的，重复回调不会重复扣减。',
        links: [{ to: '/credits', label: '积分与权益' }],
      },
      {
        id: 'q-category',
        question: '我的权限和额度是谁定的？',
        answer: '由「人员类别」决定，例如一般用户、量化研究员。类别配置了可用的功能、可见的数据范围、资源额度（并发回测数、每日回测数等）和积分规则。管理员也可以给单个用户加一个有到期时间的临时例外。',
        links: [{ to: '/credits', label: '积分与权益' }],
      },
      {
        id: 'q-points-expire',
        question: '积分会过期吗？',
        answer: '会。「积分与权益」页里单列了「已过期积分」，过期后不可恢复。临近过期的积分也会显示出来，方便你优先用掉。',
        links: [{ to: '/credits', label: '积分与权益' }],
      },
    ],
  },
  {
    key: 'support',
    title: '遇到问题',
    items: [
      {
        id: 'q-support',
        question: '遇到问题该去哪里求助？',
        answer: '先在本页搜索关键词；如果和策略表达式有关，到「指标函数」里查函数写法和参数默认值。如果页面提示里带了 traceId，请把它一并提供给平台管理员——它是关联服务端日志的唯一线索，能明显加快定位。',
        links: [{ to: '/faq/indicators', label: '指标函数' }],
      },
    ],
  },
];

const ALL_ITEMS = SECTIONS.flatMap((section) => section.items);

export default function FAQ() {
  const location = useLocation();
  const [query, setQuery] = useState('');
  const [activeKeys, setActiveKeys] = useState([]);
  const [copiedId, setCopiedId] = useState('');

  const normalized = query.trim().toLowerCase();
  const sections = useMemo(() => {
    if (!normalized) return SECTIONS;
    return SECTIONS
      .map((section) => ({
        ...section,
        items: section.items.filter((item) =>
          `${item.question} ${item.answer}`.toLowerCase().includes(normalized)
        ),
      }))
      .filter((section) => section.items.length > 0);
  }, [normalized]);

  // 深链：/faq#q-forgot-password 要能直接展开并定位到那一题
  useEffect(() => {
    const id = location.hash.replace(/^#/, '');
    if (!id || !ALL_ITEMS.some((item) => item.id === id)) return;
    setActiveKeys((keys) => (keys.includes(id) ? keys : [...keys, id]));
    window.requestAnimationFrame(() => {
      document.getElementById(id)?.scrollIntoView({ block: 'start' });
    });
  }, [location.hash]);

  const copyLink = async (id) => {
    const url = `${window.location.origin}${location.pathname}#${id}`;
    try {
      await navigator.clipboard.writeText(url);
      setCopiedId(id);
      window.setTimeout(() => setCopiedId((current) => (current === id ? '' : current)), 2000);
    } catch {
      setCopiedId('');
    }
  };

  const total = SECTIONS.reduce((sum, section) => sum + section.items.length, 0);

  return (
    <article>
      <h1>常见问题</h1>
      <p className="help-lead">
        共 {total} 条。可以搜索，也可以点某一题右上角的「链接」把地址发给同事或客服。
      </p>
      <label htmlFor="faq-search">搜索</label>
      <div>
        <input
          id="faq-search"
          className="help-search"
          value={query}
          placeholder="搜索问题或关键词…"
          onChange={(event) => setQuery(event.target.value)}
        />
      </div>

      {sections.length === 0 && (
        <p className="help-empty">没有匹配的问题。换个关键词试试，或到「快速开始」看整体流程。</p>
      )}

      {sections.map((section) => (
        <section key={section.key}>
          <h2 id={`faq-${section.key}`}>{section.title}</h2>
          <Collapse
            type="card"
            activeKey={activeKeys}
            onChange={(keys) => setActiveKeys(Array.isArray(keys) ? keys : [keys])}
          >
            {section.items.map((item) => (
              <Panel
                key={item.id}
                header={
                  <span className="faq-question" id={item.id}>
                    {item.question}
                  </span>
                }
              >
                <p className="faq-answer">{item.answer}</p>
                {item.links && (
                  <p className="faq-links">
                    相关：
                    {item.links.map((link) => (
                      <Link key={link.to} to={link.to}>{link.label}</Link>
                    ))}
                  </p>
                )}
                <button
                  type="button"
                  className="faq-copy-link"
                  onClick={() => copyLink(item.id)}
                  aria-label={`复制「${item.question}」的链接`}
                >
                  {copiedId === item.id ? '已复制链接' : '链接'}
                </button>
              </Panel>
            ))}
          </Collapse>
        </section>
      ))}
    </article>
  );
}
