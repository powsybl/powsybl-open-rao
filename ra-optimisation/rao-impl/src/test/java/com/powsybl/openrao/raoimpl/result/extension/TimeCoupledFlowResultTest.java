/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.result.extension;

import com.powsybl.iidm.network.TwoSides;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.commons.Unit;
import com.powsybl.openrao.data.crac.api.cnec.FlowCnec;
import com.powsybl.openrao.data.raoresult.api.extension.FlowResult;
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
class TimeCoupledFlowResultTest {
    private static final OffsetDateTime TIMESTAMP_1 = OffsetDateTime.parse("2026-01-01T00:00Z");
    private static final OffsetDateTime TIMESTAMP_2 = OffsetDateTime.parse("2026-01-01T01:00Z");
    private static final OffsetDateTime TIMESTAMP_3 = OffsetDateTime.parse("2026-01-01T02:00Z");

    private FlowResult flowResult1;
    private FlowResult flowResult2;
    private TimeCoupledFlowResult result;

    @BeforeEach
    void setUp() {
        FlowCnec flowCnec = mock(FlowCnec.class);
        flowResult1 = FlowResult.builder()
            .addFlowMeasurement(100.0, null, flowCnec, TwoSides.ONE, Unit.MEGAWATT)
            .build();
        flowResult2 = FlowResult.builder()
            .addFlowMeasurement(200.0, null, flowCnec, TwoSides.ONE, Unit.MEGAWATT)
            .build();
        result = TimeCoupledFlowResult.builder()
            .addFlowResult(TIMESTAMP_2, flowResult2)
            .addFlowResult(TIMESTAMP_1, flowResult1)
            .build();
    }

    @Test
    void testName() {
        assertEquals("time-coupled-flow-results", result.getName());
    }

    @Test
    void testTimestamps() {
        assertEquals(List.of(TIMESTAMP_1, TIMESTAMP_2), result.getTimestamps());
    }

    @Test
    void testGetFlowResult() {
        assertSame(flowResult1, result.get(TIMESTAMP_1));
        assertSame(flowResult2, result.get(TIMESTAMP_2));
        OpenRaoException exception = assertThrows(OpenRaoException.class, () -> result.get(TIMESTAMP_3));
        assertEquals("No result found for timestamp 2026-01-01T02:00:00Z", exception.getMessage());
    }

    @Test
    void testEmpty() {
        TimeCoupledFlowResult empty = TimeCoupledFlowResult.builder().build();
        assertTrue(empty.getTimestamps().isEmpty());
    }
}
