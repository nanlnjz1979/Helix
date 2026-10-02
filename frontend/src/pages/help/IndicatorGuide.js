import React, { useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import catalog from './indicatorCatalog.json';
import './indicatorGuide.css';

function matches(item, query) {
  if (!query) return true;
  const haystack = `${item.cn} ${item.name} ${item.expression} ${item.blurb}`.toLowerCase();
  return haystack.includes(query);
}

function ExpressionCell({ item, copied, onCopy }) {
  return (
    <div>
      <code>{item.expression}</code>
      <div>
        <button type="button" className="indicator-copy" aria-label={`复制 ${item.name}`} onClick={() => onCopy(item.expression)}>
          {copied === item.expression ? '已复制' : '复制'}
        </button>
      </div>
    </div>
  );
}

function IndicatorTable({ items, copied, onCopy }) {
  return (
    <div className="indicator-table-wrap">
      <table>
        <thead>
          <tr>
            <th>中文名</th>
            <th>表达式</th>
            <th>参数</th>
            <th>写出的列</th>
            <th>读数</th>
          </tr>
        </thead>
        <tbody>
          {items.map((item) => (
            <tr key={item.name}>
              <td>{item.cn}<div><code>{item.name}</code></div></td>
              <td><ExpressionCell item={item} copied={copied} onCopy={onCopy} /></td>
              <td>{item.params}</td>
              <td>{item.outputs}</td>
              <td>{item.blurb}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

export default function IndicatorGuide() {
  const [query, setQuery] = useState('');
  const [copied, setCopied] = useState('');
  const normalized = query.trim().toLowerCase();
  const builtins = useMemo(
    () => catalog.builtins.filter((item) => matches(item, normalized)),
    [normalized]
  );
  const categories = useMemo(
    () => catalog.categories
      .map((category) => ({ ...category, items: category.items.filter((item) => matches(item, normalized)) }))
      .filter((category) => category.items.length > 0),
    [normalized]
  );

  const copyExpression = async (expression) => {
    try {
      await navigator.clipboard.writeText(expression);
      setCopied(expression);
    } catch {
      setCopied('');
    }
  };

  return (
    <article className="indicator-guide">
      <Link className="indicator-back" to="/faq">返回帮助中心</Link>
      <h1>指标函数</h1>
      <p>在策略表达式里调用。先看下面的写法，再用搜索找到函数，复制表达式。</p>
      <ul className="indicator-nav">
        <li><a href="#common">常用</a></li>
        {catalog.categories.map((category) => (
          <li key={category.key}><a href={`#${category.key}`}>{category.title}</a></li>
        ))}
      </ul>
      <label htmlFor="indicator-search">搜索</label>
      <div>
        <input
          id="indicator-search"
          className="indicator-search"
          value={query}
          placeholder="搜索中文名或函数名…"
          onChange={(event) => setQuery(event.target.value)}
        />
      </div>
      <section className="indicator-call" aria-label="调用写法">
        <h2>调用</h2>
        <p><code>函数名(输入列…, 输出列…, 可选数字参数…)</code></p>
        <p>列名都是字符串，数字写在列名后面。不写数字就用参数列里的默认值。周期写整数，标准差倍数、加速度和 K 线穿透率写小数。</p>
        <pre><code>{`rsi(close, rsi)
rsi(close, rsi, 6)
macd(close, macd, macdsignal, macdhist)
cdl2crows(open, high, low, close, cdl2crows)
lag(cdl2crows, 1, cdl2crows_lag1)`}</code></pre>
        <p>括号末尾的字符串是结果写进哪一列。多个输出按「写出的列」从左到右写全。和前一天比较时用 lag。</p>
        <p>matype 选择均线算法，默认 0。</p>
        <table>
          <thead><tr><th>值</th><th>算法</th></tr></thead>
          <tbody>
            {catalog.matype.map(([value, name]) => (
              <tr key={value}><td>{value}</td><td>{name}</td></tr>
            ))}
          </tbody>
        </table>
      </section>
      <p aria-live="polite" className="indicator-empty">{copied ? `已复制 ${copied}` : ''}</p>
      {builtins.length === 0 && categories.length === 0 && <p className="indicator-empty">没有匹配的函数。</p>}
      {builtins.length > 0 && (
        <section id="common">
          <h2>常用</h2>
          <IndicatorTable items={builtins} copied={copied} onCopy={copyExpression} />
        </section>
      )}
      {categories.map((category) => (
        <section id={category.key} key={category.key}>
          <h2>{category.title}</h2>
          <p>{category.intro}</p>
          <IndicatorTable items={category.items} copied={copied} onCopy={copyExpression} />
        </section>
      ))}
    </article>
  );
}
