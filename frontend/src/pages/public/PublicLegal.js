import React from 'react';
import { Link } from 'react-router-dom';
import './publicPages.css';
import './publicLegal.css';

/*
 * ⚠ 草稿：本文由 AI 起草，**不是法律意见**。发布前必须由你/法务审核。
 *   - 所有 [方括号] 都是需要你填的信息（主体名称、管辖地、联系方式、责任上限、子处理方等）。
 *   - 涉及数据实践的描述（收集哪些数据、谁能看到、导出含什么）已按系统**实际行为**写，
 *     依据：users/sessions/devices/mfa/privacy_exports 等迁移，以及安全中心的「隐私数据导出」。
 *   - 审核定稿后，请删掉本段注释与页面上的草稿提示条（LegalDoc 里的 .legal-draft）。
 */

export const TERMS_SECTIONS = [
  {
    heading: '1. 关于本条款',
    paragraphs: [
      'Helix 是面向量化研究的策略编写、回测与结果分析平台。本服务由 [主体名称] 提供。',
      '访问或使用本服务，即表示你已阅读并同意本条款。如果你不同意，请不要使用。'
    ]
  },
  {
    heading: '2. 你的账号',
    paragraphs: ['使用前需要注册账号并完成邮箱验证。'],
    list: [
      '请妥善保管密码；建议在「安全与设备」里开启两步验证（MFA）。',
      '账号仅供你本人使用，不得转让、出借或多人共用。',
      '发现异常登录，请及时修改密码并撤销全部活跃会话。'
    ]
  },
  {
    heading: '3. 可接受的使用',
    paragraphs: ['使用本服务时，你不得：'],
    list: [
      '用于违法用途，或侵害他人合法权益；',
      '攻击、扫描、压测平台，或绕过权限、额度与计费限制；',
      '上传恶意代码，或把平台当作通用算力使用；',
      '未经许可抓取、复制平台数据或他人内容。'
    ]
  },
  {
    heading: '4. 你的内容',
    paragraphs: [
      '你在平台创建的策略、模板、参数等内容归你所有。为提供与改进服务，你授予平台必要的、非独占的使用许可。',
      '把模板发布到模板库，即表示你授权其他用户按平台规则浏览与克隆该模板。',
      '请勿上传你无权公开的代码或数据。'
    ]
  },
  {
    heading: '5. 积分',
    paragraphs: [
      '积分是平台内部的使用额度，**不代表现金、充值资金、投资收益或可转让资产**，不可提现、不可转让。',
      '回测按资源用量计费：提交时按报价冻结积分，完成后按实际用量结算，未用部分释放回可用余额。',
      '平台、Worker 或数据服务故障默认全额退回；你主动取消、任务超时或策略报错，按创建任务时冻结的那份类别策略执行。',
      '发放、调整、结算与退款都会记录来源、原因、操作者和时间。'
    ]
  },
  {
    heading: '6. 回测结果的性质',
    paragraphs: [
      '回测基于历史数据，**不代表未来收益，也不构成投资建议**。',
      '数据集的覆盖范围、复权方式与质量状态以数据中心显示为准。',
      '请自行评估策略与数据是否适合你的用途。'
    ]
  },
  {
    heading: '7. 服务可用性与变更',
    list: [
      '服务可能因维护、升级或故障而中断；',
      '功能可能新增、调整或下线。'
    ]
  },
  {
    heading: '8. 免责与责任限制',
    paragraphs: [
      '服务按「现状」提供，不作明示或默示的保证。',
      '在适用法律允许的范围内，[主体名称] 对 [免责范围：待法务确认] 不承担责任；[责任上限：待法务确认]。'
    ]
  },
  {
    heading: '9. 暂停与终止',
    paragraphs: [
      '若你违反本条款，我们可能暂停或终止你的账号。',
      '你也可以随时停止使用，并 [注销方式：待确认]。'
    ]
  },
  {
    heading: '10. 条款变更',
    paragraphs: ['条款更新会在本页公布并更新「更新日期」。继续使用即表示你接受更新后的条款。']
  },
  {
    heading: '11. 适用法律与争议解决',
    paragraphs: ['本条款适用 [适用法律 / 地区：待法务确认]；争议提交 [管辖法院或仲裁机构：待法务确认]。']
  },
  {
    heading: '12. 联系我们',
    paragraphs: ['如有疑问，请联系 [联系邮箱：待填]。']
  }
];

export const PRIVACY_SECTIONS = [
  {
    heading: '1. 我们收集哪些信息',
    list: [
      '账号信息：邮箱；密码（**只保存不可逆的哈希，任何人都无法还原**）；可选的用户名、姓名、手机号；你所属的人员类别。',
      '安全信息：登录会话、已登记设备、两步验证（MFA）密钥与恢复码。',
      '你的研究内容：策略与版本、回测任务与结果、产物（报告、日志、导出）、你提交的模板。',
      '积分信息：余额与流水。',
      '运维与审计信息：管理员操作的审计日志、任务事件与追踪标识。'
    ]
  },
  {
    heading: '2. 为什么收集',
    list: [
      '提供登录、策略与回测、模板、积分等核心功能；',
      '保障账号与平台安全（会话、设备、MFA、审计）；',
      '计量资源用量与计费；',
      '排查故障与改进服务。'
    ]
  },
  {
    heading: '3. 谁能看到',
    list: [
      '你的策略代码与回测结果默认只有你自己可见；',
      '管理员可查看平台范围的运行与统计数据，且**管理员的敏感操作留有审计记录**；',
      '**平台不保存、也无法读取你的明文密码、登录令牌或 MFA 恢复码。**'
    ]
  },
  {
    heading: '4. 保存多久',
    list: [
      '账号信息在账号存续期间保存；',
      '日志、结果与产物的保留期由管理员配置的保留策略决定；',
      '达到保留期后按策略清理。'
    ]
  },
  {
    heading: '5. 你的权利',
    list: [
      '自助导出：在「账户与支持 → 安全与设备」里申请隐私导出，会下载一份 JSON，**仅包含账号、安全元数据和设备信息，不含密码、令牌或 MFA 恢复码**；',
      '更正资料：在「个人资料」里修改用户名、姓名、手机号等；',
      '其他请求（例如删除账号）请联系 [联系邮箱：待填]。'
    ]
  },
  {
    heading: '6. 我们不会出售你的数据',
    paragraphs: [
      '我们不会出售你的个人信息。',
      '[第三方 / 子处理方：待填，例如云主机、对象存储等服务商]'
    ]
  },
  {
    heading: '7. 我们如何保护数据',
    list: [
      '密码以哈希形式保存；',
      '会话与设备可随时撤销，支持两步验证；',
      '平台操作留有审计记录。'
    ]
  },
  {
    heading: '8. 未成年人',
    paragraphs: ['本服务面向成年人，不面向未成年人。若你不具备完全民事行为能力，请在监护人指导下使用。']
  },
  {
    heading: '9. 变更',
    paragraphs: ['政策更新会在本页公布并更新「更新日期」。']
  },
  {
    heading: '10. 联系我们',
    paragraphs: ['隐私相关的问题或请求，请联系 [联系邮箱：待填]。']
  }
];

/** 把正文里的 **加粗** 渲染成 <strong>（内容里只用到这一种标记）。 */
function rich(text) {
  return String(text).split('**').map((part, index) => (index % 2 === 1 ? <strong key={index}>{part}</strong> : part));
}

function LegalDoc({ title, intro, sections }) {
  return (
    <div className="public-page legal-page">
      <header className="public-header">
        <Link to="/" className="helix-brand"><span className="helix-mark">H</span>Helix 量化</Link>
        <nav>
          <Link to="/login">登录</Link>
        </nav>
      </header>

      <main className="legal-main">
        <h1>{title}</h1>
        <p className="legal-meta">更新日期：[待填]</p>

        {/* 定稿后删掉这条提示 */}
        <p className="legal-draft" role="note">
          本页为草稿，方括号处为待填信息，发布前须经法务审核。
        </p>

        <p className="legal-intro">{intro}</p>

        {sections.map((section) => (
          <section key={section.heading}>
            <h2>{section.heading}</h2>
            {(section.paragraphs || []).map((text) => <p key={text}>{rich(text)}</p>)}
            {section.list && (
              <ul>
                {section.list.map((text) => <li key={text}>{rich(text)}</li>)}
              </ul>
            )}
          </section>
        ))}
      </main>

      <footer className="public-footer">
        <Link to="/" className="helix-brand"><span className="helix-mark">H</span>Helix 量化</Link>
        <span><Link to="/terms">服务条款</Link>　<Link to="/privacy">隐私政策</Link></span>
        <span>Helix 量化 © 2026</span>
      </footer>
    </div>
  );
}

export function Terms() {
  return (
    <LegalDoc
      title="服务条款"
      intro="请在使用 Helix 前阅读本条款。它说明你可以如何使用本服务、你的内容归谁、积分是什么，以及双方的责任边界。"
      sections={TERMS_SECTIONS}
    />
  );
}

export function Privacy() {
  return (
    <LegalDoc
      title="隐私政策"
      intro="本政策说明 Helix 收集哪些信息、为什么收集、谁能看到、保存多久，以及你可以怎么导出或更正。"
      sections={PRIVACY_SECTIONS}
    />
  );
}
