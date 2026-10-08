ALTER TABLE factor_definitions
    ADD COLUMN category VARCHAR(32) NOT NULL DEFAULT 'custom';

ALTER TABLE factor_definitions
    ADD CONSTRAINT ck_factor_definition_category
    CHECK (category IN ('trend', 'reversal', 'volatility', 'liquidity', 'size', 'custom'));

CREATE INDEX ix_factor_category ON factor_definitions(category, is_builtin, name);

UPDATE factor_definitions SET category = 'trend' WHERE factor_id IN ('factor_momentum_20', 'factor_momentum_60');
UPDATE factor_definitions SET category = 'reversal' WHERE factor_id IN ('factor_reversal_1', 'factor_reversal_5');
UPDATE factor_definitions SET category = 'volatility' WHERE factor_id = 'factor_volatility_20';
UPDATE factor_definitions SET category = 'liquidity' WHERE factor_id IN ('factor_avg_amount_20', 'factor_avg_turnover_20');

INSERT INTO factor_definitions (factor_id, owner_id, slug, name, description, category, is_builtin)
VALUES
    ('factor_momentum_120', NULL, 'momentum_120', '120 日动量', '收盘价相对 120 个交易日前的变化率', 'trend', TRUE),
    ('factor_reversal_20', NULL, 'reversal_20', '20 日反转', '最近 20 个交易日变化率取反', 'reversal', TRUE),
    ('factor_volatility_60', NULL, 'volatility_60', '60 日波动率', '日收益率过去 60 个交易日样本标准差', 'volatility', TRUE),
    ('factor_avg_amount_60', NULL, 'avg_amount_60', '60 日平均成交额', '过去 60 个交易日平均成交额', 'liquidity', TRUE),
    ('factor_avg_turnover_60', NULL, 'avg_turnover_60', '60 日平均换手率', '过去 60 个交易日平均换手率', 'liquidity', TRUE),
    ('factor_amount_change_20', NULL, 'amount_change_20', '20 日成交额变化率', '成交额相对 20 个交易日前的变化率', 'liquidity', TRUE),
    ('factor_turnover_change_20', NULL, 'turnover_change_20', '20 日换手率变化率', '换手率相对 20 个交易日前的变化率', 'liquidity', TRUE),
    ('factor_volume_change_20', NULL, 'volume_change_20', '20 日成交量变化率', '成交量相对 20 个交易日前的变化率', 'liquidity', TRUE),
    ('factor_close_ma_deviation_20', NULL, 'close_ma_deviation_20', '收盘价相对 20 日均线偏离', '收盘价相对 20 日均值的偏离程度', 'trend', TRUE),
    ('factor_avg_range_20', NULL, 'avg_range_20', '20 日平均振幅', '过去 20 个交易日最高价与最低价区间相对收盘价的平均值', 'volatility', TRUE)
ON CONFLICT (factor_id) DO NOTHING;

INSERT INTO factor_versions (version_id, factor_id, version_no, expression_json, dependencies, direction, allowed_usage, content_hash)
VALUES
    ('factor_momentum_120_v1', 'factor_momentum_120', 1, '{"op":"sub","left":{"op":"div","left":{"op":"field","name":"close"},"right":{"op":"lag","value":{"op":"field","name":"close"},"window":120}},"right":{"op":"literal","value":1.0}}', '["close"]', 'descending', '["historical_evaluation"]', 'sha256:builtin-momentum-120-v1'),
    ('factor_reversal_20_v1', 'factor_reversal_20', 1, '{"op":"negative","value":{"op":"sub","left":{"op":"div","left":{"op":"field","name":"close"},"right":{"op":"lag","value":{"op":"field","name":"close"},"window":20}},"right":{"op":"literal","value":1.0}}}', '["close"]', 'descending', '["historical_evaluation"]', 'sha256:builtin-reversal-20-v1'),
    ('factor_volatility_60_v1', 'factor_volatility_60', 1, '{"op":"rolling_std","value":{"op":"field","name":"returns"},"window":60}', '["returns"]', 'ascending', '["historical_evaluation"]', 'sha256:builtin-volatility-60-v1'),
    ('factor_avg_amount_60_v1', 'factor_avg_amount_60', 1, '{"op":"rolling_mean","value":{"op":"field","name":"amount"},"window":60}', '["amount"]', 'descending', '["historical_evaluation"]', 'sha256:builtin-avg-amount-60-v1'),
    ('factor_avg_turnover_60_v1', 'factor_avg_turnover_60', 1, '{"op":"rolling_mean","value":{"op":"field","name":"turnover"},"window":60}', '["turnover"]', 'descending', '["historical_evaluation"]', 'sha256:builtin-avg-turnover-60-v1'),
    ('factor_amount_change_20_v1', 'factor_amount_change_20', 1, '{"op":"sub","left":{"op":"div","left":{"op":"field","name":"amount"},"right":{"op":"lag","value":{"op":"field","name":"amount"},"window":20}},"right":{"op":"literal","value":1.0}}', '["amount"]', 'descending', '["historical_evaluation"]', 'sha256:builtin-amount-change-20-v1'),
    ('factor_turnover_change_20_v1', 'factor_turnover_change_20', 1, '{"op":"sub","left":{"op":"div","left":{"op":"field","name":"turnover"},"right":{"op":"lag","value":{"op":"field","name":"turnover"},"window":20}},"right":{"op":"literal","value":1.0}}', '["turnover"]', 'descending', '["historical_evaluation"]', 'sha256:builtin-turnover-change-20-v1'),
    ('factor_volume_change_20_v1', 'factor_volume_change_20', 1, '{"op":"sub","left":{"op":"div","left":{"op":"field","name":"volume"},"right":{"op":"lag","value":{"op":"field","name":"volume"},"window":20}},"right":{"op":"literal","value":1.0}}', '["volume"]', 'descending', '["historical_evaluation"]', 'sha256:builtin-volume-change-20-v1'),
    ('factor_close_ma_deviation_20_v1', 'factor_close_ma_deviation_20', 1, '{"op":"sub","left":{"op":"div","left":{"op":"field","name":"close"},"right":{"op":"rolling_mean","value":{"op":"field","name":"close"},"window":20}},"right":{"op":"literal","value":1.0}}', '["close"]', 'descending', '["historical_evaluation"]', 'sha256:builtin-close-ma-deviation-20-v1'),
    ('factor_avg_range_20_v1', 'factor_avg_range_20', 1, '{"op":"rolling_mean","value":{"op":"div","left":{"op":"sub","left":{"op":"field","name":"high"},"right":{"op":"field","name":"low"}},"right":{"op":"field","name":"close"}},"window":20}', '["close", "high", "low"]', 'ascending', '["historical_evaluation"]', 'sha256:builtin-avg-range-20-v1')
ON CONFLICT (version_id) DO NOTHING;
