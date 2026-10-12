/**
 * 把扁平的策略分类（带 parentId）拼成 antd TreeSelect 需要的树。
 *
 * <p>后端只出扁平列表（省一个树接口、省一次往返），层级由前端拼——与管理端分类页
 * （`AdminCategories`）同一套做法，保证两处树形一致。</p>
 */
export function buildCategoryTree(items) {
  const byParent = new Map();
  (items || []).forEach((item) => {
    const key = item.parentId || '';
    if (!byParent.has(key)) byParent.set(key, []);
    byParent.get(key).push(item);
  });
  const make = (parentKey) => (byParent.get(parentKey) || []).map((node) => {
    const children = make(node.id);
    return { title: node.name, value: node.id, key: node.id, children: children.length ? children : undefined };
  });
  return make('');
}
