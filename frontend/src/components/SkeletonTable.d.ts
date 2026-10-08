import type { ReactElement } from 'react';
import type { TableProps } from 'antd';

declare function Table<RecordType extends object = Record<string, unknown>>(
  props: TableProps<RecordType> & {
    loading?: boolean;
    skeletonRows?: number;
  }
): ReactElement;

export default Table;
