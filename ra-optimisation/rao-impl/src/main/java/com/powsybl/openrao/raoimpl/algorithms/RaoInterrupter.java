/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.algorithms;

import com.powsybl.openrao.commons.logs.OpenRaoLoggerProvider;
import com.powsybl.openrao.raoapi.RaoInterruptedException;
import com.powsybl.openrao.raoapi.RaoInterruptionKind;
import com.powsybl.openrao.raoapi.RaoStopCondition;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
public class RaoInterrupter {

    private final RaoStopCondition raoStopCondition;
    private boolean hardStop;

    public RaoInterrupter(RaoStopCondition raoStopCondition) {
        this.raoStopCondition = raoStopCondition;
        this.hardStop = false;
    }

    public void setHardStop() {
        this.hardStop = true;
    }

    public void throwIfMustInterrupt() {
        if (mustInterrupt()) {
            OpenRaoLoggerProvider.BUSINESS_WARNS.warn("RAO interruption.");
            throw new RaoInterruptedException();
        }
    }

    private boolean mustInterrupt() {
        RaoInterruptionKind interruptionKind = raoStopCondition.getInterruptionKind();
        return interruptionKind != RaoInterruptionKind.DO_NOT_STOP && hardStop
            || interruptionKind == RaoInterruptionKind.AS_SOON_AS_POSSIBLE;
    }
}
