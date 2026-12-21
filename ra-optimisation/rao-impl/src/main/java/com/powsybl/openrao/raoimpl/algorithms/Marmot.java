/*
 * Copyright (c) 2025, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.algorithms;

import com.powsybl.commons.report.ReportNode;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.TwoSides;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.commons.TemporalData;
import com.powsybl.openrao.commons.TemporalDataImpl;
import com.powsybl.openrao.commons.Unit;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.Identifiable;
import com.powsybl.openrao.data.crac.api.Instant;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.cnec.FlowCnec;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.openrao.data.raoresult.api.ComputationStatus;
import com.powsybl.openrao.data.raoresult.api.RaoResult;
import com.powsybl.openrao.data.raoresult.api.TerminationReason;
import com.powsybl.openrao.data.raoresult.api.extension.CostResult;
import com.powsybl.openrao.data.raoresult.api.extension.CriticalCnecsResult;
import com.powsybl.openrao.data.raoresult.api.extension.Metadata;
import com.powsybl.openrao.data.raoresult.impl.RaoResultImpl;
import com.powsybl.openrao.raoapi.LazyNetwork;
import com.powsybl.openrao.raoapi.RaoInput;
import com.powsybl.openrao.raoapi.RaoInterruptedException;
import com.powsybl.openrao.raoapi.RaoInterruptionKind;
import com.powsybl.openrao.raoapi.RaoStopCondition;
import com.powsybl.openrao.raoapi.TimeCoupledRaoInput;
import com.powsybl.openrao.raoapi.parameters.RaoParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.MarmotParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.OpenRaoSearchTreeParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoCostlyMinMarginParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoRelativeMarginsParameters;
import com.powsybl.openrao.raoimpl.algorithms.MarmotUtils.LoggingAddedCnecs;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.inputs.IteratingLinearOptimizerInput;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.parameters.IteratingLinearOptimizerParameters;
import com.powsybl.openrao.raoimpl.commons.RaoUtil;
import com.powsybl.openrao.raoimpl.commons.ToolProvider;
import com.powsybl.openrao.raoimpl.commons.objectivefunction.ObjectiveFunction;
import com.powsybl.openrao.raoimpl.commons.optimizationperimeters.GlobalOptimizationPerimeter;
import com.powsybl.openrao.raoimpl.commons.optimizationperimeters.OptimizationPerimeter;
import com.powsybl.openrao.raoimpl.commons.parameters.RangeActionLimitationParameters;
import com.powsybl.openrao.raoimpl.reports.MarmotReports;
import com.powsybl.openrao.raoimpl.result.api.FlowResult;
import com.powsybl.openrao.raoimpl.result.api.LinearOptimizationResult;
import com.powsybl.openrao.raoimpl.result.api.LinearProblemStatus;
import com.powsybl.openrao.raoimpl.result.api.NetworkActionsResult;
import com.powsybl.openrao.raoimpl.result.api.ObjectiveFunctionResult;
import com.powsybl.openrao.raoimpl.result.api.PrePerimeterResult;
import com.powsybl.openrao.raoimpl.result.api.RangeActionActivationResult;
import com.powsybl.openrao.raoimpl.result.api.RangeActionSetpointResult;
import com.powsybl.openrao.raoimpl.result.extension.PreTimeCouplingOverloadedCnecs;
import com.powsybl.openrao.raoimpl.result.extension.TimeCoupledCostResult;
import com.powsybl.openrao.raoimpl.result.impl.GlobalFlowResult;
import com.powsybl.openrao.raoimpl.result.impl.GlobalLinearOptimizationResult;
import com.powsybl.openrao.raoimpl.result.impl.NetworkActionsResultImpl;
import com.powsybl.openrao.raoimpl.result.impl.PrePerimeterSensitivityResultImpl;
import com.powsybl.openrao.raoimpl.result.impl.RangeActionActivationResultImpl;
import com.powsybl.openrao.raoimpl.result.impl.RangeActionSetpointResultImpl;
import com.powsybl.openrao.sensitivityanalysis.AppliedRemedialActions;
import org.jspecify.annotations.NonNull;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

import static com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoRangeActionsOptimizationParameters.RaRangeShrinking.ENABLED;
import static com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoRangeActionsOptimizationParameters.RaRangeShrinking.ENABLED_IN_FIRST_PRAO_AND_CRAO;
import static com.powsybl.openrao.raoimpl.algorithms.MarmotUtils.runInitialPrePerimeterSensitivityAnalysisWithoutRangeActions;
import static com.powsybl.openrao.raoimpl.algorithms.MarmotUtils.runSensitivityAnalysisBasedOnInitialResult;
import static com.powsybl.openrao.raoimpl.commons.RaoUtil.getFlowUnit;

/**
 * Time-coupled RAO provider based on a two-step workflow:
 * <ol>
 *     <li>Independent topological optimizations of the timestamps with relaxed constraints (if needed)</li>
 *     <li>Global time-coupled linear optimization of the range actions</li>
 * </ol>
 *
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 * @author Roxane Chen {@literal <roxane.chen at rte-france.com>}
 * @author Godelaine de Montmorillon {@literal <godelaine.demontmorillon at rte-france.com>}
 */
class Marmot {

    private static final String MIN_MARGIN_VIOLATION_EVALUATOR = "min-margin-violation-evaluator";

    private static void updateShouldContinue(TemporalData<PrePerimeterResult> loadFlowResults,
                                             TemporalData<Set<FlowCnec>> consideredCnecs,
                                             double minRelativeImprovementOnMargin,
                                             AtomicBoolean shouldContinue,
                                             Unit flowUnit) {
        for (OffsetDateTime timestamp : loadFlowResults.getTimestamps()) {
            PrePerimeterResult loadFlowResult = loadFlowResults.getData(timestamp).orElseThrow();
            Set<FlowCnec> previousCnecs = consideredCnecs.getData(timestamp).orElseThrow();

            // for margin violation - need to compare to min improvement on margin
            // ordered list of cnecs with an overload
            List<FlowCnec> worstCnecsForMarginViolation = loadFlowResult.getCostlyElements(
                MIN_MARGIN_VIOLATION_EVALUATOR,
                Integer.MAX_VALUE
            );
            double worstConsideredMargin = worstCnecsForMarginViolation.stream()
                .filter(previousCnecs::contains)
                .findFirst()
                .map(cnec -> loadFlowResult.getMargin(cnec, flowUnit))
                .orElse(0.);
            double worstMarginOfAll = worstCnecsForMarginViolation.stream()
                .findFirst()
                .map(cnec -> loadFlowResult.getMargin(cnec, flowUnit))
                .orElse(0.);
            // if worst overload > worst considered overload *( 1 + minImprovementOnLoad)
            if (worstMarginOfAll < worstConsideredMargin * (1 + minRelativeImprovementOnMargin) - 1e-6) {
                shouldContinue.set(true);
            }

            // for other violations - just check if cnec was considered
            loadFlowResult.getVirtualCostNames().stream()
                .filter(vcName -> !vcName.equals(MIN_MARGIN_VIOLATION_EVALUATOR))
                .forEach(vcName -> {
                    Optional<FlowCnec> worstCnec = loadFlowResult.getCostlyElements(vcName, 1).stream().findFirst();
                    if (worstCnec.isPresent() && !previousCnecs.contains(worstCnec.get())) {
                        shouldContinue.set(true);
                    }
                });
        }
    }

    private static void updateConsideredCnecs(final TemporalData<PrePerimeterResult> loadFlowResults,
                                              final TemporalData<Set<FlowCnec>> consideredCnecs,
                                              final double marginWindowToConsider,
                                              final int cnecsToAddPerVirtualCostName,
                                              final Unit flowUnit,
                                              final ReportNode reportNode) {
        List<LoggingAddedCnecs> addedCnecsForLogging = new ArrayList<>();
        for (OffsetDateTime timestamp : loadFlowResults.getTimestamps()) {
            PrePerimeterResult loadFlowResult = loadFlowResults.getData(timestamp).orElseThrow();
            Set<FlowCnec> previousIterationCnecs = consideredCnecs.getData(timestamp).orElseThrow();
            Set<FlowCnec> nextIterationCnecs = new HashSet<>(previousIterationCnecs);

            double worstConsideredMargin = loadFlowResult.getCostlyElements(MIN_MARGIN_VIOLATION_EVALUATOR, Integer.MAX_VALUE)
                .stream()
                .filter(previousIterationCnecs::contains)
                .findFirst()
                .map(cnec -> loadFlowResult.getMargin(cnec, flowUnit))
                .orElse(0.);

            for (String vcName : loadFlowResult.getVirtualCostNames()) {
                LoggingAddedCnecs currentLoggingAddedCnecs = new LoggingAddedCnecs(timestamp, vcName, new ArrayList<>(), new HashMap<>());
                int addedCnecsForVcName = 0;

                // for min margin violation take all cnecs
                if (vcName.equals(MIN_MARGIN_VIOLATION_EVALUATOR)) {
                    for (FlowCnec cnec : loadFlowResult.getCostlyElements(vcName, Integer.MAX_VALUE)) {
                        if (loadFlowResult.getMargin(
                            cnec,
                            flowUnit
                        ) > worstConsideredMargin + marginWindowToConsider && addedCnecsForVcName > cnecsToAddPerVirtualCostName) {
                            // stop if out of window and already added enough
                            break;
                        } else if (!previousIterationCnecs.contains(cnec)) {
                            // if in window or not added enough yet, add
                            nextIterationCnecs.add(cnec);
                            addedCnecsForVcName++;
                            currentLoggingAddedCnecs.addCnec(cnec.getId(), loadFlowResult.getMargin(cnec, flowUnit));
                        }
                    }
                } else if (loadFlowResult.getVirtualCost(vcName) > 1e-6) {
                    for (FlowCnec cnec : loadFlowResult.getCostlyElements(vcName, Integer.MAX_VALUE)) {
                        if (!previousIterationCnecs.contains(cnec)) {
                            nextIterationCnecs.add(cnec);
                            currentLoggingAddedCnecs.addCnec(cnec.getId());
                        }
                    }
                }
                addedCnecsForLogging.add(currentLoggingAddedCnecs);
            }
            consideredCnecs.put(timestamp, nextIterationCnecs);
        }
        MarmotReports.reportMarmotCnecs(reportNode, addedCnecsForLogging);
    }

    private static TemporalData<PrePerimeterResult> applyActionsAndRunFullSensitivityAnalysis(final TemporalData<RaoInput> postTopoInputs,
                                                                                              final TemporalData<AppliedRemedialActions> curativeTopologicalActions,
                                                                                              final LinearOptimizationResult filteredResult,
                                                                                              final TemporalData<PrePerimeterResult> initialResults,
                                                                                              final TemporalData<RaoParameters> raoParameters,
                                                                                              final int parallelism,
                                                                                              final ReportNode reportNode,
                                                                                              final RaoInterrupter raoInterrupter) {
        return MarmotUtils.smartMap(
            postTopoInputs,
            raoInput -> applyActionsAndRunFullSensitivityAnalysisForTimestamp(
                raoInput,
                postTopoInputs,
                curativeTopologicalActions,
                filteredResult,
                initialResults,
                raoParameters,
                reportNode,
                raoInterrupter
            ),
            parallelism
        );
    }

    private static PrePerimeterResult applyActionsAndRunFullSensitivityAnalysisForTimestamp(final RaoInput raoInput,
                                                                                            final TemporalData<RaoInput> postTopoInputs,
                                                                                            final TemporalData<AppliedRemedialActions> curativeTopologicalActions,
                                                                                            final LinearOptimizationResult filteredResult,
                                                                                            final TemporalData<PrePerimeterResult> initialResults,
                                                                                            final TemporalData<RaoParameters> raoParameters,
                                                                                            final ReportNode reportNode,
                                                                                            final RaoInterrupter raoInterrupter) {
        OffsetDateTime timestamp = MarmotUtils.getTimestamp(raoInput);
        State preventiveState = raoInput.getCrac().getPreventiveState();
        raoInput.getCrac().getRangeActions(preventiveState).forEach(rangeAction ->
            rangeAction.apply(raoInput.getNetwork(), filteredResult.getOptimizedSetpoint(rangeAction, preventiveState))
        );

        AppliedRemedialActions allCurativeActions = buildCurativeActionsToApply(
            raoInput.getCrac(),
            curativeTopologicalActions.getData(timestamp).orElseThrow(),
            filteredResult,
            initialResults.getData(timestamp).orElseThrow()
        );

        PrePerimeterResult sensitivityAnalysisResults = runInitialPrePerimeterSensitivityAnalysisWithoutRangeActions(
            postTopoInputs.getData(timestamp).orElseThrow(),
            allCurativeActions,
            initialResults.getData(timestamp).orElseThrow(),
            raoParameters.getData(timestamp).orElseThrow(),
            reportNode,
            raoInterrupter
        );
        MarmotUtils.releaseNetworkWithoutOverwrite(raoInput.getNetwork());
        return sensitivityAnalysisResults;
    }

    /**
     * Gathers the curative remedial actions to apply before the final (full) sensitivity analysis:
     * the curative topological actions selected by the independent topological optimizations, and the
     * curative range actions set-points optimized by the global time-coupled linear optimization.
     * No curative remedial action is applied on a state that diverged during the initial sensitivity computation
     * (issue #1893). Preventive actions still affect the network used by the final sensitivity analysis,
     * so the state may converge in that recomputation.
     */
    static AppliedRemedialActions buildCurativeActionsToApply(final Crac crac,
                                                              final AppliedRemedialActions topoCurativeActions,
                                                              final LinearOptimizationResult filteredResult,
                                                              final PrePerimeterResult initialResult) {
        AppliedRemedialActions allCurativeActions = new AppliedRemedialActions();
        crac.getStates().stream()
            .filter(state -> state.getInstant().isCurative())
            .filter(state -> initialResult.getSensitivityStatus(state) != ComputationStatus.FAILURE)
            .forEach(state -> {
                topoCurativeActions.getAppliedNetworkActions(state)
                    .forEach(networkAction -> allCurativeActions.addAppliedNetworkAction(state, networkAction));
                filteredResult.getActivatedRangeActions(state).forEach(rangeAction ->
                    allCurativeActions.addAppliedRangeAction(state, rangeAction, filteredResult.getOptimizedSetpoint(rangeAction, state)));
            });
        return allCurativeActions;
    }

    private static TemporalData<RaoResult> runTopologicalOptimization(final TemporalData<RaoInput> raoInputs,
                                                                      final TemporalData<Set<FlowCnec>> consideredCnecs,
                                                                      final TemporalData<RaoParameters> raoParameters,
                                                                      final int parallelism,
                                                                      final ReportNode reportNode,
                                                                      final RaoStopCondition raoStopCondition) {
        return MarmotUtils.smartMap(raoInputs, raoInput ->
                runSingleTopologicalOptimization(
                    raoInput,
                    consideredCnecs,
                    raoParameters.getData(MarmotUtils.getTimestamp(raoInput)).orElseThrow(),
                    reportNode,
                    raoStopCondition
                ),
            parallelism
        );
    }

    /**
     * Runs a CASTOR optimization for a given RAO input and applies the optimal preventive network actions on the input network.
     *
     * @param raoInput        The RAO input for the optimization.
     * @param consideredCnecs The temporal data of flow CNECs to be considered by FastRAO.
     * @param raoParameters   The RAO parameters for the optimization.
     * @return The resulting RaoResult after the optimization.
     */
    private static RaoResult runSingleTopologicalOptimization(final RaoInput raoInput,
                                                              final TemporalData<Set<FlowCnec>> consideredCnecs,
                                                              final RaoParameters raoParameters,
                                                              final ReportNode reportNode,
                                                              final RaoStopCondition raoStopCondition) {
        OffsetDateTime timestamp = MarmotUtils.getTimestamp(raoInput);
        final ReportNode raoRunReportNode = MarmotReports.reportMarmotRunningRaoForTimestamp(reportNode, timestamp);
        RaoResult raoResult = new FastRao().run(raoInput, raoParameters, null, raoRunReportNode, raoStopCondition).join();
        handleNetworkVariantAfterTopologicalOptimization(raoInput.getNetwork());
        CriticalCnecsResult criticalCnecsResult = raoResult.getExtension(CriticalCnecsResult.class);
        Set<FlowCnec> critcalCnecs = (criticalCnecsResult != null) ?
            criticalCnecsResult.getCriticalCnecIds().stream().map(id -> raoInput.getCrac().getFlowCnec(id)).collect(Collectors.toSet()) :
            raoInput.getCrac().getFlowCnecs();
        MarmotReports.reportMarmotRunningRaoForTimestampEnd(timestamp);
        consideredCnecs.put(timestamp, critcalCnecs);
        State preventiveState = raoInput.getCrac().getPreventiveState();
        NetworkActionsResult networkActionsResult = new NetworkActionsResultImpl(Map.of(preventiveState, raoResult.getActivatedNetworkActionsDuringState(preventiveState)));
        MarmotReports.reportMarmotApplyingPraAfterOptimForTimestamp(reportNode, timestamp);
        MarmotUtils.applyPreventiveRemedialActions(raoInput, networkActionsResult, reportNode);
        return raoResult;
    }

    private static void handleNetworkVariantAfterTopologicalOptimization(Network network) {
        // switch back to MARMOT variant since individual RAO provider may have not terminated on input variant
        if (!(network instanceof LazyNetwork)) {
            // lazy networks only have one working variant
            network.getVariantManager().setWorkingVariant(MarmotVariantManager.MARMOT_VARIANT);
        }
    }

    private static TemporalData<RaoResult> applyPreventiveToposFromRaoResults(final TemporalData<RaoInput> raoInputs,
                                                                              final TemporalData<RaoResult> raoResults,
                                                                              final TemporalData<Set<FlowCnec>> consideredCnecs,
                                                                              final int parallelism,
                                                                              final ReportNode reportNode) {
        return MarmotUtils.smartMap(raoInputs, raoInput ->
            applyPreventiveTopologicalActions(
                raoInput,
                raoResults.getData(MarmotUtils.getTimestamp(raoInput)).orElseThrow(),
                consideredCnecs,
                reportNode
            ), parallelism);
    }

    private static RaoResult applyPreventiveTopologicalActions(final RaoInput raoInput,
                                                               final RaoResult raoResult,
                                                               final TemporalData<Set<FlowCnec>> consideredCnecs,
                                                               final ReportNode reportNode) {
        OffsetDateTime timestamp = MarmotUtils.getTimestamp(raoInput);
        State preventiveState = raoInput.getCrac().getPreventiveState();
        NetworkActionsResult networkActionsResult = new NetworkActionsResultImpl(Map.of(preventiveState, raoResult.getActivatedNetworkActionsDuringState(preventiveState)));
        MarmotReports.reportMarmotApplyingPraAfterOptimForTimestamp(reportNode, timestamp);
        MarmotUtils.applyPreventiveRemedialActions(raoInput, networkActionsResult, reportNode);
        Set<FlowCnec> cnecs = new HashSet<>();
        CriticalCnecsResult criticalCnecsResult = raoResult.getExtension(CriticalCnecsResult.class);
        if (criticalCnecsResult != null) {
            criticalCnecsResult.getCriticalCnecIds().forEach(
                id -> cnecs.add(raoInput.getCrac().getFlowCnec(id))
            );
        } else {
            cnecs.addAll(raoInput.getCrac().getFlowCnecs());
        }
        consideredCnecs.put(timestamp, cnecs);
        return raoResult;
    }

    private static TemporalData<PrePerimeterResult> runAllInitialSensitivityAnalyses(final TemporalData<RaoInput> raoInputs,
                                                                                     final TemporalData<RaoParameters> raoParameters,
                                                                                     final int parallelism,
                                                                                     final ReportNode reportNode,
                                                                                     final RaoInterrupter raoInterrupter) {
        return MarmotUtils.smartMap(
            raoInputs,
            raoInput -> {
                OffsetDateTime timestamp = MarmotUtils.getTimestamp(raoInput);
                PrePerimeterResult sensitivityAnalysisResult = MarmotUtils.runInitialSensitivityAnalysis(
                    raoInput,
                    raoParameters.getData(timestamp).orElseThrow(),
                    reportNode,
                    raoInterrupter
                );
                MarmotUtils.releaseNetworkWithoutOverwrite(raoInput.getNetwork());
                return sensitivityAnalysisResult;
            },
            parallelism
        );
    }

    private static TemporalData<PrePerimeterResult> runAllSensitivityAnalysesBasedOnInitialResult(final TemporalData<RaoInput> raoInputs,
                                                                                                  final TemporalData<AppliedRemedialActions> curativeTopologicalActions,
                                                                                                  final TemporalData<? extends FlowResult> initialFlowResults,
                                                                                                  final TemporalData<RaoParameters> raoParameters,
                                                                                                  final TemporalData<Set<FlowCnec>> consideredCnecs,
                                                                                                  final int parallelism,
                                                                                                  final ReportNode reportNode,
                                                                                                  final RaoInterrupter raoInterrupter) {
        return MarmotUtils.smartMap(
            raoInputs,
            raoInput -> {
                OffsetDateTime timestamp = MarmotUtils.getTimestamp(raoInput);
                PrePerimeterResult sensitivityAnalysisResult = runSensitivityAnalysisBasedOnInitialResult(
                    raoInput,
                    curativeTopologicalActions.getData(timestamp).orElseThrow(),
                    initialFlowResults.getData(timestamp).orElseThrow(),
                    raoParameters.getData(timestamp).orElseThrow(),
                    consideredCnecs.getData(timestamp).orElseThrow(),
                    reportNode,
                    raoInterrupter
                );
                MarmotUtils.releaseNetworkWithoutOverwrite(raoInput.getNetwork());
                return sensitivityAnalysisResult;
            },
            parallelism
        );
    }

    private static TemporalData<NetworkActionsResult> getPreventiveTopologicalActions(TemporalData<Crac> cracs, TemporalData<RaoResult> raoResults, int parallelism) {
        return MarmotUtils.smartMap(
            cracs,
            crac -> {
                OffsetDateTime timestamp = crac.getTimestamp().orElseThrow();
                return new NetworkActionsResultImpl(
                    Map.of(
                        crac.getPreventiveState(),
                        raoResults.getData(timestamp).orElseThrow().getActivatedNetworkActionsDuringState(crac.getPreventiveState())
                    ));
            },
            parallelism
        );
    }

    private static GlobalLinearOptimizationResult optimizeLinearRemedialActions(final TimeCoupledRaoInput raoInput,
                                                                                final TemporalData<PrePerimeterResult> initialResults,
                                                                                final TemporalData<RangeActionSetpointResult> initialSetpoints,
                                                                                final TemporalData<PrePerimeterResult> postTopologicalActionsResults,
                                                                                final RaoParameters parameters,
                                                                                final TemporalData<NetworkActionsResult> preventiveTopologicalActions,
                                                                                final TemporalData<AppliedRemedialActions> curativeTopologicalActions,
                                                                                final TemporalData<Set<FlowCnec>> consideredCnecs,
                                                                                final ObjectiveFunction objectiveFunction,
                                                                                final int parallelism,
                                                                                final ReportNode reportNode,
                                                                                final RaoInterrupter raoInterrupter) {

        // -- Build IteratingLinearOptimizertimeCoupledInput
        TemporalData<OptimizationPerimeter> optimizationPerimeterPerTimestamp = computeOptimizationPerimetersPerTimestamp(raoInput.getRaoInputs().map(RaoInput::getCrac), consideredCnecs, parallelism);
        // no objective function defined in individual IteratingLinearOptimizerInputs as it is global

        TemporalData<IteratingLinearOptimizerInput> linearOptimizerInputs = MarmotUtils.smartMap(
            raoInput.getRaoInputs(),
            individualRaoInput -> {
                OffsetDateTime timestamp = MarmotUtils.getTimestamp(individualRaoInput);
                IteratingLinearOptimizerInput iteratingLinearOptimizerInput = IteratingLinearOptimizerInput.create()
                    .withNetwork(new LazyNetwork(individualRaoInput.getNetwork()))
                    .withOptimizationPerimeter(optimizationPerimeterPerTimestamp.getData(timestamp).orElseThrow()
                        .copyWithFilteredAvailableHvdcRangeAction(individualRaoInput.getNetwork()))
                    .withInitialFlowResult(initialResults.getData(timestamp).orElseThrow())
                    .withPrePerimeterFlowResult(initialResults.getData(timestamp).orElseThrow())
                    .withPreOptimizationFlowResult(postTopologicalActionsResults.getData(timestamp).orElseThrow())
                    .withPrePerimeterSetpoints(initialSetpoints.getData(timestamp).orElseThrow())
                    .withPreOptimizationSensitivityResult(postTopologicalActionsResults.getData(timestamp).orElseThrow())
                    .withPreOptimizationAppliedRemedialActions(curativeTopologicalActions.getData(timestamp).orElseThrow())
                    .withToolProvider(ToolProvider.buildFromRaoInputAndParameters(raoInput.getRaoInputs().getData(timestamp).orElseThrow(), parameters))
                    .withOutageInstant(individualRaoInput.getCrac().getOutageInstant())
                    .withAppliedNetworkActionsInPrimaryState(preventiveTopologicalActions.getData(timestamp).orElseThrow())
                    .build();
                MarmotUtils.releaseNetworkWithoutOverwrite(individualRaoInput.getNetwork());
                MarmotUtils.releaseNetworkWithoutOverwrite(iteratingLinearOptimizerInput.network());
                return iteratingLinearOptimizerInput;
            },
            parallelism
        );

        TimeCoupledIteratingLinearOptimizerInput timeCoupledLinearOptimizerInput = new TimeCoupledIteratingLinearOptimizerInput(
            linearOptimizerInputs, objectiveFunction, raoInput.getTimeCoupledConstraints(), false);

        // TODO : a priori ce release all ne devrait pas être utile MAIS il semblerait qu'il y ait des réseaux pas fermés en arrivant ici,
        // à investiguer
        MarmotUtils.releaseAllWithoutOverwrite(raoInput.getRaoInputs().map(RaoInput::getNetwork));
        MarmotUtils.releaseAllWithoutOverwrite(timeCoupledLinearOptimizerInput.iteratingLinearOptimizerInputs().map(IteratingLinearOptimizerInput::network));

        // Build parameters
        // Unoptimized cnec parameters ignored because only PRAs
        // TODO: define static method to define Ra Limitation Parameters from crac and topos (mutualize with search tree) : SearchTreeParameters::decreaseRemedialActionsUsageLimits
        IteratingLinearOptimizerParameters.LinearOptimizerParametersBuilder linearOptimizerParametersBuilder = IteratingLinearOptimizerParameters.create()
            .withObjectiveFunction(parameters.getObjectiveFunctionParameters().getType())
            .withFlowUnit(getFlowUnit(parameters))
            .withRangeActionParameters(parameters.getRangeActionsOptimizationParameters())
            .withRangeActionParametersExtension(parameters.getExtension(OpenRaoSearchTreeParameters.class).getRangeActionsOptimizationParameters())
            .withMaxNumberOfIterations(parameters.getExtension(OpenRaoSearchTreeParameters.class).getRangeActionsOptimizationParameters().getMaxMipIterations())
            .withRaRangeShrinking(ENABLED.equals(parameters.getExtension(OpenRaoSearchTreeParameters.class).getRangeActionsOptimizationParameters().getRaRangeShrinking())
                || ENABLED_IN_FIRST_PRAO_AND_CRAO.equals(parameters.getExtension(OpenRaoSearchTreeParameters.class).getRangeActionsOptimizationParameters().getRaRangeShrinking()))
            .withSolverParameters(parameters.getExtension(OpenRaoSearchTreeParameters.class).getRangeActionsOptimizationParameters().getLinearOptimizationSolver())
            .withMaxMinRelativeMarginParameters(parameters.getExtension(SearchTreeRaoRelativeMarginsParameters.class))
            .withRaLimitationParameters(new RangeActionLimitationParameters())
            .withMinMarginParameters(parameters.getExtension(OpenRaoSearchTreeParameters.class).getMinMarginsParameters().orElse(new SearchTreeRaoCostlyMinMarginParameters()));
        parameters.getMnecParameters().ifPresent(linearOptimizerParametersBuilder::withMnecParameters);
        parameters.getExtension(OpenRaoSearchTreeParameters.class).getMnecParameters().ifPresent(linearOptimizerParametersBuilder::withMnecParametersExtension);
        parameters.getLoopFlowParameters().ifPresent(linearOptimizerParametersBuilder::withLoopFlowParameters);
        parameters.getExtension(OpenRaoSearchTreeParameters.class).getLoopFlowParameters().ifPresent(linearOptimizerParametersBuilder::withLoopFlowParametersExtension);
        IteratingLinearOptimizerParameters linearOptimizerParameters = linearOptimizerParametersBuilder.build();

        return TimeCoupledIteratingLinearOptimizer.optimize(timeCoupledLinearOptimizerInput, linearOptimizerParameters, parallelism, reportNode, raoInterrupter);
    }

    private static TemporalData<OptimizationPerimeter> computeOptimizationPerimetersPerTimestamp(TemporalData<Crac> cracs, TemporalData<Set<FlowCnec>> consideredCnecs, int parallelism) {
        return MarmotUtils.smartMap(
            cracs,
            crac -> {
                OffsetDateTime timestamp = crac.getTimestamp().orElseThrow();
                Map<State, Set<RangeAction<?>>> availableRangeActions = new HashMap<>();
                State preventiveState = crac.getPreventiveState();
                // set of range actions optimized by the mip
                // only consider preventive or curative states and their related range actions if the state contains CNECs that are considered
                // this way we avoid creating range actions variables for range actions that are do not have any impact on any CNEC.
                Set<State> statesWithCnecs = new HashSet<>();
                consideredCnecs.getData(timestamp).orElseThrow().stream().forEach(cnec -> statesWithCnecs.add(cnec.getState()));
                statesWithCnecs.stream()
                    .filter(state -> state.isPreventive() || state.getInstant().isCurative())
                    .forEach(state -> MarmotUtils.addRangeActionsPerState(availableRangeActions, crac, state));
                return new GlobalOptimizationPerimeter(
                    preventiveState,
                    consideredCnecs.getData(timestamp).orElseThrow(),
                    new HashSet<>(), // no loopflows for now
                    new HashSet<>(), // don't re-optimize topological actions in Marmot
                    availableRangeActions
                );
            },
            parallelism
        );
    }

    private static RaoResult mergeTopologicalAndLinearOptimizationResults(final TemporalData<Crac> cracs,
                                                                          final TemporalData<PrePerimeterResult> initialResults,
                                                                          final ObjectiveFunctionResult initialLinearOptimizationResult,
                                                                          final GlobalLinearOptimizationResult globalLinearOptimizationResult,
                                                                          final TemporalData<Set<NetworkAction>> preventiveNetworkActions,
                                                                          final TemporalData<AppliedRemedialActions> curativeTopologicalActions,
                                                                          final TemporalData<Set<FlowCnec>> consideredCnecs,
                                                                          final Set<String> postTopoOverloadedCnecs,
                                                                          final RaoParameters raoParameters,
                                                                          final ReportNode reportNode) {
        RaoResultImpl.RaoResultImplBuilder raoResultBuilder = RaoResultImpl.builder(cracs);
        TimeCoupledCostResult.TimeCoupledCostResultBuilder costResultBuilder = TimeCoupledCostResult.builder();
        MarmotUtils.fillRaoResult(
            cracs,
            raoResultBuilder,
            costResultBuilder,
            initialResults,
            globalLinearOptimizationResult,
            preventiveNetworkActions,
            curativeTopologicalActions,
            raoParameters,
            reportNode
        );

        RaoResult raoResult = raoResultBuilder.build();

        // add extensions
        List<Instant> instants = cracs.getDataPerTimestamp().values().iterator().next().getSortedInstants();
        raoResult.addExtension(PreTimeCouplingOverloadedCnecs.class, new PreTimeCouplingOverloadedCnecs(postTopoOverloadedCnecs));
        raoResult.addExtension(
            CostResult.class,
            createCastorCostResultExtension(initialLinearOptimizationResult, globalLinearOptimizationResult, instants)
        );
        raoResult.addExtension(
            com.powsybl.openrao.data.raoresult.api.extension.FlowResult.class,
            createFlowResultExtension(initialResults, globalLinearOptimizationResult, cracs, RaoUtil.getFlowUnit(raoParameters))
        );
        raoResult.addExtension(Metadata.class, getMetadataExtension(cracs, globalLinearOptimizationResult));
        raoResult.addExtension(TimeCoupledCostResult.class, costResultBuilder.build());
        Set<String> allCriticalCnecs = new HashSet<>();
        consideredCnecs.getDataPerTimestamp()
            .values()
            .forEach(criticalCnecs -> allCriticalCnecs.addAll(criticalCnecs.stream().map(FlowCnec::getId).toList()));
        CriticalCnecsResult criticalCnecsResult = new CriticalCnecsResult();
        criticalCnecsResult.setCriticalCnecIds(allCriticalCnecs);
        raoResult.addExtension(CriticalCnecsResult.class, criticalCnecsResult);
        return raoResult;
    }

    private static CostResult createCastorCostResultExtension(ObjectiveFunctionResult initialOptimizationResult,
                                                              ObjectiveFunctionResult finalLinearOptimizationResult,
                                                              List<Instant> instants) {
        CostResult.CostResultBuilder costResultBuilder = CostResult.builder();
        addCostsForInstant(costResultBuilder, initialOptimizationResult, null);
        instants.stream()
            .filter(instant -> !instant.isOutage())
            .forEach(instant -> addCostsForInstant(costResultBuilder, finalLinearOptimizationResult, instant));
        return costResultBuilder.build();
    }

    private static void addCostsForInstant(CostResult.CostResultBuilder costResultBuilder,
                                           ObjectiveFunctionResult objectiveFunctionResult,
                                           Instant optimizedInstant) {
        costResultBuilder.addFunctionalCostResult(optimizedInstant, objectiveFunctionResult.getFunctionalCost());
        objectiveFunctionResult.getVirtualCostNames()
            .forEach(virtualCostName -> costResultBuilder.addVirtualCostResult(
                optimizedInstant,
                virtualCostName,
                objectiveFunctionResult.getVirtualCost(virtualCostName))
            );
    }

    private static com.powsybl.openrao.data.raoresult.api.extension.FlowResult createFlowResultExtension(TemporalData<PrePerimeterResult> initialResults,
                                                                                                         FlowResult finalFlowResult,
                                                                                                         TemporalData<Crac> cracs,
                                                                                                         Unit flowUnit) {
        // operators not sharing CRAs currently not supported in MARMOT
        com.powsybl.openrao.data.raoresult.api.extension.FlowResult.FlowResultBuilder flowResultBuilder = com.powsybl.openrao.data.raoresult.api.extension.FlowResult.builder();
        cracs.getDataPerTimestamp().values().forEach(
            crac -> crac.getFlowCnecs().forEach(
                flowCnec -> {
                    // commercial flows and PTDF zonal sums are rejected by validateUnsupportedFeatures (loop-flow CNECs not supported yet)
                    PrePerimeterResult prePerimeterResult = initialResults.getData(crac.getTimestamp().orElseThrow()).orElseThrow();
                    flowResultBuilder.addFlowMeasurement(prePerimeterResult.getFlow(flowCnec, TwoSides.ONE, flowUnit), null, flowCnec, TwoSides.ONE, flowUnit)
                        .addFlowMeasurement(prePerimeterResult.getFlow(flowCnec, TwoSides.TWO, flowUnit), null, flowCnec, TwoSides.TWO, flowUnit)
                        .addFlowMeasurement(finalFlowResult.getFlow(flowCnec, TwoSides.ONE, flowUnit), crac.getPreventiveInstant(), flowCnec, TwoSides.ONE, flowUnit)
                        .addFlowMeasurement(finalFlowResult.getFlow(flowCnec, TwoSides.TWO, flowUnit), crac.getPreventiveInstant(), flowCnec, TwoSides.TWO, flowUnit);
                    // TODO: handle multi-curative in MARMOT (the following only works with one curative instant)
                    if (flowCnec.getState().getInstant().isCurative()) {
                        flowResultBuilder.addFlowMeasurement(finalFlowResult.getFlow(flowCnec, TwoSides.ONE, flowUnit), crac.getLastInstant(), flowCnec, TwoSides.ONE, flowUnit)
                            .addFlowMeasurement(finalFlowResult.getFlow(flowCnec, TwoSides.TWO, flowUnit), crac.getLastInstant(), flowCnec, TwoSides.TWO, flowUnit);
                    }
                }
            )
        );
        return flowResultBuilder.build();
    }

    /**
     * Fails fast when the RAO parameters enable features that MARMOT does not support yet.
     * Loop-flow constraints rely on commercial flows and PTDF zonal sums, which the MARMOT
     * flow result extension does not provide.
     * See the "Limitations" section of the MARMOT documentation (readthedocs).
     */
    private static void validateUnsupportedFeatures(RaoParameters parameters) {
        if (parameters.getLoopFlowParameters().isPresent()) {
            throw new OpenRaoException(
                "MARMOT does not support loop-flow constraints, which rely on commercial flows and PTDF zonal sums. "
                    + "Use CASTOR or FastRAO instead.");
        }
    }

    private static Metadata getMetadataExtension(TemporalData<Crac> cracs, FlowResult globalFlowResult) {
        Metadata.MetadataBuilder metadataBuilder = Metadata.builder();
        metadataBuilder.withExecutionDetails("RAO went through independent topological optimizations and global time-coupled linear optimization.");
        for (OffsetDateTime timestamp : cracs.getTimestamps()) {
            for (State state : cracs.getData(timestamp).orElseThrow().getStates()) {
                ComputationStatus computationStatus = globalFlowResult.getComputationStatus(state);
                if (computationStatus != ComputationStatus.DEFAULT) {
                    metadataBuilder.addComputationStatus(state, computationStatus);
                }
            }
        }
        return metadataBuilder.build();
    }

    private static ObjectiveFunction buildGlobalObjectiveFunction(TemporalData<Crac> cracs, FlowResult globalInitialFlowResult, RaoParameters raoParameters) {
        Set<FlowCnec> allFlowCnecs = new HashSet<>();
        cracs.map(Crac::getFlowCnecs).getDataPerTimestamp().values().forEach(allFlowCnecs::addAll);
        Set<State> allOptimizedStates = new HashSet<>();
        cracs.map(Crac::getStates).getDataPerTimestamp().values().forEach(allOptimizedStates::addAll);
        return ObjectiveFunction.build(allFlowCnecs,
            new HashSet<>(), // no loop flows for now
            globalInitialFlowResult,
            globalInitialFlowResult, // always building from preventive so prePerimeter = initial
            Collections.emptySet(),
            raoParameters,
            allOptimizedStates);
    }

    private static ObjectiveFunction buildFilteredObjectiveFunction(TemporalData<Crac> cracs,
                                                                    FlowResult globalInitialFlowResult,
                                                                    RaoParameters raoParameters,
                                                                    TemporalData<Set<FlowCnec>> consideredCnecs) {
        Set<FlowCnec> flatConsideredCnecs = new HashSet<>();
        consideredCnecs.getDataPerTimestamp().values().forEach(flatConsideredCnecs::addAll);

        Set<State> allOptimizedStates = new HashSet<>();
        cracs.map(Crac::getStates).getDataPerTimestamp().values().forEach(allOptimizedStates::addAll);

        return ObjectiveFunction.build(
            flatConsideredCnecs,
            new HashSet<>(), // no loop flows for now
            globalInitialFlowResult,
            globalInitialFlowResult, // always building from preventive so prePerimeter = initial
            Collections.emptySet(),
            raoParameters,
            allOptimizedStates
        );
    }

    CompletableFuture<RaoResult> run(final TimeCoupledRaoInput timeCoupledRaoInput,
                                     final RaoParameters raoParameters,
                                     final ReportNode reportNode,
                                     final RaoStopCondition raoStopCondition) {
        if (!raoParameters.hasExtension(MarmotParameters.class)) {
            MarmotReports.reportMissingMarmotParametersExtension(reportNode);
            raoParameters.addExtension(MarmotParameters.class, new MarmotParameters());
        }

        if (raoParameters.getNotOptimizedCnecsParameters().getDoNotOptimizeCurativeCnecsForTsosWithoutCras()) {
            MarmotReports.reportDoNotOptimizeCurativeCnecsForTsosWithoutCras(reportNode);
        }

        final MarmotParameters marmotParameters = raoParameters.getExtension(MarmotParameters.class);

        RaoInterrupter raoInterrupter = new RaoInterrupter(() -> raoStopCondition.getInterruptionKind() == RaoInterruptionKind.AS_SOON_AS_POSSIBLE);

        TemporalData<Crac> cracs = timeCoupledRaoInput.getRaoInputs().map(RaoInput::getCrac);
        TemporalData<Network> networks = timeCoupledRaoInput.getRaoInputs().map(RaoInput::getNetwork);
        TemporalData<RaoInput> initialInputs = timeCoupledRaoInput.getRaoInputs();

        MarmotVariantManager variantsManager = new MarmotVariantManager(networks);

        // Reject inputs enabling features that are not supported yet, before running any computation
        validateUnsupportedFeatures(raoParameters);

        // RaoParametes are stored in a TemporalData. They're the same for every timestamp, but this prevents concurrent access when multi-threading is activated
        TemporalData<RaoParameters> raoParametersDuplicates = new TemporalDataImpl<>();
        timeCoupledRaoInput.getTimestampsToRun().forEach(timestamp -> raoParametersDuplicates.put(timestamp, raoParameters.copy()));

        // Configure parallelism for multi-threading computation
        int parallelism = Math.min(marmotParameters.getNumberOfThreads(), timeCoupledRaoInput.getTimestampsToRun().size());
        if (parallelism > 1) {
            MarmotReports.reportMarmotOptimizerSetToWorkOnNThreads(reportNode, parallelism);
        }

        RaoResult intermediateRaoResult = RaoResultImpl.builder(cracs).build();
        String earlyStoppingStep = "RAO was interrupted before any result could be produced.";
        TerminationReason terminationReason = TerminationReason.INTERRUPTED_WITHOUT_RESULTS;

        try {
            // 1. Compute the initial results for each timestamp as a baseline
            final ReportNode initialSensiReportNode = MarmotReports.reportMarmotRunningInitialSensiAnalyses(reportNode);
            // WARNING: initial results do not contain range actions set-points nor sensitivity results
            //  -> faster sensitivity computations
            //  -> initial set-points of MIP are computed after the independent RAOs of step 3
            TemporalData<PrePerimeterResult> initialResults = runAllInitialSensitivityAnalyses(initialInputs, raoParametersDuplicates, parallelism, initialSensiReportNode, raoInterrupter);
            MarmotReports.reportMarmotRunningInitialSensiAnalysesEnd();

            // 2. Evaluate the initial value of the global objective function
            final ReportNode globalObjFuncInitialValueEvalReportNode = MarmotReports.reportMarmotEvaluatingInitialValueOfGlobalObjFunction(reportNode);
            ObjectiveFunction fullObjectiveFunction = buildGlobalObjectiveFunction(cracs, new GlobalFlowResult(initialResults), raoParameters);
            LinearOptimizationResult initialObjectiveFunctionResult = getInitialObjectiveFunctionResult(initialResults, fullObjectiveFunction, globalObjFuncInitialValueEvalReportNode);
            MarmotReports.reportMarmotEvaluatingInitialValueOfGlobalObjFunctionEnd();

            // 3. Run independent RAOs to compute and apply the optimal preventive remedial actions
            final ReportNode topologicalOptimizationReportNode = MarmotReports.reportMarmotTopologicalOptimization(reportNode);
            TemporalData<Set<FlowCnec>> consideredCnecs = new TemporalDataImpl<>(); // used for FastRAO
            final TemporalData<RaoResult> topologicalOptimizationResults = timeCoupledRaoInput.getPreComputedRaoResults() == null
                ? runTopologicalOptimization(initialInputs, consideredCnecs, raoParametersDuplicates, parallelism, topologicalOptimizationReportNode, raoStopCondition)
                : applyPreventiveToposFromRaoResults(initialInputs, timeCoupledRaoInput.getPreComputedRaoResults(), consideredCnecs, parallelism, topologicalOptimizationReportNode);
            MarmotReports.reportMarmotTopologicalOptimizationEnd();
            variantsManager.savePostTopoVariant();

            // TODO : Add time-coupled constraint check if none violated then return
            // boolean noTimeCoupledConstraints = timeCoupledRaoInput.getTimeCoupledConstraints().getGeneratorConstraints().isEmpty();

            // 4. Retrieve post-topological optimization results
            TemporalData<NetworkActionsResult> preventiveTopologicalActions = getPreventiveTopologicalActions(cracs, topologicalOptimizationResults, parallelism);
            // Get the curative actions applied in the individual results to be able to apply them during sensitivity computations
            TemporalData<AppliedRemedialActions> curativeTopologicalActions = MarmotUtils.getAppliedRemedialActionsInCurative(cracs, topologicalOptimizationResults);
            TemporalData<RangeActionSetpointResult> initialSetpointResults = getInitialSetpointResults(cracs, parallelism);
            Set<String> postTopoOverloadedCnecs = new HashSet<>();
            cracs.getTimestamps().forEach(timestamp -> {
                Crac crac = cracs.getData(timestamp).orElseThrow();
                RaoResult raoResult = topologicalOptimizationResults.getData(timestamp).orElseThrow();
                com.powsybl.openrao.data.raoresult.api.extension.FlowResult flowResult = raoResult.getExtension(com.powsybl.openrao.data.raoresult.api.extension.FlowResult.class);
                if (flowResult != null) {
                    crac.getFlowCnecs().stream().filter(flowCnec -> flowResult.getMargin(crac.getLastInstant(), flowCnec, RaoUtil.getFlowUnit(raoParameters)) < 0)
                        .map(Identifiable::getId).forEach(postTopoOverloadedCnecs::add);
                }
            });
            topologicalOptimizationResults.clear(); // delete RAO results

            // Update initialResults to add RangeActionSetpointResult -> make sure that the initial setpoint field appear
            // for all range actions in the final raoResult
            initialResults = new TemporalDataImpl<>(
                initialResults.getDataPerTimestamp().entrySet().stream()
                    .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        entry -> new PrePerimeterSensitivityResultImpl(
                            entry.getValue().getFlowResult(),
                            entry.getValue().getSensitivityResult(),
                            initialSetpointResults.getData(entry.getKey()).orElseThrow(),
                            entry.getValue().getObjectiveFunctionResult()
                        )
                    ))
            );

            // TODO: check time-coupled constraints. If one of the following requirements is met, exit:
            //  - no time-coupled constraints provided
            //  - all time-coupled constraints respected by the individual RAO results (this covers the case when the post-topological optimization cost is 0)
            //  if (noTimeCoupledConstraints) {
            //       MarmotReports.reportMarmotNoTimeCoupledConstraintProvided(reportNode);
            //       <!-- Log limiting elements and costs -->
            //       return CompletableFuture.completedFuture(new TimeCoupledRaoResultImpl(initialObjectiveFunctionResult, postTopologicalOptimizationResult, topologicalOptimizationResults));
            //  } else if (areTimeCoupledConstraintsRespected(timeCoupledRaoInput, topologicalOptimizationResults)) {
            //       TECHNICAL_LOGS.info("[MARMOT] All time-coupled constraint are respected; no need to re-optimize range actions");
            //       <!-- Log limiting elements and costs -->
            //       return CompletableFuture.completedFuture(new TimeCoupledRaoResultImpl(initialObjectiveFunctionResult, postTopologicalOptimizationResult, topologicalOptimizationResults));
            //  }
            //  TECHNICAL_LOGS.info("[MARMOT] Some time-coupled constraint are not respected; range actions will be re-optimized");

            // 5. Create and iteratively solve MIP to find optimal range actions' set-points

            final ReportNode globalRangeActionsOptimizationReportNode = MarmotReports.reportMarmotGlobalRangeActionsOptimization(reportNode);

            TemporalData<PrePerimeterResult> sensiResults;
            GlobalLinearOptimizationResult linearOptimizationResults;
            GlobalLinearOptimizationResult fullResults;
            FlowResult initialFlowResult = new GlobalFlowResult(initialResults);
            int counter = 1;
            do {
                variantsManager.cloneAndSwapToPostTopoVariant();
                // Run post topo sensitivity analysis on all timestamps ON CONSIDERED CNECS ONLY (which is why we do it every loop)
                final ReportNode systematicTimeCoupledSensiAnalysisReportNode = MarmotReports.reportMarmotSystematicTimeCoupledSensitivityAnalysis(globalRangeActionsOptimizationReportNode);
                TemporalData<PrePerimeterResult> postTopoResults = runAllSensitivityAnalysesBasedOnInitialResult(
                    initialInputs,
                    curativeTopologicalActions,
                    initialResults,
                    raoParametersDuplicates,
                    consideredCnecs,
                    parallelism,
                    systematicTimeCoupledSensiAnalysisReportNode,
                    raoInterrupter
                );
                MarmotReports.reportMarmotSystematicTimeCoupledSensitivityAnalysisEnd();

                // Build objective function with ONLY THE CONSIDERED CNECS
                ObjectiveFunction filteredObjectiveFunction = buildFilteredObjectiveFunction(
                    cracs,
                    initialFlowResult,
                    raoParameters,
                    consideredCnecs
                );

                // Create and iteratively solve MIP to find optimal range actions' set-points FOR THE CONSIDERED CNECS
                final ReportNode globalRaOptimForIterationReportNode = MarmotReports.reportMarmotGlobalRangeActionsOptimizationForIteration(globalRangeActionsOptimizationReportNode, counter);
                linearOptimizationResults = optimizeLinearRemedialActions(
                    new TimeCoupledRaoInput(initialInputs, timeCoupledRaoInput.getTimestampsToRun(), timeCoupledRaoInput.getTimeCoupledConstraints()),
                    initialResults,
                    initialSetpointResults,
                    postTopoResults,
                    raoParameters,
                    preventiveTopologicalActions,
                    curativeTopologicalActions,
                    consideredCnecs,
                    filteredObjectiveFunction,
                    parallelism,
                    globalRaOptimForIterationReportNode,
                    raoInterrupter
                );
                MarmotUtils.releaseAllWithoutOverwrite(initialInputs.map(RaoInput::getNetwork));
                MarmotReports.reportMarmotGlobalRangeActionsOptimizationForIterationEnd(counter);

                // Compute the flows on ALL the cnecs to check if the worst cnecs have changed and were considered in the MIP or not
                sensiResults = applyActionsAndRunFullSensitivityAnalysis(
                    initialInputs,
                    curativeTopologicalActions,
                    linearOptimizationResults,
                    initialResults,
                    raoParametersDuplicates,
                    parallelism,
                    reportNode,
                    raoInterrupter
                );
                // Create a global result with the flows on ALL cnecs and the actions applied during MIP
                // TODO: does this contain curative setpoints?
                TemporalData<RangeActionActivationResult> rangeActionActivationResultTemporalData = linearOptimizationResults.getRangeActionActivationResultTemporalData();
                fullResults = new GlobalLinearOptimizationResult(
                    sensiResults,
                    sensiResults.map(PrePerimeterResult::getSensitivityResult),
                    rangeActionActivationResultTemporalData,
                    preventiveTopologicalActions,
                    fullObjectiveFunction,
                    linearOptimizationResults.getStatus(),
                    globalRangeActionsOptimizationReportNode
                );
                MarmotReports.reportMarmotNextIterationOfMip(globalRangeActionsOptimizationReportNode, fullResults, raoParameters, 10);

                intermediateRaoResult = generatePostMipIterationRaoResult(cracs, topologicalOptimizationResults, preventiveTopologicalActions, curativeTopologicalActions, fullResults);
                earlyStoppingStep = "RAO was interrupted after global MIP iteration n°" + counter + ".";
                terminationReason = TerminationReason.INTERRUPTED_WITH_RESULTS;
                counter++;

                // results have been produced => RAO can be hard stopped from now on
                raoInterrupter = new RaoInterrupter(() -> raoStopCondition.getInterruptionKind() != RaoInterruptionKind.DO_NOT_STOP);
            } while (
                shouldContinueAndAddCnecs(sensiResults, consideredCnecs, getFlowUnit(raoParameters), marmotParameters, globalRangeActionsOptimizationReportNode)
                    && counter < marmotParameters.getMaxMipIterations()); // Stop if the worst element of each TS has been considered during MIP
            MarmotReports.reportMarmotGlobalRangeActionsOptimizationEnd();

            // 7. Merge topological and linear result
            if (fullResults.getStatus() == LinearProblemStatus.INFEASIBLE) {
                MarmotReports.reportMarmotInfeasibleGlobalMip(reportNode);
                MarmotReports.reportMarmotUnoptimizedRaoResult(reportNode, initialObjectiveFunctionResult, raoParameters, 10);
                RaoResult timeCoupledRaoResult = mergeTopologicalAndLinearOptimizationResults(
                    cracs,
                    initialResults,
                    initialObjectiveFunctionResult,
                    fullResults,
                    initialInputs.map(r -> Set.of()),
                    initialInputs.map(r -> new AppliedRemedialActions()),
                    initialInputs.map(r -> Set.of()),
                    postTopoOverloadedCnecs,
                    raoParameters,
                    reportNode
                );
                variantsManager.reset();
                MarmotUtils.closeAll(networks);
                return CompletableFuture.completedFuture(timeCoupledRaoResult);
            }

            final ReportNode mergingTopoAndLinearRaReportNode = MarmotReports.reportMarmotMergingTopoAndLinearRemedialActionResults(reportNode);
            RaoResult timeCoupledRaoResult = mergeTopologicalAndLinearOptimizationResults(
                cracs,
                initialResults,
                initialObjectiveFunctionResult,
                fullResults,
                preventiveTopologicalActions.map(NetworkActionsResult::getActivatedNetworkActions),
                curativeTopologicalActions,
                consideredCnecs,
                postTopoOverloadedCnecs,
                raoParameters,
                mergingTopoAndLinearRaReportNode
            );

            // 8. Log initial and final results
            MarmotReports.reportMarmotInitialResults(reportNode, initialObjectiveFunctionResult, raoParameters, 10);
            MarmotReports.reportMarmotResultAfterGlobalLinearOptimization(reportNode, fullResults, raoParameters, 10);

            variantsManager.reset();
            MarmotUtils.closeAll(networks);
            return CompletableFuture.completedFuture(timeCoupledRaoResult);
        } catch (RaoInterruptedException interruptedException) {
            Metadata metadata = Metadata.builder()
                .withTerminationReason(terminationReason)
                .withExecutionDetails(earlyStoppingStep)
                .build();
            intermediateRaoResult.addExtension(Metadata.class, metadata);
            variantsManager.reset();
            MarmotUtils.closeAll(networks);
            throw new RaoInterruptedException(intermediateRaoResult);
        }
    }

    private static @NonNull RaoResult generatePostMipIterationRaoResult(TemporalData<Crac> cracs,
                                                                        TemporalData<RaoResult> topologicalOptimizationResults,
                                                                        TemporalData<NetworkActionsResult> preventiveTopologicalActions,
                                                                        TemporalData<AppliedRemedialActions> curativeTopologicalActions,
                                                                        GlobalLinearOptimizationResult fullResults) {
        RaoResultImpl.RaoResultImplBuilder postMipRaoResultBuilder = RaoResultImpl.builder(cracs);
        for (OffsetDateTime timestamp : topologicalOptimizationResults.getTimestamps()) {
            Crac crac = cracs.getData(timestamp).orElseThrow();
            NetworkActionsResult topologicalPras = preventiveTopologicalActions.getData(timestamp).orElseThrow();
            AppliedRemedialActions topologicalCras = curativeTopologicalActions.getData(timestamp).orElseThrow();
            for (State state : crac.getStates()) {
                if (state.isPreventive()) {
                    topologicalPras.getActivatedNetworkActions()
                        .forEach(networkAction -> postMipRaoResultBuilder.addNetworkActionActivation(networkAction, state));
                } else {
                    topologicalCras.getAppliedNetworkActions(state)
                        .forEach(networkAction -> postMipRaoResultBuilder.addNetworkActionActivation(networkAction, state));
                }
                for (RangeAction<?> rangeAction : fullResults.getActivatedRangeActions(state)) {
                    postMipRaoResultBuilder.addRangeActionActivation(rangeAction, state, fullResults.getOptimizedSetpoint(rangeAction, state));
                }
            }
        }
        return postMipRaoResultBuilder.build();
    }

    private TemporalData<RangeActionSetpointResult> getInitialSetpointResults(TemporalData<Crac> cracs, int parallelism) {
        return MarmotUtils.smartMap(
            cracs,
            crac -> {
                Map<RangeAction<?>, Double> setPointMap = new HashMap<>();
                crac.getRangeActions().forEach(rangeAction ->
                    setPointMap.put(rangeAction, MarmotUtils.getInitialSetPoint(rangeAction))
                );
                return new RangeActionSetpointResultImpl(setPointMap);
            },
            parallelism
        );
    }

    private boolean shouldContinueAndAddCnecs(final TemporalData<PrePerimeterResult> loadFlowResults,
                                              final TemporalData<Set<FlowCnec>> consideredCnecs,
                                              final Unit flowUnit,
                                              final MarmotParameters marmotParameters,
                                              final ReportNode reportNode) {
        final int cnecsToAddPerVirtualCostName = marmotParameters.getNumberOfCnecsToAddPerVirtualCostName();
        final double minRelativeImprovementOnMargin = marmotParameters.getMinRelativeImprovementOnMargin();
        final double marginWindowToConsider = marmotParameters.getMarginWindowToConsider();

        final AtomicBoolean shouldContinue = new AtomicBoolean(false);
        updateShouldContinue(loadFlowResults, consideredCnecs, minRelativeImprovementOnMargin, shouldContinue, flowUnit);

        if (shouldContinue.get()) {
            updateConsideredCnecs(loadFlowResults, consideredCnecs, marginWindowToConsider, cnecsToAddPerVirtualCostName, flowUnit, reportNode);
        }
        return shouldContinue.get();
    }

    private LinearOptimizationResult getInitialObjectiveFunctionResult(final TemporalData<PrePerimeterResult> prePerimeterResults,
                                                                       final ObjectiveFunction objectiveFunction,
                                                                       final ReportNode reportNode) {
        TemporalData<RangeActionActivationResult> rangeActionActivationResults = prePerimeterResults.map(RangeActionActivationResultImpl::new);
        TemporalData<NetworkActionsResult> networkActionsResults = new TemporalDataImpl<>();
        return new GlobalLinearOptimizationResult(
            prePerimeterResults.map(PrePerimeterResult::getFlowResult),
            prePerimeterResults.map(PrePerimeterResult::getSensitivityResult),
            rangeActionActivationResults,
            networkActionsResults,
            objectiveFunction,
            LinearProblemStatus.OPTIMAL,
            reportNode
        );
    }
}
