/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.commons;

import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.inputs.BorderKey;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * @author Enrico Bettiol {@literal <enrico.bettiol at artelys.com>}
 */
class BorderKeyTest {
    @Test
    void keyIsTheSameWhateverTheOrderOfTheAreas() {
        assertEquals(BorderKey.of("BE", "FR"), BorderKey.of("FR", "BE"));
        assertEquals(BorderKey.of("BE", "FR").hashCode(), BorderKey.of("FR", "BE").hashCode());
    }

    @Test
    void firstIsTheSmallestId() {
        BorderKey key = BorderKey.of("FR", "BE");
        assertEquals("BE", key.first());
        assertEquals("FR", key.second());
    }

    @Test
    void differentBordersAreDifferentKeys() {
        assertNotEquals(BorderKey.of("BE", "FR"), BorderKey.of("BE", "ES"));
    }

    @Test
    void keysAreSortedByFirstThenSecond() {
        List<BorderKey> sorted = Stream.of(BorderKey.of("FR", "DE"), BorderKey.of("BE", "FR"), BorderKey.of("BE", "ES"))
                .sorted().toList();
        assertEquals(List.of(BorderKey.of("BE", "ES"), BorderKey.of("BE", "FR"), BorderKey.of("DE", "FR")), sorted);
    }
}
