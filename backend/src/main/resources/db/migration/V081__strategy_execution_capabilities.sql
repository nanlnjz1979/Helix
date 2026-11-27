-- 策略执行能力：把「可回测」与「可模拟」拆成策略版本的显式元数据。
--
-- 回测是一次性连续执行，模拟盘是逐日推进。策略若没有声明跨日状态，模拟盘
-- 第二天无法恢复持仓/冷却期。execution_capabilities 冻结在策略版本上，回测
-- 创建时随 request_snapshot 一起冻结，模拟会话只读取快照，不再从用户面参数
-- schema 里猜。
ALTER TABLE strategy_versions
    ADD COLUMN IF NOT EXISTS execution_capabilities JSONB;

COMMENT ON COLUMN strategy_versions.execution_capabilities IS
    '策略执行能力（schemaVersion=1.0）：simulation.supported/stateOwnership/declaredStateKeys/requiredIndicatorDays/auxiliaryWarmupDays/blockers';

-- 存量版本批量回填：
--   1. 已在 parameter_schema 里声明 2.0 的版本，迁移为显式能力并保持可模拟；
--   2. 其余版本一律标记不可模拟，保留回测能力，避免把「回测能跑」误判成可模拟。
-- UPDATE 只处理 NULL，可重复执行（Flyway 重跑或手工补跑都安全）。
UPDATE strategy_versions
SET execution_capabilities = CASE
    WHEN parameter_schema->>'strategyStateContractVersion' = '2.0' THEN
        jsonb_build_object(
            'schemaVersion', '1.0',
            'simulation', jsonb_build_object(
                'supported', true,
                'stateContractVersion', '2.0',
                'stateOwnership',
                    CASE WHEN parameter_schema->>'stateOwnership' = 'platform'
                         THEN 'platform' ELSE 'strategy' END,
                'declaredStateKeys', COALESCE(parameter_schema->'declaredStateKeys', '[]'::jsonb),
                'requiredIndicatorDays',
                    COALESCE(NULLIF(parameter_schema->>'requiredIndicatorDays', '')::int, 0),
                'auxiliaryWarmupDays',
                    COALESCE(NULLIF(parameter_schema->>'auxiliaryWarmupDays', '')::int, 500),
                'blockers', '[]'::jsonb
            )
        )
    ELSE
        jsonb_build_object(
            'schemaVersion', '1.0',
            'simulation', jsonb_build_object(
                'supported', false,
                'stateContractVersion', NULL,
                'stateOwnership', 'none',
                'declaredStateKeys', '[]'::jsonb,
                'requiredIndicatorDays', 0,
                'auxiliaryWarmupDays', 500,
                'blockers', jsonb_build_array(jsonb_build_object(
                    'code', 'STATE_CONTRACT_MISSING',
                    'message', '策略版本未声明 strategyStateContractVersion=2.0，无法在模拟盘逐日恢复状态'
                ))
            )
        )
END
WHERE execution_capabilities IS NULL;
