package com.helix.quant.factor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.helix.quant.entitlement.DatasetAuthorizationChecker;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcOperations;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FactorResearchServiceEventTest {
    @Test
    void progressEventPersistsWalkForwardWindowMetadataWithoutOverwritingSummary() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        Map<String, Object> run = new HashMap<>();
        run.put("celery_task_id", "celery-window-1");
        run.put("status", "running");
        run.put("callback_sequence", 0);
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of(run));
        List<String> updateSqls = new ArrayList<>();
        List<Object[]> updateArguments = new ArrayList<>();
        when(jdbc.update(anyString(), any(Object[].class))).thenAnswer(invocation -> {
            updateSqls.add(invocation.getArgument(0));
            updateArguments.add(Arrays.copyOfRange(invocation.getArguments(), 1, invocation.getArguments().length));
            return 1;
        });
        FactorResearchService service = new FactorResearchService(
                jdbc, mapper, new FactorExpressionValidator(mapper),
                mock(DatasetAuthorizationChecker.class), mock(ObjectProvider.class));

        service.acceptEvent("fr_window_1", Map.of(
                "runId", "fr_window_1",
                "eventId", "event-window-1",
                "sequence", 1,
                "type", "progress",
                "celeryTaskId", "celery-window-1",
                "payload", Map.of(
                        "progress", 63,
                        "stage", "validating_out_of_sample",
                        "currentWindow", 2,
                        "totalWindows", 4,
                        "candidateCount", 6)));

        int progressUpdate = -1;
        for (int index = 0; index < updateSqls.size(); index++) {
            if (updateSqls.get(index).contains("summary")) progressUpdate = index;
        }
        assertThat(progressUpdate).isGreaterThanOrEqualTo(0);
        assertThat(updateSqls.get(progressUpdate))
                .contains("COALESCE(summary", "jsonb_build_object('progressDetail'");
        assertThat(Arrays.stream(updateArguments.get(progressUpdate))
                .filter(String.class::isInstance)
                .map(String.class::cast))
                .anySatisfy(value -> assertThat(value)
                        .contains("\"currentWindow\":2", "\"totalWindows\":4", "\"candidateCount\":6"));
    }

    @Test
    void resultCallbackPreservesLastWalkForwardProgressDetail() {
        JdbcOperations jdbc = mock(JdbcOperations.class);
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        Map<String, Object> run = new HashMap<>();
        run.put("celery_task_id", "celery-result-1");
        run.put("status", "running");
        run.put("callback_sequence", 7);
        run.put("request_snapshot", Map.of());
        run.put("result", null);
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of(run));
        List<String> updateSqls = new ArrayList<>();
        when(jdbc.update(anyString(), any(Object[].class))).thenAnswer(invocation -> {
            updateSqls.add(invocation.getArgument(0));
            return 1;
        });
        FactorResearchService service = new FactorResearchService(
                jdbc, mapper, new FactorExpressionValidator(mapper),
                mock(DatasetAuthorizationChecker.class), mock(ObjectProvider.class));

        service.acceptResult("fr_result_1", Map.of(
                "runId", "fr_result_1",
                "status", "succeeded",
                "celeryTaskId", "celery-result-1",
                "summary", Map.of("annualizedReturn", 0.31),
                "warnings", List.of()));

        assertThat(updateSqls)
                .anySatisfy(sql -> assertThat(sql)
                        .contains("summary=COALESCE(summary", "result=?::jsonb"));
    }
}
