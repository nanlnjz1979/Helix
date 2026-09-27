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

    private static TemplatePolicy policy() {
        return new TemplatePolicy(1, new BigDecimal("10"), BigDecimal.ZERO, new BigDecimal("100"), 8, 32,
                "published", null);
    }

    private static TemplateSubmissionRequest request() {
        return new TemplateSubmissionRequest("模板", null, "type_momentum", List.of("trend"), "low", "python",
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
}
