package com.helix.quant.strategy;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StrategyServiceTest {
    @Test
    void calculatesSha256ForTheImmutableVersionCode() {
        StrategyRepository repository = mock(StrategyRepository.class);
        StrategyService service = new StrategyService(repository, new ObjectMapper());
        CreateStrategyRequest request = new CreateStrategyRequest(
                "均线策略", "趋势策略", "技术指标", runnableCode(), Map.of("window", 20));
        when(repository.create(eq("usr_1"), eq(request), eq("sha256:7c2d3c096bb0da3f933c039635c1703f91fa2188de1eaa1e72bd31a9ae706803")))
                .thenReturn(new StrategyCreated("st_1", "均线策略", "技术指标", "draft", "sv_1", 1,
                        "sha256:7c2d3c096bb0da3f933c039635c1703f91fa2188de1eaa1e72bd31a9ae706803", OffsetDateTime.now()));

        service.create("usr_1", request);

        verify(repository).create(eq("usr_1"), eq(request), eq("sha256:7c2d3c096bb0da3f933c039635c1703f91fa2188de1eaa1e72bd31a9ae706803"));
    }

    @Test
    void rejectsBlankCodeBeforeRepositoryWrite() {
        StrategyRepository repository = mock(StrategyRepository.class);
        StrategyService service = new StrategyService(repository, new ObjectMapper());

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.create("usr_1",
                        new CreateStrategyRequest("策略", "", "技术指标", " ", Map.of())))
                .isInstanceOf(StrategyValidationException.class)
                .hasMessageContaining("代码");
    }

    @Test
    void calculatesHashWhenSavingANewStrategyVersion() {
        StrategyRepository repository = mock(StrategyRepository.class);
        StrategyService service = new StrategyService(repository, new ObjectMapper());
        UpdateStrategyRequest request = new UpdateStrategyRequest(
                "均线策略 v2", "更新描述", "技术指标", runnableCode(), Map.of("window", 30));
        when(repository.update(eq("usr_1"), eq("st_1"), eq(request),
                eq("sha256:7c2d3c096bb0da3f933c039635c1703f91fa2188de1eaa1e72bd31a9ae706803")))
                .thenReturn(new StrategyUpdated("st_1", "均线策略 v2", "技术指标", "draft", "sv_2", 2,
                        "sha256:7c2d3c096bb0da3f933c039635c1703f91fa2188de1eaa1e72bd31a9ae706803", OffsetDateTime.now()));

        service.update("usr_1", "st_1", request);

        verify(repository).update(eq("usr_1"), eq("st_1"), eq(request),
                eq("sha256:7c2d3c096bb0da3f933c039635c1703f91fa2188de1eaa1e72bd31a9ae706803"));
    }

    @Test
    void rejectsCodeWithoutQweSdkCallbacksBeforeRepositoryWrite() {
        StrategyRepository repository = mock(StrategyRepository.class);
        StrategyService service = new StrategyService(repository, new ObjectMapper());

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.create("usr_1",
                        new CreateStrategyRequest("策略", "", "技术指标", "def strategy(context):\\n    pass\\n", Map.of())))
                .isInstanceOf(StrategyValidationException.class)
                .hasMessage("策略源码必须提供 initialize 和 handle_data");
        verify(repository, org.mockito.Mockito.never()).create(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyString());
    }

    private static String runnableCode() {
        return "def initialize(context):\n    pass\n\ndef handle_data(context, data):\n    pass\n";
    }
}
