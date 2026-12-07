package com.powsybl.openrao.monitoring;

/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

import com.powsybl.commons.report.ReportNode;
import com.powsybl.contingency.Contingency;
import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.commons.PhysicalParameter;
import com.powsybl.openrao.commons.logs.OpenRaoLoggerProvider;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.Instant;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.cnec.FlowCnec;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.openrao.data.raoresult.api.ComputationStatus;
import com.powsybl.openrao.data.raoresult.api.RaoResult;
import com.powsybl.openrao.data.raoresult.api.extension.FlowResult;
import com.powsybl.openrao.data.raoresult.api.extension.Metadata;
import com.powsybl.openrao.data.raoresult.impl.RaoResultImpl;
import com.powsybl.openrao.raoapi.RaoInput;
import com.powsybl.openrao.raoapi.parameters.RaoParameters;
import com.powsybl.openrao.raoimpl.algorithms.PostPerimeterSensitivityAnalysis;
import com.powsybl.openrao.raoimpl.algorithms.PrePerimeterSensitivityAnalysis;
import com.powsybl.openrao.raoimpl.commons.FlowResultExtensionHelper;
import com.powsybl.openrao.raoimpl.commons.LogicalNetworkState;
import com.powsybl.openrao.raoimpl.commons.MdcAwareForkJoinPool;
import com.powsybl.openrao.raoimpl.commons.RaoUtil;
import com.powsybl.openrao.raoimpl.commons.ToolProvider;
import com.powsybl.openrao.raoimpl.result.api.OptimizationResult;
import com.powsybl.openrao.raoimpl.result.api.PrePerimeterResult;
import com.powsybl.openrao.raoimpl.result.impl.NetworkActionsResultImpl;
import com.powsybl.openrao.raoimpl.result.impl.OptimizationResultImpl;
import com.powsybl.openrao.raoimpl.result.impl.PostPerimeterResult;
import com.powsybl.openrao.raoimpl.result.impl.RangeActionActivationResultImpl;
import com.powsybl.openrao.sensitivityanalysis.AppliedRemedialActions;

import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.stream.Collectors;

import static com.powsybl.openrao.raoapi.parameters.extensions.MultithreadingParameters.getAvailableCPUs;

/**
 * @author Roxane Chen {@literal <roxane.chen at rte-france.com>}
 */
final class RaoResultHelper {

    private RaoResultHelper() {
    }

    /**
     * Adds new remedial actions to the given {@link RaoResult}. This method returns a new {@link RaoResult}
     * which includes the newly applied remedial actions and updated flows.
     *
     * @param raoResult             The RAO result instance that will be updated with the applied remedial actions.
     * @param crac                  The CRAC on which the original {@link RaoResult} is based.
     * @param network               The network on which the computations were initially made.
     * @param appliedRemedialAction The set of additional remedial actions to apply, including both network actions and range actions.
     * @param raoParameters         The set of parameters used for the initial RAO computation.
     * @param reportNode            The report node that logs the workflow and stores information related to the analysis progress.
     * @return The updated RAO result instance containing all applied remedial actions.
     * @apiNote Preventive remedial actions are not supported yet because {@link AppliedRemedialActions}
     * is only defined for post-outage remedial actions.
     */
    static RaoResult addAppliedRemedialActions(RaoResult raoResult,
                                               Crac crac,
                                               Network network,
                                               AppliedRemedialActions appliedRemedialAction,
                                               RaoParameters raoParameters,
                                               ReportNode reportNode) {
        return addAppliedRemedialActions(raoResult, crac, network, appliedRemedialAction, new EnumMap<>(PhysicalParameter.class), raoParameters, reportNode);
    }

    /**
     * Adds new remedial actions to the given {@link RaoResult}. This method returns a new {@link RaoResult}
     * which includes the newly applied remedial actions and updated flows.
     *
     * @param raoResult                  The RAO result instance that will be updated with the applied remedial actions.
     * @param crac                       The CRAC on which the original {@link RaoResult} is based.
     * @param network                    The network on which the computations were initially made.
     * @param appliedRemedialAction      The set of additional remedial actions to apply, including both network actions and range actions.
     * @param additionalSecurityStatuses The set of additional security statuses to apply (e.g. ANGLE or VOLTAGE).
     * @param raoParameters              The set of parameters used for the initial RAO computation.
     * @param reportNode                 The report node that logs the workflow and stores information related to the analysis progress.
     * @return The updated RAO result instance containing all applied remedial actions.
     * @apiNote Preventive remedial actions are not supported yet because {@link AppliedRemedialActions}
     * is only defined for post-outage remedial actions.
     */
    static RaoResult addAppliedRemedialActions(RaoResult raoResult,
                                               Crac crac,
                                               Network network,
                                               AppliedRemedialActions appliedRemedialAction,
                                               EnumMap<PhysicalParameter, Boolean> additionalSecurityStatuses,
                                               RaoParameters raoParameters,
                                               ReportNode reportNode) {
        try {
            final ToolProvider toolProvider = ToolProvider.buildFromRaoInputAndParameters(
                RaoInput.build(network, crac).build(), raoParameters
            );
            final PrePerimeterSensitivityAnalysis initialPrePerimeterSensitivityAnalysis = new PrePerimeterSensitivityAnalysis(
                crac, crac.getFlowCnecs(), crac.getRangeActions(), raoParameters, toolProvider, true
            );
            final PrePerimeterResult initialFlowResult = initialPrePerimeterSensitivityAnalysis.runInitialSensitivityAnalysis(network, reportNode);
            // The network is neither modified nor copied: no remedial action is applied on it, the sensitivity
            // analyses simulate them.
            RaoUtil.warmUpNetwork(network);
            final LogicalNetworkState initialNetworkState = LogicalNetworkState.fromNetwork(network, crac, initialFlowResult)
                .withRemedialActionsNotAppliedOnNetwork();
            final State preventiveState = crac.getPreventiveState();

            // this result is only used as a data holder for flows: it does not contain the proper objective function value in costly
            // the state of the network after PRAs is deduced from the RAO result, it is not read in the network
            final Map<RangeAction<?>, Double> preventiveSetpoints = new HashMap<>();
            raoResult.getActivatedRangeActionsDuringState(preventiveState).forEach(
                rangeAction -> preventiveSetpoints.put(rangeAction, raoResult.getOptimizedSetPointOnState(preventiveState, rangeAction))
            );
            final LogicalNetworkState postPraNetworkState = initialNetworkState
                .withNetworkActions(raoResult.getActivatedNetworkActionsDuringState(preventiveState))
                .withSetpoints(preventiveSetpoints);
            final PrePerimeterResult preventivePrePerimeterResult = initialPrePerimeterSensitivityAnalysis.runBasedOnInitialResults(
                network, initialFlowResult, Set.of(), new AppliedRemedialActions(), postPraNetworkState, reportNode
            );

            RangeActionActivationResultImpl preventiveRangeActionActivationResult = new RangeActionActivationResultImpl(initialFlowResult);
            raoResult.getActivatedRangeActionsDuringState(preventiveState).forEach(rangeAction ->
                preventiveRangeActionActivationResult.putResult(rangeAction, preventiveState, raoResult.getOptimizedSetPointOnState(preventiveState, rangeAction))
            );

            final OptimizationResult preventiveResult = new OptimizationResultImpl(
                preventivePrePerimeterResult, preventivePrePerimeterResult, preventivePrePerimeterResult,
                new NetworkActionsResultImpl(Map.of(
                    preventiveState, raoResult.getActivatedNetworkActionsDuringState(preventiveState)
                )),
                preventiveRangeActionActivationResult
            );

            final PostPerimeterResult preventivePostPerimeterResult =
                new PostPerimeterSensitivityAnalysis(crac, crac.getFlowCnecs(), crac.getRangeActions(), raoParameters, toolProvider, true)
                    .runBasedOnInitialPreviousAndOptimizationResults(
                        network, initialFlowResult, preventivePrePerimeterResult, Set.of(), preventiveResult, postPraNetworkState, new AppliedRemedialActions(), reportNode);

            final Map<State, PostPerimeterResult> postMergingContingencyResults = new ConcurrentHashMap<>();

            final List<Instant> postOutageInstants = crac.getSortedInstants().stream()
                .filter(instant -> instant.isAuto() || instant.isCurative())
                .toList();

            // the contingency scenarios all read the same network
            final ForkJoinPool executor = new MdcAwareForkJoinPool(getAvailableCPUs(raoParameters));
            try {
                List<ForkJoinTask<Object>> tasks = crac.getContingencies()
                    .stream()
                    .map(contingency -> executor.submit((Callable<Object>) () -> buildContingencyScenario(
                        raoResult,
                        crac,
                        network,
                        contingency,
                        appliedRemedialAction,
                        postOutageInstants, initialFlowResult, preventivePostPerimeterResult, postPraNetworkState, postMergingContingencyResults, toolProvider, raoParameters,
                        reportNode
                    )))
                    .toList();
                for (ForkJoinTask<Object> task : tasks) {
                    try {
                        task.get();
                    } catch (ExecutionException e) {
                        throw new OpenRaoException(e);
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                executor.shutdown();
            }

            final RaoResultImpl.RaoResultImplBuilder raoResultImplBuilder = RaoResultImpl.builder(crac);
            RaoUtil.fillWithActivatedRemedialActions(raoResultImplBuilder, preventivePostPerimeterResult.optimizationResult(), crac.getPreventiveState(), postMergingContingencyResults);

            // add security statuses
            raoResultImplBuilder.withSecurityStatus(
                PhysicalParameter.FLOW,
                RaoUtil.computeSecurityStatus(
                    crac,
                    preventivePostPerimeterResult.prePerimeterResultForAllFollowingStates(),
                    postMergingContingencyResults,
                    RaoUtil.getFlowUnit(raoParameters),
                    RaoUtil.getOperatorsNotSharingCras(crac, raoParameters)
                )
            );

            additionalSecurityStatuses.keySet()
                .stream()
                .filter(physicalParameter -> physicalParameter != PhysicalParameter.FLOW)
                .forEach(physicalParameter ->
                    raoResultImplBuilder.withSecurityStatus(physicalParameter, additionalSecurityStatuses.get(physicalParameter)));

            // build final RAO Result
            final RaoResultImpl mergedRaoResult = raoResultImplBuilder.build();

            // add extensions
            mergedRaoResult.addExtension(FlowResult.class, FlowResultExtensionHelper.convertToExtension(
                initialFlowResult,
                preventivePostPerimeterResult.prePerimeterResultForAllFollowingStates(),
                postMergingContingencyResults,
                crac,
                raoParameters)
            );

            String executionDetails = null;
            Metadata metadata = raoResult.getExtension(Metadata.class);
            if (metadata != null) {
                executionDetails = metadata.getExecutionDetails().orElse(null);
            }
            fillAndAddMetadata(
                mergedRaoResult,
                crac,
                preventivePostPerimeterResult.prePerimeterResultForAllFollowingStates(),
                postMergingContingencyResults,
                executionDetails
            );
            return mergedRaoResult;
        } catch (OpenRaoException e) {
            OpenRaoLoggerProvider.TECHNICAL_LOGS.warn("An error occurred during merging, returning original RAO Result. Error was: {}", e.getMessage());
            return raoResult;
        }
    }

    private static Object buildContingencyScenario(RaoResult raoResult,
                                                   Crac crac,
                                                   Network network,
                                                   Contingency contingency,
                                                   AppliedRemedialActions appliedRemedialAction,
                                                   List<Instant> postOutageInstants,
                                                   PrePerimeterResult initialFlowResult,
                                                   PostPerimeterResult preventivePostPerimeterResult,
                                                   LogicalNetworkState postPraNetworkState,
                                                   Map<State, PostPerimeterResult> postMergingContingencyResults,
                                                   ToolProvider toolProvider,
                                                   RaoParameters raoParameters,
                                                   ReportNode reportNode) {
        final AppliedRemedialActions allAppliedRemedialActions = new AppliedRemedialActions();

        PrePerimeterResult contingencyPrePerimeterResult = preventivePostPerimeterResult.prePerimeterResultForAllFollowingStates();
        // post-contingency remedial actions are not applied on the network: its state remains the one after PRAs

        for (final Instant instant : postOutageInstants) {
            final State state = crac.getState(contingency, instant);
            if (state != null) {
                final RangeActionActivationResultImpl rangeActionActivationResult = new RangeActionActivationResultImpl(contingencyPrePerimeterResult);
                allAppliedRemedialActions.addAppliedNetworkActions(state, raoResult.getActivatedNetworkActionsDuringState(state));
                raoResult.getActivatedRangeActionsDuringState(state).forEach(
                    rangeAction -> {
                        final double optimizedSetPointOnState = raoResult.getOptimizedSetPointOnState(state, rangeAction);
                        allAppliedRemedialActions.addAppliedRangeAction(state, rangeAction, optimizedSetPointOnState);
                        rangeActionActivationResult.putResult(rangeAction, state, optimizedSetPointOnState);
                    }
                );
                appliedRemedialAction.getAppliedNetworkActions(state).forEach(
                    networkAction -> allAppliedRemedialActions.addAppliedNetworkAction(state, networkAction)
                );
                appliedRemedialAction.getAppliedRangeActions(state).forEach(
                    (rangeAction, setPoint) -> {
                        allAppliedRemedialActions.addAppliedRangeAction(state, rangeAction, setPoint);
                        rangeActionActivationResult.putResult(rangeAction, state, setPoint);
                    }
                );

                final PrePerimeterSensitivityAnalysis statePrePerimeterSensitivityAnalysis = new PrePerimeterSensitivityAnalysis(
                    crac, crac.getFlowCnecs(state), crac.getRangeActions(), raoParameters, toolProvider, true
                );

                final PrePerimeterResult statePrePerimeterResult = statePrePerimeterSensitivityAnalysis.runBasedOnInitialResults(
                    network, initialFlowResult, Collections.emptySet(), allAppliedRemedialActions, postPraNetworkState, reportNode
                );

                final OptimizationResult stateOptimizationResult = new OptimizationResultImpl(
                    statePrePerimeterResult,
                    statePrePerimeterResult,
                    statePrePerimeterResult,
                    new NetworkActionsResultImpl(Map.of(state, allAppliedRemedialActions.getAppliedNetworkActions(state))),
                    rangeActionActivationResult
                );
                final Set<FlowCnec> statePostPerimeterFlowCnecs = crac.getFlowCnecs().stream()
                    .filter(cnec -> !cnec.getState().getInstant().comesBefore(instant))
                    .filter(cnec -> cnec.getState().getContingency().orElseThrow().equals(contingency))
                    .collect(Collectors.toSet());

                final PostPerimeterResult statePostPerimeterResult =
                    new PostPerimeterSensitivityAnalysis(crac, statePostPerimeterFlowCnecs, crac.getRangeActions(), raoParameters, toolProvider, true)
                        .runBasedOnInitialPreviousAndOptimizationResults(
                            network,
                            initialFlowResult,
                            contingencyPrePerimeterResult,
                            Set.of(),
                            stateOptimizationResult,
                            postPraNetworkState,
                            allAppliedRemedialActions,
                            reportNode
                        );
                postMergingContingencyResults.put(state, statePostPerimeterResult);

                contingencyPrePerimeterResult = statePrePerimeterResult;
            }
        }

        return null;
    }

    private static void fillAndAddMetadata(RaoResult raoResult,
                                           Crac crac,
                                           PrePerimeterResult postPreventiveResults,
                                           Map<State, PostPerimeterResult> postMergingContingencyResults,
                                           String executionDetails) {
        Metadata.MetadataBuilder metadataBuilder = Metadata.builder();
        if (executionDetails != null) {
            metadataBuilder.withExecutionDetails(executionDetails);
        }
        for (State state : crac.getStates()) {
            ComputationStatus computationStatus = getAppropriateResult(state, postPreventiveResults, postMergingContingencyResults)
                .getComputationStatus(state);
            if (computationStatus != ComputationStatus.DEFAULT) {
                metadataBuilder.addComputationStatus(state, computationStatus);
            }
        }
        raoResult.addExtension(Metadata.class, metadataBuilder.build());
    }

    private static PrePerimeterResult getAppropriateResult(State state,
                                                           PrePerimeterResult postPreventiveResults,
                                                           Map<State, PostPerimeterResult> postMergingContingencyResults) {
        if (state.isPreventive() || state.getInstant().isOutage()) {
            return postPreventiveResults;
        }
        PostPerimeterResult postPerimeterResult = postMergingContingencyResults.get(state);
        return postPerimeterResult != null ? postPerimeterResult.prePerimeterResultForAllFollowingStates() : postPreventiveResults;
    }
}
