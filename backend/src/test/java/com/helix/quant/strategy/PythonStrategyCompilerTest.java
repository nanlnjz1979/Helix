package com.helix.quant.strategy;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class PythonStrategyCompilerTest {
    @Test
    void removesClickHouseVariablesBeforeTheCompilerProcessStarts() {
        Map<String, String> environment = new HashMap<>();
        environment.put("QWESDK_CLICKHOUSE_URL", "http://clickhouse.internal");
        environment.put("PATH", "/usr/bin");

        PythonStrategyCompiler.scrubClickHouseEnvironment(environment);

        assertThat(environment).doesNotContainKey("QWESDK_CLICKHOUSE_URL");
        assertThat(environment).containsEntry("PATH", "/usr/bin");
    }

    @Test
    void compilesEditorSourceWithoutExecutingIt() {
        PythonStrategyCompiler compiler = compiler();
        assumeTrue(compiler.available(), "QWeSDK compile_strategy.py is not available");

        String code = "raise RuntimeError('executed')\n\ndef initialize(context):\n    pass\n\ndef handle_data(context, data):\n    pass\n";
        StrategyCompileResult result = compiler.compile(code, "qwesdk_callback_v1");

        assertThat(result.status()).isEqualTo("success");
        assertThat(result.symbols()).containsExactly("initialize", "handle_data");
        assertThat(result.codeHash()).startsWith("sha256:");
    }

    @Test
    void returnsSyntaxDiagnosticsFromThePythonCompiler() {
        PythonStrategyCompiler compiler = compiler();
        assumeTrue(compiler.available(), "QWeSDK compile_strategy.py is not available");

        StrategyCompileResult result = compiler.compile("def initialize(:\n    pass\n", "qwesdk_callback_v1");

        assertThat(result.status()).isEqualTo("error");
        assertThat(result.diagnostics()).isNotEmpty();
        assertThat(result.diagnostics().get(0).code()).isEqualTo("SYNTAX_ERROR");
        assertThat(result.diagnostics().get(0).line()).isEqualTo(1);
    }

    private static PythonStrategyCompiler compiler() {
        return new PythonStrategyCompiler(
                "python3",
                PythonStrategyCompiler.resolveRoot(null),
                new ObjectMapper(),
                Duration.ofSeconds(5));
    }
}
