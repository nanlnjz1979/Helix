package com.helix.quant.admin;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 组合数据集（dataset bundle）的登记契约。
 *
 * <p>组合包把多个叶数据集的 {@code datasetId + version + manifestHash} 冻结成
 * 一个不可变引用集合，让 Helix 只登记一个入口就能获得整套数据。它本身不含
 * 行情表，也不带执行能力——展开为「一个主行情 + 若干辅助数据集」发生在回测
 * 准入阶段（见 {@code DatasetExecutionAdmission}）。</p>
 *
 * <p>因此这里的校验只关心三件事：组合包身份自洽、成员集合精确、覆盖区间等于
 * 成员交集。执行能力校验仍由叶 Manifest 承担。</p>
 */
public final class DatasetBundleContract {
    /** 组合包来源类型。与 stockdata 生成的 bundle.json 一致。 */
    public static final String BUNDLE_SOURCE_TYPE = "dataset_bundle";
    /** 组合包契约版本。 */
    public static final String BUNDLE_SCHEMA_VERSION = "dataset-bundle-v1";
    /** 组合包存储模式。 */
    public static final String BUNDLE_STORAGE_MODE = "bundle";

    /** 必需成员：datasetId -> (角色, 市场)。市场为 null 表示不参与主行情选择。 */
    private static final Map<String, MemberSpec> REQUIRED_MEMBERS = Map.of(
            "cn-stock-daily", new MemberSpec("primaryStockDaily", "CN_A_SHARE"),
            "cn-etf-daily", new MemberSpec("primaryEtfDaily", "CN_A_ETF"),
            "cn-stock-dimensions", new MemberSpec("dimensions", null),
            "cn-sw-industry", new MemberSpec("industry", null),
            "cn-sw-congestion", new MemberSpec("congestion", null),
            "cn-index-daily", new MemberSpec("indexDaily", null),
            "cn-stock-financials", new MemberSpec("financials", null));

    /** 市场选择表：A 股与 ETF 各对应一个主行情成员。 */
    private static final Map<String, String> REQUIRED_MARKET_SELECTION = Map.of(
            "CN_A_SHARE", "cn-stock-daily",
            "CN_A_ETF", "cn-etf-daily");

    private DatasetBundleContract() {
    }

    private record MemberSpec(String role, String market) {
    }

    /**
     * 校验组合包登记请求。
     *
     * @param request 登记请求；{@code manifestJson} 承载组合包原文
     * @param mapper  用于重算规范化摘要
     * @throws AdminDatasetValidationException 任一契约不满足时抛出
     */
    public static void validate(DatasetAdminRequest request, ObjectMapper mapper) {
        Map<String, Object> bundle = request.manifestJson();
        require(bundle != null, "组合数据包不能为空");
        require(BUNDLE_SOURCE_TYPE.equals(text(bundle.get("sourceType"))),
                "组合包 sourceType 必须为 " + BUNDLE_SOURCE_TYPE);
        require(BUNDLE_SCHEMA_VERSION.equals(text(bundle.get("schemaVersion"))),
                "组合包 schemaVersion 必须为 " + BUNDLE_SCHEMA_VERSION);
        require(BUNDLE_STORAGE_MODE.equals(request.storageMode()),
                "组合包 storageMode 必须为 " + BUNDLE_STORAGE_MODE);
        require("bundle".equals(text(bundle.get("storageMode"))),
                "组合包 storageMode 必须为 bundle");

        requireMatches(bundle, "datasetId", request.id(), "组合包 datasetId 与数据集 ID 不一致");
        requireMatches(bundle, "releaseVersion", request.version(), "组合包 releaseVersion 与数据集版本不一致");

        LocalDate coverageStart = requireCoverage(bundle, request);
        LocalDate coverageEnd = requireCoverageEnd(bundle, request);
        if (coverageStart.isAfter(coverageEnd)) {
            throw new AdminDatasetValidationException("组合包 coverage 日期范围不合法");
        }

        List<Map<String, Object>> members = requireMembers(bundle);
        Map<String, Map<String, Object>> byId = requireExactMemberSet(members);
        requireMarketSelection(bundle);
        requireCommonCoverage(members, coverageStart, coverageEnd);
        requireQuality(bundle, members);

        // 成员 hash 是组合包的核心承诺：篡改成员即篡改组合身份
        for (Map<String, Object> member : members) {
            String memberId = text(member.get("datasetId"));
            String hash = text(member.get("manifestHash"));
            require(hash.startsWith("sha256:"), "组合包成员 " + memberId + " 的 manifestHash 格式不合法");
            require(text(member.get("version")) != null,
                    "组合包成员 " + memberId + " 缺少 version");
            require(text(member.get("role")) != null,
                    "组合包成员 " + memberId + " 缺少 role");
        }

        String expectedHash = ManifestHashing.sha256Excluding(bundle, "bundleHash", mapper);
        require(expectedHash.equals(request.manifestHash().trim()),
                "bundle hash 与组合包 JSON 不一致");
    }

    private static void requireQuality(Map<String, Object> bundle,
                                       List<Map<String, Object>> members) {
        String quality = text(bundle.get("qualityStatus"));
        require(quality != null, "组合包缺少 qualityStatus");
        require(!"blocked".equalsIgnoreCase(quality),
                "组合包质量状态为 blocked，不得登记");
        for (Map<String, Object> member : members) {
            String memberQuality = text(member.get("qualityStatus"));
            require(!"blocked".equalsIgnoreCase(memberQuality),
                    "组合包成员 " + text(member.get("datasetId")) + " 质量状态为 blocked");
        }
    }

    private static LocalDate requireCoverage(Map<String, Object> bundle,
                                             DatasetAdminRequest request) {
        Object coverageValue = bundle.get("coverage");
        require(coverageValue instanceof Map<?, ?>, "组合包缺少 coverage");
        Map<String, Object> coverage = castMap(coverageValue, "coverage");
        LocalDate start = parseDate(coverage.get("start"), "coverage.start");
        require(request.coverageStart() != null && request.coverageStart().equals(start),
                "组合包 coverage.start 与数据集覆盖开始日期不一致");
        return start;
    }

    private static LocalDate requireCoverageEnd(Map<String, Object> bundle,
                                                DatasetAdminRequest request) {
        Object coverageValue = bundle.get("coverage");
        Map<String, Object> coverage = castMap(coverageValue, "coverage");
        LocalDate end = parseDate(coverage.get("end"), "coverage.end");
        require(request.coverageEnd() != null && request.coverageEnd().equals(end),
                "组合包 coverage.end 与数据集覆盖结束日期不一致");
        return end;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> requireMembers(Map<String, Object> bundle) {
        Object membersValue = bundle.get("members");
        require(membersValue instanceof List<?>, "组合包缺少 members");
        Map<String, Map<String, Object>> members = new LinkedHashMap<>();
        for (Object item : (List<?>) membersValue) {
            require(item instanceof Map<?, ?>, "组合包 members 含非法条目");
            Map<String, Object> member = castMap(item, "members[]");
            String memberId = text(member.get("datasetId"));
            require(memberId != null, "组合包成员缺少 datasetId");
            require(members.put(memberId, member) == null,
                    "组合包成员重复: " + memberId);
        }
        return List.copyOf(members.values());
    }

    private static Map<String, Map<String, Object>> requireExactMemberSet(
            List<Map<String, Object>> members) {
        Map<String, Map<String, Object>> byId = new LinkedHashMap<>();
        for (Map<String, Object> member : members) {
            byId.put(text(member.get("datasetId")), member);
        }
        Set<String> missing = new LinkedHashSet<>(REQUIRED_MEMBERS.keySet());
        missing.removeAll(byId.keySet());
        require(missing.isEmpty(), "组合包缺少成员: " + missing);
        Set<String> unknown = new LinkedHashSet<>(byId.keySet());
        unknown.removeAll(REQUIRED_MEMBERS.keySet());
        require(unknown.isEmpty(), "组合包含未知成员: " + unknown);

        for (Map.Entry<String, MemberSpec> entry : REQUIRED_MEMBERS.entrySet()) {
            Map<String, Object> member = byId.get(entry.getKey());
            MemberSpec spec = entry.getValue();
            require(spec.role().equals(text(member.get("role"))),
                    "组合包成员 " + entry.getKey() + " 的 role 必须为 " + spec.role());
            String market = text(member.get("market"));
            if (spec.market() == null) {
                require(market == null,
                        "组合包成员 " + entry.getKey() + " 不应声明 market");
            } else {
                require(spec.market().equals(market),
                        "组合包成员 " + entry.getKey() + " 的 market 必须为 " + spec.market());
            }
        }
        return byId;
    }

    private static void requireMarketSelection(Map<String, Object> bundle) {
        Object selectionValue = bundle.get("marketSelection");
        require(selectionValue instanceof Map<?, ?>, "组合包缺少 marketSelection");
        Map<String, Object> selection = castMap(selectionValue, "marketSelection");
        require(REQUIRED_MARKET_SELECTION.equals(selection),
                "组合包 marketSelection 必须为 " + REQUIRED_MARKET_SELECTION);
    }

    /**
     * 组合包覆盖区间必须是成员交集：起点取成员最晚，终点取成员最早。
     * 取并集会让 Helix 允许使用尚未就绪的数据。
     */
    private static void requireCommonCoverage(List<Map<String, Object>> members,
                                              LocalDate coverageStart,
                                              LocalDate coverageEnd) {
        LocalDate latestStart = null;
        LocalDate earliestEnd = null;
        for (Map<String, Object> member : members) {
            Object coverageValue = member.get("coverage");
            require(coverageValue instanceof Map<?, ?>,
                    "组合包成员 " + text(member.get("datasetId")) + " 缺少 coverage");
            Map<String, Object> coverage = castMap(coverageValue, "members[].coverage");
            LocalDate start = parseDate(coverage.get("start"), "members[].coverage.start");
            LocalDate end = parseDate(coverage.get("end"), "members[].coverage.end");
            if (latestStart == null || start.isAfter(latestStart)) latestStart = start;
            if (earliestEnd == null || end.isBefore(earliestEnd)) earliestEnd = end;
        }
        require(latestStart != null && latestStart.equals(coverageStart),
                "组合包 coverage.start 必须等于成员覆盖的最晚开始日");
        require(earliestEnd != null && earliestEnd.equals(coverageEnd),
                "组合包 coverage.end 必须等于成员覆盖的最早结束日");
    }

    private static void requireMatches(Map<String, Object> bundle, String field,
                                       String expected, String message) {
        String actual = text(bundle.get(field));
        require(actual != null && actual.equals(expected), message);
    }

    private static LocalDate parseDate(Object value, String field) {
        String text = text(value);
        require(text != null, "组合包缺少 " + field);
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException exception) {
            throw new AdminDatasetValidationException("组合包 " + field + " 不是合法日期");
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Object value, String field) {
        return (Map<String, Object>) value;
    }

    private static String text(Object value) {
        if (value == null) return null;
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AdminDatasetValidationException(message);
    }
}
