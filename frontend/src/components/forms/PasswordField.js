import React, { useState } from 'react';
import { EyeInvisibleOutlined, EyeOutlined } from '@ant-design/icons';

export default function PasswordField({ className = '', ...inputProps }) {
  const [visible, setVisible] = useState(false);
  const wrapperClassName = ['public-password-field', className].filter(Boolean).join(' ');

  return (
    <span className={wrapperClassName}>
      <input {...inputProps} type={visible ? 'text' : 'password'} />
      <button
        type="button"
        className="public-password-toggle"
        aria-label={visible ? '隐藏密码' : '显示密码'}
        aria-pressed={visible}
        onClick={() => setVisible((current) => !current)}
      >
        {visible ? <EyeOutlined /> : <EyeInvisibleOutlined />}
      </button>
    </span>
  );
}
