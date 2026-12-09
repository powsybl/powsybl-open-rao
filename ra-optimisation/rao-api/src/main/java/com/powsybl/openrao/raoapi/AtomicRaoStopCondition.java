/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoapi;

import com.google.common.util.concurrent.Atomics;

import java.util.concurrent.atomic.AtomicReference;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
public class AtomicRaoStopCondition implements RaoStopCondition {
    private final AtomicReference<RaoInterruptionKind> atomicInterruptionKind;

    public AtomicRaoStopCondition() {
        this.atomicInterruptionKind = Atomics.newReference(RaoInterruptionKind.DO_NOT_STOP);
    }

    @Override
    public RaoInterruptionKind getInterruptionKind() {
        return atomicInterruptionKind.get();
    }

    public void sendStopSignal(RaoInterruptionKind kind) {
        atomicInterruptionKind.set(kind);
    }
}
