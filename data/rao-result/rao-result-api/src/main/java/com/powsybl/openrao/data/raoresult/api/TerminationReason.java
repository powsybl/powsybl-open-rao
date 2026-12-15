/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.raoresult.api;

/**
 * Indicates why and how the RAO execution terminated.
 *
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
public enum TerminationReason {
    /**
     * The RAO finished the computation process without any problem.
     */
    FINISHED,

    /**
     * The RAO process was interrupted early before any usable optimization results were produced.
     */
    INTERRUPTED_WITHOUT_RESULTS,

    /**
     * The RAO process was interrupted early after producing usable intermediate results.
     */
    INTERRUPTED_WITH_RESULTS
}
