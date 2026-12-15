/*
 * Copyright (c) 2025, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.algorithms;

import com.powsybl.commons.report.ReportNode;
import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.cnec.FlowCnec;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.openrao.data.crac.api.virtualnetwork.VirtualNetwork;
import com.powsybl.openrao.raoapi.parameters.RaoParameters;
import com.powsybl.openrao.raoimpl.commons.SensitivityComputer;
import com.powsybl.openrao.raoimpl.commons.ToolProvider;
import com.powsybl.openrao.raoimpl.commons.objectivefunction.ObjectiveFunction;
import com.powsybl.openrao.raoimpl.result.api.*;
import com.powsybl.openrao.raoimpl.result.impl.*;
import com.powsybl.openrao.sensitivityanalysis.AppliedRemedialActions;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicReference;
import static com.powsybl.openrao.commons.logs.OpenRaoLoggerProvider.TECHNICAL_LOGS;

/**
 * This class aims at performing the sensitivity analysis after the optimization of a perimeter. The result can be used as a
 * starting point for the next perimeter, but it is also needed for the costs, margins and flows of elements after an optimization instant.
 *
 * @author Philippe Edwards {@literal <philippe.edwards at rte-france.com>}
 */
public class PostPerimeterSensitivityAnalysis extends AbstractMultiPerimeterSensitivityAnalysis {

    public PostPerimeterSensitivityAnalysis(Crac crac,
                                            Set<FlowCnec> flowCnecs,
                                            Set<RangeAction<?>> rangeActions,
                                            RaoParameters raoParameters,
                                            ToolProvider toolProvider,
                                            boolean multiThreadedSensitivities) {
        super(crac, flowCnecs, rangeActions, raoParameters, toolProvider, multiThreadedSensitivities);
    }

    public PostPerimeterSensitivityAnalysis(Crac crac,
                                            Set<State> states,
                                            RaoParameters raoParameters,
                                            ToolProvider toolProvider,
                                            boolean multiThreadedSensitivities) {
        super(crac, states, raoParameters, toolProvider, multiThreadedSensitivities);
    }

    /**
     * This method requires:
     * <ul>
     *     <li> the initialFlowResult to be able to compute mnec and loopflow thresholds </li>
     *     <li> the previousResults for countries not sharing CRAs </li>
     *     <li> the optimizationResult of the given perimeter for action cost </li>
     *     <li> the state of the network once the optimizationResult is applied (it is not read in the network) </li>
     * </ul>
     */
    public PostPerimeterResult runBasedOnInitialPreviousAndOptimizationResults(final Network network,
                                                                               final FlowResult initialFlowResult,
                                                                               final PrePerimeterResult previousResults,
                                                                               final Set<String> operatorsNotSharingCras,
                                                                               final OptimizationResult optimizationResult,
                                                                               final VirtualNetwork postOptimizationState,
                                                                               final AppliedRemedialActions appliedCurativeRemedialActions,
                                                                               final ReportNode reportNode) {

        AtomicReference<FlowResult> flowResult = new AtomicReference<>();
        AtomicReference<SensitivityResult> sensitivityResult = new AtomicReference<>();
        boolean actionWasTaken = actionWasTaken(optimizationResult.getActivatedNetworkActions(), optimizationResult.getActivatedRangeActionsPerState());
        if (actionWasTaken) {
            SensitivityComputer sensitivityComputer = buildSensitivityComputer(initialFlowResult, appliedCurativeRemedialActions, reportNode);

            int oldThreadCount = setNewThreadCountAndGetOldValue();
            // the remedial actions of the state which are not applied on the network are simulated by the analysis
            sensitivityComputer.compute(postOptimizationState);
            resetThreadCount(oldThreadCount);
            flowResult.set(sensitivityComputer.getBranchResult(network));
            sensitivityResult.set(sensitivityComputer.getSensitivityResult());
        } else {
            flowResult.set(previousResults);
            sensitivityResult.set(previousResults);
        }

        ObjectiveFunction objectiveFunction = ObjectiveFunction.build(
            flowCnecs,
            toolProvider.getLoopFlowCnecs(flowCnecs),
            initialFlowResult,
            previousResults,
            operatorsNotSharingCras,
            raoParameters,
            optimizationResult.getActivatedRangeActionsPerState().keySet()
        );

        ObjectiveFunctionResult objectiveFunctionResult = objectiveFunction.evaluate(
            flowResult.get(),
            new RemedialActionActivationResultImpl(optimizationResult, optimizationResult),
            reportNode
        );

        return new PostPerimeterResult(optimizationResult, new PrePerimeterSensitivityResultImpl(
            flowResult.get(),
            sensitivityResult.get(),
            new RangeActionSetpointResultImpl(postOptimizationState.getSetpoints(rangeActions)),
            objectiveFunctionResult
        ));
    }

    /**
     * <p>
     * Asynchronously runs a post-perimeter computation
     * <p>
     * If a remedial action was taken, it performs a sensitivity analysis.
     * Otherwise, it waits and retrieves the pre-perimeter results from the {@code previousResultsFuture}.
     * After computations, the objective function is evaluated and a {@link PostPerimeterResult} is constructed and returned.
     * </p>
     *
     * @param network                        the network instance on which computations are performed
     * @param initialFlowResult              the initial flow result
     * @param previousResultsFuture          a future providing the results of the previous perimeter
     * @param operatorsNotSharingCras        the set of operators not sharing CRAs
     * @param remedialActionActivationResult the set of remedial actions that were activated in the previous perimeter
     * @param appliedCurativeRemedialActions the applied curative remedial actions for 2P
     * @param virtualNetwork                   state of the network on which the analysis is run (it is not read in the
     *                                       network)
     * @return a {@code Future<PostPerimeterResult>}
     */

    public CompletableFuture<PostPerimeterResult> runAsyncBasedOnInitialPreviousAndActivatedRa(final Network network,
                                                                                               final FlowResult initialFlowResult,
                                                                                               final CompletableFuture<PrePerimeterResult> previousResultsFuture,
                                                                                               final Set<String> operatorsNotSharingCras,
                                                                                               final RemedialActionActivationResult remedialActionActivationResult,
                                                                                               final AppliedRemedialActions appliedCurativeRemedialActions,
                                                                                               final VirtualNetwork virtualNetwork,
                                                                                               final ReportNode reportNode) {
        return runAsyncBasedOnInitialPreviousAndActivatedRa(network, initialFlowResult, previousResultsFuture, operatorsNotSharingCras,
            remedialActionActivationResult, appliedCurativeRemedialActions, virtualNetwork, false, reportNode);
    }

    /**
     * @param sameSituationAsPreviousResults true if the analysis would be run on the very situation the previous
     *                                       results have been computed on (same state of the network, no remedial
     *                                       action applied since): the flows and the sensitivities are then the
     *                                       previous ones, no sensitivity analysis is run
     */
    public CompletableFuture<PostPerimeterResult> runAsyncBasedOnInitialPreviousAndActivatedRa(final Network network,
                                                                                               final FlowResult initialFlowResult,
                                                                                               final CompletableFuture<PrePerimeterResult> previousResultsFuture,
                                                                                               final Set<String> operatorsNotSharingCras,
                                                                                               final RemedialActionActivationResult remedialActionActivationResult,
                                                                                               final AppliedRemedialActions appliedCurativeRemedialActions,
                                                                                               final VirtualNetwork virtualNetwork,
                                                                                               final boolean sameSituationAsPreviousResults,
                                                                                               final ReportNode reportNode) {
        return CompletableFuture.supplyAsync(() -> computePostPerimeterResult(
            network,
            initialFlowResult,
            previousResultsFuture,
            operatorsNotSharingCras,
            remedialActionActivationResult,
            appliedCurativeRemedialActions,
            virtualNetwork,
            sameSituationAsPreviousResults,
            reportNode
        ));
    }

    private PostPerimeterResult computePostPerimeterResult(final Network network,
                                                           final FlowResult initialFlowResult,
                                                           final CompletableFuture<PrePerimeterResult> previousResultsFuture,
                                                           final Set<String> operatorsNotSharingCras,
                                                           final RemedialActionActivationResult remedialActionActivationResult,
                                                           final AppliedRemedialActions appliedCurativeRemedialActions,
                                                           final VirtualNetwork virtualNetwork,
                                                           final boolean sameSituationAsPreviousResults,
                                                           final ReportNode reportNode) {
        AtomicReference<FlowResult> flowResult = new AtomicReference<>();
        AtomicReference<SensitivityResult> sensitivityResult = new AtomicReference<>();
        boolean actionWasTaken = PostPerimeterSensitivityAnalysis.this.actionWasTaken(
            remedialActionActivationResult.getActivatedNetworkActions(),
            remedialActionActivationResult.getActivatedRangeActionsPerState()
        );
        if (actionWasTaken && !sameSituationAsPreviousResults) {
            SensitivityComputer sensitivityComputer = PostPerimeterSensitivityAnalysis.this.buildSensitivityComputer(
                initialFlowResult,
                appliedCurativeRemedialActions,
                reportNode
            );

            int oldThreadCount = PostPerimeterSensitivityAnalysis.this.setNewThreadCountAndGetOldValue();
            // the remedial actions of the state which are not applied on the network are simulated by the analysis
            sensitivityComputer.compute(virtualNetwork);
            PostPerimeterSensitivityAnalysis.this.resetThreadCount(oldThreadCount);
            flowResult.set(sensitivityComputer.getBranchResult(network));
            sensitivityResult.set(sensitivityComputer.getSensitivityResult());
        } else {
            // we wait for the previous results to be computed with Future::get
            try {
                flowResult.set(previousResultsFuture.get());
                sensitivityResult.set(previousResultsFuture.get());
            } catch (InterruptedException e) {
                TECHNICAL_LOGS.warn("A computation thread was interrupted");
                Thread.currentThread().interrupt();
            } catch (OpenRaoException | ExecutionException e) {
                throw new OpenRaoException(e);
            }

        }
        ObjectiveFunction objectiveFunction = null;
        try {
            objectiveFunction = ObjectiveFunction.build(
                flowCnecs,
                toolProvider.getLoopFlowCnecs(flowCnecs),
                initialFlowResult,
                previousResultsFuture.get(),
                operatorsNotSharingCras,
                raoParameters,
                remedialActionActivationResult.getActivatedRangeActionsPerState().keySet()
            );
        } catch (InterruptedException e) {
            TECHNICAL_LOGS.warn("A computation thread was interrupted");
            Thread.currentThread().interrupt();
        } catch (OpenRaoException | ExecutionException e) {
            throw new OpenRaoException(e);
        }

        ObjectiveFunctionResult objectiveFunctionResult = objectiveFunction.evaluate(
            flowResult.get(),
            remedialActionActivationResult,
            reportNode
        );
        OptimizationResult optimizationResult = new OptimizationResultImpl(
            objectiveFunctionResult,
            flowResult.get(),
            sensitivityResult.get(),
            remedialActionActivationResult,
            remedialActionActivationResult
        );

        return new PostPerimeterResult(
            optimizationResult,
            new PrePerimeterSensitivityResultImpl(
                flowResult.get(),
                sensitivityResult.get(),
                RangeActionSetpointResultImpl.buildWithSetpointsFromNetwork(network, rangeActions),
                objectiveFunctionResult
            )
        );
    }

    private boolean actionWasTaken(Set<NetworkAction> activatedNetworkActions, Map<State, Set<RangeAction<?>>> activatedRangeActionsPerState) {
        if (!activatedNetworkActions.isEmpty()) {
            return true;
        }
        return activatedRangeActionsPerState.values().stream()
            .anyMatch(set -> !set.isEmpty());
    }
}
