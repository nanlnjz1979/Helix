package com.helix.quant.backtest;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;

/**
 * 回测报告 HTML 渲染（包内工具，不可实例化）。
 *
 * <p>把结果 summary 中的指标渲染成一份自包含的中文报告（内联样式，无外部依赖）。
 * 输出对文本做 HTML 转义防注入；时间按 Asia/Shanghai 展示。某指标缺失时对应行不输出，
 * 整节无有效行则整节省略。</p>
 */
final class BacktestReportHtml {
    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private BacktestReportHtml() {
    }

    /** 渲染报告 HTML；{@code summary} 为 null 时按空指标处理。 */
    static String render(String runId, Map<String, Object> summary, OffsetDateTime generatedAt) {
        Map<String, Object> metrics = summary == null ? Map.of() : summary;
        StringBuilder html = new StringBuilder();
        html.append("<!doctype html><html lang=\"zh-CN\"><head><meta charset=\"utf-8\"><title>回测报告 ")
                .append(escape(runId)).append("</title><style>")
                .append("body{margin:0;background:#E8EDF2;color:#1A2332;font-family:\"PingFang SC\",\"Noto Sans SC\",\"Microsoft YaHei\",sans-serif}")
                .append("article{max-width:800px;margin:24px auto;background:#fff;border:1px solid #D5DCE6;padding:36px 40px 48px}")
                .append("h1{margin:0;font-size:28px;font-weight:600;line-height:1.3}")
                .append("h2{margin:28px 0 8px;font-size:15px;font-weight:600}")
                .append("p{margin:8px 0;font-size:14px;line-height:1.75}")
                .append(".meta{color:#5C6B7A;font-size:13px}")
                .append(".lead{font-size:15px}")
                .append("table{width:100%;border-collapse:collapse;font-size:13px}")
                .append("th{text-align:left;color:#5C6B7A;font-weight:600;border-bottom:1px solid #1A2332;padding:8px}")
                .append("td{border-bottom:1px solid #D5DCE6;padding:8px 8px;vertical-align:top}")
                .append("td.num{text-align:right;font-variant-numeric:tabular-nums;font-weight:600;white-space:nowrap}")
                .append("td.note{color:#5C6B7A}")
                .append(".up{color:#C7362F}.down{color:#1F7A4D}")
                .append("</style></head><body><article>")
                .append("<h1>回测报告</h1>")
                .append("<p class=\"meta\">任务 ID：").append(escape(runId));
        if (generatedAt != null) {
            html.append(" · ").append(escape(generatedAt.atZoneSameInstant(SHANGHAI).format(CLOCK)));
        }
        html.append("</p>");
        html.append("<h2>结论</h2><p class=\"lead\">").append(escape(conclusion(metrics))).append("</p>");
        section(html, "账户", "看整段回测的起点、终点，以及成交了多少笔。", new String[][]{
                row("期初资产", money(metrics, "startValue"), "", null),
                row("期末资产", money(metrics, "endValue"), "", null),
                row("总收益", money(metrics, "totalPnl"), "期末资产减去期初资产。", tone(number(metrics, "totalPnl"))),
                row("交易次数", count(metrics, "tradeCount"), "回测期间成交的笔数。", null)
        });
        section(html, "收益", "收益率只看起点和终点。年化按交易日折算，不到一年也会折成年化。", new String[][]{
                row("收益率", percent(metrics, "totalReturn"), "期末相对期初的涨跌。中间的起伏不改变这个数。", tone(number(metrics, "totalReturn"))),
                row("年化收益", percent(metrics, "annualizedReturn"), "把这段收益率折成按同样速度持续一年。", tone(number(metrics, "annualizedReturn"))),
                row("最大回撤", percent(metrics, "maxDrawdown"), "净值从高点跌到其后最低点的最大跌幅。越接近 0，跌得越浅。", tone(number(metrics, "maxDrawdown")))
        });
        section(html, "风险", "这些数描述跌得多深、抖得多厉害。它们本身不表示赚了还是亏了。", new String[][]{
                row("年化波动", percent(metrics, "annualizedVolatility"), "日收益的标准差折成一年。涨和跌都算进波动。", null),
                row("下行风险", percent(metrics, "downsideRisk"), "只把低于 0 的日收益拿来算波动，再折成一年。", null),
                row("历史 VaR", percent(metrics, "historicalVaR"), "日收益里最差的大约 5% 那一档。大约每 20 个交易日会有一天差到这个程度或更差。", tone(number(metrics, "historicalVaR"))),
                row("历史 CVaR", percent(metrics, "historicalCvar"), "落在最差 5% 里的那些交易日的平均亏损。通常比 VaR 更严。", tone(number(metrics, "historicalCvar")))
        });
        section(html, "风险调整", "把收益和它付出的波动放在一起。无风险利率按 0。", new String[][]{
                row("夏普比率", ratio(metrics, "sharpeRatio"), "日收益的平均值除以日收益的波动，再折成一年。大于 0 表示这段平均是赚的。", null),
                row("索提诺", ratio(metrics, "sortinoRatio"), "算法和夏普相同，分母只用下行风险。上涨造成的抖动不会拉低这个比率。", null),
                row("卡玛", ratio(metrics, "calmarRatio"), "年化收益除以最大回撤的绝对值。年化越高、回撤越浅，这个数越大。", null),
                row("Omega", ratio(metrics, "omegaRatio"), "高于 0 的日收益之和，除以低于 0 的日收益绝对值之和。大于 1 表示赚钱的天数在金额上盖过亏钱的天。", null),
                row("尾部比率", ratio(metrics, "tailRatio"), "最好的大约 5% 日收益，相对最差的大约 5% 的倍数。大于 1 表示最好的日子幅度更大。", null),
                row("收益稳定性", ratio(metrics, "returnStability"), "把累计净值取对数后对时间做直线拟合。越接近 1，净值越像一条直线。", null)
        });
        section(html, "相对基准", "基准是沪深300。捕获比等于 1，表示和基准同样快。", new String[][]{
                row("区间基准", percent(metrics, "benchmarkReturn"), "基准在回测整段的涨跌，和收益率同一种口径，可以直接相减。", tone(number(metrics, "benchmarkReturn"))),
                row("区间超额", percent(metrics, "excessReturn"), "收益率减去区间基准。这里没有按年折算，也没有做回归。", tone(number(metrics, "excessReturn"))),
                row("年化 Alpha", percent(metrics, "alpha"), "扣除跟着基准涨跌的部分之后，策略一年大约还多赚多少。", tone(number(metrics, "alpha"))),
                row("Beta", ratio(metrics, "beta"), "1 表示和基准同向、幅度相近；大于 1 表示涨跌被放大；接近 0 表示关系很弱。", null),
                row("超额夏普", ratio(metrics, "excessSharpe"), "每天比基准多出来的收益，再按夏普的算法来算。它不是年化 Alpha。", null),
                row("上涨捕获", ratio(metrics, "upCapture"), "只看基准上涨的交易日。1 表示跟得一样快，大于 1 表示涨得更多。", null),
                row("下跌捕获", ratio(metrics, "downCapture"), "只看基准下跌的交易日。小于 1 表示跌得更少。", null),
                row("上下捕获比", ratio(metrics, "upDownCapture"), "上涨捕获除以下跌捕获。大于 1 表示涨的时候跟得多、跌的时候跟得少。", null)
        });
        html.append("<h2>怎么读</h2><p>").append(escape(reading(metrics))).append("</p>");
        html.append("<p class=\"meta\">").append(escape(convention(metrics))).append("</p>");
        html.append("</article></body></html>");
        return html.toString();
    }

    private static void section(StringBuilder html, String title, String lead, String[][] rows) {
        boolean any = false;
        for (String[] row : rows) {
            if (row != null) any = true;
        }
        if (!any) return;
        html.append("<h2>").append(escape(title)).append("</h2><p>").append(escape(lead)).append("</p>");
        html.append("<table><thead><tr><th>指标</th><th>数值</th><th>含义</th></tr></thead><tbody>");
        for (String[] row : rows) {
            if (row == null) continue;
            html.append("<tr><td>").append(escape(row[0])).append("</td><td class=\"num");
            if (!row[3].isEmpty()) html.append(' ').append(row[3]);
            html.append("\">").append(escape(row[1])).append("</td><td class=\"note\">").append(escape(row[2])).append("</td></tr>");
        }
        html.append("</tbody></table>");
    }

    private static String[] row(String label, String value, String note, String tone) {
        if (value == null) return null;
        return new String[]{label, value, note, tone == null ? "" : tone};
    }

    private static String conclusion(Map<String, Object> metrics) {
        Double totalReturn = number(metrics, "totalReturn");
        Double start = number(metrics, "startValue");
        Double end = number(metrics, "endValue");
        if (totalReturn == null || start == null || end == null) {
            return "这次结果里没有完整的起点、终点和收益率，下面只列出已经算出来的指标。";
        }
        StringBuilder text = new StringBuilder();
        text.append("策略从 ").append(money(start)).append(" 做到 ").append(money(end))
                .append("，区间收益率 ").append(percent(totalReturn)).append("。");
        Double annualized = number(metrics, "annualizedReturn");
        if (annualized != null) {
            text.append("按 ").append(days(metrics)).append(" 个交易日折算，年化收益 ").append(percent(annualized)).append("。");
        }
        Double benchmark = number(metrics, "benchmarkReturn");
        Double excess = number(metrics, "excessReturn");
        if (benchmark != null && excess != null) {
            text.append("同期基准涨跌 ").append(percent(benchmark)).append("，区间超额 ").append(percent(excess)).append("。");
        }
        Double drawdown = number(metrics, "maxDrawdown");
        Double sharpe = number(metrics, "sharpeRatio");
        if (drawdown != null && sharpe != null) {
            text.append("最大回撤 ").append(percent(drawdown)).append("，夏普比率 ").append(ratio(sharpe)).append("。");
        }
        return text.toString();
    }

    private static String reading(Map<String, Object> metrics) {
        StringBuilder text = new StringBuilder();
        Double beta = number(metrics, "beta");
        if (beta != null) {
            text.append("Beta ").append(ratio(beta)).append("，");
            if (beta < 0) text.append("策略经常和基准反向。");
            else if (beta < 0.4) text.append("和基准的同向关系弱，收益主要不是跟着指数走出来的。");
            else if (beta <= 1.2) text.append("日涨跌和基准同向，幅度接近。");
            else text.append("涨跌比基准更猛。");
        }
        Double alpha = number(metrics, "alpha");
        if (alpha != null) {
            text.append("年化 Alpha ").append(percent(alpha)).append("，这是扣除跟着基准涨跌的部分之后，按一年估算还多出来的收益。");
        }
        Double up = number(metrics, "upCapture");
        Double down = number(metrics, "downCapture");
        if (up != null && down != null) {
            text.append("基准上涨时，策略捕获 ").append(ratio(up)).append("；下跌时捕获 ").append(ratio(down)).append("。");
            Double upDown = number(metrics, "upDownCapture");
            if (upDown != null) {
                text.append("上下捕获比 ").append(ratio(upDown));
                text.append(upDown > 1 ? "，涨的时候跟得多、跌的时候跟得少。" : "，涨的时候跟上的比例不及跌的时候。");
            }
        }
        Double drawdown = number(metrics, "maxDrawdown");
        Double calmar = number(metrics, "calmarRatio");
        if (drawdown != null && calmar != null) {
            text.append("最大回撤 ").append(percent(drawdown)).append("，卡玛 ").append(ratio(calmar)).append("。");
            if (Math.abs(drawdown) < 0.10) text.append("回撤不深，所以这个比率高。");
        }
        Double trades = number(metrics, "tradeCount");
        if (trades != null) text.append("期间成交 ").append(count(trades)).append(" 笔。");
        if (text.isEmpty()) return "现有指标还不够对照基准和回撤，报告只保留上面已经列出的数字。";
        return text.toString();
    }

    private static String convention(Map<String, Object> metrics) {
        Double rate = number(metrics, "riskFreeRate");
        String rateText = rate == null ? "0" : ratio(rate);
        return "口径：无风险利率 " + rateText + "，一年按 " + days(metrics) + " 个交易日。基准为沪深300。";
    }

    private static String days(Map<String, Object> metrics) {
        Double days = number(metrics, "annualizationDays");
        return days == null ? "252" : count(days);
    }

    private static String money(Map<String, Object> metrics, String key) {
        Double value = number(metrics, key);
        return value == null ? null : money(value);
    }

    private static String money(double value) {
        return String.format(Locale.CHINA, "%,.2f", value);
    }

    private static String percent(Map<String, Object> metrics, String key) {
        Double value = number(metrics, key);
        return value == null ? null : percent(value);
    }

    private static String percent(double value) {
        return String.format(Locale.ROOT, "%.2f%%", value * 100);
    }

    private static String ratio(Map<String, Object> metrics, String key) {
        Double value = number(metrics, key);
        return value == null ? null : ratio(value);
    }

    private static String ratio(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private static String count(Map<String, Object> metrics, String key) {
        Double value = number(metrics, key);
        return value == null ? null : count(value);
    }

    private static String count(double value) {
        return String.format(Locale.ROOT, "%.0f", value);
    }

    private static String tone(Double value) {
        if (value == null || value == 0) return "";
        return value > 0 ? "up" : "down";
    }

    private static Double number(Map<String, Object> metrics, String key) {
        Object value = metrics.get(key);
        if (!(value instanceof Number number)) return null;
        double parsed = number.doubleValue();
        if (Double.isNaN(parsed) || Double.isInfinite(parsed)) return null;
        return parsed;
    }

    private static String escape(String value) {
        return value == null ? "" : value.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }
}
