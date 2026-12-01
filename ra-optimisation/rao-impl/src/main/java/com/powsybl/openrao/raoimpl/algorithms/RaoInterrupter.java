/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.algorithms;

import com.powsybl.openrao.commons.logs.OpenRaoLoggerProvider;
import com.powsybl.openrao.raoapi.RaoInterruptedException;

import java.util.function.Supplier;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
public class RaoInterrupter {

    private Supplier<Boolean> mustStopSupplier;

    public RaoInterrupter(Supplier<Boolean> mustStopSupplier) {
        this.mustStopSupplier = mustStopSupplier;
    }

    public void updateMustStopSupplier(Supplier<Boolean> mustStopSupplier) {
        this.mustStopSupplier = mustStopSupplier;
    }

    public void throwIfMustInterrupt() {
        if (mustStopSupplier.get()) {
            OpenRaoLoggerProvider.BUSINESS_WARNS.warn("RAO interruption.");
            throw new RaoInterruptedException();
        }
    }
}
