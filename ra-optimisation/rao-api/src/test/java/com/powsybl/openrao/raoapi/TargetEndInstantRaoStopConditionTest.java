/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoapi;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
class TargetEndInstantRaoStopConditionTest {
    @Test
    void testRaoInterruptedAfterOneSecond() throws InterruptedException {
        TargetEndInstantRaoStopCondition raoStopCondition = new TargetEndInstantRaoStopCondition(Instant.now().plusSeconds(1));

        assertEquals(RaoInterruptionKind.DO_NOT_STOP, raoStopCondition.getInterruptionKind());
        assertDoesNotThrow(raoStopCondition::checkNotStopped);

        // wait one second
        TimeUnit.SECONDS.sleep(1);

        assertEquals(RaoInterruptionKind.AS_SOON_AS_RESULTS_AVAILABLE, raoStopCondition.getInterruptionKind());
        assertDoesNotThrow(raoStopCondition::checkNotStopped);
    }
}
