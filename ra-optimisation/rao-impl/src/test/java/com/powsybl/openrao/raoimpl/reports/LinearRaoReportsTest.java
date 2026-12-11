/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.reports;

import ch.qos.logback.classic.spi.ILoggingEvent;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.commons.report.TypedValue;
import com.powsybl.openrao.commons.Unit;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.rangeaction.PstRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.openrao.raoapi.parameters.ObjectiveFunctionParameters;
import com.powsybl.openrao.raoapi.parameters.RaoParameters;
import com.powsybl.openrao.raoimpl.commons.RaoUtil;
import com.powsybl.openrao.raoimpl.result.api.LinearOptimizationResult;
import com.powsybl.openrao.raoimpl.result.api.RangeActionActivationResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
class LinearRaoReportsTest {
    private ReportNode reportNode;
    private LinearOptimizationResult linearOptimizationResult;
    private RaoParameters raoParameters;
    private int numberOfLoggedLimitingElements;

    @BeforeEach
    void setUp() {
        reportNode = ReportsTestUtils.getTestRootNode();
        linearOptimizationResult = Mockito.mock(LinearOptimizationResult.class);
        raoParameters = Mockito.mock(RaoParameters.class);
        numberOfLoggedLimitingElements = 2;

        when(linearOptimizationResult.getVirtualCostNames()).thenReturn(Set.of("test1", "test2", "test3"));
        when(linearOptimizationResult.getCost()).thenReturn(7.);
        when(linearOptimizationResult.getFunctionalCost()).thenReturn(4.);
        when(linearOptimizationResult.getVirtualCost()).thenReturn(3.);
        when(linearOptimizationResult.getVirtualCost("test1")).thenReturn(1.);
        when(linearOptimizationResult.getVirtualCost("test2")).thenReturn(2.);
        final ObjectiveFunctionParameters objectiveFunctionParameters = Mockito.mock(ObjectiveFunctionParameters.class);
        when(raoParameters.getObjectiveFunctionParameters()).thenReturn(objectiveFunctionParameters);
        when(objectiveFunctionParameters.getType()).thenReturn(ObjectiveFunctionParameters.ObjectiveFunctionType.MIN_COST);
    }

    @Test
    void testReportInitialLinearRaoResults() {
        try (
            MockedStatic<MostLimitingElementsReports> mostLimitingElementsReportsMockedStatic = Mockito.mockStatic(MostLimitingElementsReports.class);
            MockedStatic<RaoUtil> raoUtilMockedStatic = Mockito.mockStatic(RaoUtil.class)
        ) {
            raoUtilMockedStatic.when(() -> RaoUtil.getFlowUnit(raoParameters)).thenReturn(Unit.MEGAWATT);

            final List<ILoggingEvent> businessLogs = ReportsTestUtils.getBusinessLogs().list;
            LinearRaoReports.reportInitialLinearRaoResults(
                linearOptimizationResult,
                numberOfLoggedLimitingElements,
                raoParameters,
                reportNode
            );
            final List<ReportNode> infoReports = ReportsTestUtils.getReportsWithSeverity(reportNode, TypedValue.INFO_SEVERITY);
            assertEquals("[LinearRAO] Initial results: cost = 7.0 (functional: 4.0, virtual: 3.0 {test2=2.0, test1=1.0})", infoReports.getFirst().getMessage());
            assertEquals("[INFO] [LinearRAO] Initial results: cost = 7.0 (functional: 4.0, virtual: 3.0 {test2=2.0, test1=1.0})", businessLogs.getFirst().toString());
            mostLimitingElementsReportsMockedStatic.verify(() -> MostLimitingElementsReports.reportBusinessMostLimitingElements(any(), any(), any(), any(), any(), anyInt()), times(1));
        }
    }

    @Test
    void testReportFinalLinearRaoResults() {
        try (
            MockedStatic<MostLimitingElementsReports> mostLimitingElementsReportsMockedStatic = Mockito.mockStatic(MostLimitingElementsReports.class);
            MockedStatic<RaoUtil> raoUtilMockedStatic = Mockito.mockStatic(RaoUtil.class)
        ) {
            raoUtilMockedStatic.when(() -> RaoUtil.getFlowUnit(raoParameters)).thenReturn(Unit.MEGAWATT);

            final List<ILoggingEvent> businessLogs = ReportsTestUtils.getBusinessLogs().list;
            LinearRaoReports.reportFinalLinearRaoResults(
                linearOptimizationResult,
                numberOfLoggedLimitingElements,
                raoParameters,
                reportNode
            );
            final List<ReportNode> infoReports = ReportsTestUtils.getReportsWithSeverity(reportNode, TypedValue.INFO_SEVERITY);
            assertEquals("[LinearRAO] After global linear optimization: cost = 7.0 (functional: 4.0, virtual: 3.0 {test2=2.0, test1=1.0})", infoReports.getFirst().getMessage());
            assertEquals("[INFO] [LinearRAO] After global linear optimization: cost = 7.0 (functional: 4.0, virtual: 3.0 {test2=2.0, test1=1.0})", businessLogs.getFirst().toString());
            mostLimitingElementsReportsMockedStatic.verify(() -> MostLimitingElementsReports.reportBusinessMostLimitingElements(any(), any(), any(), any(), any(), anyInt()), times(1));
        }
    }

    @Test
    void testReportInfeasibleLinearRao() {
        final List<ILoggingEvent> technicalLogs = ReportsTestUtils.getTechnicalLogs().list;
        LinearRaoReports.reportInfeasibleLinearRao(reportNode);

        final List<ReportNode> warnReports = ReportsTestUtils.getReportsWithSeverity(reportNode, TypedValue.WARN_SEVERITY);
        assertEquals(
            "[LinearRAO] The global MIP was infeasible, possibly due to time-coupled constraints that are incoherent/inconsistent or that cannot be met. Rolling back to initial situation.",
            warnReports.getFirst().getMessage()
        );
        assertEquals(
            "[WARN] [LinearRAO] The global MIP was infeasible, possibly due to time-coupled constraints that are incoherent/inconsistent or that cannot be met. Rolling back to initial situation.",
            technicalLogs.getFirst().toString()
        );
    }

    @Test
    void testReportUnoptimizedLinearRaoResults() {
        try (
            MockedStatic<MostLimitingElementsReports> mostLimitingElementsReportsMockedStatic = Mockito.mockStatic(MostLimitingElementsReports.class);
            MockedStatic<RaoUtil> raoUtilMockedStatic = Mockito.mockStatic(RaoUtil.class)
        ) {
            raoUtilMockedStatic.when(() -> RaoUtil.getFlowUnit(raoParameters)).thenReturn(Unit.MEGAWATT);

            final List<ILoggingEvent> businessLogs = ReportsTestUtils.getBusinessLogs().list;
            LinearRaoReports.reportUnoptimizedLinearRaoResults(
                linearOptimizationResult,
                numberOfLoggedLimitingElements,
                raoParameters,
                reportNode
            );
            final List<ReportNode> infoReports = ReportsTestUtils.getReportsWithSeverity(reportNode, TypedValue.INFO_SEVERITY);
            assertEquals("[LinearRAO] Unoptimized RAO results: cost = 7.0 (functional: 4.0, virtual: 3.0 {test2=2.0, test1=1.0})", infoReports.getFirst().getMessage());
            assertEquals("[INFO] [LinearRAO] Unoptimized RAO results: cost = 7.0 (functional: 4.0, virtual: 3.0 {test2=2.0, test1=1.0})", businessLogs.getFirst().toString());
            mostLimitingElementsReportsMockedStatic.verify(() -> MostLimitingElementsReports.reportBusinessMostLimitingElements(any(), any(), any(), any(), any(), anyInt()), times(1));
        }
    }

    @Test
    void testReportRangeActionsVariationsNoRangeActionsActivated() {
        final RangeActionActivationResult rangeActionActivationResult = Mockito.mock(RangeActionActivationResult.class);
        final State state = Mockito.mock(State.class);
        when(rangeActionActivationResult.getActivatedRangeActions(state)).thenReturn(Set.of());

        final List<ILoggingEvent> technicalLogs = ReportsTestUtils.getTechnicalLogs().list;
        LinearRaoReports.reportRangeActionsVariations(reportNode, rangeActionActivationResult, Set.of(state));

        final List<ReportNode> traceReports = ReportsTestUtils.getReportsWithSeverity(reportNode, TypedValue.TRACE_SEVERITY);
        assertEquals("[LinearRAO] No range actions activated", traceReports.getFirst().getMessage());
        assertEquals("[INFO] [LinearRAO] No range actions activated", technicalLogs.getFirst().toString());
    }

    @Test
    void testReportRangeActionsVariationsRangeActionsActivated() {
        final RangeActionActivationResult rangeActionActivationResult = Mockito.mock(RangeActionActivationResult.class);
        final State state1 = Mockito.mock(State.class);
        final State state2 = Mockito.mock(State.class);
        when(state1.getId()).thenReturn("state1");
        when(state2.getId()).thenReturn("state2");

        final RangeAction<?> rangeAction = Mockito.mock(RangeAction.class);
        final PstRangeAction pstRangeAction = Mockito.mock(PstRangeAction.class);
        when(rangeAction.getName()).thenReturn("ra1");
        when(pstRangeAction.getName()).thenReturn("pst1");

        when(rangeActionActivationResult.getActivatedRangeActions(state1)).thenReturn(Set.of(rangeAction));
        when(rangeActionActivationResult.getActivatedRangeActions(state2)).thenReturn(Set.of(pstRangeAction));
        when(rangeActionActivationResult.getOptimizedSetpoint(rangeAction, state1)).thenReturn(100.);
        when(rangeActionActivationResult.getSetPointVariation(rangeAction, state1)).thenReturn(20.);
        when(rangeActionActivationResult.getOptimizedTap(pstRangeAction, state2)).thenReturn(5);
        when(rangeActionActivationResult.getTapVariation(pstRangeAction, state2)).thenReturn(2);

        final Set<State> states = new LinkedHashSet<>(List.of(state1, state2));
        final List<ILoggingEvent> technicalLogs = ReportsTestUtils.getTechnicalLogs().list;
        LinearRaoReports.reportRangeActionsVariations(reportNode, rangeActionActivationResult, states);

        final List<ReportNode> traceReports = ReportsTestUtils.getReportsWithSeverity(reportNode, TypedValue.TRACE_SEVERITY);
        assertEquals("[LinearRAO] Range action(s) variation(s): ra1@state1: 100 (var: 20), pst1@state2: 5 (var: 2)", traceReports.getFirst().getMessage());
        assertEquals("[INFO] [LinearRAO] Range action(s) variation(s): ra1@state1: 100 (var: 20), pst1@state2: 5 (var: 2)", technicalLogs.getFirst().toString());
    }
}
