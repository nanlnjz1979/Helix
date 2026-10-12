import React from 'react';
import { useParams } from 'react-router-dom';
import StrategyEditor from '../components/StrategyEditor';

// 编辑策略：与「新建策略」共用同一套编辑器（components/StrategyEditor），只按 id 加载已有策略。
const StrategyEdit = () => {
  const { id } = useParams();
  return <StrategyEditor mode="edit" strategyId={id} />;
};

export default StrategyEdit;
