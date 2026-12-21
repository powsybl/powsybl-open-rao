/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.result.extension;

import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.commons.Unit;
import com.powsybl.openrao.data.crac.api.cnec.VoltageCnec;
import com.powsybl.openrao.data.raoresult.api.extension.VoltageResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
class TimeCoupledVoltageResultTest {
    private static final OffsetDateTime TIMESTAMP_1 = OffsetDateTime.parse("2026-01-01T00:00Z");
    private static final OffsetDateTime TIMESTAMP_2 = OffsetDateTime.parse("2026-01-01T01:00Z");
    private static final OffsetDateTime TIMESTAMP_3 = OffsetDateTime.parse("2026-01-01T02:00Z");

    private VoltageResult voltageResult1;
    private VoltageResult voltageResult2;
    private TimeCoupledVoltageResult result;

    @BeforeEach
    void setUp() {
        VoltageCnec voltageCnec = mock(VoltageCnec.class);
        voltageResult1 = VoltageResult.builder()
            .addMeasurement(100.0, 110.0, null, voltageCnec, Unit.KILOVOLT)
            .build();
        voltageResult2 = VoltageResult.builder()
            .addMeasurement(200.0, 210.0, null, voltageCnec, Unit.KILOVOLT)
            .build();
        result = TimeCoupledVoltageResult.builder()
            .addVoltageResult(TIMESTAMP_2, voltageResult2)
            .addVoltageResult(TIMESTAMP_1, voltageResult1)
            .build();
    }

    @Test
    void testName() {
        assertEquals("time-coupled-voltage-results", result.getName());
    }

    @Test
    void testTimestamps() {
        assertEquals(List.of(TIMESTAMP_1, TIMESTAMP_2), result.getTimestamps());
    }

    @Test
    void testGetVoltageResult() {
        assertSame(voltageResult1, result.get(TIMESTAMP_1));
        assertSame(voltageResult2, result.get(TIMESTAMP_2));
        OpenRaoException exception = assertThrows(OpenRaoException.class, () -> result.get(TIMESTAMP_3));
        assertEquals("No result found for timestamp 2026-01-01T02:00:00Z", exception.getMessage());
    }

    @Test
    void testEmpty() {
        TimeCoupledVoltageResult empty = TimeCoupledVoltageResult.builder().build();
        assertTrue(empty.getTimestamps().isEmpty());
    }
}
