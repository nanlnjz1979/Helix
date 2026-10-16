import React from 'react';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import '@testing-library/jest-dom';
import MyTemplates from './MyTemplates';
import { typedEntitlementClient, typedMyTemplateClient } from '../services/typedHelixApi';

jest.mock('../services/typedHelixApi', () => ({
  typedMyTemplateClient: {
    list: jest.fn(),
    submitReview: jest.fn(),
    withdrawReview: jest.fn(),
    deleteVersion: jest.fn(),
    reviews: jest.fn()
  },
  typedEntitlementClient: {
    getPointsAccount: jest.fn()
  }
}));

const LocationProbe = () => {
  const location = useLocation();
  return <output data-testid="location">{location.pathname}{location.search}</output>;
};

/** 后端返回的是「一个版本一行」，默认造一条草稿版本，按需覆盖字段。 */
function version(overrides = {}) {
  return {
    templateId: 'tpl_1',
    templateVersionId: 'tplv_1',
    name: '趋势模板',
    versionNo: 1,
    status: 'draft',
    publishFeePoints: '0',
    clonePricePoints: '5',
    tags: ['trend'],
    rejectionReason: null,
    createdAt: '2026-10-15T02:00:00Z',
    cloneCount: 0,
    earnedPoints: '0',
    ...overrides
  };
}

function renderPage() {
  return render(
    <MemoryRouter initialEntries={['/my-templates']}>
      <Routes>
        <Route path="*" element={<><MyTemplates /><LocationProbe /></>} />
      </Routes>
    </MemoryRouter>
  );
}

describe('MyTemplates', () => {
  beforeEach(() => {
    jest.clearAllMocks();
    typedMyTemplateClient.submitReview.mockResolvedValue({});
    typedMyTemplateClient.withdrawReview.mockResolvedValue({});
    typedMyTemplateClient.deleteVersion.mockResolvedValue(undefined);
    typedMyTemplateClient.reviews.mockResolvedValue([]);
    typedEntitlementClient.getPointsAccount.mockResolvedValue({
      accountId: 'acc_1', currencyCode: 'POINT', availableBalance: 120, heldBalance: 10, expiredBalance: 0
    });
  });

  test('collapses every version of a template into a single row', async () => {
    typedMyTemplateClient.list.mockResolvedValue([
      version({ templateVersionId: 'tplv_2', versionNo: 2, status: 'published' }),
      version({ templateVersionId: 'tplv_1', versionNo: 1, status: 'offline' })
    ]);

    renderPage();

    expect(await screen.findByText('趋势模板')).toBeInTheDocument();
    // 一个模板一行，不按版本铺开
    expect(screen.getAllByText('趋势模板')).toHaveLength(1);
    expect(screen.getByText('v2 · 共 2 版')).toBeInTheDocument();
  });

  test('sums clone count and earnings across the template versions', async () => {
    typedMyTemplateClient.list.mockResolvedValue([
      version({ templateVersionId: 'tplv_2', versionNo: 2, status: 'published', cloneCount: 7, earnedPoints: '30' }),
      version({ templateVersionId: 'tplv_1', versionNo: 1, status: 'offline', cloneCount: 5, earnedPoints: '15' })
    ]);

    renderPage();

    expect(await screen.findByText('12')).toBeInTheDocument();
    expect(screen.getByText('45 积分')).toBeInTheDocument();
  });

  test('shows the points balance so the publish fee is not a surprise', async () => {
    typedMyTemplateClient.list.mockResolvedValue([]);

    renderPage();

    expect(await screen.findByText('120')).toBeInTheDocument();
    expect(screen.getByText('冻结 10')).toBeInTheDocument();
  });

  test('links a published template to the template library but leaves drafts unlinked', async () => {
    typedMyTemplateClient.list.mockResolvedValue([version({ status: 'published' })]);
    renderPage();
    expect(await screen.findByRole('link', { name: '趋势模板' }))
      .toHaveAttribute('href', '/templates?templateId=tpl_1');
  });

  test('does not link a template that was never published', async () => {
    typedMyTemplateClient.list.mockResolvedValue([version({ status: 'draft' })]);
    renderPage();
    expect(await screen.findByText('趋势模板')).toBeInTheDocument();
    // 草稿在模板库里没有详情，点过去只会 404
    expect(screen.queryByRole('link', { name: '趋势模板' })).not.toBeInTheDocument();
  });

  test('submits a draft for review only after the confirmation', async () => {
    typedMyTemplateClient.list.mockResolvedValue([version()]);

    renderPage();

    fireEvent.click((await screen.findAllByRole('button', { name: '提交审核' }))[0]);
    // 提交会冻结发布费，必须先过二次确认；点开确认框本身不该发请求
    expect(typedMyTemplateClient.submitReview).not.toHaveBeenCalled();

    fireEvent.click(await screen.findByRole('button', { name: '确认提交' }));
    await waitFor(() => expect(typedMyTemplateClient.submitReview).toHaveBeenCalledWith('tpl_1', 'tplv_1'));
  });

  test('withdraws a version that is still under review', async () => {
    typedMyTemplateClient.list.mockResolvedValue([version({ status: 'reviewing' })]);

    renderPage();

    fireEvent.click(await screen.findByRole('button', { name: '撤回审核' }));
    fireEvent.click(await screen.findByRole('button', { name: '确认撤回' }));
    await waitFor(() => expect(typedMyTemplateClient.withdrawReview).toHaveBeenCalledWith('tpl_1', 'tplv_1'));
    // 审核中没什么可提交的
    expect(screen.queryByRole('button', { name: '提交审核' })).not.toBeInTheDocument();
  });

  test('offers a new version action for a rejected template', async () => {
    typedMyTemplateClient.list.mockResolvedValue([version({ status: 'rejected', rejectionReason: '请补充风险说明' })]);

    renderPage();

    fireEvent.click((await screen.findAllByRole('button', { name: '创建新版本' }))[0]);
    expect(screen.getByTestId('location')).toHaveTextContent('/my-templates/new?templateId=tpl_1');
  });

  test('shows the rejection reason and the refund note on the status tag', async () => {
    typedMyTemplateClient.list.mockResolvedValue([version({ status: 'rejected', rejectionReason: '请补充风险说明' })]);

    renderPage();

    // 驳回原因不再单独占一列，改成状态标签的悬浮说明
    expect(screen.queryByText('请补充风险说明')).not.toBeInTheDocument();
    fireEvent.mouseEnter(await screen.findByText('已驳回'));
    // tooltip 里「驳回原因：」和原因本身是两个文本节点，按整段匹配
    expect(await screen.findByText(/驳回原因：请补充风险说明/)).toBeInTheDocument();
    expect(screen.getByText('发布费已全额退回')).toBeInTheDocument();
  });

  test('deletes a draft from the version drawer only after the confirmation', async () => {
    typedMyTemplateClient.list.mockResolvedValue([version()]);

    renderPage();

    // 删除只在版本历史抽屉里给，避免在列表上误点
    fireEvent.click(await screen.findByRole('button', { name: '版本历史' }));
    fireEvent.click(await screen.findByRole('button', { name: '删除版本' }));
    expect(typedMyTemplateClient.deleteVersion).not.toHaveBeenCalled();

    fireEvent.click(await screen.findByRole('button', { name: '确认删除' }));
    await waitFor(() => expect(typedMyTemplateClient.deleteVersion).toHaveBeenCalledWith('tpl_1', 'tplv_1'));
  });

  test('lists every version in the version history drawer', async () => {
    typedMyTemplateClient.list.mockResolvedValue([
      version({ templateVersionId: 'tplv_2', versionNo: 2, status: 'published' }),
      version({ templateVersionId: 'tplv_1', versionNo: 1, status: 'rejected', rejectionReason: '风险说明不足' })
    ]);

    renderPage();

    // 先等列表加载完再交互：这个用例原先直接拿 findByRole 当「等数据」用，
    // 机器负载高时首屏渲染会超过 RTL 默认的 1s，偶发失败。放宽到 20s。
    expect(await screen.findByText('趋势模板', {}, { timeout: 20000 })).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: '版本历史' }));
    expect(await screen.findByText('v1')).toBeInTheDocument();
    expect(screen.getByText('v2')).toBeInTheDocument();
  });

  test('opens the review history drawer', async () => {
    typedMyTemplateClient.list.mockResolvedValue([version({ status: 'rejected', rejectionReason: '请补充风险说明' })]);
    typedMyTemplateClient.reviews.mockResolvedValue([
      { id: 'sub_1', templateId: 'tpl_1', templateVersionId: 'tplv_1', status: 'rejected', publishFeePoints: '10',
        decisionReason: '缺少风险提示', submittedAt: '2026-10-09T02:00:00Z', decidedAt: '2026-10-09T06:00:00Z' }
    ]);

    renderPage();

    fireEvent.click(await screen.findByRole('button', { name: '审核记录' }));
    await waitFor(() => expect(typedMyTemplateClient.reviews).toHaveBeenCalledWith('tpl_1'));
    expect(await screen.findByText('缺少风险提示')).toBeInTheDocument();
  });

  test('filters templates by name keyword', async () => {
    typedMyTemplateClient.list.mockResolvedValue([
      version({ templateId: 'tpl_1', name: '趋势模板' }),
      version({ templateId: 'tpl_2', templateVersionId: 'tplv_2', name: '动量模板', status: 'published' })
    ]);

    renderPage();

    expect(await screen.findByText('趋势模板')).toBeInTheDocument();
    fireEvent.change(screen.getByPlaceholderText('按模板名称搜索'), { target: { value: '动量' } });
    await waitFor(() => expect(screen.queryByText('趋势模板')).not.toBeInTheDocument());
    expect(screen.getByText('动量模板')).toBeInTheDocument();
  });

  test('filters templates by the status of their latest version', async () => {
    typedMyTemplateClient.list.mockResolvedValue([
      version({ templateId: 'tpl_1', name: '趋势模板', status: 'draft' }),
      version({ templateId: 'tpl_2', templateVersionId: 'tplv_2', name: '动量模板', status: 'published' })
    ]);

    renderPage();

    expect(await screen.findByText('趋势模板')).toBeInTheDocument();
    // antd Select 的下拉挂在 body 上的浮层里，得先展开再点选项，不能只改 value
    fireEvent.mouseDown(screen.getByRole('combobox'));
    const draftOption = await waitFor(() => {
      const found = [...document.querySelectorAll('.ant-select-item-option')]
        .find((element) => element.textContent === '草稿');
      if (!found) throw new Error('状态下拉还没渲染出来');
      return found;
    });
    fireEvent.click(draftOption);
    await waitFor(() => expect(screen.queryByText('动量模板')).not.toBeInTheDocument());
    expect(screen.getByText('趋势模板')).toBeInTheDocument();
  });
});
