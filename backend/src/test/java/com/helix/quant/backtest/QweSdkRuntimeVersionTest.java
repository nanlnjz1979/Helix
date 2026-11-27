package com.helix.quant.backtest;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class QweSdkRuntimeVersionTest {

    @Test
    void pinsRunSpecRuntimeToInstalledWorkerSdkVersion() {
        // Worker 在策略执行前逐字比较 RunSpec 与镜像内的 qwesdk 包版本；
        // 不同步会让全部回测在 RUNTIME_VERSION_MISMATCH 处终止。
        // 镜像启动脚本会从 dist/ 安装最新 wheel；这里必须与已安装版本逐字一致。
        assertThat(QweSdkRuntimeVersion.CURRENT).isEqualTo("1.0.101");
    }
}
