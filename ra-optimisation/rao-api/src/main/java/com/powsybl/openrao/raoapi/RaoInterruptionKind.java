/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoapi;

/**
 * Defines the different interruption kinds that can be returned by a {@link RaoStopCondition}.
 *
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
public enum RaoInterruptionKind {
    /**
     * The RAO process should continue running normally without interruption.
     */
    DO_NOT_STOP,

    /**
     * The RAO process should be stopped as soon as usable intermediate results are available.
     */
    AS_SOON_AS_RESULTS_AVAILABLE,

    /**
     * The RAO process should be stopped immediately at the earliest checkpoint,
     * even if no optimization results have been produced yet.
     */
    AS_SOON_AS_POSSIBLE
}
