import React from 'react';
import { Table as AntTable, theme } from 'antd';
import './SkeletonTable.css';

const DEFAULT_ROWS = 6;

function columnLabel(column) {
  return typeof column?.title === 'string' ? column.title : '';
}

// 加载占位：保留表头，表体用扫光骨架条撑住布局，避免首屏空白或误显示空态。
function SkeletonTable({ columns = [], rows = DEFAULT_ROWS, size }) {
  const { token } = theme.useToken();
  const visible = columns.filter((column) => column && column.hidden !== true);
  const small = size === 'small';
  const cell = {
    padding: small ? '8px 12px' : '12px 16px',
    borderBottom: `1px solid ${token.colorBorderSecondary}`,
    textAlign: 'left',
  };
  const headCell = { ...cell, color: token.colorTextSecondary, fontWeight: 600, background: token.colorFillAlter };
  const bar = {
    display: 'block',
    height: small ? 12 : 14,
    borderRadius: 6,
    background: token.colorFillSecondary,
    position: 'relative',
    overflow: 'hidden',
  };
  return (
    <div className="skeleton-table" role="status" aria-busy="true" aria-live="polite" aria-label="加载中">
      <table>
        <colgroup>
          {visible.map((column, index) => (
            <col key={index} style={column.width ? { width: column.width } : undefined} />
          ))}
        </colgroup>
        <thead>
          <tr>
            {visible.map((column, index) => <th key={index} style={headCell}>{columnLabel(column)}</th>)}
          </tr>
        </thead>
        <tbody>
          {Array.from({ length: rows }).map((_, rowIndex) => (
            <tr key={rowIndex}>
              {visible.map((column, index) => (
                <td key={index} style={cell}><span className="skeleton-table-bar" style={bar} /></td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

/**
 * antd Table 的骨架屏包装：loading 时渲染表头 + 骨架行，否则原样渲染 Table。
 * 作为 `import Table from '.../components/SkeletonTable'` 直接替换 antd 的 Table 使用。
 */
export default function Table({ loading, columns, skeletonRows, ...rest }) {
  if (!loading) return <AntTable columns={columns} {...rest} />;
  return <SkeletonTable columns={columns} rows={skeletonRows ?? DEFAULT_ROWS} size={rest.size} />;
}
