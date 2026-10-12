import React from 'react';
import StrategyEditor from '../components/StrategyEditor';

// 新建策略：与「编辑策略」共用同一套编辑器（components/StrategyEditor），mode=create 时不加载已有策略、保存走 create。
const StrategyCreate = () => <StrategyEditor mode="create" />;

export default StrategyCreate;
