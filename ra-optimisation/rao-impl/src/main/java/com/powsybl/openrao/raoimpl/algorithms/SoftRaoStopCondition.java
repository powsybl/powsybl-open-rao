/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.algorithms;

import com.powsybl.openrao.raoapi.RaoInterruptionKind;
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
    public RaoInterruptionKind getInterruptionKind() {
        RaoInterruptionKind raoInterruptionKind = raoStopCondition.getInterruptionKind();
        if (hardStop) {
            return raoInterruptionKind == RaoInterruptionKind.DO_NOT_STOP ? RaoInterruptionKind.DO_NOT_STOP : RaoInterruptionKind.AS_SOON_AS_POSSIBLE;
        } else {
            return raoInterruptionKind == RaoInterruptionKind.AS_SOON_AS_POSSIBLE ? RaoInterruptionKind.AS_SOON_AS_POSSIBLE : RaoInterruptionKind.DO_NOT_STOP;
        }
    }
}
