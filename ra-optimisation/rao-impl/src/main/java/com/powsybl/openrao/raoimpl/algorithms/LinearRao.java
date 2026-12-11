/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.algorithms;

import com.powsybl.commons.report.ReportNode;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.TwoSides;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.commons.PhysicalParameter;
import com.powsybl.openrao.commons.SinglePointTemporalData;
import com.powsybl.openrao.commons.TemporalData;
import com.powsybl.openrao.commons.TemporalDataImpl;
import com.powsybl.openrao.commons.Unit;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.Instant;
import com.powsybl.openrao.data.crac.api.InstantKind;
import com.powsybl.openrao.data.crac.api.RaUsageLimits;
import com.powsybl.openrao.data.crac.api.RemedialAction;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.cnec.FlowCnec;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.openrao.data.crac.api.usagerule.OnConstraint;
import com.powsybl.openrao.data.crac.api.usagerule.OnFlowConstraintInCountry;
import com.powsybl.openrao.data.raoresult.api.ComputationStatus;
import com.powsybl.openrao.data.raoresult.api.RaoResult;
import com.powsybl.openrao.data.raoresult.api.TerminationReason;
import com.powsybl.openrao.data.raoresult.api.extension.CostResult;
import com.powsybl.openrao.data.raoresult.api.extension.Metadata;
import com.powsybl.openrao.data.raoresult.impl.RaoResultImpl;
import com.powsybl.openrao.data.timecoupledconstraints.TimeCoupledConstraints;
import com.powsybl.openrao.raoapi.RaoInput;
import com.powsybl.openrao.raoapi.RaoInterruptionKind;
import com.powsybl.openrao.raoapi.RaoStopCondition;
import com.powsybl.openrao.raoapi.TimeCoupledRaoInput;
import com.powsybl.openrao.raoapi.parameters.RaoParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.MultithreadingParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.OpenRaoSearchTreeParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoCostlyMinMarginParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoRangeActionsOptimizationParameters;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.inputs.IteratingLinearOptimizerInput;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.parameters.IteratingLinearOptimizerParameters;
import com.powsybl.openrao.raoimpl.commons.RaoUtil;
import com.powsybl.openrao.raoimpl.commons.ToolProvider;
import com.powsybl.openrao.raoimpl.commons.objectivefunction.ObjectiveFunction;
import com.powsybl.openrao.raoimpl.commons.optimizationperimeters.AbstractOptimizationPerimeter;
import com.powsybl.openrao.raoimpl.commons.optimizationperimeters.GlobalOptimizationPerimeter;
import com.powsybl.openrao.raoimpl.commons.optimizationperimeters.OptimizationPerimeter;
import com.powsybl.openrao.raoimpl.commons.parameters.RangeActionLimitationParameters;
import com.powsybl.openrao.raoimpl.commons.parameters.UnoptimizedCnecParameters;
import com.powsybl.openrao.raoimpl.reports.LinearRaoReports;
import com.powsybl.openrao.raoimpl.result.api.FlowResult;
import com.powsybl.openrao.raoimpl.result.api.LinearProblemStatus;
import com.powsybl.openrao.raoimpl.result.api.ObjectiveFunctionResult;
import com.powsybl.openrao.raoimpl.result.api.PrePerimeterResult;
import com.powsybl.openrao.raoimpl.result.api.RemedialActionActivationResult;
import com.powsybl.openrao.raoimpl.result.extension.TimeCoupledCostResult;
import com.powsybl.openrao.raoimpl.result.impl.GlobalFlowResult;
import com.powsybl.openrao.raoimpl.result.impl.GlobalLinearOptimizationResult;
import com.powsybl.openrao.raoimpl.result.impl.NetworkActionsResultImpl;
import com.powsybl.openrao.raoimpl.result.impl.RangeActionActivationResultImpl;
import com.powsybl.openrao.raoimpl.result.impl.RaoResultGenerator;
import com.powsybl.openrao.raoimpl.result.impl.RemedialActionActivationResultImpl;
import com.powsybl.openrao.sensitivityanalysis.AppliedRemedialActions;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

import static com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoRangeActionsOptimizationParameters.RaRangeShrinking.ENABLED;
import static com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoRangeActionsOptimizationParameters.RaRangeShrinking.ENABLED_IN_FIRST_PRAO_AND_CRAO;
import static com.powsybl.openrao.raoimpl.commons.RaoUtil.getFlowUnit;
import static com.powsybl.openrao.raoimpl.commons.optimizationperimeters.AbstractOptimizationPerimeter.removeAlignedRangeActionsWithDifferentInitialSetpoints;

/**
 * RAO Provider that optimizes only linear remedial actions:
 * <ul>
 *     <li>PSTs</li>
 *     <li>HVDC range actions that do not rely on AC emulation initially</li>
 *     <li>Redispatching</li>
 *     <li>Counter-Trading</li>
 * </ul>
 *
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 * @apiNote Counter-trade remedial actions are not yet implemented in RAO
 */
class LinearRao {

    private static final String LINEAR_OPTIMIZATION_VARIANT = "LinearOptimization";
    public static final String EXECUTION_DETAILS = "RAO went through global linear optimization.";
    public static final int NUMBER_OF_LOGGED_ELEMENTS = 10;

    CompletableFuture<RaoResult> run(TimeCoupledRaoInput raoInput, RaoParameters raoParameters, ReportNode reportNode, RaoStopCondition raoStopCondition) {
        RaoInterrupter raoInterrupter = new RaoInterrupter(() -> raoStopCondition.getInterruptionKind() == RaoInterruptionKind.AS_SOON_AS_POSSIBLE);
        int parallelism = Math.min(MultithreadingParameters.getAvailableCPUs(raoParameters), raoInput.getRaoInputs().getTimestamps().size());

        TemporalData<Network> networks = raoInput.getRaoInputs().map(RaoInput::getNetwork);
        MultiNetworkVariantManager variantManager = new MultiNetworkVariantManager(networks, LINEAR_OPTIMIZATION_VARIANT);

        raoInput.getRaoInputs().getDataPerTimestamp().forEach((timestamp, r) -> initData(r, raoParameters, reportNode));
        TemporalData<Crac> cracs = raoInput.getRaoInputs().map(RaoInput::getCrac);

        // run initial sensitivity analysis
        TemporalData<ToolProvider> toolProviders = raoInput.getRaoInputs().map(r -> ToolProvider.buildFromRaoInputAndParameters(r, raoParameters));
        TemporalData<InitialSensitivityAnalysisInput> initialSensitivityAnalysisInputs = TemporalData.map(networks, cracs, toolProviders, InitialSensitivityAnalysisInput::new);
        TemporalData<PrePerimeterResult> initialFlowResults = RaoUtil.smartMap(
            initialSensitivityAnalysisInputs,
            initialSensitivityAnalysisInput -> runInitialSensitivityAnalysis(
                initialSensitivityAnalysisInput,
                raoParameters.copy(), // copy required because thread count is updated concurrently (may crash in DEBUG mode)
                reportNode,
                raoInterrupter
            ),
            parallelism
        );

        // exit if any sensitivity analysis failed
        GlobalFlowResult initialGlobalFlowResult = new GlobalFlowResult(initialFlowResults);
        if (initialGlobalFlowResult.getComputationStatus() == ComputationStatus.FAILURE) {
            return CompletableFuture.completedFuture(generateFailedRaoResult(cracs, initialGlobalFlowResult));
        }

        // create optimization perimeters
        TemporalData<OptimizationPerimeter> optimizationPerimeters = TemporalData.map(
            raoInput.getRaoInputs(), initialFlowResults,
            (individualRaoInput, initialFlowResult) -> getOptimizationPerimeter(
                individualRaoInput.getPerimeter(),
                individualRaoInput.getCrac(),
                individualRaoInput.getNetwork(),
                initialFlowResult,
                raoParameters,
                reportNode
            )
        );

        // create global objective function
        ObjectiveFunction globalObjectiveFunction = ObjectiveFunction.build(
            optimizationPerimeters.flatMap(OptimizationPerimeter::getFlowCnecs),
            optimizationPerimeters.flatMap(OptimizationPerimeter::getLoopFlowCnecs),
            initialGlobalFlowResult,
            initialGlobalFlowResult, // always building from preventive so prePerimeter = initial
            cracs.flatMap(Crac::findOperatorsNotSharingCras),
            raoParameters,
            optimizationPerimeters.flatMap(OptimizationPerimeter::getRangeActionOptimizationStates)
        );

        // generate initial result
        GlobalLinearOptimizationResult initialOptimizationResult = new GlobalLinearOptimizationResult(
            initialFlowResults.map(PrePerimeterResult::getFlowResult),
            initialFlowResults.map(PrePerimeterResult::getSensitivityResult),
            initialFlowResults.map(RangeActionActivationResultImpl::new),
            new TemporalDataImpl<>(),
            globalObjectiveFunction,
            LinearProblemStatus.OPTIMAL,
            reportNode
        );

        // create linear optimizer inputs
        TemporalData<IteratingLinearOptimizerInput> optimizerInputsPerTimestamp = TemporalData.map(
            raoInput.getRaoInputs(), initialFlowResults, optimizationPerimeters, toolProviders,
            (input, initialFlowResult, optimizationPerimeter, toolProvider) ->
                buildOptimizerInput(input, optimizationPerimeter, initialFlowResult, toolProvider, globalObjectiveFunction)
        );
        TimeCoupledIteratingLinearOptimizerInput optimizerInputs = new TimeCoupledIteratingLinearOptimizerInput(
            optimizerInputsPerTimestamp, globalObjectiveFunction, raoInput.getTimeCoupledConstraints(), false
        );
        IteratingLinearOptimizerParameters linearOptimizerParameters = buildOptimizerParameters(raoParameters, optimizationPerimeters, cracs, reportNode);

        // run optimizer
        GlobalLinearOptimizationResult optimizationResult = TimeCoupledIteratingLinearOptimizer.optimize(optimizerInputs, linearOptimizerParameters, reportNode, raoInterrupter, parallelism);

        // handle infeasible situations
        if (optimizationResult.getStatus() == LinearProblemStatus.INFEASIBLE) {
            LinearRaoReports.reportInfeasibleLinearRao(reportNode);
            LinearRaoReports.reportUnoptimizedLinearRaoResults(initialOptimizationResult, NUMBER_OF_LOGGED_ELEMENTS, raoParameters, reportNode);
            RaoResult raoResult = mergeLinearOptimizationResults(
                cracs,
                initialFlowResults,
                initialOptimizationResult,
                optimizationResult,
                raoParameters,
                reportNode
            );
            variantManager.reset();
            return CompletableFuture.completedFuture(raoResult);
        }

        LinearRaoReports.reportRangeActionsVariations(reportNode, optimizationResult, optimizationPerimeters.flatMap(OptimizationPerimeter::getMonitoredStates));
        LinearRaoReports.reportInitialLinearRaoResults(initialOptimizationResult, NUMBER_OF_LOGGED_ELEMENTS, raoParameters, reportNode);
        LinearRaoReports.reportFinalLinearRaoResults(optimizationResult, NUMBER_OF_LOGGED_ELEMENTS, raoParameters, reportNode);

        RaoResult raoResult = mergeLinearOptimizationResults(cracs, initialFlowResults, initialOptimizationResult, optimizationResult, raoParameters, reportNode);
        postProcessNetworks(variantManager, cracs.map(Crac::getPreventiveState), networks, raoResult);
        return CompletableFuture.completedFuture(raoResult);
    }

    CompletableFuture<RaoResult> run(RaoInput raoInput, RaoParameters parameters, ReportNode reportNode, RaoStopCondition raoStopCondition) {
        RaoInterrupter raoInterrupter = new RaoInterrupter(() -> raoStopCondition.getInterruptionKind() == RaoInterruptionKind.AS_SOON_AS_POSSIBLE);
        if (raoInput.getCrac().getFlowCnecs().isEmpty()) {
            Crac crac = raoInput.getCrac();
            PrePerimeterResult initialResult = new PrePerimeterSensitivityAnalysis(
                crac, crac.getFlowCnecs(), crac.getRangeActions(), parameters, ToolProvider.buildFromRaoInputAndParameters(raoInput, parameters), true, raoInterrupter
            ).runInitialSensitivityAnalysis(raoInput.getNetwork(), reportNode);
            return CompletableFuture.completedFuture(RaoResultGenerator.empty(crac, EXECUTION_DETAILS, initialResult, parameters));
        }
        TemporalData<RaoInput> raoInputs = raoInput.getCrac().getTimestamp().isPresent()
            ? new SinglePointTemporalData<>(raoInput, raoInput.getCrac().getTimestamp().get())
            : new SinglePointTemporalData<>(raoInput);
        TimeCoupledRaoInput timeCoupledRaoInput = new TimeCoupledRaoInput(raoInputs, new TimeCoupledConstraints());
        return run(timeCoupledRaoInput, parameters, reportNode, raoStopCondition);
    }

    private static IteratingLinearOptimizerParameters buildOptimizerParameters(RaoParameters raoParameters,
                                                                               TemporalData<OptimizationPerimeter> optimizationPerimeters,
                                                                               TemporalData<Crac> cracs,
                                                                               ReportNode reportNode) {
        OpenRaoSearchTreeParameters openRaoSearchTreeParameters = raoParameters.hasExtension(OpenRaoSearchTreeParameters.class)
            ? raoParameters.getExtension(OpenRaoSearchTreeParameters.class)
            : new OpenRaoSearchTreeParameters(reportNode);
        IteratingLinearOptimizerParameters.LinearOptimizerParametersBuilder parameters = IteratingLinearOptimizerParameters.create()
            .withObjectiveFunction(raoParameters.getObjectiveFunctionParameters().getType())
            .withFlowUnit(getFlowUnit(raoParameters))
            .withRangeActionParameters(raoParameters.getRangeActionsOptimizationParameters())
            .withRangeActionParametersExtension(openRaoSearchTreeParameters.getRangeActionsOptimizationParameters())
            .withMaxNumberOfIterations(openRaoSearchTreeParameters.getRangeActionsOptimizationParameters().getMaxMipIterations())
            .withRaRangeShrinking(ENABLED.equals(openRaoSearchTreeParameters.getRangeActionsOptimizationParameters().getRaRangeShrinking())
                || ENABLED_IN_FIRST_PRAO_AND_CRAO.equals(openRaoSearchTreeParameters.getRangeActionsOptimizationParameters().getRaRangeShrinking()))
            .withSolverParameters(openRaoSearchTreeParameters.getRangeActionsOptimizationParameters().getLinearOptimizationSolver())
            .withRaLimitationParameters(getRaLimitationParameters(optimizationPerimeters, cracs))
            .withUnoptimizedCnecParameters(UnoptimizedCnecParameters.build(raoParameters.getNotOptimizedCnecsParameters(), cracs.flatMap(Crac::findOperatorsNotSharingCras)))
            .withMinMarginParameters(openRaoSearchTreeParameters.getMinMarginsParameters().orElse(new SearchTreeRaoCostlyMinMarginParameters()));
        raoParameters.getMnecParameters().ifPresent(parameters::withMnecParameters);
        openRaoSearchTreeParameters.getMnecParameters().ifPresent(parameters::withMnecParametersExtension);
        raoParameters.getLoopFlowParameters().ifPresent(parameters::withLoopFlowParameters);
        openRaoSearchTreeParameters.getLoopFlowParameters().ifPresent(parameters::withLoopFlowParametersExtension);
        openRaoSearchTreeParameters.getRelativeMarginsParameters().ifPresent(parameters::withMaxMinRelativeMarginParameters);
        return parameters.build();
    }

    private static RangeActionLimitationParameters getRaLimitationParameters(TemporalData<OptimizationPerimeter> optimizationPerimeters, TemporalData<Crac> cracs) {
        RangeActionLimitationParameters limitationParameters = new RangeActionLimitationParameters();
        List<OffsetDateTime> timestamps = cracs.getTimestamps();

        for (OffsetDateTime timestamp : timestamps) {
            Crac crac = cracs.getData(timestamp).orElseThrow();
            Map<Instant, RaUsageLimits> usageLimits = crac.getRaUsageLimitsPerInstant();
            OptimizationPerimeter optimizationPerimeter = optimizationPerimeters.getData(timestamp).orElseThrow();
            for (State state : optimizationPerimeter.getRangeActionOptimizationStates()) {
                if (usageLimits.containsKey(state.getInstant())) {
                    RaUsageLimits raUsageLimits = usageLimits.get(state.getInstant());
                    Integer maxRa = raUsageLimits.getMaxRa();
                    Map<String, Integer> maxPstPerTso = new HashMap<>(raUsageLimits.getMaxPstPerTso());
                    Map<String, Integer> maxRaPerTso = new HashMap<>(raUsageLimits.getMaxRaPerTso());
                    Map<String, Integer> maxElementaryActionsPerTso = new HashMap<>(raUsageLimits.getMaxElementaryActionsPerTso());

                    limitationParameters.setMaxRangeAction(state, maxRa);
                    limitationParameters.setMaxPstPerTso(state, maxPstPerTso);
                    limitationParameters.setMaxRangeActionPerTso(state, maxRaPerTso);
                    limitationParameters.setMaxElementaryActionsPerTso(state, maxElementaryActionsPerTso);
                }
            }
        }

        return limitationParameters;
    }

    /**
     * Determine whether a timestamp can be optimized using the linear RAO only. The criteria are:
     * <ol>
     *     <li>no topological actions (cannot be linearized)</li>
     *     <li>no AC emulation HVDC range actions (cannot activate AC emulation which is a network action)</li>
     *     <li>no automatons (require an isolated perimeter)</li>
     *     <li>no unoptimized curative CNECs for TSOS without CRAs (identified bugged feature)</li>
     *     <li>no onFlowConstraint usage rules (may need RAs availability status refresh at each iteration + onFlowConstraint computed from initial and not after PRAs)</li>
     * </ol>
     *
     * @param raoInput      the {@link RaoInput} of the timestamp
     * @param raoParameters the global RAO parameters
     * @return {@code true} if the timestamp can be optimized using the linear RAO only, {@code false} otherwise
     * @hidden TODO: iteratively remove banned behaviors as features get implemented
     */
    static boolean supportsCase(RaoInput raoInput, RaoParameters raoParameters) {
        return !SearchTreeRaoRangeActionsOptimizationParameters.getSeparatePreventiveAndCurativeOptimizations(raoParameters)
            && raoInput.getCrac().getNetworkActions().isEmpty()
            && hasNoAcEmulationHvdcRangeActions(raoInput.getCrac(), raoInput.getNetwork())
            && hasNoAutomatons(raoInput.getCrac())
            && !raoParameters.getNotOptimizedCnecsParameters().getDoNotOptimizeCurativeCnecsForTsosWithoutCras()
            && hasNoOnFlowConstraintUsageRules(raoInput.getCrac());
    }

    private static boolean hasNoAcEmulationHvdcRangeActions(Crac crac, Network network) {
        return crac.getHvdcRangeActions().stream().noneMatch(hvdcRangeAction -> hvdcRangeAction.isAngleDroopActivePowerControlEnabled(network));
    }

    private static boolean hasNoAutomatons(Crac crac) {
        if (crac.hasAutoInstant()) {
            return crac.getStates(crac.getInstant(InstantKind.AUTO)).stream()
                .allMatch(autoState -> crac.getRangeActions(autoState).isEmpty());
        }
        return true;
    }

    private static boolean hasNoOnFlowConstraintUsageRules(Crac crac) {
        return crac.getRemedialActions().stream()
            .map(RemedialAction::getUsageRules)
            .allMatch(usageRules -> usageRules.stream().filter(
                    usageRule -> usageRule instanceof OnFlowConstraintInCountry
                        || usageRule instanceof OnConstraint<?> onConstraint
                        && onConstraint.getCnec() instanceof FlowCnec
                ).toList().isEmpty()
            );
    }

    private static PrePerimeterResult runInitialSensitivityAnalysis(final InitialSensitivityAnalysisInput initialSensitivityAnalysisInput,
                                                                    final RaoParameters raoParameters,
                                                                    final ReportNode reportNode,
                                                                    final RaoInterrupter raoInterrupter) {
        Crac crac = initialSensitivityAnalysisInput.crac();
        return new PrePerimeterSensitivityAnalysis(
            crac, crac.getFlowCnecs(), crac.getRangeActions(), raoParameters, initialSensitivityAnalysisInput.toolProvider(), true, raoInterrupter
        ).runInitialSensitivityAnalysis(initialSensitivityAnalysisInput.network(), reportNode);
    }

    private static IteratingLinearOptimizerInput buildOptimizerInput(final RaoInput raoInput,
                                                                     final OptimizationPerimeter optimizationPerimeter,
                                                                     final PrePerimeterResult initialFlowResult,
                                                                     final ToolProvider toolProvider,
                                                                     final ObjectiveFunction globalObjectiveFunction) {
        PrePerimeterResult prePerimeterResult = initialFlowResult; // TODO: use remedial actions from previous state
        PrePerimeterResult preOptimizationResult = initialFlowResult; // TODO: use remedial actions from previous state and current state
        return IteratingLinearOptimizerInput.create()
            .withNetwork(raoInput.getNetwork())
            .withOptimizationPerimeter(optimizationPerimeter)
            .withInitialFlowResult(initialFlowResult)
            .withPrePerimeterFlowResult(prePerimeterResult)
            .withPrePerimeterSetpoints(prePerimeterResult)
            .withPreOptimizationFlowResult(preOptimizationResult)
            .withPreOptimizationSensitivityResult(preOptimizationResult)
            .withPreOptimizationAppliedRemedialActions(new AppliedRemedialActions())
            .withRaActivationFromParentLeaf(new RangeActionActivationResultImpl(preOptimizationResult))
            .withAppliedNetworkActionsInPrimaryState(new NetworkActionsResultImpl(Map.of()))
            .withObjectiveFunction(globalObjectiveFunction)
            .withToolProvider(toolProvider)
            .withOutageInstant(raoInput.getCrac().getOutageInstant())
            .build();
    }

    /**
     * Create the global optimization perimeter. There are different valid
     * scenarios:
     * <ul>
     *     <li>{@code states} is null or empty: all states will be considered</li>
     *     <li>
     *         {@code states} contains the preventive state: all provided states will be considered,
     *         with the preventive state being the main optimization state
     *     </li>
     *     <li>{@code states} only contains post-contingency states that all share the same contingency</li>
     * </ul>
     *
     * @param states : the set of states to be optimized / monitored by the RAO
     */
    private static OptimizationPerimeter getOptimizationPerimeter(final Set<State> states,
                                                                  final Crac crac,
                                                                  final Network network,
                                                                  final PrePerimeterResult initialFlowResult,
                                                                  final RaoParameters raoParameters,
                                                                  final ReportNode reportNode) {
        Set<State> allStates = states == null || states.isEmpty() ? crac.getStates() : states;
        State mainOptimizationState = getMainOptimizationState(allStates, crac);
        Set<FlowCnec> flowCnecs = allStates.stream().map(crac::getFlowCnecs).flatMap(Set::stream).collect(Collectors.toSet());
        Set<FlowCnec> loopFlowCnecs = AbstractOptimizationPerimeter.getLoopFlowCnecs(flowCnecs, raoParameters, network);
        Map<State, Set<RangeAction<?>>> rangeActions = gatherRangeActions(crac, allStates, initialFlowResult, flowCnecs, network, raoParameters, reportNode);
        return new GlobalOptimizationPerimeter(mainOptimizationState, flowCnecs, loopFlowCnecs, Set.of(), rangeActions);
    }

    private static State getMainOptimizationState(Set<State> states, Crac crac) {
        if (states.stream().anyMatch(state -> state.getInstant().isPreventive())) {
            return crac.getPreventiveState();
        } else if (states.stream().map(State::getContingency).collect(Collectors.toSet()).size() == 1) {
            return states.stream().filter(state -> !state.getInstant().isPreventive()).findFirst().orElseThrow();
        }
        throw new OpenRaoException("The preventive state is not part of the optimization and states from different contingencies shall be monitored. This is inconsistent.");
    }

    private static Map<State, Set<RangeAction<?>>> gatherRangeActions(final Crac crac,
                                                                      final Set<State> states,
                                                                      final PrePerimeterResult prePerimeterResult,
                                                                      final Set<FlowCnec> flowCnecs,
                                                                      final Network network,
                                                                      final RaoParameters raoParameters,
                                                                      final ReportNode reportNode) {
        Map<State, Set<RangeAction<?>>> availableRangeActions = new HashMap<>();
        states.stream()
            .filter(state -> state.getInstant().isPreventive() || state.getInstant().isCurative())
            .forEach(
                state -> {
                    Set<RangeAction<?>> availableRaForState = crac.getRangeActions(state)
                        .stream()
                        .filter(rangeAction -> RaoUtil.canRemedialActionBeUsed(rangeAction, state, prePerimeterResult, flowCnecs, network, raoParameters))
                        .filter(rangeAction -> AbstractOptimizationPerimeter.doesPrePerimeterSetpointRespectRange(rangeAction, prePerimeterResult, reportNode))
                        .collect(Collectors.toSet());
                    if (!availableRaForState.isEmpty()) {
                        availableRangeActions.put(state, availableRaForState);
                    }
                }
            );
        availableRangeActions.values().forEach(rangeActions -> removeAlignedRangeActionsWithDifferentInitialSetpoints(rangeActions, prePerimeterResult, reportNode));
        return availableRangeActions;
    }

    // TODO: iteratively compute results to get post PRA and post each curative instant results (will fix 3.3.1.x)
    // QUESTION: does the previous actually makes sense since we want to optimize everything at once?
    private static RaoResult mergeLinearOptimizationResults(final TemporalData<Crac> cracs,
                                                            final TemporalData<PrePerimeterResult> initialResults,
                                                            final ObjectiveFunctionResult initialLinearOptimizationResult,
                                                            final GlobalLinearOptimizationResult globalLinearOptimizationResult,
                                                            final RaoParameters raoParameters,
                                                            final ReportNode reportNode) {
        RaoResultImpl.RaoResultImplBuilder raoResultBuilder = RaoResultImpl.builder(cracs);
        TimeCoupledCostResult.TimeCoupledCostResultBuilder costResultBuilder = TimeCoupledCostResult.builder();
        fillRaoResult(
            cracs,
            raoResultBuilder,
            costResultBuilder,
            initialResults,
            globalLinearOptimizationResult,
            raoParameters,
            reportNode
        );

        RaoResult raoResult = raoResultBuilder.build();

        // add extensions
        List<Instant> instants = cracs.getDataPerTimestamp().values().iterator().next().getSortedInstants();
        raoResult.addExtension(
            CostResult.class,
            createGlobalCostResultExtension(initialLinearOptimizationResult, globalLinearOptimizationResult, instants)
        );
        raoResult.addExtension(
            com.powsybl.openrao.data.raoresult.api.extension.FlowResult.class,
            createFlowResultExtension(initialResults, globalLinearOptimizationResult, cracs, RaoUtil.getFlowUnit(raoParameters))
        );
        raoResult.addExtension(Metadata.class, getMetadataExtension(cracs, globalLinearOptimizationResult, EXECUTION_DETAILS));
        raoResult.addExtension(TimeCoupledCostResult.class, costResultBuilder.build());
        return raoResult;
    }

    private static Metadata getMetadataExtension(final TemporalData<Crac> cracs,
                                                 final FlowResult globalFlowResult,
                                                 final String executionDetails) {
        Metadata.MetadataBuilder metadataBuilder = Metadata.builder()
            .withTerminationReason(TerminationReason.FINISHED)
            .withExecutionDetails(executionDetails);
        for (State state : cracs.flatMap(Crac::getStates)) {
            ComputationStatus computationStatus = globalFlowResult.getComputationStatus(state);
            if (computationStatus != ComputationStatus.DEFAULT) {
                metadataBuilder.addComputationStatus(state, computationStatus);
            }
        }
        return metadataBuilder.build();
    }

    private static com.powsybl.openrao.data.raoresult.api.extension.FlowResult createFlowResultExtension(final TemporalData<PrePerimeterResult> initialResults,
                                                                                                         final FlowResult finalFlowResult,
                                                                                                         final TemporalData<Crac> cracs,
                                                                                                         final Unit flowUnit) {
        // operators not sharing CRAs currently not supported in LinearRAO
        com.powsybl.openrao.data.raoresult.api.extension.FlowResult.FlowResultBuilder flowResultBuilder = com.powsybl.openrao.data.raoresult.api.extension.FlowResult.builder();
        cracs.getDataPerTimestamp().forEach(
            (timestamp, crac) -> crac.getFlowCnecs().forEach(
                flowCnec -> {
                    PrePerimeterResult prePerimeterResult = initialResults.getData(timestamp).orElseThrow();
                    addFlowsForInstant(flowResultBuilder, prePerimeterResult, flowCnec, null, flowUnit);
                    addFlowsForInstant(flowResultBuilder, finalFlowResult, flowCnec, crac.getPreventiveInstant(), flowUnit);
                    // TODO: handle multi-curative in LinearRAO (the following only works with one curative instant)
                    if (flowCnec.getState().getInstant().isCurative()) {
                        addFlowsForInstant(flowResultBuilder, finalFlowResult, flowCnec, flowCnec.getState().getInstant(), flowUnit);

                    }
                }
            )
        );
        return flowResultBuilder.build();
    }

    private static void addFlowsForInstant(final com.powsybl.openrao.data.raoresult.api.extension.FlowResult.FlowResultBuilder flowResultBuilder,
                                           final FlowResult flowResult,
                                           final FlowCnec flowCnec,
                                           final Instant instant,
                                           final Unit flowUnit) {
        flowResultBuilder.addFlowMeasurement(flowResult.getFlow(flowCnec, TwoSides.ONE, flowUnit), instant, flowCnec, TwoSides.ONE, flowUnit);
        flowResultBuilder.addFlowMeasurement(flowResult.getFlow(flowCnec, TwoSides.TWO, flowUnit), instant, flowCnec, TwoSides.TWO, flowUnit);

        // commercial flows
        try {
            flowResultBuilder.addCommercialFlowMeasurement(flowResult.getCommercialFlow(flowCnec, TwoSides.ONE, flowUnit), instant, flowCnec, TwoSides.ONE, flowUnit);
        } catch (OpenRaoException e) {
            // ignore, commercial flows not used in computation
        }

        try {
            flowResultBuilder.addCommercialFlowMeasurement(flowResult.getCommercialFlow(flowCnec, TwoSides.TWO, flowUnit), instant, flowCnec, TwoSides.TWO, flowUnit);
        } catch (OpenRaoException e) {
            // ignore, commercial flows not used in computation
        }

        // PTDF zonal sum
        try {
            flowResultBuilder.addPtdfZonalSumMeasurement(flowResult.getPtdfZonalSum(flowCnec, TwoSides.ONE), instant, flowCnec, TwoSides.ONE);
        } catch (OpenRaoException e) {
            // ignore, PTDF zonal sum not used in computation
        }

        try {
            flowResultBuilder.addPtdfZonalSumMeasurement(flowResult.getPtdfZonalSum(flowCnec, TwoSides.TWO), instant, flowCnec, TwoSides.TWO);
        } catch (OpenRaoException e) {
            // ignore, PTDF zonal sum not used in computation
        }
    }

    private static CostResult createGlobalCostResultExtension(final ObjectiveFunctionResult initialOptimizationResult,
                                                              final ObjectiveFunctionResult finalLinearOptimizationResult,
                                                              final List<Instant> instants) {
        CostResult.CostResultBuilder costResultBuilder = CostResult.builder();
        addCostsForInstant(costResultBuilder, initialOptimizationResult, null);
        instants.stream()
            .filter(instant -> !instant.isOutage())
            .forEach(instant -> addCostsForInstant(costResultBuilder, finalLinearOptimizationResult, instant));
        return costResultBuilder.build();
    }

    private static void addCostsForInstant(final CostResult.CostResultBuilder costResultBuilder,
                                           final ObjectiveFunctionResult objectiveFunctionResult,
                                           final Instant optimizedInstant) {
        costResultBuilder.addFunctionalCostResult(optimizedInstant, objectiveFunctionResult.getFunctionalCost());
        objectiveFunctionResult.getVirtualCostNames()
            .forEach(virtualCostName -> costResultBuilder.addVirtualCostResult(
                optimizedInstant,
                virtualCostName,
                objectiveFunctionResult.getVirtualCost(virtualCostName))
            );
    }

    private static RaoResult generateFailedRaoResult(final TemporalData<Crac> cracs, final GlobalFlowResult initialGlobalFlowResult) {
        RaoResult raoResult = RaoResultImpl.builder(cracs)
            .withSecurityStatus(PhysicalParameter.FLOW, false)
            .build();
        Metadata metadata = getMetadataExtension(cracs, initialGlobalFlowResult, "Initial sensitivity analysis failed");
        raoResult.addExtension(Metadata.class, metadata);
        return raoResult;
    }

    private static void fillRaoResult(final TemporalData<Crac> cracs,
                                      final RaoResultImpl.RaoResultImplBuilder raoResultBuilder,
                                      final TimeCoupledCostResult.TimeCoupledCostResultBuilder costResultBuilder,
                                      final TemporalData<PrePerimeterResult> initialResults,
                                      final GlobalLinearOptimizationResult globalLinearOptimizationResult,
                                      final RaoParameters raoParameters,
                                      final ReportNode reportNode) {
        for (OffsetDateTime timestamp : cracs.getTimestamps()) {
            Crac crac = cracs.getData(timestamp).orElseThrow();
            PrePerimeterResult initialResult = initialResults.getData(timestamp).orElseThrow();

            for (State state : crac.getStates()) {
                globalLinearOptimizationResult.getActivatedRangeActions(state)
                    .forEach(rangeAction -> raoResultBuilder.addRangeActionActivation(
                        rangeAction, state, globalLinearOptimizationResult.getOptimizedSetpoint(rangeAction, state)));
            }

            CostResult individualCostResult = computeTimestampCostResultsExtension(
                crac,
                initialResult,
                globalLinearOptimizationResult,
                raoParameters,
                reportNode
            );
            costResultBuilder.addCostResult(timestamp, individualCostResult);
        }

        boolean doNotOptimizeCurativeCnecsForTsosWithoutCras = raoParameters.getNotOptimizedCnecsParameters()
            .getDoNotOptimizeCurativeCnecsForTsosWithoutCras();
        raoResultBuilder.withSecurityStatus(
            PhysicalParameter.FLOW,
            RaoUtil.computeSecurityStatus(
                cracs.flatMap(Crac::getFlowCnecs),
                globalLinearOptimizationResult,
                RaoUtil.getFlowUnit(raoParameters),
                doNotOptimizeCurativeCnecsForTsosWithoutCras ? cracs.flatMap(Crac::findOperatorsNotSharingCras) : Set.of()
            )
        );
    }

    private static CostResult computeTimestampCostResultsExtension(final Crac crac,
                                                                   final PrePerimeterResult initialResult,
                                                                   final GlobalLinearOptimizationResult postMipResult,
                                                                   final RaoParameters raoParameters,
                                                                   final ReportNode reportNode) {
        CostResult.CostResultBuilder costResultBuilder = CostResult.builder();
        ObjectiveFunction objectiveFunction = ObjectiveFunction.build(crac.getFlowCnecs(), Set.of(), initialResult, initialResult, Set.of(), raoParameters, crac.getStates());
        RemedialActionActivationResult remedialActionActivationResult = getRemedialActionActivationResult(initialResult, postMipResult, crac);
        ObjectiveFunctionResult singleTimestampObjectiveFunctionResult = objectiveFunction.evaluate(postMipResult, remedialActionActivationResult, reportNode);
        addCostsForInstant(costResultBuilder, initialResult, null);
        crac.getSortedInstants()
            .stream()
            .filter(instant -> !instant.isOutage())
            .forEach(instant -> addCostsForInstant(costResultBuilder, singleTimestampObjectiveFunctionResult, instant));
        return costResultBuilder.build();
    }

    private static RemedialActionActivationResult getRemedialActionActivationResult(final PrePerimeterResult initialResult,
                                                                                    final GlobalLinearOptimizationResult postMipResult,
                                                                                    final Crac crac) {
        RangeActionActivationResultImpl rangeActionActivationResult = new RangeActionActivationResultImpl(initialResult);
        crac.getStates().stream()
            // only preventive and curative states have range actions optimized by the MIP
            .filter(state -> state.isPreventive() || state.getInstant().isCurative())
            .forEach(state ->
                postMipResult.getOptimizedSetpointsOnState(state).forEach((rangeAction, setPoint) ->
                    rangeActionActivationResult.putResult(rangeAction, state, setPoint)));
        return new RemedialActionActivationResultImpl(rangeActionActivationResult, new NetworkActionsResultImpl(Map.of()));
    }

    private static void initData(final RaoInput raoInput, final RaoParameters raoParameters, final ReportNode reportNode) {
        RaoUtil.checkParameters(raoParameters, raoInput, reportNode);
        RaoUtil.checkCnecsThresholdsUnit(raoParameters, raoInput, reportNode);
        RaoUtil.checkCurativeRaUsageLimit(raoInput.getCrac());
    }

    /**
     * Post-process the networks after the linear optimization by removing intermediate variants and creating preventive
     * variants - each called {@code PreventiveScenario} - on which selected preventive range actions are applied.
     */
    private static void postProcessNetworks(final MultiNetworkVariantManager variantManager,
                                            final TemporalData<State> preventiveStates,
                                            final TemporalData<Network> networks,
                                            final RaoResult raoResult) {
        variantManager.reset();
        variantManager.cloneAndSwapToPreventiveScenarioVariant();
        for (OffsetDateTime timestamp : networks.getTimestamps()) {
            State preventiveState = preventiveStates.getData(timestamp).orElseThrow();
            Network network = networks.getData(timestamp).orElseThrow();
            raoResult.getActivatedRangeActionsDuringState(preventiveState)
                .forEach(rangeAction -> rangeAction.apply(network, raoResult.getOptimizedSetPointOnState(preventiveState, rangeAction)));
        }
    }

    private record InitialSensitivityAnalysisInput(Network network, Crac crac, ToolProvider toolProvider) {
    }
}
