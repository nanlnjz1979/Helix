import { combineReducers } from 'redux';
import authReducer from './authReducer';
import strategyReducer from './strategyReducer';

// 组合所有的reducer
const rootReducer = combineReducers({
  auth: authReducer,
  strategy: strategyReducer
});

export default rootReducer;