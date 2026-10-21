import { combineReducers } from 'redux';
import authReducer from './authReducer';
import strategyReducer from './strategyReducer';
import tradingReducer from './tradingReducer';

// 组合所有的reducer
const rootReducer = combineReducers({
  auth: authReducer,
  strategy: strategyReducer,
  trading: tradingReducer
});

export default rootReducer;