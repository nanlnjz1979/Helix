package com.helix.quant.strategy;

import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StrategyServiceTest {
    @Test
    void delegatesOwnerScopedStrategyDeletionToRepository() {
        StrategyRepository repository = mock(StrategyRepository.class);
        StrategyService service = new StrategyService(repository);

        service.delete("usr_1", "st_1");

        verify(repository).softDelete("usr_1", "st_1");
    }

    @Test
    void rejectsDeletionWhenOwnerOrStrategyIdentifierIsBlank() {
        StrategyRepository repository = mock(StrategyRepository.class);
        StrategyService service = new StrategyService(repository);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.delete(" ", "st_1"))
                .isInstanceOf(StrategyValidationException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.delete("usr_1", " "))
                .isInstanceOf(StrategyValidationException.class);
        verify(repository, org.mockito.Mockito.never()).softDelete(
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void calculatesSha256ForTheImmutableVersionCode() {
        StrategyRepository repository = mock(StrategyRepository.class);
        StrategyService service = new StrategyService(repository);
        CreateStrategyRequest request = new CreateStrategyRequest(
                "均线策略", "趋势策略", "技术指标", runnableCode(), Map.of("window", 20));
        when(repository.create(eq("usr_1"), eq(request), eq("sha256:7c2d3c096bb0da3f933c039635c1703f91fa2188de1eaa1e72bd31a9ae706803")))
                .thenReturn(new StrategyCreated("st_1", "均线策略", "技术指标", "draft", "sv_1", 1,
                        "sha256:7c2d3c096bb0da3f933c039635c1703f91fa2188de1eaa1e72bd31a9ae706803", OffsetDateTime.now()));

        service.create("usr_1", request);

        verify(repository).create(eq("usr_1"), eq(request), eq("sha256:7c2d3c096bb0da3f933c039635c1703f91fa2188de1eaa1e72bd31a9ae706803"));
    }

    @Test
    void assignsSelectedCategoriesWhenCreating() {
        StrategyRepository repository = mock(StrategyRepository.class);
        StrategyService service = new StrategyService(repository);
        CreateStrategyRequest request = new CreateStrategyRequest(
                "均线策略", "", "技术指标", runnableCode(), Map.of(),
                java.util.List.of(" sc_trend ", "sc_ml", "sc_ml"));
        when(repository.create(eq("usr_1"), eq(request), anyString()))
                .thenReturn(new StrategyCreated("st_1", "均线策略", "技术指标", "draft", "sv_1", 1,
                        "sha256:fixture", OffsetDateTime.now()));

        service.create("usr_1", request);

        // 归一化：去空白 + 去重后写入归属
        verify(repository).replaceCategories("st_1", java.util.List.of("sc_trend", "sc_ml"), "usr_1");
    }

    @Test
    void doesNotTouchCategoriesWhenCreateOmitsThem() {
        StrategyRepository repository = mock(StrategyRepository.class);
        StrategyService service = new StrategyService(repository);
        CreateStrategyRequest request = new CreateStrategyRequest(
                "均线策略", "", "技术指标", runnableCode(), Map.of());
        when(repository.create(eq("usr_1"), eq(request), anyString()))
                .thenReturn(new StrategyCreated("st_1", "均线策略", "技术指标", "draft", "sv_1", 1,
                        "sha256:fixture", OffsetDateTime.now()));

        service.create("usr_1", request);

        verify(repository, org.mockito.Mockito.never())
                .replaceCategories(anyString(), org.mockito.ArgumentMatchers.anyList(), anyString());
    }

    @Test
    void replacesCategoriesOnUpdateWhenProvided() {
        StrategyRepository repository = mock(StrategyRepository.class);
        StrategyService service = new StrategyService(repository);
        UpdateStrategyRequest request = new UpdateStrategyRequest(
                "均线策略", "", "技术指标", runnableCode(), Map.of(), java.util.List.of("sc_trend"));
        when(repository.update(eq("usr_1"), eq("st_1"), eq(request), anyString()))
                .thenReturn(new StrategyUpdated("st_1", "均线策略", "技术指标", "draft", "sv_2", 2,
                        "sha256:fixture", OffsetDateTime.now()));

        service.update("usr_1", "st_1", request);

        verify(repository).replaceCategories("st_1", java.util.List.of("sc_trend"), "usr_1");
    }

    @Test
    void acceptsQweSdkScriptStrategyWithMainRuntimeEntrypoint() {
        StrategyRepository repository = mock(StrategyRepository.class);
        StrategyService service = new StrategyService(repository);
        String code = "import m\nFACTOR_STRATEGY = {}\ndef main(runtime):\n    return m.factor_strategy.v1(runtime, FACTOR_STRATEGY)\n";
        CreateStrategyRequest request = new CreateStrategyRequest(
                "因子动量策略", "", "technical", code, Map.of("strategyEntryPoint", "qwesdk_script_v1"));
        when(repository.create(eq("usr_1"), eq(request), anyString()))
                .thenReturn(new StrategyCreated("st_1", "因子动量策略", "technical", "draft", "sv_1", 1,
                        "sha256:fixture", OffsetDateTime.now()));

        service.create("usr_1", request);

        verify(repository).create(eq("usr_1"), eq(request), anyString());
    }

    @Test
    void rejectsQweSdkScriptStrategyWithoutMainRuntimeEntrypoint() {
        StrategyRepository repository = mock(StrategyRepository.class);
        StrategyService service = new StrategyService(repository);
        CreateStrategyRequest request = new CreateStrategyRequest(
                "因子动量策略", "", "technical", "def strategy(context):\n    pass\n",
                Map.of("strategyEntryPoint", "qwesdk_script_v1"));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.create("usr_1", request))
                .isInstanceOf(StrategyValidationException.class)
                .hasMessage("策略源码必须提供 main(runtime)");
        verify(repository, org.mockito.Mockito.never()).create(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void rejectsUnsupportedStrategyEntryPointBeforeRepositoryWrite() {
        StrategyRepository repository = mock(StrategyRepository.class);
        StrategyService service = new StrategyService(repository);
        CreateStrategyRequest request = new CreateStrategyRequest(
                "策略", "", "technical", runnableCode(), Map.of("strategyEntryPoint", "unknown_v1"));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.create("usr_1", request))
                .isInstanceOf(StrategyValidationException.class)
                .hasMessage("策略入口不受支持");
        verify(repository, org.mockito.Mockito.never()).create(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void rejectsBlankCodeBeforeRepositoryWrite() {
        StrategyRepository repository = mock(StrategyRepository.class);
        StrategyService service = new StrategyService(repository);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.create("usr_1",
                        new CreateStrategyRequest("策略", "", "技术指标", " ", Map.of())))
                .isInstanceOf(StrategyValidationException.class)
                .hasMessageContaining("代码");
    }

    @Test
    void calculatesHashWhenSavingANewStrategyVersion() {
        StrategyRepository repository = mock(StrategyRepository.class);
        StrategyService service = new StrategyService(repository);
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
        StrategyService service = new StrategyService(repository);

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
