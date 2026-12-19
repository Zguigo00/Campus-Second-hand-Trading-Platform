package com.campus.trading.common.api;

import java.util.List;

public record PageResult<T>(
        List<T> records,
        long total,
        long page,
        long size
) { }
