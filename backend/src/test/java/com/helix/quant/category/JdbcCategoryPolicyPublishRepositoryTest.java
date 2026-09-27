package com.helix.quant.category;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.RowMapper;

import java.sql.ResultSet;
import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JdbcCategoryPolicyPublishRepositoryTest {
    @Test
    void marksPublishedPolicyEffectiveWithoutChangingPreviousVersion() throws Exception {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        ResultSet category = mock(ResultSet.class);
        when(category.getString("policy_version_id")).thenReturn("mcpv_1");
        when(category.getString("status")).thenReturn("active");
        ResultSet policy = mock(ResultSet.class);
        when(policy.getString("category_id")).thenReturn("cat_strategy_user");
        ResultSet noPublication = mock(ResultSet.class);
        when(noPublication.getString("id")).thenReturn(null);
        when(noPublication.getString("category_id")).thenReturn(null);
        when(noPublication.getString("policy_version_id")).thenReturn(null);
        when(noPublication.getString("previous_policy_version_id")).thenReturn(null);
        when(noPublication.getString("actor_id")).thenReturn(null);
        when(noPublication.getString("idempotency_key")).thenReturn(null);
        when(noPublication.getString("reason")).thenReturn(null);
        when(noPublication.getObject("published_at", OffsetDateTime.class)).thenReturn(null);

        doAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            RowMapper<?> mapper = invocation.getArgument(1);
            if (sql.contains("member_categories WHERE id")) return List.of(mapper.mapRow(category, 0));
            if (sql.contains("member_category_policy_versions WHERE id")) return List.of(mapper.mapRow(policy, 0));
            return List.of();
        }).when(jdbc).query(anyString(), any(RowMapper.class), any(Object[].class));
        doReturn(1).when(jdbc).update(anyString(), any(Object[].class));

        new JdbcCategoryPolicyPublishRepository(jdbc).publish(
                "usr_admin", "cat_strategy_user", "mcpv_2", "publish-1", "发布回测价格");

        var statements = org.mockito.ArgumentCaptor.forClass(String.class);
        org.mockito.Mockito.verify(jdbc, org.mockito.Mockito.times(4))
                .update(statements.capture(), any(Object[].class));
        assertThat(statements.getAllValues().get(2)).contains("effective_at");
    }
}
