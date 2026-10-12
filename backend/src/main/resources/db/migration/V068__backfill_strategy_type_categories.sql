-- 把已废弃的扁平 strategies.strategy_type 一次性翻译成策略分类归属。
--
-- 背景：strategy_type 已被策略分类取代并冻结（新建策略不再写入，见《Helix策略类型统一方案》§5）。
-- 这个迁移把历史值翻译成 strategy_category_assignments，之后列本身仍保留（冻结不删）。
--
-- 批次标识：assigned_by 留 NULL = 系统回填，区别于管理员手动归类。
-- 映射见方案 §5.2；只处理已知值，未知值不动（留「未分类」）。
--
-- 注意：上线前建议先抽样确认真实分布（是否只有这 4 个值）：
--   SELECT strategy_type, count(*) FROM strategies GROUP BY 1 ORDER BY 2 DESC;
-- 若有第 5 种值，补进下面的映射即可。

-- ① 补两个缺失的根分类，让 4 个已知值都有落点
--    （技术指标/事件驱动在 V063 词表里没有对应项；不加就会丢信息）
INSERT INTO strategy_categories (id, name, description, parent_id, visibility, sort_order) VALUES
  ('sc_technical',    '技术指标', '以技术指标（均线/突破/动量/震荡）为信号来源', NULL, 'public', 70),
  ('sc_event_driven', '事件驱动', '以公告/财报/新闻等事件为信号来源',           NULL, 'public', 80)
ON CONFLICT DO NOTHING;

-- ② 回填归属（兼容中文名与英文 id；TRIM + 小写归一）
INSERT INTO strategy_category_assignments (strategy_id, category_id, assigned_at, assigned_by)
SELECT s.id, m.category_id, CURRENT_TIMESTAMP, NULL
FROM strategies s
JOIN (VALUES
    ('技术指标', 'sc_technical'),      ('technical', 'sc_technical'),
    ('机器学习', 'sc_ml'),             ('machine-learning', 'sc_ml'),
    ('统计套利', 'sc_arb_stat'),       ('statistical-arbitrage', 'sc_arb_stat'),
    ('事件驱动', 'sc_event_driven'),   ('event-driven', 'sc_event_driven')
) AS m(source, category_id)
  ON m.source = LOWER(TRIM(s.strategy_type))
WHERE s.deleted_at IS NULL
ON CONFLICT (strategy_id, category_id) DO NOTHING;
