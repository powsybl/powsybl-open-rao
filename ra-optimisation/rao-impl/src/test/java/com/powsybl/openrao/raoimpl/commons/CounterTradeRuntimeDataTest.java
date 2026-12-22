/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.commons;

import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.inputs.BorderKey;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.inputs.CounterTradeRuntimeData;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Enrico Bettiol {@literal <enrico.bettiol at artelys.com>}
 */
class CounterTradeRuntimeDataTest {
    private static final BorderKey BE_FR = BorderKey.of("BE", "FR");

    @Test
    void emptyDataHasNoExchange() {
        CounterTradeRuntimeData data = CounterTradeRuntimeData.empty();
        assertTrue(data.initialBorderExchanges().isEmpty());
        assertTrue(data.initialExchange(BE_FR).isEmpty());
    }

    @Test
    void returnsTheInitialExchangeOfABorder() {
        CounterTradeRuntimeData data = new CounterTradeRuntimeData(Map.of(BE_FR, 1000.));
        assertEquals(1000., data.initialExchange(BorderKey.of("FR", "BE")).orElseThrow(), 1e-9);
    }

    @Test
    void nanIsNotAnExchange() {
        Map<BorderKey, Double> exchanges = new HashMap<>();
        exchanges.put(BE_FR, Double.NaN);
        assertTrue(new CounterTradeRuntimeData(exchanges).initialExchange(BE_FR).isEmpty());
    }

    @Test
    void absentBorderHasNoExchange() {
        CounterTradeRuntimeData data = new CounterTradeRuntimeData(Map.of(BE_FR, 1000.));
        assertTrue(data.initialExchange(BorderKey.of("ES", "FR")).isEmpty());
    }

    @Test
    void dataIsCopiedAndUnmodifiable() {
        Map<BorderKey, Double> source = new HashMap<>();
        source.put(BE_FR, 1000.);
        CounterTradeRuntimeData data = new CounterTradeRuntimeData(source);
        source.put(BorderKey.of("ES", "FR"), 50.);

        assertEquals(1, data.initialBorderExchanges().size());
        assertThrows(UnsupportedOperationException.class,
                () -> data.initialBorderExchanges().put(BorderKey.of("ES", "FR"), 50.));
    }
}
