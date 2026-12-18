/*
 * Copyright (c) 2022, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms;

import com.powsybl.iidm.network.TwoSides;
import com.powsybl.openrao.commons.Unit;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.cnec.FlowCnec;
import com.powsybl.openrao.data.raoresult.api.ComputationStatus;
import com.powsybl.openrao.raoapi.parameters.LoopFlowParameters;
import com.powsybl.openrao.raoapi.parameters.MnecParameters;
import com.powsybl.openrao.raoapi.parameters.ObjectiveFunctionParameters;
import com.powsybl.openrao.raoapi.parameters.RangeActionsOptimizationParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.PtdfApproximation;
import com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoCostlyMinMarginParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoLoopFlowParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoMnecParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoRangeActionsOptimizationParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoRelativeMarginsParameters;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.fillers.ContinuousRangeActionGroupFiller;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.fillers.DiscretePstGroupFiller;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.fillers.DiscretePstTapFiller;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.fillers.MarginCoreProblemFiller;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.fillers.MaxLoopFlowFiller;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.fillers.MaxMinMarginFiller;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.fillers.MaxMinRelativeMarginFiller;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.fillers.MnecFiller;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.fillers.ProblemFiller;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.fillers.RaUsageLimitsFiller;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.fillers.UnoptimizedCnecFiller;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.linearproblem.LinearProblem;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.linearproblem.LinearProblemBuilder;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.inputs.IteratingLinearOptimizerInput;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.parameters.IteratingLinearOptimizerParameters;
import com.powsybl.openrao.raoimpl.commons.optimizationperimeters.CurativeOptimizationPerimeter;
import com.powsybl.openrao.raoimpl.commons.optimizationperimeters.OptimizationPerimeter;
import com.powsybl.openrao.raoimpl.commons.optimizationperimeters.PreventiveOptimizationPerimeter;
import com.powsybl.openrao.raoimpl.commons.parameters.RangeActionLimitationParameters;
import com.powsybl.openrao.raoimpl.commons.parameters.UnoptimizedCnecParameters;
import com.powsybl.openrao.raoimpl.result.api.FlowResult;
import com.powsybl.openrao.raoimpl.result.api.RangeActionActivationResult;
import com.powsybl.openrao.raoimpl.result.api.SensitivityResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mockito;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * @author Philippe Edwards {@literal <philippe.edwards at rte-france.com>}
 */
class LinearProblemBuilderTest {
    private LinearProblemBuilder linearProblemBuilder;
    private IteratingLinearOptimizerInput inputs;
    private IteratingLinearOptimizerParameters parameters;
    private SearchTreeRaoRangeActionsOptimizationParameters rangeActionParametersExtension;
    private OptimizationPerimeter optimizationPerimeter;
    private State optimizationState;
    private SearchTreeRaoRelativeMarginsParameters relativeMarginParameters;
    private SearchTreeRaoCostlyMinMarginParameters minMarginsParameters;
    private FlowResult preOptimizationFlowResult;
    private FlowResult flowResult;
    private SensitivityResult sensitivityResult;
    private final Set<FlowCnec> cnecs = new HashSet<>();

    @BeforeEach
    public void setup() {
        linearProblemBuilder = new LinearProblemBuilder();
        inputs = Mockito.mock(IteratingLinearOptimizerInput.class);
        parameters = Mockito.mock(IteratingLinearOptimizerParameters.class);

        final SearchTreeRaoRangeActionsOptimizationParameters.LinearOptimizationSolver solverParameters = Mockito.mock(SearchTreeRaoRangeActionsOptimizationParameters.LinearOptimizationSolver.class);
        when(solverParameters.getSolver()).thenReturn(SearchTreeRaoRangeActionsOptimizationParameters.Solver.SCIP);
        when(parameters.getSolverParameters()).thenReturn(solverParameters);
        final RangeActionsOptimizationParameters rangeActionParameters = Mockito.mock(RangeActionsOptimizationParameters.class);
        when(parameters.getRangeActionParameters()).thenReturn(rangeActionParameters);
        rangeActionParametersExtension = Mockito.mock(SearchTreeRaoRangeActionsOptimizationParameters.class);
        when(parameters.getRangeActionParametersExtension()).thenReturn(rangeActionParametersExtension);
        relativeMarginParameters = Mockito.mock(SearchTreeRaoRelativeMarginsParameters.class);
        when(parameters.getMaxMinRelativeMarginParameters()).thenReturn(relativeMarginParameters);
        minMarginsParameters = Mockito.mock(SearchTreeRaoCostlyMinMarginParameters.class);
        when(parameters.getMinMarginParameters()).thenReturn(minMarginsParameters);
        MnecParameters mnecParameters = Mockito.mock(MnecParameters.class);
        when(parameters.getMnecParameters()).thenReturn(mnecParameters);
        SearchTreeRaoMnecParameters mnecParametersExtension = Mockito.mock(SearchTreeRaoMnecParameters.class);
        when(parameters.getMnecParametersExtension()).thenReturn(mnecParametersExtension);
        LoopFlowParameters loopFlowParameters = Mockito.mock(LoopFlowParameters.class);
        when(parameters.getLoopFlowParameters()).thenReturn(loopFlowParameters);
        SearchTreeRaoLoopFlowParameters loopFlowParametersExtension = Mockito.mock(SearchTreeRaoLoopFlowParameters.class);
        when(parameters.getLoopFlowParametersExtension()).thenReturn(loopFlowParametersExtension);

        optimizationState = Mockito.mock(State.class);
        when(optimizationState.getTimestamp()).thenReturn(Optional.empty());
        optimizationPerimeter = Mockito.mock(CurativeOptimizationPerimeter.class);
        when(inputs.optimizationPerimeter()).thenReturn(optimizationPerimeter);
        when(optimizationPerimeter.getMainOptimizationState()).thenReturn(optimizationState);
    }

    @Test
    void testBuildMaxMarginContinuous() {
        when(rangeActionParametersExtension.getPstModel()).thenReturn(SearchTreeRaoRangeActionsOptimizationParameters.PstModel.CONTINUOUS);
        when(parameters.getObjectiveFunction()).thenReturn(ObjectiveFunctionParameters.ObjectiveFunctionType.MAX_MIN_MARGIN);
        when(parameters.getFlowUnit()).thenReturn(Unit.MEGAWATT);

        LinearProblem linearProblem = linearProblemBuilder.buildFromInputsAndParameters(inputs, parameters);
        assertNotNull(linearProblem);
        List<ProblemFiller> fillers = linearProblem.getFillers();
        assertEquals(3, fillers.size());
        assertInstanceOf(MarginCoreProblemFiller.class, fillers.getFirst());
        assertInstanceOf(MaxMinMarginFiller.class, fillers.get(1));
        assertInstanceOf(ContinuousRangeActionGroupFiller.class, fillers.get(2));
    }

    @Test
    void testBuildMaxMarginDiscrete() {
        when(rangeActionParametersExtension.getPstModel()).thenReturn(SearchTreeRaoRangeActionsOptimizationParameters.PstModel.APPROXIMATED_INTEGERS);
        when(parameters.getObjectiveFunction()).thenReturn(ObjectiveFunctionParameters.ObjectiveFunctionType.MAX_MIN_MARGIN);
        when(parameters.getFlowUnit()).thenReturn(Unit.MEGAWATT);

        LinearProblem linearProblem = linearProblemBuilder.buildFromInputsAndParameters(inputs, parameters);
        assertNotNull(linearProblem);
        List<ProblemFiller> fillers = linearProblem.getFillers();
        assertEquals(5, fillers.size());
        assertInstanceOf(MarginCoreProblemFiller.class, fillers.getFirst());
        assertInstanceOf(MaxMinMarginFiller.class, fillers.get(1));
        assertInstanceOf(DiscretePstTapFiller.class, fillers.get(2));
        assertInstanceOf(DiscretePstGroupFiller.class, fillers.get(3));
        assertInstanceOf(ContinuousRangeActionGroupFiller.class, fillers.get(4));
    }

    @Test
    void testBuildMaxRelativeMarginContinuous() {
        when(rangeActionParametersExtension.getPstModel()).thenReturn(SearchTreeRaoRangeActionsOptimizationParameters.PstModel.CONTINUOUS);
        when(parameters.getObjectiveFunction()).thenReturn(ObjectiveFunctionParameters.ObjectiveFunctionType.MAX_MIN_RELATIVE_MARGIN);
        when(parameters.getFlowUnit()).thenReturn(Unit.MEGAWATT);

        LinearProblem linearProblem = linearProblemBuilder.buildFromInputsAndParameters(inputs, parameters);
        assertNotNull(linearProblem);
        List<ProblemFiller> fillers = linearProblem.getFillers();
        assertEquals(3, fillers.size());
        assertInstanceOf(MarginCoreProblemFiller.class, fillers.getFirst());
        assertInstanceOf(MaxMinRelativeMarginFiller.class, fillers.get(1));
        assertInstanceOf(ContinuousRangeActionGroupFiller.class, fillers.get(2));
    }

    @Test
    void testBuildMaxMarginContinuousMnecLoopflowUnoptimized() {
        when(rangeActionParametersExtension.getPstModel()).thenReturn(SearchTreeRaoRangeActionsOptimizationParameters.PstModel.CONTINUOUS);
        when(parameters.getObjectiveFunction()).thenReturn(ObjectiveFunctionParameters.ObjectiveFunctionType.MAX_MIN_MARGIN);
        when(parameters.getFlowUnit()).thenReturn(Unit.MEGAWATT);
        when(parameters.getFlowUnit()).thenReturn(Unit.MEGAWATT);

        when(parameters.isRaoWithMnecLimitation()).thenReturn(true);
        when(parameters.isRaoWithLoopFlowLimitation()).thenReturn(true);
        when(parameters.getUnoptimizedCnecParameters()).thenReturn(Mockito.mock(UnoptimizedCnecParameters.class));

        LinearProblem linearProblem = linearProblemBuilder.buildFromInputsAndParameters(inputs, parameters);
        assertNotNull(linearProblem);
        List<ProblemFiller> fillers = linearProblem.getFillers();
        assertEquals(6, fillers.size());
        assertInstanceOf(MarginCoreProblemFiller.class, fillers.getFirst());
        assertInstanceOf(MaxMinMarginFiller.class, fillers.get(1));
        assertInstanceOf(MnecFiller.class, fillers.get(2));
        assertInstanceOf(MaxLoopFlowFiller.class, fillers.get(3));
        assertInstanceOf(UnoptimizedCnecFiller.class, fillers.get(4));
        assertInstanceOf(ContinuousRangeActionGroupFiller.class, fillers.get(5));
    }

    @Test
    void testBuildMaxMarginContinuousRaLimitation() {
        when(rangeActionParametersExtension.getPstModel()).thenReturn(SearchTreeRaoRangeActionsOptimizationParameters.PstModel.CONTINUOUS);
        when(parameters.getObjectiveFunction()).thenReturn(ObjectiveFunctionParameters.ObjectiveFunctionType.MAX_MIN_MARGIN);
        when(parameters.getFlowUnit()).thenReturn(Unit.MEGAWATT);
        RangeActionLimitationParameters raLimitationParameters = Mockito.mock(RangeActionLimitationParameters.class);
        when(parameters.getRaLimitationParameters()).thenReturn(raLimitationParameters);
        when(optimizationPerimeter.getRangeActionOptimizationStates()).thenReturn(Set.of(Mockito.mock(State.class)));
        when(raLimitationParameters.areRangeActionLimitedForState(Mockito.any())).thenReturn(true);

        LinearProblem linearProblem = linearProblemBuilder.buildFromInputsAndParameters(inputs, parameters);
        assertNotNull(linearProblem);
        List<ProblemFiller> fillers = linearProblem.getFillers();
        assertEquals(4, fillers.size());
        assertInstanceOf(MarginCoreProblemFiller.class, fillers.getFirst());
        assertInstanceOf(MaxMinMarginFiller.class, fillers.get(1));
        assertInstanceOf(ContinuousRangeActionGroupFiller.class, fillers.get(2));
        assertInstanceOf(RaUsageLimitsFiller.class, fillers.get(3));
    }

    private void setUpCnecFiltering(SearchTreeRaoRangeActionsOptimizationParameters.LinearProblemCnecFiltering filtering, ObjectiveFunctionParameters.ObjectiveFunctionType objectiveFunction) {
        // costly optimization requires the APPROXIMATED_INTEGERS PST model
        when(rangeActionParametersExtension.getPstModel()).thenReturn(objectiveFunction.costOptimization()
            ? SearchTreeRaoRangeActionsOptimizationParameters.PstModel.APPROXIMATED_INTEGERS
            : SearchTreeRaoRangeActionsOptimizationParameters.PstModel.CONTINUOUS);
        when(rangeActionParametersExtension.getLinearProblemCnecFiltering()).thenReturn(filtering);
        when(parameters.getObjectiveFunction()).thenReturn(objectiveFunction);
        when(parameters.getFlowUnit()).thenReturn(Unit.MEGAWATT);
        when(minMarginsParameters.getShiftedViolationThreshold()).thenReturn(5.0);
        when(relativeMarginParameters.getPtdfSumLowerBound()).thenReturn(0.01);
        when(relativeMarginParameters.getPtdfApproximation()).thenReturn(PtdfApproximation.FIXED_PTDF);
        preOptimizationFlowResult = Mockito.mock(FlowResult.class);
        when(inputs.preOptimizationFlowResult()).thenReturn(preOptimizationFlowResult);
        flowResult = Mockito.mock(FlowResult.class);
        sensitivityResult = Mockito.mock(SensitivityResult.class);
        when(sensitivityResult.getSensitivityStatus(any())).thenReturn(ComputationStatus.DEFAULT);
    }

    /**
     * Creates an optimized CNEC with the given margin at the linearization point. The perimeter has no range action,
     * so this margin cannot move in the linear problem.
     */
    private FlowCnec addCnec(String id, String operator, double margin) {
        FlowCnec cnec = Mockito.mock(FlowCnec.class);
        when(cnec.getId()).thenReturn(id);
        when(cnec.getOperator()).thenReturn(operator);
        when(cnec.getState()).thenReturn(optimizationState);
        when(cnec.getMonitoredSides()).thenReturn(Set.of(TwoSides.ONE));
        when(flowResult.getFlow(cnec, TwoSides.ONE, Unit.MEGAWATT)).thenReturn(margin);
        when(cnec.computeMargin(margin, TwoSides.ONE, Unit.MEGAWATT)).thenReturn(margin);
        cnecs.add(cnec);
        return cnec;
    }

    private FlowCnec addCnec(String id, double margin) {
        return addCnec(id, "BE", margin);
    }

    private Set<String> retainedCnecs() {
        when(optimizationPerimeter.getFlowCnecs()).thenReturn(cnecs);
        when(optimizationPerimeter.getOptimizedFlowCnecs()).thenReturn(cnecs);
        return ProblemFillerHelper.buildFlowCnecFilter(inputs, parameters)
            .retain(cnecs, flowResult, sensitivityResult, Mockito.mock(RangeActionActivationResult.class))
            .stream().map(FlowCnec::getId).collect(Collectors.toSet());
    }

    @ParameterizedTest
    @EnumSource(ObjectiveFunctionParameters.ObjectiveFunctionType.class)
    void disabledFilteringKeepsAllCnecs(ObjectiveFunctionParameters.ObjectiveFunctionType objectiveFunction) {
        setUpCnecFiltering(SearchTreeRaoRangeActionsOptimizationParameters.LinearProblemCnecFiltering.DISABLED, objectiveFunction);
        addCnec("limiting", 10.);
        addCnec("far", 1000.);

        assertEquals(Set.of("limiting", "far"), retainedCnecs());
    }

    @ParameterizedTest
    @EnumSource(ObjectiveFunctionParameters.ObjectiveFunctionType.class)
    void safeBoundsRemovesCnecsThatCannotBeLimiting(ObjectiveFunctionParameters.ObjectiveFunctionType objectiveFunction) {
        setUpCnecFiltering(SearchTreeRaoRangeActionsOptimizationParameters.LinearProblemCnecFiltering.SAFE_BOUNDS, objectiveFunction);
        addCnec("limiting", 10.);
        addCnec("far", 1000.);

        assertEquals(Set.of("limiting"), retainedCnecs());
    }

    @Test
    void minCostRemovesCnecsAboveTheShiftedViolationThreshold() {
        // two CNECs with the same margin: none is strictly above the other, only the threshold (5) can remove one
        setUpCnecFiltering(SearchTreeRaoRangeActionsOptimizationParameters.LinearProblemCnecFiltering.SAFE_BOUNDS, ObjectiveFunctionParameters.ObjectiveFunctionType.MAX_MIN_MARGIN);
        addCnec("a", 10.);
        addCnec("b", 10.);
        assertEquals(Set.of("a", "b"), retainedCnecs());

        setUpCnecFiltering(SearchTreeRaoRangeActionsOptimizationParameters.LinearProblemCnecFiltering.SAFE_BOUNDS, ObjectiveFunctionParameters.ObjectiveFunctionType.MIN_COST);
        cnecs.clear();
        addCnec("a", 10.);
        addCnec("b", 10.);
        assertEquals(Set.of("a"), retainedCnecs());
    }

    @Test
    void relativeCriterionDividesMarginsByPreOptimizationPtdfSums() {
        setUpCnecFiltering(SearchTreeRaoRangeActionsOptimizationParameters.LinearProblemCnecFiltering.SAFE_BOUNDS, ObjectiveFunctionParameters.ObjectiveFunctionType.MAX_MIN_RELATIVE_MARGIN);
        // relative margins: 100 / 0.1 = 1000 and 200 / 1 = 200
        FlowCnec smallAbsoluteMargin = addCnec("small-absolute-margin", 100.);
        FlowCnec smallRelativeMargin = addCnec("small-relative-margin", 200.);
        when(preOptimizationFlowResult.getPtdfZonalSum(smallAbsoluteMargin, TwoSides.ONE)).thenReturn(0.1);
        when(preOptimizationFlowResult.getPtdfZonalSum(smallRelativeMargin, TwoSides.ONE)).thenReturn(1.);
        // ignored with fixed PTDFs
        when(flowResult.getPtdfZonalSum(smallAbsoluteMargin, TwoSides.ONE)).thenReturn(1.);
        when(flowResult.getPtdfZonalSum(smallRelativeMargin, TwoSides.ONE)).thenReturn(0.1);

        assertEquals(Set.of("small-relative-margin"), retainedCnecs());
    }

    @Test
    void relativeCriterionUsesLinearizationPtdfsWhenTheyAreUpdatedWithPstChanges() {
        setUpCnecFiltering(SearchTreeRaoRangeActionsOptimizationParameters.LinearProblemCnecFiltering.SAFE_BOUNDS, ObjectiveFunctionParameters.ObjectiveFunctionType.MAX_MIN_RELATIVE_MARGIN);
        when(relativeMarginParameters.getPtdfApproximation()).thenReturn(PtdfApproximation.UPDATE_PTDF_WITH_TOPO_AND_PST);
        // relative margins at the linearization point: 100 / 1 = 100 and 200 / 0.1 = 2000
        FlowCnec a = addCnec("a", 100.);
        FlowCnec b = addCnec("b", 200.);
        when(flowResult.getPtdfZonalSum(a, TwoSides.ONE)).thenReturn(1.);
        when(flowResult.getPtdfZonalSum(b, TwoSides.ONE)).thenReturn(0.1);
        // ignored: PTDFs are updated
        when(preOptimizationFlowResult.getPtdfZonalSum(a, TwoSides.ONE)).thenReturn(0.1);
        when(preOptimizationFlowResult.getPtdfZonalSum(b, TwoSides.ONE)).thenReturn(1.);

        assertEquals(Set.of("a"), retainedCnecs());
    }

    @Test
    void unoptimizedOperatorCnecsAreProtectedInCurativePerimeter() {
        setUpCnecFiltering(SearchTreeRaoRangeActionsOptimizationParameters.LinearProblemCnecFiltering.SAFE_BOUNDS, ObjectiveFunctionParameters.ObjectiveFunctionType.MAX_MIN_MARGIN);
        // the unoptimized CNEC has the smallest margin but cannot be the witness: the optimized one is, and is kept
        addCnec("unoptimized", "FR", 10.);
        addCnec("optimized", 50.);
        FlowCnec mnec = addCnec("mnec", 1000.);
        FlowCnec loopFlowCnec = addCnec("loop-flow", 1000.);
        addCnec("far", 1000.);
        when(optimizationPerimeter.getMonitoredFlowCnecs()).thenReturn(Set.of(mnec));
        when(optimizationPerimeter.getLoopFlowCnecs()).thenReturn(Set.of(loopFlowCnec));
        when(parameters.isRaoWithMnecLimitation()).thenReturn(true);
        when(parameters.isRaoWithLoopFlowLimitation()).thenReturn(true);
        UnoptimizedCnecParameters unoptimizedCnecParameters = Mockito.mock(UnoptimizedCnecParameters.class);
        when(unoptimizedCnecParameters.getOperatorsNotToOptimize()).thenReturn(Set.of("FR"));
        when(parameters.getUnoptimizedCnecParameters()).thenReturn(unoptimizedCnecParameters);

        assertEquals(Set.of("unoptimized", "optimized", "mnec", "loop-flow"), retainedCnecs());
    }

    @Test
    void unoptimizedOperatorCnecsAreNotSpecialOutsideCurativePerimeter() {
        setUpCnecFiltering(SearchTreeRaoRangeActionsOptimizationParameters.LinearProblemCnecFiltering.SAFE_BOUNDS, ObjectiveFunctionParameters.ObjectiveFunctionType.MAX_MIN_MARGIN);
        optimizationPerimeter = Mockito.mock(PreventiveOptimizationPerimeter.class);
        when(optimizationPerimeter.getMainOptimizationState()).thenReturn(optimizationState);
        when(inputs.optimizationPerimeter()).thenReturn(optimizationPerimeter);
        addCnec("unoptimized", "FR", 10.);
        addCnec("optimized", 50.);
        UnoptimizedCnecParameters unoptimizedCnecParameters = Mockito.mock(UnoptimizedCnecParameters.class);
        when(unoptimizedCnecParameters.getOperatorsNotToOptimize()).thenReturn(Set.of("FR"));
        when(parameters.getUnoptimizedCnecParameters()).thenReturn(unoptimizedCnecParameters);

        assertEquals(Set.of("unoptimized"), retainedCnecs());
    }
}
