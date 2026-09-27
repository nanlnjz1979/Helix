package com.helix.quant.strategy;

public record PageInfo(String nextCursor, boolean hasNext, int pageSize, long total) {
}
