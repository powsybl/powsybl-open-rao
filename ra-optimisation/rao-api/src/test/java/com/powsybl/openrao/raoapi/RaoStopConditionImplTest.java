/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoapi;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
class RaoStopConditionImplTest {
    @Test
    void testUserManuallyInterruptsRao() {
        RaoStopConditionImpl raoStopConditionImpl = new RaoStopConditionImpl();
        assertEquals(RaoInterruptionKind.DO_NOT_STOP, raoStopConditionImpl.getInterruptionKind());

        // user manually sets the soft stop condition
        raoStopConditionImpl.sendStopSignal(RaoInterruptionKind.AS_SOON_AS_RESULTS_AVAILABLE);
        assertEquals(RaoInterruptionKind.AS_SOON_AS_RESULTS_AVAILABLE, raoStopConditionImpl.getInterruptionKind());

        // user manually sets the hard stop condition
        raoStopConditionImpl.sendStopSignal(RaoInterruptionKind.AS_SOON_AS_POSSIBLE);
        assertEquals(RaoInterruptionKind.AS_SOON_AS_POSSIBLE, raoStopConditionImpl.getInterruptionKind());
    }
}
