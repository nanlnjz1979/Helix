import React, { useMemo, useState } from 'react';
import { Select } from 'antd';
import catalog from './indicatorCatalog.json';
import './helpDocs.css';

// 表达式生成器：选一个指标函数 → 改输入/输出列名和可选数字参数 → 生成一行调用。
// 数据全部来自 indicatorCatalog.json（与「指标函数」页同源），不另立一套说法。
//
// 调用约定见 IndicatorGuide：函数名(输入列…, 输出列…, 可选数字参数…)。
// 这里按这个约定从示例表达式里切出输入列与输出列：
//   示例 kdj(close, k, d, j)，outputs 写作「k、d、j」→ 末 3 个是输出列，前面的就是输入列。

/** 从 catalog 的一条记录里解析出函数名、输入列、输出列和可选数字参数；解析不出来返回 null。 */
export function parseIndicator(item) {
  const match = /^([A-Za-z0-9_]+)\(([^)]*)\)$/.exec((item.expression || '').trim());
  if (!match) return null;
  const fn = match[1];
  const args = match[2].split(',').map((value) => value.trim()).filter(Boolean);
  const outputs = String(item.outputs || '').split(/[、,]/).map((value) => value.trim()).filter(Boolean);
  if (outputs.length === 0 || outputs.length >= args.length) return null;
  const inputs = args.slice(0, args.length - outputs.length);
  // override 是「带上数字参数」的写法，多出来的那截就是默认数字参数
  const overrideArgs = (/\(([^)]*)\)$/.exec((item.override || '').trim()) || [])[1];
  const params = overrideArgs
    ? overrideArgs.split(',').map((value) => value.trim()).filter(Boolean).slice(args.length)
    : [];
  return { fn, inputs, outputs, params: params.join(', ') };
}

/** 把 builtins 与 categories 拼成 antd Select 的分组选项。 */
function buildOptions() {
  const groups = [{ label: '常用', options: catalog.builtins.map((item) => ({ value: item.name, label: `${item.cn}（${item.name}）`, item })) }];
  catalog.categories.forEach((category) => {
    groups.push({
      label: category.title,
      options: category.items.map((item) => ({ value: item.name, label: `${item.cn}（${item.name}）`, item }))
    });
  });
  return groups;
}

const ALL_ITEMS = [...catalog.builtins, ...catalog.categories.flatMap((category) => category.items)];
const GROUPS = buildOptions();

export default function ExpressionBuilder() {
  const [selected, setSelected] = useState('');
  const [inputs, setInputs] = useState([]);
  const [outputs, setOutputs] = useState([]);
  const [paramText, setParamText] = useState('');

  const item = useMemo(() => ALL_ITEMS.find((candidate) => candidate.name === selected) || null, [selected]);
  const parsed = useMemo(() => (item ? parseIndicator(item) : null), [item]);

  const choose = (name) => {
    setSelected(name);
    const found = ALL_ITEMS.find((candidate) => candidate.name === name);
    const next = found ? parseIndicator(found) : null;
    setInputs(next ? next.inputs : []);
    setOutputs(next ? next.outputs : []);
    setParamText(next ? next.params : '');
  };

  const setAt = (setter) => (index) => (event) => setter((current) => current.map((value, i) => (i === index ? event.target.value : value)));
  const setInputAt = setAt(setInputs);
  const setOutputAt = setAt(setOutputs);

  const extraParams = paramText.split(',').map((value) => value.trim()).filter(Boolean);
  const call = parsed
    ? `${parsed.fn}(${[...inputs, ...outputs, ...extraParams].join(', ')})`
    : '';

  const [copied, setCopied] = useState(false);
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(call);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1500);
    } catch {
      setCopied(false);
    }
  };

  return (
    <article className="help-doc">
      <h1>表达式生成器</h1>
      <p className="help-lead">
        选一个指标函数，改好输入列、输出列和可选数字参数，下面会实时生成一行调用。
        写法约定见<strong>指标函数</strong>页：<code>函数名(输入列…, 输出列…, 可选数字参数…)</code>。
      </p>

      <label htmlFor="expr-indicator">指标函数</label>
      <Select
        id="expr-indicator"
        showSearch
        style={{ width: '100%', maxWidth: 420 }}
        placeholder="选择指标函数"
        value={selected || undefined}
        onChange={choose}
        options={GROUPS}
        optionFilterProp="label"
      />

      {!parsed && (
        <p className="help-empty">
          {item ? '这个函数的调用形式比较特殊，请直接参考「指标函数」页的示例。' : '选一个函数后，这里会生成调用。'}
        </p>
      )}

      {parsed && (
        <>
          {item.blurb && <p>{item.blurb}</p>}

          <section>
            <h2>输入列</h2>
            <div className="help-expr-fields">
              {inputs.map((value, index) => (
                <label key={`in-${index}`}>
                  <span>第 {index + 1} 个</span>
                  <input value={value} onChange={setInputAt(index)} />
                </label>
              ))}
            </div>
          </section>

          <section>
            <h2>输出列</h2>
            <div className="help-expr-fields">
              {outputs.map((value, index) => (
                <label key={`out-${index}`}>
                  <span>第 {index + 1} 个</span>
                  <input value={value} onChange={setOutputAt(index)} />
                </label>
              ))}
            </div>
          </section>

          <section>
            <h2>数字参数（可选）</h2>
            <div className="help-expr-fields">
              <label>
                <span>逗号分隔</span>
                <input value={paramText} placeholder="留空则用默认值" onChange={(event) => setParamText(event.target.value)} />
              </label>
            </div>
            {item.params && <p className="help-doc-muted">默认：{item.params}</p>}
          </section>

          <section>
            <h2>生成的调用</h2>
            <pre className="help-expr-output"><code>{call}</code></pre>
            <button type="button" className="help-copy" onClick={copy}>{copied ? '已复制' : '复制'}</button>
          </section>
        </>
      )}
    </article>
  );
}
