/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.inputs;

import java.util.Collections;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.TreeMap;

/**
 * Data computed once at the beginning of the optimization from the input network and read by all leaves.
 *
 * @author Enrico Bettiol {@literal <enrico.bettiol at artelys.com>}
 */
public record CounterTradeRuntimeData(Map<BorderKey, Double> initialBorderExchanges) {
    public CounterTradeRuntimeData {
        initialBorderExchanges = Collections.unmodifiableMap(new TreeMap<>(initialBorderExchanges));
    }

    public static CounterTradeRuntimeData empty() {
        return new CounterTradeRuntimeData(Map.of());
    }

    /** Exchange (MW) from the first to the second area of the border in the initial state, empty if unknown. */
    public OptionalDouble initialExchange(BorderKey border) {
        Double exchange = initialBorderExchanges.get(border);
        return exchange == null || exchange.isNaN() ? OptionalDouble.empty() : OptionalDouble.of(exchange);
    }
}
