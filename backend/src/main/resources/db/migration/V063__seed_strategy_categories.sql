-- 策略分类的初始词表（两层结构）。
--
-- 命名对齐已有的「模板类型」词表（V037 的 template_types：trend / mean_reversion / momentum /
-- factor / education），避免同一个平台里出现两套叫法不一样、概念还重叠的分类。
--
-- 这是**参考数据**而不是业务数据：id 用可读的固定值（sc_trend 等）而不是 Ids.generate 的时间戳 id，
-- 这样迁移可读、可对照，也方便以后写引用它们的脚本。
--
-- 只建分类，不替任何策略建立归属关系——把策略归入分类是运营判断，不该由迁移替他们做。

-- 一级分类先插，子分类的 parent_id 外键才有得引用（同一条 INSERT 里父子互相引用在即时约束下不可靠）。
INSERT INTO strategy_categories (id, name, description, parent_id, visibility, sort_order) VALUES
    ('sc_trend',          '趋势跟踪', '顺势而为：跟随既有方向，赚趋势延续的钱', NULL, 'public', 10),
    ('sc_mean_reversion', '均值回归', '押注价格向均值收敛，赚偏离修复的钱',     NULL, 'public', 20),
    ('sc_momentum',       '动量',     '强者恒强：按近期强弱排序选标的',         NULL, 'public', 30),
    ('sc_factor',         '多因子',   '用多个基本面/量价因子打分选股',          NULL, 'public', 40),
    ('sc_arbitrage',      '套利',     '赚取相关资产之间的价差收敛，方向中性',   NULL, 'public', 50),
    ('sc_ml',             '机器学习', '用模型从数据中拟合信号，而非人工规则',   NULL, 'public', 60)
ON CONFLICT DO NOTHING;

-- 二级分类
INSERT INTO strategy_categories (id, name, description, parent_id, visibility, sort_order) VALUES
    ('sc_trend_ma',        '均线趋势', '双均线/多均线交叉作为进出场信号',       'sc_trend',          'public', 10),
    ('sc_trend_breakout',  '通道突破', '唐奇安、布林带等通道上沿突破入场',     'sc_trend',          'public', 20),
    ('sc_mr_pairs',        '配对交易', '做多低估、做空高估，赚价差回归',       'sc_mean_reversion', 'public', 10),
    ('sc_momentum_cross',  '截面动量', '横截面上买最强、卖最弱的一组标的',     'sc_momentum',       'public', 10),
    ('sc_factor_value',    '价值与质量', '以估值与盈利质量因子为主',           'sc_factor',         'public', 10),
    ('sc_arb_stat',        '统计套利', '基于协整/价差统计特性的中性策略',       'sc_arbitrage',      'public', 10)
ON CONFLICT DO NOTHING;

-- 标签：便于按主题跨层级筛选
INSERT INTO strategy_category_tags (category_id, tag) VALUES
    ('sc_trend',         '趋势'),
    ('sc_trend',         '择时'),
    ('sc_trend_ma',      '均线'),
    ('sc_trend_breakout','突破'),
    ('sc_mean_reversion','反转'),
    ('sc_mr_pairs',      '对冲'),
    ('sc_mr_pairs',      '统计'),
    ('sc_momentum',      '动量'),
    ('sc_momentum',      '轮动'),
    ('sc_momentum_cross','轮动'),
    ('sc_factor',        '因子'),
    ('sc_factor',        '选股'),
    ('sc_factor_value',  '基本面'),
    ('sc_arbitrage',     '套利'),
    ('sc_arbitrage',     '对冲'),
    ('sc_arb_stat',      '统计'),
    ('sc_ml',            'AI'),
    ('sc_ml',            '预测')
ON CONFLICT (category_id, tag) DO NOTHING;
