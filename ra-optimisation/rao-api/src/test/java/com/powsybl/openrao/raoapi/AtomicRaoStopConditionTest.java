/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoapi;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
class AtomicRaoStopConditionTest {
    @Test
    void testUserManuallyInterruptsRao() {
        AtomicRaoStopCondition atomicRaoStopCondition = new AtomicRaoStopCondition();

        assertEquals(InterruptionKind.DO_NOT_STOP, atomicRaoStopCondition.shouldStop());
        assertDoesNotThrow(atomicRaoStopCondition::checkNotStopped);

        // user manually sets the soft stop condition
        atomicRaoStopCondition.sendSoftStopSignal();

        assertEquals(InterruptionKind.AS_SOON_AS_RESULTS_AVAILABLE, atomicRaoStopCondition.shouldStop());
        assertDoesNotThrow(atomicRaoStopCondition::checkNotStopped);

        // user manually sets the hard stop condition
        atomicRaoStopCondition.sendHardStopSignal();

        assertEquals(InterruptionKind.IMMEDIATE, atomicRaoStopCondition.shouldStop());
        RaoInterruptedException exception = assertThrows(RaoInterruptedException.class, atomicRaoStopCondition::checkNotStopped);
        assertEquals("RAO was interrupted.", exception.getMessage());
    }
}
