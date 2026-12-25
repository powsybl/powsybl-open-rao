/*
 * Copyright (c) 2026, Artelys (http://www.artelys.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.fillers;

import com.powsybl.iidm.network.TwoSides;
import com.powsybl.openrao.commons.CounterTradeGeneratorOrdering;
import com.powsybl.openrao.commons.GlskGeneratorAllocation;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.commons.Unit;
import com.powsybl.openrao.data.crac.api.ConnectedArea;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.cnec.FlowCnec;
import com.powsybl.openrao.data.crac.api.rangeaction.CounterTradeRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoRangeActionsOptimizationParameters;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.linearproblem.LinearProblem;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.linearproblem.LinearProblemBuilder;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.linearproblem.OpenRaoMPConstraint;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.linearproblem.OpenRaoMPVariable;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.inputs.BorderKey;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.inputs.CounterTradeRuntimeData;
import com.powsybl.openrao.raoimpl.commons.optimizationperimeters.OptimizationPerimeter;
import com.powsybl.openrao.raoimpl.result.api.LinearProblemStatus;
import com.powsybl.openrao.raoimpl.result.api.RangeActionActivationResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.io.IOException;
import java.util.*;

import static com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.linearproblem.LinearProblem.VariationDirectionExtension.DOWNWARD;
import static com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.linearproblem.LinearProblem.VariationDirectionExtension.UPWARD;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;

/**
 * Reference case: areas A and B connected to each other, one counter-trade action on each.
 * A: upward layers gA1 (weight 0.5, capacity 20) then gA2 (weight 0.5, capacity 50), downward gA1 (capacity 40).
 * B: one generator gB1 with capacity 100 in both directions.
 *
 * @author Rodolphe Griset {@literal <rodolphe.griset at artelys.com>}
 */
class CounterTradeAreaBalanceFillerTest extends AbstractFillerTest {

    private State state;
    private CounterTradeRangeAction ctA;
    private CounterTradeRangeAction ctB;
    private CounterTradeRangeAction ctC;

    @BeforeEach
    void setUp() throws IOException {
        init();
        state = crac.getPreventiveState();
        ctA = mockCounterTrade("ctA", "A", List.of("B"), new CounterTradeGeneratorOrdering(
                List.of(new GlskGeneratorAllocation("gA1", 0.5, 0., 0., 20.), new GlskGeneratorAllocation("gA2", 0.5, 0., 0., 50.)),
                List.of(new GlskGeneratorAllocation("gA1", 1.0, 0., 0., 40.)),
                1, 70., 0, 40., Map.of(), Set.of()));
        ctB = mockCounterTrade("ctB", "B", List.of("A"), new CounterTradeGeneratorOrdering(
                List.of(new GlskGeneratorAllocation("gB1", 1.0, 0., 0., 100.)),
                List.of(new GlskGeneratorAllocation("gB1", 1.0, 0., 0., 100.)),
                0, 100., 0, 100., Map.of(), Set.of()));
        ctC = mockCounterTrade("ctC", "C", List.of("A"), new CounterTradeGeneratorOrdering(
                List.of(new GlskGeneratorAllocation("gC1", 1.0, 0., 0., 100.)),
                List.of(new GlskGeneratorAllocation("gC1", 1.0, 0., 0., 100.)),
                0, 100., 0, 100., Map.of(), Set.of()));
    }

    private static CounterTradeRangeAction mockCounterTrade(String id, String areaId, List<String> connectedAreaIds,
                                                            CounterTradeGeneratorOrdering ordering) {
        List<ConnectedArea> connectedAreas = new ArrayList<>();
        for (String connectedAreaId : connectedAreaIds) {
            ConnectedArea connectedArea = Mockito.mock(ConnectedArea.class);
            when(connectedArea.getAreaId()).thenReturn(connectedAreaId);
            connectedAreas.add(connectedArea);
        }
        CounterTradeRangeAction ra = Mockito.mock(CounterTradeRangeAction.class);
        when(ra.getId()).thenReturn(id);
        when(ra.getAreaId()).thenReturn(areaId);
        when(ra.getConnectedAreas()).thenReturn(connectedAreas);
        when(ra.getGeneratorOrdering()).thenReturn(ordering);
        return ra;
    }

    private CounterTradeAreaBalanceFiller buildFiller(Set<FlowCnec> flowCnecs, Set<CounterTradeRangeAction> counterTrades) {
        Set<RangeAction<?>> rangeActions = new LinkedHashSet<>(counterTrades);
        OptimizationPerimeter perimeter = Mockito.mock(OptimizationPerimeter.class);
        when(perimeter.getFlowCnecs()).thenReturn(flowCnecs);
        when(perimeter.getRangeActionsPerState()).thenReturn(Map.of(state, rangeActions));
        return new CounterTradeAreaBalanceFiller(perimeter, Map.of(state, counterTrades), CounterTradeRuntimeData.empty(), null, Unit.MEGAWATT, null);
    }

    private CounterTradeAreaBalanceFiller buildFiller(Set<FlowCnec> flowCnecs, Set<CounterTradeRangeAction> counterTrades, CounterTradeRuntimeData counterTradeRuntimeData) {
        Set<RangeAction<?>> rangeActions = new LinkedHashSet<>(counterTrades);
        OptimizationPerimeter perimeter = Mockito.mock(OptimizationPerimeter.class);
        when(perimeter.getFlowCnecs()).thenReturn(flowCnecs);
        when(perimeter.getRangeActionsPerState()).thenReturn(Map.of(state, rangeActions));
        return new CounterTradeAreaBalanceFiller(perimeter, Map.of(state, counterTrades), counterTradeRuntimeData, null, Unit.MEGAWATT, null);
    }

    // Check that A at +30 is sent to B through the border, gA1 filled to 20 before gA2, B going down by 30
    @Test
    void positiveSetpointIsBalancedByNeighbour() {
        LinearProblem linearProblem = new LinearProblemBuilder().withSolver(SearchTreeRaoRangeActionsOptimizationParameters.Solver.SCIP).build();
        linearProblem.addRangeActionSetpointVariable(30., 30., ctA, state);
        linearProblem.addRangeActionSetpointVariable(-100., 100., ctB, state);

        buildFiller(Set.of(), Set.of(ctA, ctB)).fill(linearProblem, flowResult, sensitivityResult, null);

        assertEquals(LinearProblemStatus.OPTIMAL, linearProblem.solve());
        assertEquals(30., linearProblem.getCounterTradeBorderExchangeVariable("A", "B", state).solutionValue(), DOUBLE_TOLERANCE);
        assertEquals(20., linearProblem.getCounterTradeGeneratorDispatchVariable("gA1", "A", state, UPWARD).solutionValue(), DOUBLE_TOLERANCE);
        assertEquals(10., linearProblem.getCounterTradeGeneratorDispatchVariable("gA2", "A", state, UPWARD).solutionValue(), DOUBLE_TOLERANCE);
        assertEquals(30., linearProblem.getCounterTradeGeneratorDispatchVariable("gB1", "B", state, DOWNWARD).solutionValue(), DOUBLE_TOLERANCE);
    }

    // Check the border bounds account for CT actions
    @Test
    void borderVariableIsBoundedByBothAreas() {
        LinearProblem linearProblem = new LinearProblemBuilder().withSolver(SearchTreeRaoRangeActionsOptimizationParameters.Solver.SCIP).build();
        linearProblem.addRangeActionSetpointVariable(-100., 100., ctA, state);
        linearProblem.addRangeActionSetpointVariable(-100., 100., ctB, state);

        buildFiller(Set.of(), Set.of(ctA, ctB)).fill(linearProblem, flowResult, sensitivityResult, null);

        OpenRaoMPVariable border = linearProblem.getCounterTradeBorderExchangeVariable("A", "B", state);
        assertEquals(-40., border.lb(), DOUBLE_TOLERANCE);
        assertEquals(70., border.ub(), DOUBLE_TOLERANCE);
    }

    // Check the flow coefficients: sigma_0 = 0.5 * 2 + 0.5 * 4 = 3 and sigma_1 = 4 upward in A, 5 with opposite sign downward in B,
    // and the bounds shifted by the current dispatch: 500 - (3 * 20 + 4 * 10) + 5 * 30 = 550
    @Test
    void flowConstraintUsesLayerSensitivities() {
        LinearProblem linearProblem = new LinearProblemBuilder().withSolver(SearchTreeRaoRangeActionsOptimizationParameters.Solver.SCIP).build();
        linearProblem.addRangeActionSetpointVariable(30., 30., ctA, state);
        linearProblem.addRangeActionSetpointVariable(-100., 100., ctB, state);
        OpenRaoMPConstraint flowConstraint = linearProblem.addFlowConstraint(500., 500., cnec1, TwoSides.ONE, Optional.empty());
        when(sensitivityResult.getSensitivityValue(cnec1, TwoSides.ONE, "gA1", Unit.MEGAWATT)).thenReturn(2.);
        when(sensitivityResult.getSensitivityValue(cnec1, TwoSides.ONE, "counterTrade_ctA_tail_UPWARD", Unit.MEGAWATT)).thenReturn(4.);
        when(sensitivityResult.getSensitivityValue(cnec1, TwoSides.ONE, "counterTrade_ctB_tail_DOWNWARD", Unit.MEGAWATT)).thenReturn(5.);
        RangeActionActivationResult activation = Mockito.mock(RangeActionActivationResult.class);
        when(activation.getOptimizedSetpoint(ctA, state)).thenReturn(30.);
        when(activation.getOptimizedSetpoint(ctB, state)).thenReturn(-30.);

        buildFiller(Set.of(cnec1), Set.of(ctA, ctB)).fill(linearProblem, flowResult, sensitivityResult, activation);

        assertEquals(-3., flowConstraint.getCoefficient(linearProblem.getCounterTradeGeneratorDispatchVariable("gA1", "A", state, UPWARD)), DOUBLE_TOLERANCE);
        assertEquals(-4., flowConstraint.getCoefficient(linearProblem.getCounterTradeGeneratorDispatchVariable("gA2", "A", state, UPWARD)), DOUBLE_TOLERANCE);
        assertEquals(5., flowConstraint.getCoefficient(linearProblem.getCounterTradeGeneratorDispatchVariable("gB1", "B", state, DOWNWARD)), DOUBLE_TOLERANCE);
        assertEquals(550., flowConstraint.lb(), DOUBLE_TOLERANCE);
    }

    // Check two counter-trade actions on the same area are rejected
    @Test
    void twoCounterTradesOnSameAreaThrow() {
        CounterTradeRangeAction otherCtA = mockCounterTrade("otherCtA", "A", List.of("B"), ctA.getGeneratorOrdering());
        CounterTradeAreaBalanceFiller filler = buildFiller(Set.of(), Set.of(ctA, otherCtA));
        LinearProblem linearProblem = Mockito.mock(LinearProblem.class);
        OpenRaoException exception = assertThrows(OpenRaoException.class, () -> filler.fill(linearProblem, flowResult, sensitivityResult, null));
        assertEquals("Several counter-trade range actions on area A in state preventive", exception.getMessage());
    }

    // Check a connection listed by only one of the two areas is rejected
    @Test
    void asymmetricConnectedAreasThrow() {
        CounterTradeRangeAction isolatedCtB = mockCounterTrade("isolatedCtB", "B", List.of(), ctB.getGeneratorOrdering());
        CounterTradeAreaBalanceFiller filler = buildFiller(Set.of(), Set.of(ctA, isolatedCtB));
        LinearProblem linearProblem = Mockito.mock(LinearProblem.class);
        OpenRaoException exception = assertThrows(OpenRaoException.class, () -> filler.fill(linearProblem, flowResult, sensitivityResult, null));
        assertEquals("Area A lists B as connected area, but B does not list A", exception.getMessage());
    }

    // check that the order of the counter trade remedial actions is fixed
    @Test
    void creationOrderDoesNotDependOnInputOrder() {
        CounterTradeAreaBalanceFiller forward = buildFiller(Set.of(cnec1, cnec2), new LinkedHashSet<>(List.of(ctA, ctB, ctC)));
        CounterTradeAreaBalanceFiller backward = buildFiller(Set.of(cnec1, cnec2), new LinkedHashSet<>(List.of(ctC, ctB, ctA)));

        List<String> expected = List.of("ctA", "ctB", "ctC");
        assertEquals(expected, ids(forward));
        assertEquals(expected, ids(backward));

        assertEquals(new ArrayList<>(forward.getCounterTradeActions().keySet()),
                new ArrayList<>(backward.getCounterTradeActions().keySet()));
    }

    private List<String> ids(CounterTradeAreaBalanceFiller filler) {
        return filler.getCounterTradeActions().values().stream()
                .flatMap(List::stream)
                .map(CounterTradeRangeAction::getId)
                .toList();
    }

    private static CounterTradeGeneratorOrdering ordering(double maxUpwardMagnitude, double maxDownwardMagnitude) {
        return new CounterTradeGeneratorOrdering(
                List.of(), List.of(), 0, maxUpwardMagnitude, 0, maxDownwardMagnitude, Map.of(), Set.of());
    }

    private static CounterTradeRangeAction ctActionWithOrdering(String areaId, CounterTradeGeneratorOrdering ordering) {
        CounterTradeRangeAction action = Mockito.mock(CounterTradeRangeAction.class);
        Mockito.when(action.getAreaId()).thenReturn(areaId);
        Mockito.when(action.getGeneratorOrdering()).thenReturn(ordering);
        Mockito.lenient().when(action.getId()).thenReturn("ct" + areaId);
        return action;
    }

    @Test
    void borderVariableIsCreatedOnceAndSharedByBothAreas() {
        CounterTradeRangeAction be = ctActionWithOrdering("BE", ordering(1000, 1000));
        CounterTradeRangeAction fr = ctActionWithOrdering("FR", ordering(1000, 1000));
        BorderKey border = BorderKey.of("FR", "BE");
        CounterTradeAreaBalanceFiller filler = buildFiller(Set.of(), Set.of(be, fr),
                new CounterTradeRuntimeData(Map.of(border, 1000.)));
        LinearProblem linearProblem = Mockito.mock(LinearProblem.class);
        OpenRaoMPVariable variable = Mockito.mock(OpenRaoMPVariable.class);
        Mockito.when(linearProblem.addCounterTradeBorderExchangeVariable(anyDouble(), anyDouble(), eq("BE"), eq("FR"), eq(state)))
                .thenReturn(variable);
        Mockito.when(linearProblem.getCounterTradeBorderExchangeVariable("BE", "FR", state)).thenReturn(variable);

        Map<String, CounterTradeRangeAction> rasByArea = Map.of("BE", be, "FR", fr);
        Set<BorderKey> created = new HashSet<>();
        assertSame(variable, filler.getOrCreateBorderVariable(linearProblem, border, rasByArea, state, created));
        assertSame(variable, filler.getOrCreateBorderVariable(linearProblem, border, rasByArea, state, created));

        Mockito.verify(linearProblem, Mockito.times(1))
                .addCounterTradeBorderExchangeVariable(anyDouble(), anyDouble(), any(), any(), any());
    }

    @Test
    void borderVariableHasTheBoundsOfTheInitialExchange() {
        CounterTradeRangeAction be = ctActionWithOrdering("BE", ordering(300, 300));
        CounterTradeRangeAction fr = ctActionWithOrdering("FR", ordering(300, 300));
        BorderKey border = BorderKey.of("BE", "FR");
        CounterTradeAreaBalanceFiller filler = buildFiller(Set.of(), Set.of(be, fr),
                new CounterTradeRuntimeData(Map.of(border, 100.)));
        LinearProblem linearProblem = Mockito.mock(LinearProblem.class);
        filler.getOrCreateBorderVariable(linearProblem, border, Map.of("BE", be, "FR", fr), state, new HashSet<>());

        ArgumentCaptor<Double> lb = ArgumentCaptor.forClass(Double.class);
        ArgumentCaptor<Double> ub = ArgumentCaptor.forClass(Double.class);
        Mockito.verify(linearProblem).addCounterTradeBorderExchangeVariable(lb.capture(), ub.capture(), eq("BE"), eq("FR"), eq(state));
        assertEquals(-100., lb.getValue(), 1e-9);
        assertEquals(0., ub.getValue(), 1e-9);
    }

    @Test
    void withoutRuntimeDataTheBorderOnlyHasTheSetpointLimits() {
        CounterTradeRangeAction be = ctActionWithOrdering("BE", ordering(300, 200));
        CounterTradeRangeAction fr = ctActionWithOrdering("FR", ordering(100, 300));
        BorderKey border = BorderKey.of("BE", "FR");
        CounterTradeAreaBalanceFiller filler = buildFiller(Set.of(), Set.of(be, fr),
                CounterTradeRuntimeData.empty());
        LinearProblem linearProblem = Mockito.mock(LinearProblem.class);
        filler.getOrCreateBorderVariable(linearProblem, border, Map.of("BE", be, "FR", fr), state, new HashSet<>());

        ArgumentCaptor<Double> lb = ArgumentCaptor.forClass(Double.class);
        ArgumentCaptor<Double> ub = ArgumentCaptor.forClass(Double.class);
        Mockito.verify(linearProblem).addCounterTradeBorderExchangeVariable(lb.capture(), ub.capture(), any(), any(), any());
        assertEquals(-100., lb.getValue(), 1e-9);    // -min(first down 200, second up 100)
        assertEquals(300., ub.getValue(), 1e-9);     // min(first up 300, second down 300)
    }
}
