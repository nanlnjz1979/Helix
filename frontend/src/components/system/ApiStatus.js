import React, { useEffect, useState } from 'react';
import { typedHealthClient } from '../../services/typedHelixApi';

const initialState = { status: 'loading' };

function ApiStatus({ client = typedHealthClient }) {
  const [state, setState] = useState(initialState);

  useEffect(() => {
    let mounted = true;
    client.getLive()
      .then((response) => {
        if (mounted && response?.status === 'UP') {
          setState({ status: 'connected' });
        } else if (mounted) {
          setState({ status: 'unavailable' });
        }
      })
      .catch(() => {
        if (mounted) setState({ status: 'unavailable' });
      });

    return () => { mounted = false; };
  }, [client]);

  if (state.status === 'loading') {
    return <span role="status">正在检查服务连接</span>;
  }

  if (state.status === 'connected') {
    return <span role="status">服务连接正常</span>;
  }

  return (
    <span role="status">
      <span>服务暂不可用</span>
      <small>请稍后重试，历史页面仍可继续查看</small>
    </span>
  );
}

export default ApiStatus;
