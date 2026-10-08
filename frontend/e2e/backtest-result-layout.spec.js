const { test, expect } = require('@playwright/test');

test('scales the result layout with available width and colors cash flow by trade side', async ({ page }) => {
  const tradePageSizes = [];
  await page.addInitScript(() => {
    window.localStorage.setItem('token', 'result-layout-token');
    window.localStorage.setItem('user', JSON.stringify({ id: 'usr_result_layout' }));
  });

  await page.route('**/api/v1/**', async (route) => {
    const path = new URL(route.request().url()).pathname;
    let body = {};
    if (path.endsWith('/bt_layout')) {
      body = {
        runId: 'bt_layout',
        strategyVersionId: 'sv_layout_v3',
        requestSnapshot: {
          strategyName: '布局验收策略',
          strategyVersionNo: 3,
          dateRange: { start: '2024-01-01', end: '2024-01-02' }
        }
      };
    } else if (path.endsWith('/result')) {
      body = {
        runId: 'bt_layout',
        status: 'succeeded',
        summary: {},
        series: {
          equityCurve: [
            { date: '2024-01-01', normalizedValue: 1 },
            { date: '2024-01-02', normalizedValue: 1.05 }
          ],
          benchmarkCurve: [{ date: '2024-01-01', normalizedValue: 1 }],
          returnCandles: [{ date: '2024-01-01', open: 0, high: 0.02, low: 0, close: 0.01 }]
        },
        warnings: [],
        runtime: {}
      };
    } else if (path.endsWith('/billing')) {
      body = { status: 'pending' };
    } else if (path.endsWith('/trades')) {
      tradePageSizes.push(new URL(route.request().url()).searchParams.get('pageSize'));
      body = {
        items: [
          { tradeId: 'trade_buy', executedAt: '2024-01-01T09:30:00+08:00', symbol: '600000.SH', side: 'buy', quantity: 100, price: 10.25, netCashFlow: -1025 },
          { tradeId: 'trade_sell', executedAt: '2024-01-02T09:30:00+08:00', symbol: '000001.SZ', side: 'sell', quantity: 100, price: 11.2, netCashFlow: 1120 }
        ],
        nextCursor: 'cursor-next',
        hasNext: true
      };
    }

    await route.fulfill({ status: 200, json: body });
  });

  await page.goto('/backtests/bt_layout/result');
  await expect(page.getByRole('region', { name: '累计收益走势' })).toBeVisible();
  await expect(page.getByRole('heading', { name: '布局验收策略' })).toBeVisible();

  const chartCanvas = page.locator('.result-chart-stack canvas').first();
  const getChartWidths = () => page.evaluate(() => ({
    container: document.querySelector('.echarts-for-react').getBoundingClientRect().width,
    canvas: document.querySelector('.result-chart-stack canvas').getBoundingClientRect().width
  }));
  await expect.poll(async () => {
    const widths = await getChartWidths();
    return Math.abs(widths.container - widths.canvas);
  }).toBeLessThanOrEqual(2);
  const initialChartWidth = (await getChartWidths()).canvas;

  // The first viewport increase must resize the canvas even if it races chart initialization.
  await page.setViewportSize({ width: 1600, height: 1000 });
  await expect.poll(async () => (await getChartWidths()).container)
    .toBeGreaterThan(initialChartWidth + 80);
  await expect.poll(async () => {
    const widths = await getChartWidths();
    return Math.abs(widths.container - widths.canvas);
  }).toBeLessThanOrEqual(2);
  const wideChartWidth = (await getChartWidths()).canvas;

  const cashFlowColors = await page.evaluate(() => ({
    buy: getComputedStyle(document.querySelector('.result-trade-cashflow.buy')).color,
    sell: getComputedStyle(document.querySelector('.result-trade-cashflow.sell')).color
  }));
  expect(cashFlowColors).toEqual({ buy: 'rgb(199, 54, 47)', sell: 'rgb(31, 122, 77)' });

  const desktop = await page.evaluate(() => {
    const resultPage = document.querySelector('.result-page');
    const parent = resultPage.parentElement;
    const parentStyle = getComputedStyle(parent);
    const height = (selector) => Math.round(document.querySelector(selector).getBoundingClientRect().height);
    const width = (selector) => document.querySelector(selector).getBoundingClientRect().width;
    return {
      pageWidth: resultPage.getBoundingClientRect().width,
      availableWidth: parent.clientWidth - parseFloat(parentStyle.paddingLeft) - parseFloat(parentStyle.paddingRight),
      chartColumnWidth: width('.result-chart-stack'),
      detailsColumnWidth: width('.result-sheet'),
      charts: height('.result-chart-stack'),
      details: height('.result-sheet'),
      panelBottom: document.querySelector('.result-sheet').getBoundingClientRect().bottom,
      paginationBottom: document.querySelector('.result-sheet .result-pagination').getBoundingClientRect().bottom,
      paginationTop: document.querySelector('.result-sheet .result-pagination').getBoundingClientRect().top,
      contentOverflow: getComputedStyle(document.querySelector('.result-sheet .ant-tabs-content-holder')).overflowY
    };
  });

  expect(Math.abs(desktop.pageWidth - desktop.availableWidth)).toBeLessThanOrEqual(1);
  const chartColumnRatio = desktop.chartColumnWidth / (desktop.chartColumnWidth + desktop.detailsColumnWidth);
  expect(chartColumnRatio).toBeGreaterThan(0.63);
  expect(chartColumnRatio).toBeLessThan(0.67);
  expect(Math.abs(desktop.details - desktop.charts)).toBeLessThanOrEqual(1);
  expect(desktop.panelBottom - desktop.paginationBottom).toBeLessThanOrEqual(40);
  expect(desktop.paginationTop).toBeGreaterThan(desktop.panelBottom - 80);
  expect(desktop.contentOverflow).not.toBe('auto');
  expect(tradePageSizes).toContain('20');

  await page.setViewportSize({ width: 1400, height: 1000 });
  await expect.poll(async () => (await getChartWidths()).container)
    .toBeLessThan(wideChartWidth - 80);
  await expect.poll(async () => {
    const widths = await getChartWidths();
    return Math.abs(widths.container - widths.canvas);
  }).toBeLessThanOrEqual(2);
  const resizedChartWidth = await chartCanvas.evaluate((canvas) => canvas.getBoundingClientRect().width);
  expect(wideChartWidth - resizedChartWidth).toBeGreaterThan(80);

  await page.setViewportSize({ width: 1024, height: 900 });
  const narrow = await page.evaluate(() => {
    const top = (selector) => document.querySelector(selector).getBoundingClientRect().top;
    return {
      charts: top('.result-chart-stack'),
      details: top('.result-sheet'),
      viewportWidth: window.innerWidth,
      documentWidth: document.documentElement.scrollWidth
    };
  });

  expect(narrow.details).toBeGreaterThan(narrow.charts);
  expect(narrow.documentWidth).toBeLessThanOrEqual(narrow.viewportWidth);

  await page.setViewportSize({ width: 390, height: 844 });
  const mobile = await page.evaluate(() => ({
    viewportWidth: window.innerWidth,
    documentWidth: document.documentElement.scrollWidth,
    titleRight: document.querySelector('.result-heading h1').getBoundingClientRect().right,
    titleBottom: document.querySelector('.result-title-group').getBoundingClientRect().bottom,
    factsTop: document.querySelector('.result-facts').getBoundingClientRect().top,
    factsRight: document.querySelector('.result-facts').getBoundingClientRect().right,
    factRows: Array.from(document.querySelectorAll('.result-facts>div')).map((row) => ({
      labelRight: row.querySelector('dt').getBoundingClientRect().right,
      valueLeft: row.querySelector('dd').getBoundingClientRect().left
    }))
  }));
  expect(mobile.documentWidth).toBeLessThanOrEqual(mobile.viewportWidth);
  expect(mobile.titleRight).toBeLessThanOrEqual(mobile.viewportWidth);
  expect(mobile.factsRight).toBeLessThanOrEqual(mobile.viewportWidth);
  expect(mobile.factsTop).toBeGreaterThanOrEqual(mobile.titleBottom);
  expect(mobile.factRows.every(({ labelRight, valueLeft }) => labelRight <= valueLeft)).toBe(true);
});
