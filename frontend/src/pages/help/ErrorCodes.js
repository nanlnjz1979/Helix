import React, { useMemo, useState } from 'react';
import './helpDocs.css';

// 文案依据：docs/Helix-设计文档.html（术语与错误码字典）§3 错误响应规则、§4 内部错误与事件规则。
// 对外只暴露这份清单里的 code 与用户文案；内部诊断码不返回浏览器。
export const ERROR_CODES = [
  ['VALIDATION_FAILED', 400, '请求参数不符合要求', '修正标记字段后重试。'],
  ['AUTHENTICATION_REQUIRED', 401, '请先登录后继续', '跳转登录或刷新会话。'],
  ['SESSION_EXPIRED', 401, '登录状态已失效，请重新登录', '刷新失败后重新登录。'],
  ['ACCESS_DENIED', 403, '你无权访问该资源', '返回上页，不泄露资源详情。'],
  ['DATASET_ACCESS_DENIED', 403, '当前权益不包含所选数据集', '查看数据权限或选择其他数据集。'],
  ['ENTITLEMENT_LIMIT_EXCEEDED', 422, '当前资源额度不足', '展示具体额度和权益入口。'],
  ['POINTS_INSUFFICIENT', 422, '可用积分不足，无法提交回测', '跳转积分与权益。'],
  ['DAILY_BACKTEST_LIMIT_REACHED', 429, '今日回测次数已达上限', '显示下次可用时间。'],
  ['CONCURRENCY_LIMIT_REACHED', 429, '正在运行的回测数量已达上限', '显示当前运行任务。'],
  ['DATASET_COVERAGE_INSUFFICIENT', 422, '所选数据集未覆盖回测区间', '缩短区间或更换数据集。'],
  ['DATASET_QUALITY_BLOCKED', 422, '数据质量问题阻止本次回测', '查看质量详情。'],
  ['STRATEGY_VERSION_NOT_FOUND', 404, '策略版本不存在或已无权访问', '返回策略列表。'],
  ['BACKTEST_NOT_FOUND', 404, '回测任务不存在或已无权访问', '返回回测列表。'],
  ['BACKTEST_NOT_CANCELLABLE', 409, '当前状态不能取消回测', '刷新任务状态。'],
  ['BACKTEST_NOT_RETRYABLE', 409, '当前状态不能重试回测', '查看失败原因。'],
  ['IDEMPOTENCY_CONFLICT', 409, '请求已使用过，不能创建重复任务', '查看已有任务。'],
  ['RESULT_NOT_READY', 202, '回测尚未完成', '继续等待或查看运行详情。'],
  ['RESULT_VALIDATION_FAILED', 422, '回测结果校验失败', '查看受控日志或联系管理员。'],
  ['RUNTIME_TIMEOUT', 408, '策略执行超时，已安全终止', '优化策略或缩短区间后重试。'],
  ['EXECUTION_SERVICE_UNAVAILABLE', 503, '回测执行服务暂不可用', '历史结果仍可查看，请稍后重试。'],
  ['DEPENDENCY_UNAVAILABLE', 503, '服务依赖暂不可用', '稍后重试；不显示内部依赖名称。'],
  ['INTERNAL_ERROR', 500, '服务处理失败，请稍后重试', '提供 traceId 给支持人员。']
];

export default function ErrorCodes() {
  const [query, setQuery] = useState('');
  const q = query.trim().toLowerCase();
  const rows = useMemo(
    () => ERROR_CODES.filter(([code, http, message, advice]) =>
      !q || `${code} ${http} ${message} ${advice}`.toLowerCase().includes(q)),
    [q]
  );

  return (
    <article className="help-doc">
      <h1>错误码对照</h1>
      <p className="help-lead">
        出问题时，界面会给出一个错误码和一句话说明。下面是全部对外错误码、对应的 HTTP 状态与处理建议。
      </p>

      <label htmlFor="error-search">搜索</label>
      <div>
        <input
          id="error-search"
          className="help-search"
          value={query}
          placeholder="搜索错误码或说明…"
          onChange={(event) => setQuery(event.target.value)}
        />
      </div>

      {rows.length === 0 && <p className="help-empty">没有匹配的错误码。</p>}

      {rows.length > 0 && (
        <section>
          <table>
            <thead>
              <tr><th>错误码</th><th>HTTP</th><th>用户文案</th><th>处理建议</th></tr>
            </thead>
            <tbody>
              {rows.map(([code, http, message, advice]) => (
                <tr key={code}>
                  <td><code>{code}</code></td>
                  <td className="help-doc-num">{http}</td>
                  <td>{message}</td>
                  <td>{advice}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </section>
      )}

      <section>
        <h2>几点说明</h2>
        <ul className="help-steps">
          <li>对外错误统一带 <code>code</code>、<code>message</code>、<code>traceId</code> 和可选的 <code>details</code>；<code>message</code> 面向用户，不含堆栈、密钥或内部地址。</li>
          <li>服务端完整诊断写在受控日志里，凭 <code>traceId</code> 关联；联系支持时提供它最有用。</li>
          <li>Worker / Gateway / Java 之间还有扩展诊断码，但它们不会直接返回浏览器。</li>
          <li>任务失败不等于事件流断开；连接中断只会显示重连状态，不代表回测失败。</li>
        </ul>
      </section>
    </article>
  );
}
