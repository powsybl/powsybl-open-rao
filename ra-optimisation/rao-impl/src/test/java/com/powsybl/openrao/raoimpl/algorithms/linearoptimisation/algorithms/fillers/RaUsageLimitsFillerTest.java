/*
 * Copyright (c) 2022, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.fillers;

import com.powsybl.commons.report.ReportNode;
import com.powsybl.contingency.Contingency;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.commons.Unit;
import com.powsybl.openrao.data.crac.api.Instant;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.rangeaction.HvdcRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.InjectionRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.PstRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.openrao.raoapi.parameters.RangeActionsOptimizationParameters;
import com.powsybl.openrao.raoapi.parameters.RaoParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoRangeActionsOptimizationParameters.PstModel;
import com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoRangeActionsOptimizationParameters.Solver;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.linearproblem.LinearProblem;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.linearproblem.LinearProblemBuilder;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.linearproblem.LinearProblemIdGenerator;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.linearproblem.OpenRaoMPConstraint;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.linearproblem.OpenRaoMPVariable;
import com.powsybl.openrao.raoimpl.commons.optimizationperimeters.OptimizationPerimeter;
import com.powsybl.openrao.raoimpl.commons.parameters.RangeActionLimitationParameters;
import com.powsybl.openrao.raoimpl.result.api.RangeActionActivationResult;
import com.powsybl.openrao.raoimpl.result.api.RangeActionSetpointResult;
import com.powsybl.openrao.raoimpl.result.impl.RangeActionActivationResultImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.linearproblem.LinearProblemIdGenerator.rangeActionBinaryVariableId;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.anyDouble;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * @author Peter Mitri {@literal <peter.mitri at rte-france.com>}
 */
class RaUsageLimitsFillerTest extends AbstractFillerTest {
    private static final double DOUBLE_TOLERANCE = 1e-5;
    private static final double RANGE_ACTION_SETPOINT_EPSILON = 1e-4;

    private PstRangeAction pst1;
    private PstRangeAction pst2;
    private PstRangeAction pst3;
    private HvdcRangeAction hvdc;
    private InjectionRangeAction injection;
    private Map<State, Set<RangeAction<?>>> rangeActionsPerState;
    private RangeActionActivationResult prePerimeterRangeActionActivationResult;
    private RangeActionSetpointResult prePerimeterRangeActionSetpointResult;
    private State state;
    private Set<RangeAction<?>> rangeActions;

    // for 2P with multi curative tests
    State co1Curative1;
    State co1Curative2;
    State co2Curative2;
    State preventiveState;
    private Map<State, Set<RangeAction<?>>> rangeActionsPerStateMultiCurative;

    private LinearProblem linearProblem;
    private MarginCoreProblemFiller coreProblemFiller;

    @BeforeEach
    public void setup() throws IOException {
        init();
        state = crac.getPreventiveState();

        pst1 = mock(PstRangeAction.class);
        when(pst1.getId()).thenReturn("pst1");
        when(pst1.getOperator()).thenReturn("opA");
        when(pst1.getTapToAngleConversionMap()).thenReturn(Map.of(-1, -5.0, 0, -2.3, 1, 1.9));
        when(pst1.getNetworkElementsIds()).thenReturn(Set.of("pst1"));

        pst2 = mock(PstRangeAction.class);
        when(pst2.getId()).thenReturn("pst2");
        when(pst2.getOperator()).thenReturn("opA");
        when(pst2.getTapToAngleConversionMap()).thenReturn(Map.of(0, 5.0, 1, 8.0));
        when(pst2.getNetworkElementsIds()).thenReturn(Set.of("pst2"));

        pst3 = mock(PstRangeAction.class);
        when(pst3.getId()).thenReturn("pst3");
        when(pst3.getOperator()).thenReturn("opB");
        when(pst3.getTapToAngleConversionMap()).thenReturn(Map.of(-10, -4.0, -7, -8.5));
        when(pst3.getNetworkElementsIds()).thenReturn(Set.of("pst3"));

        hvdc = mock(HvdcRangeAction.class);
        when(hvdc.getId()).thenReturn("hvdc");
        when(hvdc.getOperator()).thenReturn("opA");
        when(hvdc.getNetworkElementsIds()).thenReturn(Set.of("hvdc"));

        injection = mock(InjectionRangeAction.class);
        when(injection.getId()).thenReturn("injection");
        when(injection.getOperator()).thenReturn("opC");
        when(injection.getNetworkElementsIds()).thenReturn(Set.of("injection"));

        rangeActions = Set.of(pst1, pst2, pst3, hvdc, injection);

        prePerimeterRangeActionSetpointResult = mock(RangeActionSetpointResult.class);

        when(prePerimeterRangeActionSetpointResult.getRangeActions()).thenReturn(rangeActions);
        when(prePerimeterRangeActionSetpointResult.getSetpoint(pst1)).thenReturn(1.);
        when(prePerimeterRangeActionSetpointResult.getSetpoint(pst2)).thenReturn(2.);
        when(prePerimeterRangeActionSetpointResult.getSetpoint(pst3)).thenReturn(3.);
        when(prePerimeterRangeActionSetpointResult.getSetpoint(hvdc)).thenReturn(4.);
        when(prePerimeterRangeActionSetpointResult.getSetpoint(injection)).thenReturn(5.);

        prePerimeterRangeActionActivationResult = new RangeActionActivationResultImpl(prePerimeterRangeActionSetpointResult);

        rangeActions.forEach(ra -> {
            double min = -10 * prePerimeterRangeActionActivationResult.getOptimizedSetpoint(ra, state);
            double max = 20 * prePerimeterRangeActionActivationResult.getOptimizedSetpoint(ra, state);
            when(ra.getMinAdmissibleSetpoint(anyDouble())).thenReturn(min);
            when(ra.getMaxAdmissibleSetpoint(anyDouble())).thenReturn(max);
        });
        OptimizationPerimeter optimizationPerimeter = Mockito.mock(OptimizationPerimeter.class);

        rangeActionsPerState = new HashMap<>();
        rangeActionsPerState.put(state, rangeActions);
        Mockito.when(optimizationPerimeter.getRangeActionsPerState()).thenReturn(rangeActionsPerState);

        RangeActionsOptimizationParameters rangeActionParameters = (new RaoParameters(ReportNode.NO_OP)).getRangeActionsOptimizationParameters();

        coreProblemFiller = new MarginCoreProblemFiller(
            optimizationPerimeter,
            prePerimeterRangeActionSetpointResult,
            rangeActionParameters,
            null,
            Unit.MEGAWATT,
            false,
            PstModel.CONTINUOUS,
            null);
    }

    void setUpMultiCurativeIn2P() {

        // modify the setUp to mock a multi-curative situation in 2P.
        Instant preventive = Mockito.mock(Instant.class);
        when(preventive.getOrder()).thenReturn(0);
        Instant curative1 = Mockito.mock(Instant.class);
        Instant curative2 = Mockito.mock(Instant.class);
        when(curative1.getOrder()).thenReturn(1);
        when(curative2.getOrder()).thenReturn(2);
        when(curative1.comesAfter(curative2)).thenReturn(false);
        when(curative2.comesAfter(curative1)).thenReturn(true);
        when(curative1.comesBefore(curative2)).thenReturn(true);
        when(curative2.comesBefore(curative1)).thenReturn(false);
        when(curative1.isCurative()).thenReturn(true);
        when(curative2.isCurative()).thenReturn(true);
        when(preventive.isCurative()).thenReturn(false);
        when(preventive.isPreventive()).thenReturn(true);
        Contingency co1 = Mockito.mock(Contingency.class);
        Contingency co2 = Mockito.mock(Contingency.class);

        co1Curative1 = Mockito.mock(State.class);
        when(co1Curative1.getInstant()).thenReturn(curative1);
        when(co1Curative1.getContingency()).thenReturn(Optional.of(co1));
        when(co1Curative1.getId()).thenReturn("co1Curative1");

        co1Curative2 = Mockito.mock(State.class);
        when(co1Curative2.getInstant()).thenReturn(curative2);
        when(co1Curative2.getContingency()).thenReturn(Optional.of(co1));
        when(co1Curative2.getId()).thenReturn("co1Curative2");

        co2Curative2 = Mockito.mock(State.class);
        when(co2Curative2.getInstant()).thenReturn(curative2);
        when(co2Curative2.getContingency()).thenReturn(Optional.of(co2));
        when(co2Curative2.getId()).thenReturn("co2Curative2");

        preventiveState = Mockito.mock(State.class);
        when(preventiveState.getInstant()).thenReturn(preventive);
        when(preventiveState.getContingency()).thenReturn(Optional.empty());
        when(preventiveState.getId()).thenReturn("preventiveState");
        when(preventiveState.isPreventive()).thenReturn(true);

        // add multi-curative states
        OptimizationPerimeter optimizationPerimeter = Mockito.mock(OptimizationPerimeter.class);
        rangeActionsPerStateMultiCurative = Map.of(
            co1Curative1, Set.of(pst1, pst2, hvdc, injection),
            co1Curative2, Set.of(pst1, pst3),
            co2Curative2, Set.of(pst2, pst3),
            preventiveState, Set.of(injection)
        );
        Mockito.when(optimizationPerimeter.getRangeActionsPerState()).thenReturn(rangeActionsPerStateMultiCurative);
        RangeActionsOptimizationParameters rangeActionParameters = (new RaoParameters(ReportNode.NO_OP)).getRangeActionsOptimizationParameters();

        coreProblemFiller = new MarginCoreProblemFiller(
            optimizationPerimeter,
            prePerimeterRangeActionSetpointResult,
            rangeActionParameters,
            null,
            Unit.MEGAWATT,
            false,
            PstModel.CONTINUOUS,
            null);
    }

    @Test
    void testSkipFiller() {
        RangeActionLimitationParameters raLimitationParameters = new RangeActionLimitationParameters();
        RaUsageLimitsFiller raUsageLimitsFiller = new RaUsageLimitsFiller(
            rangeActionsPerState,
            prePerimeterRangeActionSetpointResult,
            raLimitationParameters,
            PstModel.CONTINUOUS,
            false);
        linearProblem = new LinearProblemBuilder()
            .withProblemFiller(coreProblemFiller)
            .withProblemFiller(raUsageLimitsFiller)
            .withSolver(Solver.SCIP)
            .build();
        linearProblem.fill(flowResult, sensitivityResult);

        rangeActionsPerState.get(state).forEach(ra -> {
            Exception e = assertThrows(OpenRaoException.class, () -> linearProblem.getRangeActionVariationBinary(ra, state));
            assertEquals(String.format("Variable %s has not been created yet", LinearProblemIdGenerator.rangeActionBinaryVariableId(ra, state)), e.getMessage());
        });
    }

    @Test
    void testVariationVariableAndConstraints() {
        RangeActionLimitationParameters raLimitationParameters = new RangeActionLimitationParameters();
        raLimitationParameters.setMaxRangeAction(state, 1);
        RaUsageLimitsFiller raUsageLimitsFiller = new RaUsageLimitsFiller(
            rangeActionsPerState,
            prePerimeterRangeActionSetpointResult,
            raLimitationParameters,
            PstModel.CONTINUOUS,
            false);
        linearProblem = new LinearProblemBuilder()
            .withProblemFiller(coreProblemFiller)
            .withProblemFiller(raUsageLimitsFiller)
            .withSolver(Solver.SCIP)
            .build();
        linearProblem.fill(flowResult, sensitivityResult);

        rangeActionsPerState.get(state).forEach(ra -> {
            OpenRaoMPVariable binary = linearProblem.getRangeActionVariationBinary(ra, state);
            OpenRaoMPConstraint constraint = linearProblem.getIsVariationConstraint(ra, state);

            assertNotNull(binary);
            assertNotNull(constraint);

            OpenRaoMPVariable upwardVariationVariable = linearProblem.getRangeActionVariationVariable(ra, state, LinearProblem.VariationDirectionExtension.UPWARD);
            OpenRaoMPVariable downwardVariationVariable = linearProblem.getRangeActionVariationVariable(ra, state, LinearProblem.VariationDirectionExtension.DOWNWARD);
            double initialSetpoint = prePerimeterRangeActionActivationResult.getOptimizedSetpoint(ra, state);

            assertEquals(1, constraint.getCoefficient(upwardVariationVariable), DOUBLE_TOLERANCE);
            assertEquals(1, constraint.getCoefficient(downwardVariationVariable), DOUBLE_TOLERANCE);
            assertEquals(
                -(ra.getMaxAdmissibleSetpoint(initialSetpoint) + RANGE_ACTION_SETPOINT_EPSILON - ra.getMinAdmissibleSetpoint(initialSetpoint)),
                constraint.getCoefficient(binary),
                DOUBLE_TOLERANCE
            );
            assertEquals(-linearProblem.infinity(), constraint.lb(), linearProblem.infinity() * 1e-3);
        });
    }

    @Test
    void testVariationVariableAndConstraintsApproxPsts() {
        RangeActionLimitationParameters raLimitationParameters = new RangeActionLimitationParameters();
        raLimitationParameters.setMaxRangeAction(state, 1);
        RaUsageLimitsFiller raUsageLimitsFiller = new RaUsageLimitsFiller(
            rangeActionsPerState,
            prePerimeterRangeActionSetpointResult,
            raLimitationParameters,
            PstModel.APPROXIMATED_INTEGERS,
            false);
        linearProblem = new LinearProblemBuilder()
            .withProblemFiller(coreProblemFiller)
            .withProblemFiller(raUsageLimitsFiller)
            .withSolver(Solver.SCIP)
            .build();
        linearProblem.fill(flowResult, sensitivityResult);

        rangeActionsPerState.get(state).forEach(ra -> {
            OpenRaoMPVariable binary = linearProblem.getRangeActionVariationBinary(ra, state);
            OpenRaoMPConstraint constraint = linearProblem.getIsVariationConstraint(ra, state);

            assertNotNull(binary);
            assertNotNull(constraint);

            OpenRaoMPVariable upwardVariationVariable = linearProblem.getRangeActionVariationVariable(ra, state, LinearProblem.VariationDirectionExtension.UPWARD);
            OpenRaoMPVariable downwardVariationVariable = linearProblem.getRangeActionVariationVariable(ra, state, LinearProblem.VariationDirectionExtension.DOWNWARD);
            double initialSetpoint = prePerimeterRangeActionActivationResult.getOptimizedSetpoint(ra, state);

            assertEquals(1, constraint.getCoefficient(upwardVariationVariable), DOUBLE_TOLERANCE);
            assertEquals(1, constraint.getCoefficient(downwardVariationVariable), DOUBLE_TOLERANCE);
            assertEquals(
                -(ra.getMaxAdmissibleSetpoint(initialSetpoint) + RANGE_ACTION_SETPOINT_EPSILON - ra.getMinAdmissibleSetpoint(initialSetpoint)),
                constraint.getCoefficient(binary),
                DOUBLE_TOLERANCE
            );
            assertEquals(-linearProblem.infinity(), constraint.lb(), linearProblem.infinity() * 1e-3);
        });
    }

    @Test
    void testSkipConstraints1() {
        RangeActionLimitationParameters raLimitationParameters = new RangeActionLimitationParameters();
        raLimitationParameters.setMaxRangeAction(state, 5);
        RaUsageLimitsFiller raUsageLimitsFiller = new RaUsageLimitsFiller(
            rangeActionsPerState,
            prePerimeterRangeActionSetpointResult,
            raLimitationParameters,
            PstModel.CONTINUOUS,
            false);
        linearProblem = new LinearProblemBuilder()
            .withProblemFiller(coreProblemFiller)
            .withProblemFiller(raUsageLimitsFiller)
            .withSolver(Solver.SCIP)
            .build();
        linearProblem.fill(flowResult, sensitivityResult);

        Exception e = assertThrows(OpenRaoException.class, () -> linearProblem.getMaxPstPerTsoConstraint("opA", state));
        assertEquals("Constraint maxpstpertso_opA_preventive_constraint has not been created yet", e.getMessage());
        e = assertThrows(OpenRaoException.class, () -> linearProblem.getMaxPstPerTsoConstraint("opB", state));
        assertEquals("Constraint maxpstpertso_opB_preventive_constraint has not been created yet", e.getMessage());
        e = assertThrows(OpenRaoException.class, () -> linearProblem.getMaxPstPerTsoConstraint("opC", state));
        assertEquals("Constraint maxpstpertso_opC_preventive_constraint has not been created yet", e.getMessage());
        e = assertThrows(OpenRaoException.class, () -> linearProblem.getMaxRaPerTsoConstraint("opA", state));
        assertEquals("Constraint maxrapertso_opA_preventive_constraint has not been created yet", e.getMessage());
        e = assertThrows(OpenRaoException.class, () -> linearProblem.getMaxRaPerTsoConstraint("opB", state));
        assertEquals("Constraint maxrapertso_opB_preventive_constraint has not been created yet", e.getMessage());
        e = assertThrows(OpenRaoException.class, () -> linearProblem.getMaxRaPerTsoConstraint("opC", state));
        assertEquals("Constraint maxrapertso_opC_preventive_constraint has not been created yet", e.getMessage());
    }

    @Test
    void testSkipConstraints2() {
        RangeActionLimitationParameters raLimitationParameters = new RangeActionLimitationParameters();
        raLimitationParameters.setMaxPstPerTso(state, Map.of("preventive", 3));
        RaUsageLimitsFiller raUsageLimitsFiller = new RaUsageLimitsFiller(
            rangeActionsPerState,
            prePerimeterRangeActionSetpointResult,
            raLimitationParameters,
            PstModel.CONTINUOUS,
            false);
        linearProblem = new LinearProblemBuilder()
            .withProblemFiller(coreProblemFiller)
            .withProblemFiller(raUsageLimitsFiller)
            .withSolver(Solver.SCIP)
            .build();
        linearProblem.fill(flowResult, sensitivityResult);

        Exception e = assertThrows(OpenRaoException.class, () -> linearProblem.getMaxRaConstraint(state));
        assertEquals("Constraint maxra_preventive_constraint has not been created yet", e.getMessage());
    }

    @Test
    void testMaxRa() {
        RangeActionLimitationParameters raLimitationParameters = new RangeActionLimitationParameters();
        raLimitationParameters.setMaxRangeAction(state, 4);
        RaUsageLimitsFiller raUsageLimitsFiller = new RaUsageLimitsFiller(
            rangeActionsPerState,
            prePerimeterRangeActionSetpointResult,
            raLimitationParameters,
            PstModel.CONTINUOUS,
            false);

        linearProblem = new LinearProblemBuilder()
            .withProblemFiller(coreProblemFiller)
            .withProblemFiller(raUsageLimitsFiller)
            .withSolver(Solver.SCIP)
            .build();
        linearProblem.fill(flowResult, sensitivityResult);

        OpenRaoMPConstraint constraint = linearProblem.getMaxRaConstraint(state);
        assertNotNull(constraint);
        assertEquals(0, constraint.lb(), DOUBLE_TOLERANCE);
        assertEquals(4, constraint.ub(), DOUBLE_TOLERANCE);
        rangeActionsPerState.get(state).forEach(ra ->
            assertEquals(1, constraint.getCoefficient(linearProblem.getRangeActionVariationBinary(ra, state)), DOUBLE_TOLERANCE));
    }

    @Test
    void testSkipLargeMaxRa1() {
        // maxRa = 5 but there are only 5 RangeActions, so skip the constraint
        RangeActionLimitationParameters raLimitationParameters = new RangeActionLimitationParameters();
        raLimitationParameters.setMaxRangeAction(state, 5);
        RaUsageLimitsFiller raUsageLimitsFiller = new RaUsageLimitsFiller(
            rangeActionsPerState,
            prePerimeterRangeActionSetpointResult,
            raLimitationParameters,
            PstModel.CONTINUOUS,
            false);

        linearProblem = new LinearProblemBuilder()
            .withProblemFiller(coreProblemFiller)
            .withProblemFiller(raUsageLimitsFiller)
            .withSolver(Solver.SCIP)
            .build();
        linearProblem.fill(flowResult, sensitivityResult);

        Exception exception = assertThrows(OpenRaoException.class, () -> linearProblem.getMaxRaConstraint(state));
        assertEquals("Constraint maxra_preventive_constraint has not been created yet", exception.getMessage());
    }

    @Test
    void testSkipLargeMaxRa2() {
        // maxRa = 6 but there are only 5 RangeActions, so skip the constraint
        RangeActionLimitationParameters raLimitationParameters = new RangeActionLimitationParameters();
        raLimitationParameters.setMaxRangeAction(state, 6);
        RaUsageLimitsFiller raUsageLimitsFiller = new RaUsageLimitsFiller(
            rangeActionsPerState,
            prePerimeterRangeActionSetpointResult,
            raLimitationParameters,
            PstModel.CONTINUOUS,
            false);

        linearProblem = new LinearProblemBuilder()
            .withProblemFiller(coreProblemFiller)
            .withProblemFiller(raUsageLimitsFiller)
            .withSolver(Solver.SCIP)
            .build();
        linearProblem.fill(flowResult, sensitivityResult);

        Exception exception = assertThrows(OpenRaoException.class, () -> linearProblem.getMaxRaConstraint(state));
        assertEquals("Constraint maxra_preventive_constraint has not been created yet", exception.getMessage());
    }

    @Test
    void testMaxRaPerTso() {
        RangeActionLimitationParameters raLimitationParameters = new RangeActionLimitationParameters();
        raLimitationParameters.setMaxRangeActionPerTso(state, Map.of("opA", 2, "opC", 0));
        RaUsageLimitsFiller raUsageLimitsFiller = new RaUsageLimitsFiller(
            rangeActionsPerState,
            prePerimeterRangeActionSetpointResult,
            raLimitationParameters,
            PstModel.CONTINUOUS,
            false);

        linearProblem = new LinearProblemBuilder()
            .withProblemFiller(coreProblemFiller)
            .withProblemFiller(raUsageLimitsFiller)
            .withSolver(Solver.SCIP)
            .build();
        linearProblem.fill(flowResult, sensitivityResult);

        OpenRaoMPConstraint constraintA = linearProblem.getMaxRaPerTsoConstraint("opA", state);
        assertNotNull(constraintA);
        assertEquals(0, constraintA.lb(), DOUBLE_TOLERANCE);
        assertEquals(2, constraintA.ub(), DOUBLE_TOLERANCE);
        assertEquals(1, constraintA.getCoefficient(linearProblem.getRangeActionVariationBinary(pst1, state)), DOUBLE_TOLERANCE);
        assertEquals(1, constraintA.getCoefficient(linearProblem.getRangeActionVariationBinary(pst2, state)), DOUBLE_TOLERANCE);
        assertEquals(0, constraintA.getCoefficient(linearProblem.getRangeActionVariationBinary(pst3, state)), DOUBLE_TOLERANCE);
        assertEquals(1, constraintA.getCoefficient(linearProblem.getRangeActionVariationBinary(hvdc, state)), DOUBLE_TOLERANCE);
        assertEquals(0, constraintA.getCoefficient(linearProblem.getRangeActionVariationBinary(injection, state)), DOUBLE_TOLERANCE);

        OpenRaoMPConstraint constraintC = linearProblem.getMaxRaPerTsoConstraint("opC", state);
        assertNotNull(constraintC);
        assertEquals(0, constraintC.lb(), DOUBLE_TOLERANCE);
        assertEquals(0, constraintC.ub(), DOUBLE_TOLERANCE);
        assertEquals(0, constraintC.getCoefficient(linearProblem.getRangeActionVariationBinary(pst1, state)), DOUBLE_TOLERANCE);
        assertEquals(0, constraintC.getCoefficient(linearProblem.getRangeActionVariationBinary(pst2, state)), DOUBLE_TOLERANCE);
        assertEquals(0, constraintC.getCoefficient(linearProblem.getRangeActionVariationBinary(pst3, state)), DOUBLE_TOLERANCE);
        assertEquals(0, constraintC.getCoefficient(linearProblem.getRangeActionVariationBinary(hvdc, state)), DOUBLE_TOLERANCE);
        assertEquals(1, constraintC.getCoefficient(linearProblem.getRangeActionVariationBinary(injection, state)), DOUBLE_TOLERANCE);

        assertThrows(OpenRaoException.class, () -> linearProblem.getMaxPstPerTsoConstraint("opB", state));
    }

    @Test
    void testMaxPstPerTso() {
        RangeActionLimitationParameters raLimitationParameters = new RangeActionLimitationParameters();
        raLimitationParameters.setMaxPstPerTso(state, Map.of("opA", 1, "opC", 3));
        RaUsageLimitsFiller raUsageLimitsFiller = new RaUsageLimitsFiller(
            rangeActionsPerState,
            prePerimeterRangeActionSetpointResult,
            raLimitationParameters,
            PstModel.CONTINUOUS,
            false);

        linearProblem = new LinearProblemBuilder()
            .withProblemFiller(coreProblemFiller)
            .withProblemFiller(raUsageLimitsFiller)
            .withSolver(Solver.SCIP)
            .build();
        linearProblem.fill(flowResult, sensitivityResult);

        OpenRaoMPConstraint constraintA = linearProblem.getMaxPstPerTsoConstraint("opA", state);
        assertNotNull(constraintA);
        assertEquals(0, constraintA.lb(), DOUBLE_TOLERANCE);
        assertEquals(1, constraintA.ub(), DOUBLE_TOLERANCE);
        assertEquals(1, constraintA.getCoefficient(linearProblem.getRangeActionVariationBinary(pst1, state)), DOUBLE_TOLERANCE);
        assertEquals(1, constraintA.getCoefficient(linearProblem.getRangeActionVariationBinary(pst2, state)), DOUBLE_TOLERANCE);
        assertEquals(0, constraintA.getCoefficient(linearProblem.getRangeActionVariationBinary(pst3, state)), DOUBLE_TOLERANCE);
        assertEquals(0, constraintA.getCoefficient(linearProblem.getRangeActionVariationBinary(hvdc, state)), DOUBLE_TOLERANCE);
        assertEquals(0, constraintA.getCoefficient(linearProblem.getRangeActionVariationBinary(injection, state)), DOUBLE_TOLERANCE);

        OpenRaoMPConstraint constraintC = linearProblem.getMaxPstPerTsoConstraint("opC", state);
        assertNotNull(constraintC);
        assertEquals(0, constraintC.lb(), DOUBLE_TOLERANCE);
        assertEquals(3, constraintC.ub(), DOUBLE_TOLERANCE);
        assertEquals(0, constraintC.getCoefficient(linearProblem.getRangeActionVariationBinary(pst1, state)), DOUBLE_TOLERANCE);
        assertEquals(0, constraintC.getCoefficient(linearProblem.getRangeActionVariationBinary(pst2, state)), DOUBLE_TOLERANCE);
        assertEquals(0, constraintC.getCoefficient(linearProblem.getRangeActionVariationBinary(pst3, state)), DOUBLE_TOLERANCE);
        assertEquals(0, constraintC.getCoefficient(linearProblem.getRangeActionVariationBinary(hvdc, state)), DOUBLE_TOLERANCE);
        assertEquals(0, constraintC.getCoefficient(linearProblem.getRangeActionVariationBinary(injection, state)), DOUBLE_TOLERANCE);

        Exception e = assertThrows(OpenRaoException.class, () -> linearProblem.getMaxPstPerTsoConstraint("opB", state));
        assertEquals("Constraint maxpstpertso_opB_preventive_constraint has not been created yet", e.getMessage());
    }

    @Test
    void testMaxElementaryActionsPerTsoConstraint() {
        when(prePerimeterRangeActionSetpointResult.getTap(pst1)).thenReturn(1);
        when(prePerimeterRangeActionSetpointResult.getTap(pst2)).thenReturn(1);
        when(pst1.getCurrentTapPosition(network)).thenReturn(-1);
        when(pst2.getCurrentTapPosition(network)).thenReturn(0);

        RangeActionLimitationParameters raLimitationParameters = new RangeActionLimitationParameters();
        raLimitationParameters.setMaxElementaryActionsPerTso(state, Map.of("opA", 14));
        RaUsageLimitsFiller raUsageLimitsFiller = new RaUsageLimitsFiller(
            rangeActionsPerState,
            prePerimeterRangeActionSetpointResult,
            raLimitationParameters,
            PstModel.APPROXIMATED_INTEGERS,
            false);

        Map<State, Set<PstRangeAction>> pstRangeActionsPerState = new HashMap<>();
        rangeActionsPerState.forEach((s, rangeActionSet) ->
            rangeActionSet.stream()
                .filter(PstRangeAction.class::isInstance)
                .map(PstRangeAction.class::cast)
                .forEach(pstRangeAction -> pstRangeActionsPerState.computeIfAbsent(s, e -> new HashSet<>()).add(pstRangeAction))
        );

        OptimizationPerimeter optimizationPerimeter = Mockito.mock(OptimizationPerimeter.class);
        when(optimizationPerimeter.getMainOptimizationState()).thenReturn(state);
        when(optimizationPerimeter.getRangeActionsPerState()).thenReturn(rangeActionsPerState);

        DiscretePstTapFiller discretePstTapFiller = new DiscretePstTapFiller(
            optimizationPerimeter,
            pstRangeActionsPerState,
            prePerimeterRangeActionSetpointResult,
            new RangeActionsOptimizationParameters(),
            false,
            true);

        linearProblem = new LinearProblemBuilder()
            .withProblemFiller(coreProblemFiller)
            .withProblemFiller(discretePstTapFiller)
            .withProblemFiller(raUsageLimitsFiller)
            .withSolver(Solver.SCIP)
            .withInitialRangeActionActivationResult(prePerimeterRangeActionActivationResult)
            .build();

        linearProblem.fill(flowResult, sensitivityResult);
        // TSO max elementary actions constraint
        OpenRaoMPConstraint maxElementaryActionsConstraint = linearProblem.getTsoMaxElementaryActionsConstraint("opA", state);
        assertEquals("maxelementaryactionspertso_opA_preventive_constraint", maxElementaryActionsConstraint.name());
        assertEquals(0, maxElementaryActionsConstraint.lb());
        assertEquals(14, maxElementaryActionsConstraint.ub());
        assertEquals(1d, maxElementaryActionsConstraint.getCoefficient(linearProblem.getTotalPstRangeActionTapVariationVariable(pst1, state, LinearProblem.VariationDirectionExtension.DOWNWARD)));
        assertEquals(1d, maxElementaryActionsConstraint.getCoefficient(linearProblem.getTotalPstRangeActionTapVariationVariable(pst1, state, LinearProblem.VariationDirectionExtension.UPWARD)));
        assertEquals(1d, maxElementaryActionsConstraint.getCoefficient(linearProblem.getTotalPstRangeActionTapVariationVariable(pst2, state, LinearProblem.VariationDirectionExtension.DOWNWARD)));
        assertEquals(1d, maxElementaryActionsConstraint.getCoefficient(linearProblem.getTotalPstRangeActionTapVariationVariable(pst2, state, LinearProblem.VariationDirectionExtension.UPWARD)));
    }

    @Test
    void testGetAllRangeActionsAvailableForAllPreviousCurativeStates() {
        setUpMultiCurativeIn2P();

        RangeActionLimitationParameters raLimitationParameters = new RangeActionLimitationParameters();

        RaUsageLimitsFiller raUsageLimitsFiller = new RaUsageLimitsFiller(
            rangeActionsPerStateMultiCurative,
            prePerimeterRangeActionSetpointResult,
            raLimitationParameters,
            PstModel.CONTINUOUS,
            false);

        Map<State, Set<RangeAction<?>>> rangeActionsPerStateBeforeCo1Curative1 = raUsageLimitsFiller.getAllRangeActionOfStateToConsider(co1Curative1);
        assertEquals(Map.of(co1Curative1, Set.of(pst1, pst2, hvdc, injection)), rangeActionsPerStateBeforeCo1Curative1);
        Map<State, Set<RangeAction<?>>> rangeActionsPerStateBeforeCo2Curative1 = raUsageLimitsFiller.getAllRangeActionOfStateToConsider(co2Curative2);
        assertEquals(Map.of(co2Curative2, Set.of(pst2, pst3)), rangeActionsPerStateBeforeCo2Curative1);
        Map<State, Set<RangeAction<?>>> rangeActionsPerStateBeforePreventive = raUsageLimitsFiller.getAllRangeActionOfStateToConsider(preventiveState);
        assertEquals(Map.of(preventiveState, Set.of(injection)), rangeActionsPerStateBeforePreventive);

        // look for all the range actions available for state co1Curative2 + all the curative states defined on the same contingency that come before.
        // The range actions available for the preventive state should not be included
        // co2curative1 is not included either since it's defined on another contingency != co1Curative2's contingency
        Map<State, Set<RangeAction<?>>> rangeActionsPerStateBeforeCo1Curative2 = raUsageLimitsFiller.getAllRangeActionOfStateToConsider(co1Curative2);
        assertEquals(Map.of(co1Curative1, Set.of(pst1, pst2, hvdc, injection), co1Curative2, Set.of(pst1, pst3)), rangeActionsPerStateBeforeCo1Curative2);
    }

    @Test
    void testMaxRaUsageLimitMultiCurativeSecondPreventive() {
        // Check that the Max RA Usage Limit is correctly defined in multi curative scenarios
        // ie. take into account in a cumulative way all the range actions from previous and current curative state sharing (same contingencies !)
        // when defining the max ra usage limit constraint

        setUpMultiCurativeIn2P();

        RangeActionLimitationParameters raLimitationParameters = new RangeActionLimitationParameters();
        raLimitationParameters.setMaxRangeAction(co1Curative1, 1);
        raLimitationParameters.setMaxRangeAction(co1Curative2, 2);
        raLimitationParameters.setMaxRangeAction(co2Curative2, 1);
        raLimitationParameters.setMaxRangeAction(preventiveState, 2); // not constraining (only 1 RA is available)
        RaUsageLimitsFiller raUsageLimitsFiller = new RaUsageLimitsFiller(
            rangeActionsPerStateMultiCurative,
            prePerimeterRangeActionSetpointResult,
            raLimitationParameters,
            PstModel.CONTINUOUS,
            false);

        linearProblem = new LinearProblemBuilder()
            .withProblemFiller(coreProblemFiller)
            .withProblemFiller(raUsageLimitsFiller)
            .withSolver(Solver.SCIP)
            .build();
        linearProblem.fill(flowResult, sensitivityResult);

        // Check the constraint for all states
        // co1Curative1
        OpenRaoMPConstraint constraint = linearProblem.getMaxRaConstraint(co1Curative1);
        assertNotNull(constraint);
        assertEquals(0, constraint.lb());
        assertEquals(1, constraint.ub());
        assertEquals(1, constraint.getCoefficient(linearProblem.getRangeActionVariationBinary(pst1, co1Curative1)));
        assertEquals(1, constraint.getCoefficient(linearProblem.getRangeActionVariationBinary(pst2, co1Curative1)));
        assertEquals(1, constraint.getCoefficient(linearProblem.getRangeActionVariationBinary(hvdc, co1Curative1)));
        assertEquals(1, constraint.getCoefficient(linearProblem.getRangeActionVariationBinary(injection, co1Curative1)));
        // co1Curative2 should take into account co1Curative1's range action
        constraint = linearProblem.getMaxRaConstraint(co1Curative2);
        assertNotNull(constraint);
        assertEquals(0, constraint.lb());
        assertEquals(2, constraint.ub());
        assertEquals(1, constraint.getCoefficient(linearProblem.getRangeActionVariationBinary(pst1, co1Curative1)));
        assertEquals(1, constraint.getCoefficient(linearProblem.getRangeActionVariationBinary(hvdc, co1Curative1)));
        assertEquals(1, constraint.getCoefficient(linearProblem.getRangeActionVariationBinary(pst2, co1Curative1)));
        assertEquals(1, constraint.getCoefficient(linearProblem.getRangeActionVariationBinary(injection, co1Curative1)));
        assertEquals(1, constraint.getCoefficient(linearProblem.getRangeActionVariationBinary(pst1, co1Curative2)));
        assertEquals(1, constraint.getCoefficient(linearProblem.getRangeActionVariationBinary(pst3, co1Curative2)));
        // co2Curative2
        constraint = linearProblem.getMaxRaConstraint(co2Curative2);
        assertNotNull(constraint);
        assertEquals(0, constraint.lb());
        assertEquals(1, constraint.ub());
        assertEquals(0, constraint.getCoefficient(linearProblem.getRangeActionVariationBinary(pst1, co1Curative1)));
        assertEquals(0, constraint.getCoefficient(linearProblem.getRangeActionVariationBinary(hvdc, co1Curative1)));
        assertEquals(1, constraint.getCoefficient(linearProblem.getRangeActionVariationBinary(pst2, co2Curative2)));
        assertEquals(1, constraint.getCoefficient(linearProblem.getRangeActionVariationBinary(pst3, co2Curative2)));
        // preventiveState
        Exception exception = assertThrows(OpenRaoException.class, () -> linearProblem.getMaxRaConstraint(preventiveState));
        assertEquals("Constraint maxra_preventiveState_constraint has not been created yet", exception.getMessage());
    }

    @Test
    void testMaxRaUsageLimitMultiCurativeSecondPreventiveStartingFromCurative2() {
        // Check that the max-ra usage limit is correctly defined in multi curative scenarios when no limit is defined in curative1
        setUpMultiCurativeIn2P();

        RangeActionLimitationParameters raLimitationParameters = new RangeActionLimitationParameters();
        raLimitationParameters.setMaxRangeAction(co1Curative2, 2);
        RaUsageLimitsFiller raUsageLimitsFiller = new RaUsageLimitsFiller(
            rangeActionsPerStateMultiCurative,
            prePerimeterRangeActionSetpointResult,
            raLimitationParameters,
            PstModel.CONTINUOUS,
            false);

        linearProblem = new LinearProblemBuilder()
            .withProblemFiller(coreProblemFiller)
            .withProblemFiller(raUsageLimitsFiller)
            .withSolver(Solver.SCIP)
            .build();
        linearProblem.fill(flowResult, sensitivityResult);

        // co1Curative1
        Exception exception = assertThrows(OpenRaoException.class, () -> linearProblem.getMaxRaConstraint(co1Curative1));
        assertEquals("Constraint maxra_co1Curative1_constraint has not been created yet", exception.getMessage());

        // co1Curative2 should not take into account co1Curative1's range action, because no limit were defined on this state
        OpenRaoMPConstraint constraint = linearProblem.getMaxRaConstraint(co1Curative2);
        assertNotNull(constraint);
        assertEquals(0, constraint.lb());
        assertEquals(2, constraint.ub());

        for (RangeAction<?> rangeAction : rangeActionsPerStateMultiCurative.get(co1Curative1)) {
            exception = assertThrows(OpenRaoException.class, () -> linearProblem.getRangeActionVariationBinary(rangeAction, co1Curative1));
            assertEquals("Variable " + rangeActionBinaryVariableId(rangeAction, co1Curative1) + " has not been created yet", exception.getMessage());
        }
        assertEquals(1, constraint.getCoefficient(linearProblem.getRangeActionVariationBinary(pst1, co1Curative2)));
        assertEquals(1, constraint.getCoefficient(linearProblem.getRangeActionVariationBinary(pst3, co1Curative2)));
    }

    @Test
    void testMaxRaPerTsoUsageLimitInMultiCurativeSecondPreventive() {
        // Check that max ra per tso usage limit is applied correctly in multi curative scenario with second preventive state

        setUpMultiCurativeIn2P();

        RangeActionLimitationParameters raLimitationParameters = new RangeActionLimitationParameters();
        raLimitationParameters.setMaxRangeActionPerTso(co1Curative1, Map.of("opA", 1, "opB", 2, "opC", 2));
        raLimitationParameters.setMaxRangeActionPerTso(co1Curative2, Map.of("opA", 2, "opC", 2));

        RaUsageLimitsFiller raUsageLimitsFiller = new RaUsageLimitsFiller(
            rangeActionsPerStateMultiCurative,
            prePerimeterRangeActionSetpointResult,
            raLimitationParameters,
            PstModel.CONTINUOUS,
            false);

        linearProblem = new LinearProblemBuilder()
            .withProblemFiller(coreProblemFiller)
            .withProblemFiller(raUsageLimitsFiller)
            .withSolver(Solver.SCIP)
            .build();

        linearProblem.fill(flowResult, sensitivityResult);

        // prev is not limited by a max-ra-per-tso limit so the contraint should not be created
        Exception exception = assertThrows(OpenRaoException.class, () -> linearProblem.getMaxRaPerTsoConstraint("opA", preventiveState));
        assertEquals("Constraint maxrapertso_opA_preventiveState_constraint has not been created yet", exception.getMessage());

        // Check state co1Curative1 - opA
        OpenRaoMPConstraint constraintOpACo1Curative1 = linearProblem.getMaxRaPerTsoConstraint("opA", co1Curative1);
        assertEquals(0, constraintOpACo1Curative1.lb());
        assertEquals(1, constraintOpACo1Curative1.ub());
        assertEquals(1, constraintOpACo1Curative1.getCoefficient(linearProblem.getRangeActionVariationBinary(pst1, co1Curative1)));
        assertEquals(1, constraintOpACo1Curative1.getCoefficient(linearProblem.getRangeActionVariationBinary(hvdc, co1Curative1)));
        assertEquals(0, constraintOpACo1Curative1.getCoefficient(linearProblem.getRangeActionVariationBinary(injection, co1Curative1))); // not opA but opC
        // Check state co1Curative1 - opB, a limit is defined but no range action is concerned
        OpenRaoMPConstraint constraintOpBCo1Curative1 = linearProblem.getMaxRaPerTsoConstraint("opB", co1Curative1);
        assertEquals(0, constraintOpBCo1Curative1.lb());
        assertEquals(2, constraintOpBCo1Curative1.ub());
        assertEquals(0, constraintOpBCo1Curative1.getCoefficient(linearProblem.getRangeActionVariationBinary(pst1, co1Curative1)));
        assertEquals(0, constraintOpBCo1Curative1.getCoefficient(linearProblem.getRangeActionVariationBinary(hvdc, co1Curative1)));
        assertEquals(0, constraintOpBCo1Curative1.getCoefficient(linearProblem.getRangeActionVariationBinary(injection, co1Curative1)));
        // Check state co1Curative1 - opC
        OpenRaoMPConstraint constraintOpCCo1Curative1 = linearProblem.getMaxRaPerTsoConstraint("opC", co1Curative1);
        assertEquals(0, constraintOpCCo1Curative1.lb());
        assertEquals(2, constraintOpCCo1Curative1.ub());
        assertEquals(1, constraintOpCCo1Curative1.getCoefficient(linearProblem.getRangeActionVariationBinary(injection, co1Curative1)));
        assertEquals(0, constraintOpCCo1Curative1.getCoefficient(linearProblem.getRangeActionVariationBinary(pst1, co1Curative1)));
        assertEquals(0, constraintOpCCo1Curative1.getCoefficient(linearProblem.getRangeActionVariationBinary(hvdc, co1Curative1)));

        // Check state co1Curative2 - opA, check that we consider both the range action from curative2 AND curative1
        OpenRaoMPConstraint constraintOpACo1Curative2 = linearProblem.getMaxRaPerTsoConstraint("opA", co1Curative2);
        assertEquals(0, constraintOpACo1Curative2.lb());
        assertEquals(2, constraintOpACo1Curative2.ub());
        assertEquals(1, constraintOpACo1Curative2.getCoefficient(linearProblem.getRangeActionVariationBinary(pst1, co1Curative1)));
        assertEquals(1, constraintOpACo1Curative2.getCoefficient(linearProblem.getRangeActionVariationBinary(pst2, co1Curative1)));
        assertEquals(1, constraintOpACo1Curative2.getCoefficient(linearProblem.getRangeActionVariationBinary(hvdc, co1Curative1)));
        assertEquals(1, constraintOpACo1Curative2.getCoefficient(linearProblem.getRangeActionVariationBinary(pst1, co1Curative2)));

        // Check state co1Curative2 - opB, there is a range action opB (pst3) but no max-ra-per-tso defined for this TSO for this state
        exception = assertThrows(OpenRaoException.class, () -> linearProblem.getMaxRaPerTsoConstraint("opB", co1Curative2));
        assertEquals("Constraint maxrapertso_opB_co1Curative2_constraint has not been created yet", exception.getMessage());

        // Check state co1Curative2 - opC, no range action from opC available in co1Curative2 but one was available in curative1 so it needs to be considered
        // + the limit is > to the number of ra considered but the constraint is still created
        OpenRaoMPConstraint constraintOpCCo1Curative2 = linearProblem.getMaxRaPerTsoConstraint("opC", co1Curative2);
        assertEquals(0, constraintOpCCo1Curative2.lb());
        assertEquals(2, constraintOpCCo1Curative2.ub());
        assertEquals(1, constraintOpCCo1Curative2.getCoefficient(linearProblem.getRangeActionVariationBinary(injection, co1Curative1)));
    }

    @Test
    void testMaxRaPerTsoUsageLimitInMultiCurativeSecondPreventiveStartingFromCurative2() {
        // Check that the max-ra-per-tso usage limit is correctly defined in multi curative scenarios when no limit is defined in curative1 for one of the tso
        setUpMultiCurativeIn2P();

        RangeActionLimitationParameters raLimitationParameters = new RangeActionLimitationParameters();
        raLimitationParameters.setMaxRangeActionPerTso(co1Curative1, Map.of("opA", 1));
        raLimitationParameters.setMaxRangeActionPerTso(co1Curative2, Map.of("opA", 2, "opB", 2));

        RaUsageLimitsFiller raUsageLimitsFiller = new RaUsageLimitsFiller(
            rangeActionsPerStateMultiCurative,
            prePerimeterRangeActionSetpointResult,
            raLimitationParameters,
            PstModel.CONTINUOUS,
            false);

        linearProblem = new LinearProblemBuilder()
            .withProblemFiller(coreProblemFiller)
            .withProblemFiller(raUsageLimitsFiller)
            .withSolver(Solver.SCIP)
            .build();

        linearProblem.fill(flowResult, sensitivityResult);

        // Check state co1Curative1 - opA
        OpenRaoMPConstraint constraintOpACo1Curative1 = linearProblem.getMaxRaPerTsoConstraint("opA", co1Curative1);
        assertEquals(0, constraintOpACo1Curative1.lb());
        assertEquals(1, constraintOpACo1Curative1.ub());
        assertEquals(1, constraintOpACo1Curative1.getCoefficient(linearProblem.getRangeActionVariationBinary(pst1, co1Curative1)));
        assertEquals(1, constraintOpACo1Curative1.getCoefficient(linearProblem.getRangeActionVariationBinary(hvdc, co1Curative1)));
        assertEquals(0, constraintOpACo1Curative1.getCoefficient(linearProblem.getRangeActionVariationBinary(injection, co1Curative1))); // not opA but opC
        // Check state co1Curative1 - opB, no limit defined
        Exception exception = assertThrows(OpenRaoException.class, () -> linearProblem.getMaxRaPerTsoConstraint("opB", co1Curative1));
        assertEquals("Constraint maxrapertso_opB_co1Curative1_constraint has not been created yet", exception.getMessage());

        // Check state co1Curative2 - opA, check that we consider both the range action from curative2 AND curative1
        OpenRaoMPConstraint constraintOpACo1Curative2 = linearProblem.getMaxRaPerTsoConstraint("opA", co1Curative2);
        assertEquals(0, constraintOpACo1Curative2.lb());
        assertEquals(2, constraintOpACo1Curative2.ub());
        assertEquals(1, constraintOpACo1Curative2.getCoefficient(linearProblem.getRangeActionVariationBinary(pst1, co1Curative1)));
        assertEquals(1, constraintOpACo1Curative2.getCoefficient(linearProblem.getRangeActionVariationBinary(pst2, co1Curative1)));
        assertEquals(1, constraintOpACo1Curative2.getCoefficient(linearProblem.getRangeActionVariationBinary(hvdc, co1Curative1)));
        assertEquals(1, constraintOpACo1Curative2.getCoefficient(linearProblem.getRangeActionVariationBinary(pst1, co1Curative2)));
        // Check state co1Curative2 - opB, pst3 is available in curative1 and curative2 but only the variation in curative2 is checked
        OpenRaoMPConstraint constraintOpBCo1Curative2 = linearProblem.getMaxRaPerTsoConstraint("opB", co1Curative2);
        assertEquals(0, constraintOpBCo1Curative2.lb());
        assertEquals(2, constraintOpBCo1Curative2.ub());
        assertEquals(1, constraintOpBCo1Curative2.getCoefficient(linearProblem.getRangeActionVariationBinary(pst3, co1Curative2)));
        exception = assertThrows(OpenRaoException.class, () -> linearProblem.getRangeActionVariationBinary(pst3, co1Curative1));
        assertEquals("Variable " + rangeActionBinaryVariableId(pst3, co1Curative1) + " has not been created yet", exception.getMessage());
    }

    @Test
    void testMaxPstPerTsoUsageLimitInMultiCurativeSecondPreventive() {
        // Check that max pst per tso usage limit is applied correctly in multi curative scenario with second preventive state

        setUpMultiCurativeIn2P();

        RangeActionLimitationParameters raLimitationParameters = new RangeActionLimitationParameters();
        raLimitationParameters.setMaxPstPerTso(co1Curative1, Map.of("opA", 1, "opB", 2, "opC", 2));
        raLimitationParameters.setMaxPstPerTso(co1Curative2, Map.of("opA", 2, "opC", 2));

        RaUsageLimitsFiller raUsageLimitsFiller = new RaUsageLimitsFiller(
            rangeActionsPerStateMultiCurative,
            prePerimeterRangeActionSetpointResult,
            raLimitationParameters,
            PstModel.CONTINUOUS,
            false);

        linearProblem = new LinearProblemBuilder()
            .withProblemFiller(coreProblemFiller)
            .withProblemFiller(raUsageLimitsFiller)
            .withSolver(Solver.SCIP)
            .build();

        linearProblem.fill(flowResult, sensitivityResult);

        // prev is not limited by a max-pst-per-tso limit so the contraint should not be created
        Exception exception = assertThrows(OpenRaoException.class, () -> linearProblem.getMaxPstPerTsoConstraint("opA", preventiveState));
        assertEquals("Constraint maxpstpertso_opA_preventiveState_constraint has not been created yet", exception.getMessage());

        // Check state co1Curative1 - opA
        OpenRaoMPConstraint constraintOpACo1Curative1 = linearProblem.getMaxPstPerTsoConstraint("opA", co1Curative1);
        assertEquals(0, constraintOpACo1Curative1.lb());
        assertEquals(1, constraintOpACo1Curative1.ub());
        assertEquals(1, constraintOpACo1Curative1.getCoefficient(linearProblem.getRangeActionVariationBinary(pst1, co1Curative1)));
        assertEquals(0, constraintOpACo1Curative1.getCoefficient(linearProblem.getRangeActionVariationBinary(hvdc, co1Curative1))); // even if opA, it is not a PST
        assertEquals(0, constraintOpACo1Curative1.getCoefficient(linearProblem.getRangeActionVariationBinary(injection, co1Curative1))); // not opA but opC
        // Check state co1Curative1 - opB, a limit is defined but no range action is concerned
        OpenRaoMPConstraint constraintOpBCo1Curative1 = linearProblem.getMaxPstPerTsoConstraint("opB", co1Curative1);
        assertEquals(0, constraintOpBCo1Curative1.lb());
        assertEquals(2, constraintOpBCo1Curative1.ub());
        assertEquals(0, constraintOpBCo1Curative1.getCoefficient(linearProblem.getRangeActionVariationBinary(pst1, co1Curative1)));
        assertEquals(0, constraintOpBCo1Curative1.getCoefficient(linearProblem.getRangeActionVariationBinary(hvdc, co1Curative1)));
        assertEquals(0, constraintOpBCo1Curative1.getCoefficient(linearProblem.getRangeActionVariationBinary(injection, co1Curative1)));
        // Check state co1Curative1 - opC
        OpenRaoMPConstraint constraintOpCCo1Curative1 = linearProblem.getMaxPstPerTsoConstraint("opC", co1Curative1);
        assertEquals(0, constraintOpCCo1Curative1.lb());
        assertEquals(2, constraintOpCCo1Curative1.ub());
        assertEquals(0, constraintOpCCo1Curative1.getCoefficient(linearProblem.getRangeActionVariationBinary(injection, co1Curative1)));

        // Check state co1Curative2 - opA, check that we consider both the range action from curative2 AND curative1
        OpenRaoMPConstraint constraintOpACo1Curative2 = linearProblem.getMaxPstPerTsoConstraint("opA", co1Curative2);
        assertEquals(0, constraintOpACo1Curative2.lb());
        assertEquals(2, constraintOpACo1Curative2.ub());
        assertEquals(1, constraintOpACo1Curative2.getCoefficient(linearProblem.getRangeActionVariationBinary(pst1, co1Curative1)));
        assertEquals(1, constraintOpACo1Curative2.getCoefficient(linearProblem.getRangeActionVariationBinary(pst2, co1Curative1)));
        assertEquals(0, constraintOpACo1Curative2.getCoefficient(linearProblem.getRangeActionVariationBinary(hvdc, co1Curative1))); // not a PST
        assertEquals(1, constraintOpACo1Curative2.getCoefficient(linearProblem.getRangeActionVariationBinary(pst1, co1Curative2)));

        // Check state co1Curative2 - opB, there is a range action opB (pst3) but no max-pst-per-tso defined for this TSO for this state
        exception = assertThrows(OpenRaoException.class, () -> linearProblem.getMaxPstPerTsoConstraint("opB", co1Curative2));
        assertEquals("Constraint maxpstpertso_opB_co1Curative2_constraint has not been created yet", exception.getMessage());

        // Check state co1Curative2 - opC, no range action from opC available in co1Curative2 but one was available in curative1 so it needs to be considered
        // + the limit is > to the number of ra considered but the constraint is still created
        OpenRaoMPConstraint constraintOpCCo1Curative2 = linearProblem.getMaxPstPerTsoConstraint("opC", co1Curative2);
        assertEquals(0, constraintOpCCo1Curative2.lb());
        assertEquals(2, constraintOpCCo1Curative2.ub());
        assertEquals(0, constraintOpCCo1Curative2.getCoefficient(linearProblem.getRangeActionVariationBinary(injection, co1Curative1)));
    }

    @Test
    void testMaxPstPerTsoUsageLimitInMultiCurativeSecondPreventiveStartingFromCurative2() {
        // Check that the max-pst-per-tso usage limit is correctly defined in multi curative scenarios when no limit is defined in curative1 for one of the tso
        setUpMultiCurativeIn2P();

        RangeActionLimitationParameters raLimitationParameters = new RangeActionLimitationParameters();
        raLimitationParameters.setMaxPstPerTso(co1Curative1, Map.of("opA", 1));
        raLimitationParameters.setMaxPstPerTso(co1Curative2, Map.of("opA", 2, "opB", 2));

        RaUsageLimitsFiller raUsageLimitsFiller = new RaUsageLimitsFiller(
            rangeActionsPerStateMultiCurative,
            prePerimeterRangeActionSetpointResult,
            raLimitationParameters,
            PstModel.CONTINUOUS,
            false);

        linearProblem = new LinearProblemBuilder()
            .withProblemFiller(coreProblemFiller)
            .withProblemFiller(raUsageLimitsFiller)
            .withSolver(Solver.SCIP)
            .build();

        linearProblem.fill(flowResult, sensitivityResult);

        // Check state co1Curative1 - opA
        OpenRaoMPConstraint constraintOpACo1Curative1 = linearProblem.getMaxPstPerTsoConstraint("opA", co1Curative1);
        assertEquals(0, constraintOpACo1Curative1.lb());
        assertEquals(1, constraintOpACo1Curative1.ub());
        assertEquals(1, constraintOpACo1Curative1.getCoefficient(linearProblem.getRangeActionVariationBinary(pst1, co1Curative1)));
        assertEquals(0, constraintOpACo1Curative1.getCoefficient(linearProblem.getRangeActionVariationBinary(hvdc, co1Curative1))); // even if opA, it is not a PST
        assertEquals(0, constraintOpACo1Curative1.getCoefficient(linearProblem.getRangeActionVariationBinary(injection, co1Curative1))); // not opA but opC
        // Check state co1Curative1 - opB, a limit is defined but no range action is concerned
        Exception exception = assertThrows(OpenRaoException.class, () -> linearProblem.getMaxPstPerTsoConstraint("opB", co1Curative1));
        assertEquals("Constraint maxpstpertso_opB_co1Curative1_constraint has not been created yet", exception.getMessage());

        // Check state co1Curative2 - opA, check that we consider both the range action from curative2 AND curative1
        OpenRaoMPConstraint constraintOpACo1Curative2 = linearProblem.getMaxPstPerTsoConstraint("opA", co1Curative2);
        assertEquals(0, constraintOpACo1Curative2.lb());
        assertEquals(2, constraintOpACo1Curative2.ub());
        assertEquals(1, constraintOpACo1Curative2.getCoefficient(linearProblem.getRangeActionVariationBinary(pst1, co1Curative1)));
        assertEquals(1, constraintOpACo1Curative2.getCoefficient(linearProblem.getRangeActionVariationBinary(pst2, co1Curative1)));
        assertEquals(0, constraintOpACo1Curative2.getCoefficient(linearProblem.getRangeActionVariationBinary(hvdc, co1Curative1))); // not a PST
        assertEquals(1, constraintOpACo1Curative2.getCoefficient(linearProblem.getRangeActionVariationBinary(pst1, co1Curative2)));
        // Check state co1Curative2 - opB, pst3 is available in curative1 and curative2 but only the variation in curative2 is checked
        OpenRaoMPConstraint constraintOpBCo1Curative2 = linearProblem.getMaxPstPerTsoConstraint("opB", co1Curative2);
        assertEquals(0, constraintOpBCo1Curative2.lb());
        assertEquals(2, constraintOpBCo1Curative2.ub());
        assertEquals(1, constraintOpBCo1Curative2.getCoefficient(linearProblem.getRangeActionVariationBinary(pst3, co1Curative2)));
        exception = assertThrows(OpenRaoException.class, () -> linearProblem.getRangeActionVariationBinary(pst3, co1Curative1));
        assertEquals("Variable " + rangeActionBinaryVariableId(pst3, co1Curative1) + " has not been created yet", exception.getMessage());
    }

    @Test
    void testMaxElementaryActionPerTsoUsageLimitMultiCurativeSecondPreventive() {
        setUpMultiCurativeIn2P();
        when(prePerimeterRangeActionSetpointResult.getTap(pst1)).thenReturn(1);
        when(prePerimeterRangeActionSetpointResult.getTap(pst2)).thenReturn(1);
        when(pst1.getCurrentTapPosition(network)).thenReturn(-1);
        when(pst2.getCurrentTapPosition(network)).thenReturn(0);

        RangeActionLimitationParameters raLimitationParameters = new RangeActionLimitationParameters();
        raLimitationParameters.setMaxElementaryActionsPerTso(co1Curative1, Map.of("opA", 14, "opB", 12));
        raLimitationParameters.setMaxElementaryActionsPerTso(co1Curative2, Map.of("opA", 16, "opB", 16));

        RaUsageLimitsFiller raUsageLimitsFiller = new RaUsageLimitsFiller(
            rangeActionsPerStateMultiCurative,
            prePerimeterRangeActionSetpointResult,
            raLimitationParameters,
            PstModel.APPROXIMATED_INTEGERS,
            false);

        Map<State, Set<PstRangeAction>> pstRangeActionsPerState = Map.of(
            co1Curative1, Set.of(pst1, pst2),
            co1Curative2, Set.of(pst1, pst3),
            co2Curative2, Set.of(pst2, pst3),
            preventiveState, Set.of()
        );

        OptimizationPerimeter optimizationPerimeter = Mockito.mock(OptimizationPerimeter.class);
        when(optimizationPerimeter.getMainOptimizationState()).thenReturn(preventiveState);
        when(optimizationPerimeter.getRangeActionsPerState()).thenReturn(rangeActionsPerStateMultiCurative);

        DiscretePstTapFiller discretePstTapFiller = new DiscretePstTapFiller(
            optimizationPerimeter,
            pstRangeActionsPerState,
            prePerimeterRangeActionSetpointResult,
            new RangeActionsOptimizationParameters(),
            false,
            true
        );

        linearProblem = new LinearProblemBuilder()
            .withProblemFiller(coreProblemFiller)
            .withProblemFiller(discretePstTapFiller)
            .withProblemFiller(raUsageLimitsFiller)
            .withSolver(Solver.SCIP)
            .withInitialRangeActionActivationResult(prePerimeterRangeActionActivationResult)
            .build();

        linearProblem.fill(flowResult, sensitivityResult);

        // Check co1Curative1 - opA
        OpenRaoMPConstraint constraintOpACo1Curative1 = linearProblem.getTsoMaxElementaryActionsConstraint("opA", co1Curative1);
        assertEquals(0, constraintOpACo1Curative1.lb());
        assertEquals(14, constraintOpACo1Curative1.ub());
        assertEquals(1, constraintOpACo1Curative1.getCoefficient(linearProblem.getTotalPstRangeActionTapVariationVariable(pst1, co1Curative1, LinearProblem.VariationDirectionExtension.UPWARD)));
        assertEquals(1, constraintOpACo1Curative1.getCoefficient(linearProblem.getTotalPstRangeActionTapVariationVariable(pst1, co1Curative1, LinearProblem.VariationDirectionExtension.DOWNWARD)));
        assertEquals(1, constraintOpACo1Curative1.getCoefficient(linearProblem.getTotalPstRangeActionTapVariationVariable(pst2, co1Curative1, LinearProblem.VariationDirectionExtension.UPWARD)));
        assertEquals(1, constraintOpACo1Curative1.getCoefficient(linearProblem.getTotalPstRangeActionTapVariationVariable(pst2, co1Curative1, LinearProblem.VariationDirectionExtension.DOWNWARD)));

        // Check co1Curative1 - opB, no PST from opB in co1Curative1, even if a limit for opB is given no constraint is created
        Exception exception = assertThrows(OpenRaoException.class, () -> linearProblem.getTsoMaxElementaryActionsConstraint("opB", co1Curative1));
        assertEquals("Constraint maxelementaryactionspertso_opB_co1Curative1_constraint has not been created yet", exception.getMessage());

        // Check co1Curative2 - opA, even if pst2 is only available in curative1, it still needs to be considered in curative2 !!
        OpenRaoMPConstraint constraintOpACo1Curative2 = linearProblem.getTsoMaxElementaryActionsConstraint("opA", co1Curative2);
        assertEquals(0, constraintOpACo1Curative2.lb());
        assertEquals(16, constraintOpACo1Curative2.ub());
        assertEquals(1, constraintOpACo1Curative2.getCoefficient(linearProblem.getTotalPstRangeActionTapVariationVariable(pst1, co1Curative1, LinearProblem.VariationDirectionExtension.UPWARD)));
        assertEquals(1, constraintOpACo1Curative2.getCoefficient(linearProblem.getTotalPstRangeActionTapVariationVariable(pst1, co1Curative1, LinearProblem.VariationDirectionExtension.DOWNWARD)));
        assertEquals(1, constraintOpACo1Curative2.getCoefficient(linearProblem.getTotalPstRangeActionTapVariationVariable(pst1, co1Curative2, LinearProblem.VariationDirectionExtension.UPWARD)));
        assertEquals(1, constraintOpACo1Curative2.getCoefficient(linearProblem.getTotalPstRangeActionTapVariationVariable(pst1, co1Curative2, LinearProblem.VariationDirectionExtension.DOWNWARD)));
        assertEquals(1, constraintOpACo1Curative2.getCoefficient(linearProblem.getTotalPstRangeActionTapVariationVariable(pst2, co1Curative1, LinearProblem.VariationDirectionExtension.UPWARD)));
        assertEquals(1, constraintOpACo1Curative2.getCoefficient(linearProblem.getTotalPstRangeActionTapVariationVariable(pst2, co1Curative1, LinearProblem.VariationDirectionExtension.DOWNWARD)));
        // PST3 is from opB
        assertEquals(0, constraintOpACo1Curative2.getCoefficient(linearProblem.getTotalPstRangeActionTapVariationVariable(pst3, co1Curative2, LinearProblem.VariationDirectionExtension.UPWARD)));
        assertEquals(0, constraintOpACo1Curative2.getCoefficient(linearProblem.getTotalPstRangeActionTapVariationVariable(pst3, co1Curative2, LinearProblem.VariationDirectionExtension.DOWNWARD)));

        // Check co1Curative2 - opB
        OpenRaoMPConstraint constraintOpBCo1Curative2 = linearProblem.getTsoMaxElementaryActionsConstraint("opB", co1Curative2);
        assertEquals(0, constraintOpBCo1Curative2.lb());
        assertEquals(16, constraintOpBCo1Curative2.ub());
        assertEquals(1, constraintOpBCo1Curative2.getCoefficient(linearProblem.getTotalPstRangeActionTapVariationVariable(pst3, co1Curative2, LinearProblem.VariationDirectionExtension.UPWARD)));
        assertEquals(1, constraintOpBCo1Curative2.getCoefficient(linearProblem.getTotalPstRangeActionTapVariationVariable(pst3, co1Curative2, LinearProblem.VariationDirectionExtension.DOWNWARD)));
        exception = assertThrows(OpenRaoException.class, () -> linearProblem.getTotalPstRangeActionTapVariationVariable(pst3, co1Curative1, LinearProblem.VariationDirectionExtension.DOWNWARD));
        assertEquals("Variable totalpstrangeactiontapvariation_pst3_co1Curative1_variable_DOWNWARD has not been created yet", exception.getMessage());
        exception = assertThrows(OpenRaoException.class, () -> linearProblem.getTotalPstRangeActionTapVariationVariable(pst3, co1Curative1, LinearProblem.VariationDirectionExtension.UPWARD));
        assertEquals("Variable totalpstrangeactiontapvariation_pst3_co1Curative1_variable_UPWARD has not been created yet", exception.getMessage());
    }

    @Test
    void testMaxElementaryActionPerTsoUsageLimitMultiCurativeSecondPreventiveStartingFromCurative2() {
        // Check that the max-elementary-actions-per-tso usage limit is correctly defined in multi curative scenarios when no limit is defined in curative1 for one of the tso
        setUpMultiCurativeIn2P();
        when(prePerimeterRangeActionSetpointResult.getTap(pst1)).thenReturn(1);
        when(prePerimeterRangeActionSetpointResult.getTap(pst2)).thenReturn(1);
        when(pst1.getCurrentTapPosition(network)).thenReturn(-1);
        when(pst2.getCurrentTapPosition(network)).thenReturn(0);

        RangeActionLimitationParameters raLimitationParameters = new RangeActionLimitationParameters();
        raLimitationParameters.setMaxElementaryActionsPerTso(co1Curative1, Map.of());
        raLimitationParameters.setMaxElementaryActionsPerTso(co1Curative2, Map.of("opA", 16));

        RaUsageLimitsFiller raUsageLimitsFiller = new RaUsageLimitsFiller(
            rangeActionsPerStateMultiCurative,
            prePerimeterRangeActionSetpointResult,
            raLimitationParameters,
            PstModel.APPROXIMATED_INTEGERS,
            false);

        Map<State, Set<PstRangeAction>> pstRangeActionsPerState = Map.of(
            co1Curative1, Set.of(pst1, pst2),
            co1Curative2, Set.of(pst1, pst3),
            preventiveState, Set.of()
        );

        OptimizationPerimeter optimizationPerimeter = Mockito.mock(OptimizationPerimeter.class);
        when(optimizationPerimeter.getMainOptimizationState()).thenReturn(preventiveState);
        when(optimizationPerimeter.getRangeActionsPerState()).thenReturn(rangeActionsPerStateMultiCurative);

        DiscretePstTapFiller discretePstTapFiller = new DiscretePstTapFiller(
            optimizationPerimeter,
            pstRangeActionsPerState,
            prePerimeterRangeActionSetpointResult,
            new RangeActionsOptimizationParameters(),
            false,
            true
        );

        linearProblem = new LinearProblemBuilder()
            .withProblemFiller(coreProblemFiller)
            .withProblemFiller(discretePstTapFiller)
            .withProblemFiller(raUsageLimitsFiller)
            .withSolver(Solver.SCIP)
            .withInitialRangeActionActivationResult(prePerimeterRangeActionActivationResult)
            .build();

        linearProblem.fill(flowResult, sensitivityResult);

        // Check co1Curative1 - opA
        Exception exception = assertThrows(OpenRaoException.class, () -> linearProblem.getTsoMaxElementaryActionsConstraint("opA", co1Curative1));
        assertEquals("Constraint maxelementaryactionspertso_opA_co1Curative1_constraint has not been created yet", exception.getMessage());

        // Check co1Curative2 - opA, even if no limit is defined in curative1
        OpenRaoMPConstraint constraintOpACo1Curative2 = linearProblem.getTsoMaxElementaryActionsConstraint("opA", co1Curative2);
        assertEquals(0, constraintOpACo1Curative2.lb());
        assertEquals(16, constraintOpACo1Curative2.ub());
        // We take into account pst1, co1Curative1 because we need the total variation in curative1 to get the total variation in curative2.
        assertEquals(1, constraintOpACo1Curative2.getCoefficient(linearProblem.getTotalPstRangeActionTapVariationVariable(pst1, co1Curative1, LinearProblem.VariationDirectionExtension.UPWARD)));
        assertEquals(1, constraintOpACo1Curative2.getCoefficient(linearProblem.getTotalPstRangeActionTapVariationVariable(pst1, co1Curative1, LinearProblem.VariationDirectionExtension.DOWNWARD)));
        assertEquals(1, constraintOpACo1Curative2.getCoefficient(linearProblem.getTotalPstRangeActionTapVariationVariable(pst1, co1Curative2, LinearProblem.VariationDirectionExtension.UPWARD)));
        assertEquals(1, constraintOpACo1Curative2.getCoefficient(linearProblem.getTotalPstRangeActionTapVariationVariable(pst1, co1Curative2, LinearProblem.VariationDirectionExtension.DOWNWARD)));
        // pst2 not available in curative2, how much pst2 moved in curative1 should not impact the elementary limit in curative2
        assertEquals(0, constraintOpACo1Curative2.getCoefficient(linearProblem.getTotalPstRangeActionTapVariationVariable(pst2, co1Curative1, LinearProblem.VariationDirectionExtension.UPWARD)));
        assertEquals(0, constraintOpACo1Curative2.getCoefficient(linearProblem.getTotalPstRangeActionTapVariationVariable(pst2, co1Curative1, LinearProblem.VariationDirectionExtension.DOWNWARD)));
    }

    @Test
    void testMaxElementaryActionPerTsoUsageLimitHybrid() {
        setUpMultiCurativeIn2P();

        when(prePerimeterRangeActionSetpointResult.getTap(pst1)).thenReturn(1);
        when(prePerimeterRangeActionSetpointResult.getTap(pst2)).thenReturn(1);
        when(pst1.getCurrentTapPosition(network)).thenReturn(-1);
        when(pst2.getCurrentTapPosition(network)).thenReturn(0);

        RangeActionLimitationParameters raLimitationParameters = new RangeActionLimitationParameters();
        raLimitationParameters.setMaxElementaryActionsPerTso(co1Curative1, Map.of("opA", 14));
        raLimitationParameters.setMaxElementaryActionsPerTso(co1Curative2, Map.of("opA", 16));

        RaUsageLimitsFiller raUsageLimitsFiller = new RaUsageLimitsFiller(
            rangeActionsPerStateMultiCurative,
            prePerimeterRangeActionSetpointResult,
            raLimitationParameters,
            PstModel.HYBRID,
            false);

        Map<State, Set<PstRangeAction>> pstRangeActionsPerState = Map.of(
            co1Curative1, Set.of(pst1, pst2),
            co1Curative2, Set.of(pst1, pst3),
            preventiveState, Set.of()
        );

        OptimizationPerimeter optimizationPerimeter = Mockito.mock(OptimizationPerimeter.class);
        when(optimizationPerimeter.getMainOptimizationState()).thenReturn(preventiveState);
        when(optimizationPerimeter.getRangeActionsPerState()).thenReturn(rangeActionsPerStateMultiCurative);

        DiscretePstTapFiller discretePstTapFiller = new DiscretePstTapFiller(
            optimizationPerimeter,
            pstRangeActionsPerState,
            prePerimeterRangeActionSetpointResult,
            new RangeActionsOptimizationParameters(),
            false,
            true
        );
        ContinuousRangeActionGroupFiller continuousFiller = new ContinuousRangeActionGroupFiller(Map.of());
        DiscretePstGroupFiller discreteGroupFiller = new DiscretePstGroupFiller(state, Map.of());

        HybridPstProblemFiller hybridFiller = new HybridPstProblemFiller(optimizationPerimeter, (new RaoParameters(ReportNode.NO_OP)).getRangeActionsOptimizationParameters(),
            false, continuousFiller, discretePstTapFiller, discreteGroupFiller);

        linearProblem = new LinearProblemBuilder()
            .withProblemFiller(coreProblemFiller)
            .withProblemFiller(hybridFiller)
            .withProblemFiller(raUsageLimitsFiller)
            .withSolver(Solver.SCIP)
            .withInitialRangeActionActivationResult(prePerimeterRangeActionActivationResult)
            .build();

        linearProblem.fill(flowResult, sensitivityResult);

        OpenRaoMPConstraint constraintOpACo1Curative1FirstFill = linearProblem.getTsoMaxElementaryActionsConstraint("opA", co1Curative1);
        for (LinearProblem.VariationDirectionExtension direction : LinearProblem.VariationDirectionExtension.values()) {
            assertEquals(2d / 6.9d, constraintOpACo1Curative1FirstFill.getCoefficient(linearProblem.getRangeActionVariationVariable(
                pst1, co1Curative1, direction)), DOUBLE_TOLERANCE);
            assertEquals(1d / 3d, constraintOpACo1Curative1FirstFill.getCoefficient(linearProblem.getRangeActionVariationVariable(
                pst2, co1Curative1, direction)), DOUBLE_TOLERANCE);
        }

        OpenRaoMPConstraint constraintOpACo1Curative2FirstFill = linearProblem.getTsoMaxElementaryActionsConstraint("opA", co1Curative2);
        for (LinearProblem.VariationDirectionExtension direction : LinearProblem.VariationDirectionExtension.values()) {
            assertEquals(2d / 6.9d, constraintOpACo1Curative2FirstFill.getCoefficient(linearProblem.getRangeActionVariationVariable(
                pst1, co1Curative1, direction)), DOUBLE_TOLERANCE);
            assertEquals(2d / 6.9d, constraintOpACo1Curative2FirstFill.getCoefficient(linearProblem.getRangeActionVariationVariable(
                pst1, co1Curative2, direction)), DOUBLE_TOLERANCE);
            assertEquals(1d / 3d, constraintOpACo1Curative2FirstFill.getCoefficient(linearProblem.getRangeActionVariationVariable(
                pst2, co1Curative1, direction)), DOUBLE_TOLERANCE);
        }

        linearProblem.updateBetweenMipIteration(prePerimeterRangeActionActivationResult);

        // recheck the constraint after updating the problem after a first mip iteration
        OpenRaoMPConstraint constraintOpACo1Curative2 = linearProblem.getTsoMaxElementaryActionsConstraint("opA", co1Curative2);
        assertEquals(0, constraintOpACo1Curative2.lb());
        assertEquals(16, constraintOpACo1Curative2.ub());

        // Check that we use the total tap variation variable
        for (LinearProblem.VariationDirectionExtension direction : LinearProblem.VariationDirectionExtension.values()) {
            assertEquals(1, constraintOpACo1Curative2.getCoefficient(linearProblem.getTotalPstRangeActionTapVariationVariable(pst1, co1Curative1, direction)));
            assertEquals(1, constraintOpACo1Curative2.getCoefficient(linearProblem.getTotalPstRangeActionTapVariationVariable(pst1, co1Curative2, direction)));
            assertEquals(0, constraintOpACo1Curative2.getCoefficient(linearProblem.getRangeActionVariationVariable(pst1, co1Curative1, direction)));
            assertEquals(0, constraintOpACo1Curative2.getCoefficient(linearProblem.getRangeActionVariationVariable(pst1, co1Curative2, direction)));
            assertEquals(1, constraintOpACo1Curative2.getCoefficient(linearProblem.getTotalPstRangeActionTapVariationVariable(pst2, co1Curative1, direction)));
            assertEquals(0, constraintOpACo1Curative2.getCoefficient(linearProblem.getRangeActionVariationVariable(pst2, co1Curative1, direction)));
        }

        linearProblem.reset();

        // Check that after second fill we don't use the RangeActionVariationVariable anymore
        linearProblem.fill(flowResult, sensitivityResult);
        constraintOpACo1Curative2 = linearProblem.getTsoMaxElementaryActionsConstraint("opA", co1Curative2);
        for (LinearProblem.VariationDirectionExtension direction : LinearProblem.VariationDirectionExtension.values()) {
            assertEquals(1, constraintOpACo1Curative2.getCoefficient(linearProblem.getTotalPstRangeActionTapVariationVariable(pst1, co1Curative1, direction)));
            assertEquals(1, constraintOpACo1Curative2.getCoefficient(linearProblem.getTotalPstRangeActionTapVariationVariable(pst1, co1Curative2, direction)));
            assertEquals(0, constraintOpACo1Curative2.getCoefficient(linearProblem.getRangeActionVariationVariable(pst1, co1Curative1, direction)));
            assertEquals(0, constraintOpACo1Curative2.getCoefficient(linearProblem.getRangeActionVariationVariable(pst1, co1Curative2, direction)));
            assertEquals(1, constraintOpACo1Curative2.getCoefficient(linearProblem.getTotalPstRangeActionTapVariationVariable(pst2, co1Curative1, direction)));
            assertEquals(0, constraintOpACo1Curative2.getCoefficient(linearProblem.getRangeActionVariationVariable(pst2, co1Curative1, direction)));
        }

    }

}
