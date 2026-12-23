/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.reports;

import com.powsybl.commons.report.ReportNode;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.rangeaction.PstRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.openrao.raoapi.parameters.RaoParameters;
import com.powsybl.openrao.raoimpl.result.api.LinearOptimizationResult;
import com.powsybl.openrao.raoimpl.result.api.RangeActionActivationResult;

import java.util.List;
import java.util.Set;

import static com.powsybl.commons.report.TypedValue.TRACE_SEVERITY;
import static com.powsybl.commons.report.TypedValue.WARN_SEVERITY;
import static com.powsybl.openrao.commons.logs.OpenRaoLoggerProvider.TECHNICAL_LOGS;
import static java.lang.String.format;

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

    public static void reportRangeActionsVariations(final ReportNode parentNode,
                                                    final RangeActionActivationResult rangeActionActivationResult,
                                                    final Set<State> states) {
        final List<String> rangeActionSetpoints = getRangeActionSetpoints(rangeActionActivationResult, states);

        if (rangeActionSetpoints.isEmpty()) {
            reportNoRangeActionActivated(parentNode);
        } else {
            reportRangeActionsActivated(parentNode, rangeActionSetpoints);
        }
    }

    private static void reportNoRangeActionActivated(final ReportNode parentNode) {
        parentNode.newReportNode()
            .withMessageTemplate("openrao.raoimpl.reportNoRangeActionActivated")
            .withSeverity(TRACE_SEVERITY)
            .add();

        TECHNICAL_LOGS.info("[LinearRAO] No range actions activated");
    }

    private static void reportRangeActionsActivated(final ReportNode parentNode, final List<String> rangeActionSetpoints) {
        final String joinedRaSetpoints = String.join(", ", rangeActionSetpoints);

        parentNode.newReportNode()
            .withMessageTemplate("openrao.raoimpl.reportRangeActionsActivated")
            .withUntypedValue("rangeActions", joinedRaSetpoints)
            .withSeverity(TRACE_SEVERITY)
            .add();

        TECHNICAL_LOGS.info("[LinearRAO] Range action(s) variation(s): {}", joinedRaSetpoints);
    }

    private static List<String> getRangeActionSetpoints(final RangeActionActivationResult rangeActionActivationResult,
                                                        final Set<State> states) {
        return states.stream()
            .flatMap(state -> rangeActionActivationResult.getActivatedRangeActions(state).stream()
                .map(rangeAction -> getIndividualStringForRangeActionAndState(rangeActionActivationResult, state, rangeAction))
            )
            .toList();
    }

    private static String getIndividualStringForRangeActionAndState(final RangeActionActivationResult rangeActionActivationResult,
                                                                    final State state,
                                                                    final RangeAction<?> rangeAction) {
        final double valueVariation = rangeAction instanceof PstRangeAction pstRangeAction
            ? rangeActionActivationResult.getTapVariation(pstRangeAction, state)
            : rangeActionActivationResult.getSetPointVariation(rangeAction, state);
        final double postOptimValue = rangeAction instanceof PstRangeAction pstRangeAction
            ? rangeActionActivationResult.getOptimizedTap(pstRangeAction, state)
            : rangeActionActivationResult.getOptimizedSetpoint(rangeAction, state);
        return format("%s@%s: %.0f (var: %.0f)", rangeAction.getName(), state.getId(), postOptimValue, valueVariation);
    }

}
