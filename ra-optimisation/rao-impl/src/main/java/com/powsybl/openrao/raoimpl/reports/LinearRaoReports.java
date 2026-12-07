/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.reports;

import com.powsybl.commons.report.ReportNode;
import com.powsybl.openrao.raoapi.parameters.RaoParameters;
import com.powsybl.openrao.raoimpl.result.api.LinearOptimizationResult;

import static com.powsybl.commons.report.TypedValue.WARN_SEVERITY;
import static com.powsybl.openrao.commons.logs.OpenRaoLoggerProvider.TECHNICAL_LOGS;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
public final class LinearRaoReports {

    private LinearRaoReports() {
    }

    public static void reportInitialLinearRaoResults(final LinearOptimizationResult sensitivityAnalysisResult,
                                                     final int numberLoggedElementsDuringRao,
                                                     final RaoParameters parameters,
                                                     final ReportNode parentNode) {
        final String messageTemplate = "openrao.raoimpl.reportInitialLinearRaoResults";
        final String prefix = "[LinearRAO] Initial results: ";
        CommonReports.reportObjectiveFunctionResult(
            parentNode,
            messageTemplate,
            prefix,
            sensitivityAnalysisResult,
            sensitivityAnalysisResult,
            sensitivityAnalysisResult,
            parameters,
            numberLoggedElementsDuringRao
        );
    }

    public static void reportFinalLinearRaoResults(final LinearOptimizationResult sensitivityAnalysisResult,
                                                   final int numberLoggedElementsDuringRao,
                                                   final RaoParameters parameters,
                                                   final ReportNode parentNode) {
        final String messageTemplate = "openrao.raoimpl.reportFinalLinearRaoResults";
        final String prefix = "[LinearRAO] After global linear optimization: ";
        CommonReports.reportObjectiveFunctionResult(
            parentNode,
            messageTemplate,
            prefix,
            sensitivityAnalysisResult,
            sensitivityAnalysisResult,
            sensitivityAnalysisResult,
            parameters,
            numberLoggedElementsDuringRao
        );
    }

    public static void reportInfeasibleLinearRao(final ReportNode parentNode) {
        parentNode.newReportNode()
            .withMessageTemplate("openrao.raoimpl.reportInfeasibleLinearRao")
            .withSeverity(WARN_SEVERITY)
            .add();

        TECHNICAL_LOGS.warn(
            "[LinearRAO] The global MIP was infeasible, possibly due to time-coupled constraints that are incoherent/inconsistent or that cannot be met. Rolling back to initial situation."
        );
    }

    public static void reportUnoptimizedLinearRaoResults(final LinearOptimizationResult sensitivityAnalysisResult,
                                                         final int numberLoggedElementsDuringRao,
                                                         final RaoParameters parameters,
                                                         final ReportNode parentNode) {
        final String messageTemplate = "openrao.raoimpl.reportUnoptimizedLinearRaoResults";
        final String prefix = "[LinearRAO] Unoptimized RAO results: ";
        CommonReports.reportObjectiveFunctionResult(
            parentNode,
            messageTemplate,
            prefix,
            sensitivityAnalysisResult,
            sensitivityAnalysisResult,
            sensitivityAnalysisResult,
            parameters,
            numberLoggedElementsDuringRao
        );
    }

}
