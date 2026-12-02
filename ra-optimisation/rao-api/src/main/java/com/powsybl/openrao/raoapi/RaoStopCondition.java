/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoapi;

/**
 * Functional interface used to signal early interruption or stopping conditions to an ongoing RAO process.
 * <p>
 * Implementations provide the current {@link RaoInterruptionKind} indicating whether and how the
 * optimization should be interrupted. The possible interruption kinds are:
 * <ul>
 *     <li>{@link RaoInterruptionKind#DO_NOT_STOP}: the RAO execution proceeds normally without any interruption.</li>
 *     <li>{@link RaoInterruptionKind#AS_SOON_AS_RESULTS_AVAILABLE}: the RAO execution will stop as soon as usable
 *     intermediate results are available. If intermediate results are not yet available, the RAO continues running
 *     until the first set of valid results can be returned.</li>
 *     <li>{@link RaoInterruptionKind#AS_SOON_AS_POSSIBLE}: the RAO execution is stopped immediately at the next cancellation
 *     checkpoint, regardless of whether any intermediate results have been computed. If stopped before results are available,
 *     a default/empty result is returned.</li>
 * </ul>
 * <p>
 * <b>Important:</b> Implementations of {@code RaoStopCondition} (and specifically {@link #getInterruptionKind()})
 * <b>must not throw exceptions</b>. Any exception thrown during the evaluation of the stop condition shall be caught by
 * the RAO provider to exit the computation cleanly.
 *
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
@FunctionalInterface
public interface RaoStopCondition {

    /**
     * Returns the current interruption kind requested for the ongoing RAO process.
     * <p>
     * This method is polled regularly at various checkpoints during the RAO execution.
     * It must be non-blocking and <b>must not throw exceptions</b>.
     *
     * @return the {@link RaoInterruptionKind} indicating the desired interruption behavior
     */
    RaoInterruptionKind getInterruptionKind();

    /**
     * A default no-op stop condition that always returns {@link RaoInterruptionKind#DO_NOT_STOP},
     * allowing the RAO execution to run to full completion without interruption.
     */
    RaoStopCondition NO_OP = () -> RaoInterruptionKind.DO_NOT_STOP;
}
