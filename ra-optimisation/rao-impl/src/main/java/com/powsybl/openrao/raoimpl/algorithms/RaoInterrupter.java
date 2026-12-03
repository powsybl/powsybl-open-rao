/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.algorithms;

import com.powsybl.commons.report.ReportNode;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.raoapi.RaoInterruptedException;
import com.powsybl.openrao.raoimpl.reports.OpenRaoReports;

import java.util.function.Supplier;

/**
 * Utility class used throughout RAO algorithms to check for interruption signals and trigger early stopping.
 * <p>
 * It evaluates a boolean {@link Supplier} that indicates whether the ongoing optimization process should stop.
 * When an interruption is requested, calling {@link #throwIfMustInterrupt(ReportNode)} logs a warning, reports the event,
 * and throws a {@link RaoInterruptedException}.
 * <p>
 * If an exception is thrown while evaluating the supplier, it is reported and wrapped in an {@link OpenRaoException}.
 *
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
public class RaoInterrupter {

    private final Supplier<Boolean> mustStopSupplier;

    /**
     * Constructs a {@code RaoInterrupter} with the given stop condition supplier.
     *
     * @param mustStopSupplier a {@link Supplier} returning {@code true} when the computation should be interrupted,
     *                         or {@code false} otherwise
     */
    public RaoInterrupter(Supplier<Boolean> mustStopSupplier) {
        this.mustStopSupplier = mustStopSupplier;
    }

    /**
     * Evaluates the interruption supplier and throws a {@link RaoInterruptedException} if the computation must be interrupted.
     *
     * @param reportNode the report node used to record reports and logs
     * @throws RaoInterruptedException if the supplier returns {@code true}
     * @throws OpenRaoException        if an exception occurs during the evaluation of the stop condition supplier
     */
    public void throwIfMustInterrupt(ReportNode reportNode) {
        boolean mustStop;
        try {
            mustStop = mustStopSupplier.get();
        } catch (Exception e) {
            OpenRaoReports.reportErrorCheckingStopCondition(reportNode, e);
            throw new OpenRaoException("An error occurred while checking the RAO stop condition. Error was: " + e.getMessage(), e);
        }
        if (mustStop) {
            OpenRaoReports.reportRaoInterruption(reportNode);
            throw new RaoInterruptedException();
        }
    }
}
