package com.helix.quant.template;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JdbcTemplateSubmissionRepositoryTest {
    @Test
    void insertsDraftUsingPolicyIdLookupInsteadOfNumericVersionNumber() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);

        new JdbcTemplateSubmissionRepository(jdbc, new ObjectMapper()).createDraft(
                "user_1", request(), policy());

        var sql = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(jdbc, org.mockito.Mockito.times(2)).update(sql.capture(), any(Object[].class));
        assertThat(sql.getAllValues().get(1))
                .contains("policy_version_id")
                .contains("SELECT id FROM template_policy_versions WHERE version_no = ?");
    }

    @Test
    void submitsDraftAndMapsTagsWithoutStaticInstanceAccessError() throws Exception {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenAnswer(invocation -> {
                    RowMapper<?> mapper = invocation.getArgument(1);
                    return List.of(mapper.mapRow(draftRow(), 0));
                });
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);

        TemplateSubmissionResponse response = new JdbcTemplateSubmissionRepository(jdbc, new ObjectMapper())
                .submitReview("user_1", "tpl_1", "tplv_1", policy());

        assertThat(response.status()).isEqualTo("reviewing");
        assertThat(response.tags()).containsExactly("trend", "quality");
    }

    @Test
    void withdrawsReviewingVersionAndClearsPendingSubmissionRecord() throws Exception {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenAnswer(invocation -> {
                    RowMapper<?> mapper = invocation.getArgument(1);
                    return List.of(mapper.mapRow(rowWithStatus("reviewing"), 0));
                });
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);

        TemplateSubmissionResponse response = new JdbcTemplateSubmissionRepository(jdbc, new ObjectMapper())
                .withdrawReview("user_1", "tpl_1", "tplv_1");

        assertThat(response.status()).isEqualTo("draft");
        var sql = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(jdbc, org.mockito.Mockito.times(2)).update(sql.capture(), any(Object[].class));
        assertThat(sql.getAllValues().get(0))
                .contains("status = 'draft'")
                .contains("publish_fee_points = 0");
        // 待审记录必须删掉，否则 template_version_id 的唯一约束会挡住这个版本再次提交审核
        assertThat(sql.getAllValues().get(1))
                .contains("DELETE FROM template_review_submissions")
                .contains("status = 'reviewing'");
    }

    @Test
    void refusesToDeleteAVersionThatIsAlreadyPublished() throws Exception {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenAnswer(invocation -> {
                    RowMapper<?> mapper = invocation.getArgument(1);
                    return List.of(mapper.mapRow(rowWithStatus("published"), 0));
                });

        assertThatThrownBy(() -> new JdbcTemplateSubmissionRepository(jdbc, new ObjectMapper())
                .deleteVersion("user_1", "tpl_1", "tplv_1"))
                .isInstanceOf(TemplateValidationException.class);

        verify(jdbc, org.mockito.Mockito.never()).update(anyString(), any(Object[].class));
    }

    @Test
    void deletesDraftAndDropsTemplateOnlyWhenNoVersionLeft() throws Exception {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenAnswer(invocation -> {
                    RowMapper<?> mapper = invocation.getArgument(1);
                    return List.of(mapper.mapRow(rowWithStatus("draft"), 0));
                });
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);

        new JdbcTemplateSubmissionRepository(jdbc, new ObjectMapper()).deleteVersion("user_1", "tpl_1", "tplv_1");

        var sql = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(jdbc, org.mockito.Mockito.times(3)).update(sql.capture(), any(Object[].class));
        assertThat(sql.getAllValues().get(0)).contains("DELETE FROM template_review_submissions");
        assertThat(sql.getAllValues().get(1)).contains("DELETE FROM template_versions");
        // 模板行只在没有版本残留时才删，否则会把同模板的其他版本一起带走
        assertThat(sql.getAllValues().get(2)).contains("DELETE FROM templates").contains("NOT EXISTS");
    }

    @Test
    void aggregatesCloneStatsForEachOwnedVersion() throws Exception {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenAnswer(invocation -> {
                    RowMapper<?> mapper = invocation.getArgument(1);
                    return List.of(mapper.mapRow(mineRow(), 0));
                });

        List<TemplateSubmissionResponse> mine = new JdbcTemplateSubmissionRepository(jdbc, new ObjectMapper())
                .findMine("user_1");

        assertThat(mine).hasSize(1);
        assertThat(mine.get(0).cloneCount()).isEqualTo(3L);
        assertThat(mine.get(0).earnedPoints()).isEqualByComparingTo("42");
        var sql = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), any(RowMapper.class), any(Object[].class));
        // 自克隆不算效果：作者自己克隆自己的模板没有实际收益
        assertThat(sql.getValue())
                .contains("FROM template_clone_transactions")
                .contains("NOT self_clone");
    }

    private static TemplatePolicy policy() {
        return new TemplatePolicy(1, new BigDecimal("10"), BigDecimal.ZERO, new BigDecimal("100"), 8, 32,
                "published", null);
    }

    private static TemplateSubmissionRequest request() {
        return new TemplateSubmissionRequest("模板", null, List.of("trend"), "low", "python",
                "qwesdk", "2.1", "print(1)", Map.of(), new BigDecimal("5"));
    }

    private static ResultSet draftRow() throws Exception {
        ResultSet row = mock(ResultSet.class);
        when(row.getInt("version_no")).thenReturn(1);
        when(row.getString("name")).thenReturn("模板");
        when(row.getString("clone_price_points")).thenReturn("5");
        when(row.getString("tags")).thenReturn("[\"trend\",\"quality\"]");
        when(row.getObject("created_at", OffsetDateTime.class))
                .thenReturn(OffsetDateTime.parse("2026-08-16T00:00:00Z"));
        when(row.getString("status")).thenReturn("draft");
        when(row.getString("rejection_reason")).thenReturn(null);
        return row;
    }

    /** 与 {@link #draftRow()} 同形，只把状态换掉（撤回/删除的测试按状态分流）。 */
    private static ResultSet rowWithStatus(String status) throws Exception {
        ResultSet row = draftRow();
        when(row.getString("status")).thenReturn(status);
        return row;
    }

    /** 「我的模板」列表行：已发布、被克隆 3 次、累计收益 42。 */
    private static ResultSet mineRow() throws Exception {
        ResultSet row = draftRow();
        when(row.getString("template_id")).thenReturn("tpl_1");
        when(row.getString("template_version_id")).thenReturn("tplv_1");
        when(row.getString("status")).thenReturn("published");
        when(row.getBigDecimal("publish_fee_points")).thenReturn(new BigDecimal("10"));
        when(row.getString("tags")).thenReturn("[\"trend\"]");
        when(row.getLong("clone_count")).thenReturn(3L);
        when(row.getBigDecimal("earned_points")).thenReturn(new BigDecimal("42"));
        return row;
    }
}
