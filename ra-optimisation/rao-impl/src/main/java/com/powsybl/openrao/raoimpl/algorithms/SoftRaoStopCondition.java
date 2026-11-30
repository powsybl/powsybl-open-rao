/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.algorithms;

import com.powsybl.openrao.raoapi.InterruptionKind;
import com.powsybl.openrao.raoapi.RaoStopCondition;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
public class SoftRaoStopCondition implements RaoStopCondition {

    private final RaoStopCondition raoStopCondition;
    private boolean hardStop;

    public SoftRaoStopCondition(RaoStopCondition raoStopCondition) {
        this.raoStopCondition = raoStopCondition;
        this.hardStop = false;
    }

    public void setHardStop() {
        this.hardStop = true;
    }

    @Override
    public InterruptionKind shouldStop() {
        InterruptionKind interruptionKind = raoStopCondition.shouldStop();
        if (hardStop) {
            return interruptionKind == InterruptionKind.DO_NOT_STOP ? InterruptionKind.DO_NOT_STOP : InterruptionKind.IMMEDIATE;
        } else {
            return interruptionKind == InterruptionKind.IMMEDIATE ? InterruptionKind.IMMEDIATE : InterruptionKind.DO_NOT_STOP;
        }
    }
}
