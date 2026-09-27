import { compileArtifact, compileLogLines } from './strategyCompile';

test('formats diagnostics and hides the artifact when compile fails', () => {
  const result = {
    status: 'error',
    message: '禁止导入 os',
    diagnostics: [{ code: 'IMPORT_FORBIDDEN', message: '禁止导入 os', line: 1 }]
  };

  expect(compileLogLines(result)).toEqual(['禁止导入 os', '第 1 行 IMPORT_FORBIDDEN: 禁止导入 os']);
  expect(compileArtifact(result)).toBeNull();
});

test('builds the artifact from a successful compile', () => {
  const result = {
    status: 'success',
    codeHash: 'sha256:abc',
    entryPoint: 'qwesdk_callback_v1',
    symbols: ['initialize', 'handle_data'],
    diagnostics: [],
    message: '编译成功'
  };

  expect(compileArtifact(result)).toEqual({
    status: 'success',
    codeHash: 'sha256:abc',
    entryPoint: 'qwesdk_callback_v1',
    symbols: ['initialize', 'handle_data']
  });
});
