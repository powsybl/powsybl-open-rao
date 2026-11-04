/*
 * Copyright (c) 2024, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.commons;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
public class SinglePointTemporalData<T> implements TemporalData<T> {
    private static final OffsetDateTime DEFAULT_TIMESTAMP = OffsetDateTime.MIN;

    private final T data;
    private final OffsetDateTime timestamp;

    public SinglePointTemporalData(T data) {
        this(data, DEFAULT_TIMESTAMP);
    }

    public SinglePointTemporalData(T data, OffsetDateTime timestamp) {
        this.timestamp = timestamp == null ? DEFAULT_TIMESTAMP : timestamp;
        this.data = data;
    }

    public Map<OffsetDateTime, T> getDataPerTimestamp() {
        return Map.of(timestamp, data);
    }

    public void put(OffsetDateTime timestamp, T data) {
        throw new OpenRaoException("SinglePointTemporalData is immutable.");
    }

    public <U> TemporalData<U> map(Function<T, U> function) {
        return new SinglePointTemporalData<>(function.apply(data), timestamp);
    }

    public <U> TemporalData<U> mapMultiThreading(Function<T, U> function, int parallelism) {
        return map(function);
    }

    public <U> Set<U> flatMap(Function<T, Set<U>> function) {
        return function.apply(data);
    }

    public void clear() {
        throw new OpenRaoException("SinglePointTemporalData is immutable.");
    }
}
