package com.helix.quant.backtest;

import java.util.Optional;

/**
 * 产物对象存储读取端口。
 *
 * <p>抽象回测产物字节的读取，屏蔽具体后端（S3 或不可用占位实现）。实现可关闭以释放
 * 连接资源；默认 {@link #close()} 为空操作，适配无连接可释放的实现。</p>
 */
public interface ArtifactStoragePort extends AutoCloseable {
    /** 读取指定产物内容；对象不存在或不可读时返回 {@link Optional#empty()}。 */
    Optional<ArtifactContent> read(BacktestArtifact artifact);

    @Override
    default void close() {
    }
}
