/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoapi;

import com.powsybl.openrao.commons.logs.OpenRaoLoggerProvider;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
public interface RaoStopCondition {

    RaoInterruptionKind getInterruptionKind();

    /**
     * To be called at checkpoints; throws a dedicated exception if getInterruptionKind() is true
     */
    default void checkNotStopped() {
        if (getInterruptionKind() == RaoInterruptionKind.AS_SOON_AS_POSSIBLE) {
            OpenRaoLoggerProvider.BUSINESS_WARNS.warn("RAO interruption.");
            throw new RaoInterruptedException();
        }
    }

    RaoStopCondition NO_OP = () -> RaoInterruptionKind.DO_NOT_STOP;
}
