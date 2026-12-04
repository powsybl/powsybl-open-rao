/*
 * Copyright (c) 2020, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.algorithms;

import com.powsybl.commons.report.ReportNode;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.VariantManager;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.commons.PhysicalParameter;
import com.powsybl.openrao.commons.Unit;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.Identifiable;
import com.powsybl.openrao.data.crac.api.InstantKind;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.cnec.FlowCnec;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.api.parameters.CracCreationParameters;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.openrao.data.crac.io.json.JsonExport;
import com.powsybl.openrao.data.crac.io.json.JsonImport;
import com.powsybl.openrao.data.raoresult.api.ComputationStatus;
import com.powsybl.openrao.data.raoresult.api.OptimizationStepsExecuted;
import com.powsybl.openrao.data.raoresult.api.RaoResult;
import com.powsybl.openrao.data.raoresult.api.TerminationReason;
import com.powsybl.openrao.data.raoresult.api.extension.CostResult;
import com.powsybl.openrao.data.raoresult.api.extension.CriticalCnecsResult;
import com.powsybl.openrao.data.raoresult.api.extension.Metadata;
import com.powsybl.openrao.data.raoresult.impl.RaoResultImpl;
import com.powsybl.openrao.raoapi.RaoInput;
import com.powsybl.openrao.raoapi.RaoInterruptedException;
import com.powsybl.openrao.raoapi.RaoInterruptionKind;
import com.powsybl.openrao.raoapi.RaoStopCondition;
import com.powsybl.openrao.raoapi.parameters.RaoParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.FastRaoParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.OpenRaoSearchTreeParameters;
import com.powsybl.openrao.raoimpl.commons.FlowResultExtensionHelper;
import com.powsybl.openrao.raoimpl.commons.RaoUtil;
import com.powsybl.openrao.raoimpl.commons.ToolProvider;
import com.powsybl.openrao.raoimpl.commons.objectivefunctionevaluator.SensitivityFailureOvercostEvaluator;
import com.powsybl.openrao.raoimpl.networkpool.AbstractNetworkPool;
import com.powsybl.openrao.raoimpl.reports.CommonReports;
import com.powsybl.openrao.raoimpl.reports.FastRaoReports;
import com.powsybl.openrao.raoimpl.result.api.NetworkActionsResult;
import com.powsybl.openrao.raoimpl.result.api.ObjectiveFunctionResult;
import com.powsybl.openrao.raoimpl.result.api.PrePerimeterResult;
import com.powsybl.openrao.raoimpl.result.api.RangeActionSetpointResult;
import com.powsybl.openrao.raoimpl.result.api.RemedialActionActivationResult;
import com.powsybl.openrao.raoimpl.result.impl.NetworkActionsResultImpl;
import com.powsybl.openrao.raoimpl.result.impl.PostPerimeterResult;
import com.powsybl.openrao.raoimpl.result.impl.PrePerimeterSensitivityResultImpl;
import com.powsybl.openrao.raoimpl.result.impl.RangeActionActivationResultImpl;
import com.powsybl.openrao.raoimpl.result.impl.RangeActionSetpointResultImpl;
import com.powsybl.openrao.raoimpl.result.impl.RaoResultGenerator;
import com.powsybl.openrao.raoimpl.result.impl.RemedialActionActivationResultImpl;
import com.powsybl.openrao.sensitivityanalysis.AppliedRemedialActions;
import org.jgrapht.alg.util.Pair;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static com.powsybl.openrao.raoimpl.commons.RaoUtil.getFlowUnit;

/**
 * FastRAO engine using inner loops of light RAO computations only taking in account overloaded {@link FlowCnec}s,
 * run by the default {@link OpenRao} provider.
 *
 * @author Joris Mancini {@literal <joris.mancini at rte-france.com>}
 * @author Philippe Edwards {@literal <philippe.edwards at rte-france.com>}
 * @author Peter Mitri {@literal <peter.mitri at rte-france.com>}
 * @author Godelaine De-Montmorillon {@literal <godelaine.demontmorillon at rte-france.com>}
 * @author Baptiste Seguinot {@literal <baptiste.seguinot at rte-france.com>}
 */
class FastRao {
    private static final int NUMBER_LOGGED_ELEMENTS_DURING_RAO = 2;
    // Do not store any big object in this class as it is a static RaoProvider
    // Objects stored in memory will not be released at the end of the RAO run

    static RaoResult launchFastRaoOptimization(final RaoInput raoInput,
                                               final RaoParameters parameters,
                                               final Instant targetEndInstant,
                                               final Set<FlowCnec> consideredCnecs,
                                               final ReportNode reportNode,
                                               final RaoStopCondition raoStopCondition) {

        if (!parameters.hasExtension(FastRaoParameters.class)) {
            FastRaoReports.reportMissingFastRaoParametersExtension(reportNode);
            parameters.addExtension(FastRaoParameters.class, new FastRaoParameters());
        }

        if (raoInput.getCrac().getInstants(InstantKind.CURATIVE).size() > 1) {
            FastRaoReports.reportFastRaoDoesNotSupportMultiCurativeOptimization(reportNode);
            return RaoResultGenerator.failed(raoInput.getCrac(), "Fast Rao does not support multi-curative optimization");
        }

        RaoInterrupter raoInterrupter = new RaoInterrupter(() -> raoStopCondition.getInterruptionKind() == RaoInterruptionKind.AS_SOON_AS_POSSIBLE);

        RaoResultImpl raoResult = RaoResultImpl.builder(raoInput.getCrac()).build();
        String earlyStoppingStep = "RAO was interrupted before any result could be produced.";
        TerminationReason terminationReason = TerminationReason.INTERRUPTED_WITHOUT_RESULTS;

        try {
            // Retrieve input data
            Crac crac = raoInput.getCrac();
            Collection<String> initialNetworkVariants = new HashSet<>(raoInput.getNetwork().getVariantManager().getVariantIds());

            ToolProvider toolProvider = ToolProvider.buildFromRaoInputAndParameters(raoInput, parameters);

            PrePerimeterSensitivityAnalysis prePerimeterSensitivityAnalysis = new PrePerimeterSensitivityAnalysis(
                crac,
                crac.getFlowCnecs(),
                crac.getRangeActions().isEmpty() ? new HashSet<>() : Set.of(crac.getRangeActions().stream().findFirst().orElseThrow()),
                parameters,
                toolProvider,
                false,
                raoInterrupter
            );

            // Run initial sensi (for initial values, and to know which cnecs to put in the first rao)
            PrePerimeterResult initialResultWithoutUpdatedRangeActionSetpointResult = prePerimeterSensitivityAnalysis.runInitialSensitivityAnalysis(raoInput.getNetwork(), reportNode);
            RangeActionSetpointResult initialRangeActionSetpointResult = RangeActionSetpointResultImpl.buildWithSetpointsFromNetwork(raoInput.getNetwork(), crac.getRangeActions());
            PrePerimeterResult initialResult = new PrePerimeterSensitivityResultImpl(
                initialResultWithoutUpdatedRangeActionSetpointResult.getFlowResult(),
                initialResultWithoutUpdatedRangeActionSetpointResult.getSensitivityResult(),
                initialRangeActionSetpointResult,
                initialResultWithoutUpdatedRangeActionSetpointResult.getObjectiveFunctionResult()
            );

            if (crac.getFlowCnecs().isEmpty()) {
                return RaoResultGenerator.empty(raoInput.getCrac(), OptimizationStepsExecuted.FIRST_PREVENTIVE_ONLY, initialResult, parameters);
            }

            if (initialResult.getSensitivityStatus() == ComputationStatus.FAILURE) {
                CommonReports.reportInitialSensitivityAnalysisFailed(reportNode);
                String failureReason = "Initial sensitivity analysis failed";
                RaoResult failedRaoResult = RaoResultImpl.builder(raoInput.getCrac()).build();
                MetadataHelper.fillAndAddWithGlobalFailure(raoInput.getCrac(), failedRaoResult, failureReason);
                return failedRaoResult;
            }

            FastRaoReports.reportFastRaoInitialSensitivityAnalysisResults(reportNode,
                prePerimeterSensitivityAnalysis.getObjectiveFunction(),
                RemedialActionActivationResultImpl.empty(initialResult),
                initialResult,
                parameters,
                NUMBER_LOGGED_ELEMENTS_DURING_RAO);

            PrePerimeterResult stepResult = initialResult;
            FlowCnec worstCnec;
            AbstractNetworkPool networkPool = AbstractNetworkPool.create(raoInput.getNetwork(), raoInput.getNetworkVariantId(), 3, true);
            int counter = 1;

            do {
                final ReportNode iterationReportNode = FastRaoReports.reportFastRaoIteration(reportNode, counter);
                addWorstCnecs(consideredCnecs, parameters.getExtension(FastRaoParameters.class).getNumberOfCnecsToAdd(), stepResult);
                if (parameters.getExtension(FastRaoParameters.class).getAddUnsecureCnecs()) {
                    consideredCnecs.addAll(getUnsecureFunctionalCnecs(stepResult, getFlowUnit(parameters), parameters.getExtension(FastRaoParameters.class).getMarginLimit()));
                }
                consideredCnecs.addAll(getCostlyVirtualCnecs(stepResult));
                cleanVariants(raoInput.getNetwork(), initialNetworkVariants, raoInput.getNetworkVariantId());

                Pair<RaoResultImpl, PrePerimeterResult> filteredRaoResults = runFilteredRao(
                    raoInput,
                    parameters,
                    targetEndInstant,
                    consideredCnecs,
                    toolProvider,
                    initialResult,
                    initialRangeActionSetpointResult,
                    networkPool,
                    counter,
                    iterationReportNode,
                    raoStopCondition,
                    raoInterrupter
                );
                raoResult = filteredRaoResults.getFirst();
                stepResult = filteredRaoResults.getSecond();

                FastRaoReports.reportFastRaoIterationIntermediateResult(iterationReportNode, counter, stepResult, parameters, NUMBER_LOGGED_ELEMENTS_DURING_RAO);

                worstCnec = stepResult.getMostLimitingElements(1).getFirst();
                earlyStoppingStep = "RAO was interrupted after FastRAO iteration n°" + counter + ".";
                terminationReason = TerminationReason.INTERRUPTED_WITH_RESULTS;
                counter++;

                // results have been produced => RAO can be hard stopped from now on
                raoInterrupter = new RaoInterrupter(() -> raoStopCondition.getInterruptionKind() != RaoInterruptionKind.DO_NOT_STOP);

            } while (!(consideredCnecs.contains(worstCnec) && consideredCnecs.containsAll(getCostlyVirtualCnecs(stepResult))));

            networkPool.shutdownAndAwaitTermination(24, TimeUnit.HOURS);

            FastRaoReports.reportFastRaoFinalResult(reportNode, stepResult, parameters, NUMBER_LOGGED_ELEMENTS_DURING_RAO);

            CostResult costResult = raoResult.getExtension(CostResult.class);
            if (costResult != null) {
                CostResult retainedCostResult = retainInitialSensitivityFailureCost(costResult, initialResult, crac);
                if (retainedCostResult != costResult) {
                    raoResult.removeExtension(CostResult.class);
                    raoResult.addExtension(CostResult.class, retainedCostResult);
                }
            }
            raoResult.addExtension(
                CriticalCnecsResult.class,
                new CriticalCnecsResult(consideredCnecs.stream().map(FlowCnec::getId).collect(Collectors.toSet()))
            );
            return raoResult;
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RaoInterruptedException) {
                throw RaoUtil.handleRaoInterruptedException(raoResult, terminationReason, earlyStoppingStep);
            }
            throw new OpenRaoException("Error while running full FAST RAO loop", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new OpenRaoException("Error while running full FAST RAO loop", e);
        } catch (RaoInterruptedException interruptedException) {
            throw RaoUtil.handleRaoInterruptedException(raoResult, terminationReason, earlyStoppingStep);
        }
    }

    /**
     * Restores the full CRAC's initial failure cost and floors costs at every CRAC instant in the final result.
     * This is applied after optimization decisions because the failed contingency may have been excluded
     * from the filtered optimization.
     */
    static CostResult retainInitialSensitivityFailureCost(CostResult costResult, ObjectiveFunctionResult initialResult, Crac crac) {
        String costName = SensitivityFailureOvercostEvaluator.getEvaluatorName();
        double initialCost = initialResult.getVirtualCost(costName);
        if (Double.isNaN(initialCost) || initialCost <= 0) {
            return costResult;
        }
        CostResult.CostResultBuilder builder = CostResult.builder(costResult)
            .addVirtualCostResult(null, costName, initialCost);
        crac.getSortedInstants().forEach(instant -> {
            double cost = costResult.getVirtualCost(instant, costName);
            if (Double.isNaN(cost) || cost < initialCost) {
                builder.copyCostsForInstant(costResult, instant);
                builder.addVirtualCostResult(instant, costName, initialCost);
            }
        });
        return builder.build();
    }

    private static void addWorstCnecs(Set<FlowCnec> consideredCnecs, int numberOfCnecsToAdd, PrePerimeterResult ofResult) {
        List<FlowCnec> orderedCnecs = ofResult.getMostLimitingElements(Integer.MAX_VALUE);
        int counter = 0;
        for (FlowCnec cnec : orderedCnecs) {
            if (counter >= numberOfCnecsToAdd) {
                return;
            }
            if (consideredCnecs.add(cnec)) {
                counter++;
            }
        }
    }

    private static void cleanVariants(Network network, Collection<String> initialNetworkVariants, String initialNetworkVariantId) {
        VariantManager variantManager = network.getVariantManager();
        Set<String> variantsToRemove = new HashSet<>();
        variantManager.getVariantIds().stream()
            .filter(id -> !initialNetworkVariants.contains(id))
            .forEach(variantsToRemove::add);
        variantsToRemove.forEach(variantManager::removeVariant);
        network.getVariantManager().setWorkingVariant(initialNetworkVariantId);
    }

    private static Set<FlowCnec> getUnsecureFunctionalCnecs(PrePerimeterResult prePerimeterResult, Unit unit, Double marginLimit) {
        List<FlowCnec> orderedCnecs = prePerimeterResult.getMostLimitingElements(Integer.MAX_VALUE);
        Set<FlowCnec> flowCnecs = new HashSet<>();
        for (FlowCnec cnec : orderedCnecs) {
            if (prePerimeterResult.getMargin(cnec, unit) < marginLimit) {
                flowCnecs.add(cnec);
            }
        }
        return flowCnecs;
    }

    private static Set<FlowCnec> getCostlyVirtualCnecs(ObjectiveFunctionResult ofResult) {
        Set<FlowCnec> flowCnecs = new HashSet<>();
        ofResult.getVirtualCostNames().forEach(name -> flowCnecs.addAll(ofResult.getCostlyElements(name, Integer.MAX_VALUE)));
        return flowCnecs;
    }

    private static Pair<RaoResultImpl, PrePerimeterResult> runFilteredRao(final RaoInput raoInput,
                                                                          final RaoParameters parameters,
                                                                          final Instant targetEndInstant,
                                                                          final Set<FlowCnec> flowCnecsToKeep,
                                                                          final ToolProvider toolProvider,
                                                                          final PrePerimeterResult initialResult,
                                                                          final RangeActionSetpointResult initialRangeActionSetpointResult,
                                                                          final AbstractNetworkPool networkPool,
                                                                          final int counter,
                                                                          final ReportNode reportNode,
                                                                          final RaoStopCondition raoStopCondition,
                                                                          RaoInterrupter raoInterrupter) throws ExecutionException, InterruptedException {
        Crac crac = raoInput.getCrac();

        // Filter CRAC to only keep flowCnecsToKeep
        Crac filteredCrac = copyCrac(crac, raoInput.getNetwork());
        removeFlowCnecsFromCrac(filteredCrac, flowCnecsToKeep);

        final ReportNode filteredRaoReportNode = FastRaoReports.reportFastRaoIterationRunFilteredRao(reportNode, counter, flowCnecsToKeep.size(), crac.getFlowCnecs().size());

        RaoInput filteredRaoInput = createFilteredRaoInput(raoInput, filteredCrac);
        RaoResult raoResult;
        try {
            raoResult = new CastorFullOptimization(filteredRaoInput, parameters, targetEndInstant, filteredRaoReportNode, raoStopCondition).run().get();
        } catch (RaoInterruptedException raoInterruptedException) {
            raoResult = raoInterruptedException.getRaoResult().orElseThrow(() -> raoInterruptedException);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new OpenRaoException("Error while running filtered RAO", e);
        }

        List<String> preventiveNetworkActions = new ArrayList<>();
        if (!Objects.isNull(crac.getPreventiveState())) {
            preventiveNetworkActions = raoResult.getActivatedNetworkActionsDuringState(crac.getPreventiveState()).stream()
                .map(Identifiable::getId)
                .toList();
        }
        // Define combinations to improve performance
        if (preventiveNetworkActions.size() >= 2) {
            List<List<String>> predefinedCombinations = parameters.getExtension(OpenRaoSearchTreeParameters.class).getTopoOptimizationParameters().getPredefinedCombinations();
            if (!predefinedCombinations.contains(preventiveNetworkActions)) {
                predefinedCombinations.add(preventiveNetworkActions);
            }
            parameters.getExtension(OpenRaoSearchTreeParameters.class).getTopoOptimizationParameters().setPredefinedCombinations(predefinedCombinations);
        }

        FastRaoReports.reportFastRaoIterationRunFilteredRaoEnd(counter);

        String finalVariantId = raoInput.getNetwork().getVariantManager().getWorkingVariantId();
        raoInput.getNetwork().getVariantManager().setWorkingVariant(raoInput.getNetworkVariantId());

        final ReportNode fullSensiAnalysisReportNode = FastRaoReports.reportFastRaoIterationRunFullSensitivityAnalysis(reportNode, counter);

        // Compute sensitivity analyses after PRA, after ARA, after CRA to build RaoResult
        Network networkCopyPra = networkPool.getAvailableNetwork();
        Network networkCopyAra = networkPool.getAvailableNetwork();
        Network networkCopyCra = networkPool.getAvailableNetwork();
        Set<String> operatorsNotSharingCras = crac.findOperatorsNotSharingCras();

        // 1) Post PRA
        CompletableFuture<PostPerimeterResult> postPraSensi = runPostPerimeterAnalysis(
            networkCopyPra,
            crac,
            raoResult,
            initialResult,
            initialRangeActionSetpointResult,
            CompletableFuture.completedFuture(initialResult),
            operatorsNotSharingCras,
            parameters,
            toolProvider,
            InstantKind.PREVENTIVE,
            fullSensiAnalysisReportNode,
            raoInterrupter
        );

        // 2) Post ARA
        CompletableFuture<PostPerimeterResult> postAraSensi = runPostPerimeterAnalysis(
            networkCopyAra,
            crac,
            raoResult,
            initialResult,
            initialRangeActionSetpointResult,
            postPraSensi.thenApply(PostPerimeterResult::prePerimeterResultForAllFollowingStates),
            operatorsNotSharingCras,
            parameters,
            toolProvider,
            InstantKind.AUTO,
            fullSensiAnalysisReportNode,
            raoInterrupter
        );

        // 3) Post CRA
        CompletableFuture<PostPerimeterResult> postCraSensi = runPostPerimeterAnalysis(
            networkCopyCra,
            crac,
            raoResult,
            initialResult,
            initialRangeActionSetpointResult,
            postAraSensi.thenApply(PostPerimeterResult::prePerimeterResultForAllFollowingStates),
            operatorsNotSharingCras,
            parameters,
            toolProvider,
            InstantKind.CURATIVE,
            fullSensiAnalysisReportNode,
            raoInterrupter
        );

        // Wait for all futures to finish before releasing the network
        for (Future<?> future : List.of(postPraSensi, postAraSensi, postCraSensi)) {
            try {
                future.get(); // This blocks until the task is complete
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (ExecutionException e) {
                if (e.getCause() instanceof RaoInterruptedException raoInterruptedException) {
                    throw raoInterruptedException;
                }
                throw new OpenRaoException(e);
            }
        }

        // Now it's safe to release the network copy
        networkPool.releaseUsedNetwork(networkCopyPra);
        networkPool.releaseUsedNetwork(networkCopyAra);
        networkPool.releaseUsedNetwork(networkCopyCra);

        raoInput.getNetwork().getVariantManager().setWorkingVariant(finalVariantId);

        FastRaoReports.reportFastRaoIterationRunFullSensitivityAnalysisEnd(counter);

        RaoResultImpl.RaoResultImplBuilder fastRaoResultBuilder = RaoResultImpl.builder(crac)
            .withSecurityStatus(
                PhysicalParameter.FLOW,
                RaoUtil.computeSecurityStatus(
                    crac.getFlowCnecs(),
                    postCraSensi.get().prePerimeterResultForAllFollowingStates(),
                    RaoUtil.getFlowUnit(parameters),
                    RaoUtil.getOperatorsNotSharingCras(crac, parameters)
                )
            );

        for (State state : crac.getStates()) {
            raoResult.getActivatedNetworkActionsDuringState(state)
                .forEach(networkAction -> fastRaoResultBuilder.addNetworkActionActivation(networkAction, state));
            for (RangeAction<?> rangeAction : raoResult.getActivatedRangeActionsDuringState(state)) {
                fastRaoResultBuilder.addRangeActionActivation(
                    rangeAction, state, raoResult.getOptimizedSetPointOnState(state, rangeAction));
            }
        }

        RaoResultImpl fastRaoResult = fastRaoResultBuilder.build();

        CostResult costResult = raoResult.getExtension(CostResult.class);
        if (costResult != null) {
            fastRaoResult.addExtension(CostResult.class, new CostResult(raoResult.getExtension(CostResult.class)));
        }
        fastRaoResult.addExtension(
            com.powsybl.openrao.data.raoresult.api.extension.FlowResult.class,
            generateFlowResult(
                initialResult,
                crac,
                postPraSensi.get().prePerimeterResultForAllFollowingStates(),
                postAraSensi.get(),
                postCraSensi.get(),
                parameters
            )
        );

        String executionDetails = null;
        TerminationReason terminationReason = TerminationReason.FINISHED;
        Metadata metadata = raoResult.getExtension(Metadata.class);
        if (metadata != null) {
            executionDetails = metadata.getExecutionDetails().orElse(null);
            terminationReason = metadata.getTerminationReason();
        }
        fastRaoResult.addExtension(Metadata.class, regenerateMetadata(
            executionDetails,
            terminationReason,
            crac,
            postPraSensi.get().prePerimeterResultForAllFollowingStates(),
            postAraSensi.get().prePerimeterResultForAllFollowingStates(),
            postCraSensi.get().prePerimeterResultForAllFollowingStates()
        ));
        return Pair.of(fastRaoResult, postCraSensi.get().prePerimeterResultForAllFollowingStates());

    }

    private static com.powsybl.openrao.data.raoresult.api.extension.FlowResult generateFlowResult(PrePerimeterResult initialResult,
                                                                                                  Crac crac,
                                                                                                  PrePerimeterResult postPraSensi,
                                                                                                  PostPerimeterResult postAraSensi,
                                                                                                  PostPerimeterResult postCraSensi,
                                                                                                  RaoParameters raoParameters) {
        Map<State, PostPerimeterResult> postContingencyResults = new HashMap<>();
        for (State state : crac.getStates()) {
            switch (state.getInstant().getKind()) {
                case AUTO:
                    postContingencyResults.put(state, postAraSensi);
                    break;
                case CURATIVE:
                    postContingencyResults.put(state, postCraSensi);
                    break;
                default:
                    break;
            }
        }
        return FlowResultExtensionHelper.convertToExtension(
            initialResult,
            postPraSensi,
            postContingencyResults,
            crac,
            raoParameters
        );
    }

    private static Metadata regenerateMetadata(String executionDetails,
                                               TerminationReason terminationReason,
                                               Crac crac,
                                               PrePerimeterResult postPraSensi,
                                               PrePerimeterResult postAraSensi,
                                               PrePerimeterResult postCraSensi) {
        Metadata.MetadataBuilder metadataBuilder = Metadata.builder()
            .withExecutionDetails(executionDetails)
            .withTerminationReason(terminationReason);
        for (State state : crac.getStates()) {
            ComputationStatus computationStatus = getAppropriateResult(state, postPraSensi, postAraSensi, postCraSensi).getComputationStatus(state);
            if (computationStatus != ComputationStatus.DEFAULT) {
                metadataBuilder.addComputationStatus(state, computationStatus);
            }
        }
        return metadataBuilder.build();
    }

    private static PrePerimeterResult getAppropriateResult(State state,
                                                           PrePerimeterResult postPraSensi,
                                                           PrePerimeterResult postAraSensi,
                                                           PrePerimeterResult postCraSensi) {
        return switch (state.getInstant().getKind()) {
            case PREVENTIVE, OUTAGE -> postPraSensi;
            case AUTO -> postAraSensi;
            case CURATIVE -> postCraSensi;
        };
    }

    private static CompletableFuture<PostPerimeterResult> runPostPerimeterAnalysis(
        Network networkCopy,
        Crac crac,
        RaoResult raoResult,
        PrePerimeterResult initialResult,
        RangeActionSetpointResult initialRangeActionSetpointResult,
        CompletableFuture<PrePerimeterResult> previousSensiFuture,
        Set<String> operatorsNotSharingCras,
        RaoParameters parameters,
        ToolProvider toolProvider,
        InstantKind instantKind,
        final ReportNode reportNode,
        final RaoInterrupter raoInterrupter) {

        // Collect all activated remedial actions (for costly evaluation)
        RemedialActionActivationResult remedialActionActivationResult = createRemedialActionsActivationResults(instantKind, raoResult, crac, initialRangeActionSetpointResult);

        // Apply Preventive Remedial Actions
        if (!Objects.isNull(crac.getPreventiveState())) {
            applyOptimalPreventiveRemedialActions(networkCopy, crac.getPreventiveState(), raoResult);
        }

        AppliedRemedialActions appliedRemedialActions;
        if (instantKind.equals(InstantKind.PREVENTIVE)) {
            // for preventive no need the preventive RAs were already applied on the network
            appliedRemedialActions = new AppliedRemedialActions();
        } else {
            // Collect non preventive applied remedial actions until instantKind
            appliedRemedialActions = createAppliedRemedialActions(crac, raoResult, instantKind);
        }

        // Build sensitivity analysis
        PostPerimeterSensitivityAnalysis perimeterSensiAnalysis = new PostPerimeterSensitivityAnalysis(
            crac,
            crac.getFlowCnecs(),
            crac.getRangeActions().isEmpty() ? new HashSet<>() : Set.of(crac.getRangeActions().stream().findFirst().orElseThrow()),
            parameters,
            toolProvider,
            false,
            raoInterrupter
        );

        // Run asynchronously
        return perimeterSensiAnalysis.runAsyncBasedOnInitialPreviousAndActivatedRa(
            networkCopy,
            initialResult,
            previousSensiFuture,
            operatorsNotSharingCras,
            remedialActionActivationResult,
            appliedRemedialActions,
            reportNode
        );
    }

    private static RemedialActionActivationResult createRemedialActionsActivationResults(InstantKind instantKind,
                                                                                         RaoResult raoResult,
                                                                                         Crac crac,
                                                                                         RangeActionSetpointResult initialRangeActionSetpointResult) {
        // Get all the remedial action activated during all instant <= instandKind
        Map<State, Set<NetworkAction>> networkActionsActivated = new HashMap<>();
        RangeActionActivationResultImpl rangeActionActivationResult = new RangeActionActivationResultImpl(initialRangeActionSetpointResult);

        // Get all the network actions
        crac.getStates().stream()
            .filter(state -> state.getInstant().getKind().ordinal() <= instantKind.ordinal())
            .forEach(state -> {
                networkActionsActivated.put(state, raoResult.getActivatedNetworkActionsDuringState(state));
                raoResult.getActivatedRangeActionsDuringState(state).forEach(rangeAction -> rangeActionActivationResult
                    .putResult(rangeAction, state, raoResult.getOptimizedSetPointOnState(state, rangeAction)));
            });
        NetworkActionsResult networkActionsResult = new NetworkActionsResultImpl(networkActionsActivated);
        return new RemedialActionActivationResultImpl(rangeActionActivationResult, networkActionsResult);
    }

    private static RaoInput createFilteredRaoInput(RaoInput raoInput, Crac filteredCrac) {
        return RaoInput.build(raoInput.getNetwork(), filteredCrac)
            .withPerimeter(raoInput.getPerimeter())
            .withGlskProvider(raoInput.getGlskProvider())
            .withCounterTradeGlskProvider(raoInput.getCounterTradeGlskProvider())
            .withRefProg(raoInput.getReferenceProgram())
            .withNetworkVariantId(raoInput.getNetworkVariantId())
            .build();
    }

    private static Crac copyCrac(Crac crac, Network network) {
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        new JsonExport().exportData(crac, outputStream);
        ByteArrayInputStream inputStream = new ByteArrayInputStream(outputStream.toByteArray());
        return new JsonImport().importData(inputStream, new CracCreationParameters(), network).getCrac();
    }

    // Caution: We might remove CNECs associated to RAs with onConstraint usageRule
    private static void removeFlowCnecsFromCrac(Crac crac, Collection<FlowCnec> flowCnecsToKeep) {
        List<FlowCnec> flowCnecsToRemove = crac.getFlowCnecs().stream().filter(fc -> !flowCnecsToKeep.contains(fc)).toList();
        // Remove FlowCNECs
        Set<String> flowCnecsToRemoveIds = new HashSet<>();
        flowCnecsToRemove.forEach(cnec -> flowCnecsToRemoveIds.add(cnec.getId()));
        crac.removeFlowCnecs(flowCnecsToRemoveIds);
    }

    private static void applyOptimalPreventiveRemedialActions(Network networkCopy, State state, RaoResult raoResult) {
        // network actions need to be applied BEFORE range actions because to apply HVDC range actions we need to apply AC emulation deactivation network actions beforehand
        raoResult.getActivatedNetworkActionsDuringState(state).forEach(networkAction -> networkAction.apply(networkCopy));
        raoResult.getActivatedRangeActionsDuringState(state).forEach(rangeAction -> rangeAction.apply(networkCopy, raoResult.getOptimizedSetPointOnState(state, rangeAction)));
    }

    private static AppliedRemedialActions createAppliedRemedialActions(Crac crac, RaoResult raoResult, InstantKind instantKind) {
        // Get all the remedial action activated during all instant such as : Preventive < instant <= current instandKind
        AppliedRemedialActions appliedRemedialActions = new AppliedRemedialActions();
        crac.getStates().stream().filter(state -> state.getInstant().getKind().ordinal() > 1 && state.getInstant().getKind().ordinal() <= instantKind.ordinal()).forEach(state -> {
                appliedRemedialActions.addAppliedNetworkActions(state, raoResult.getActivatedNetworkActionsDuringState(state));
                raoResult.getActivatedRangeActionsDuringState(state)
                    .forEach(rangeAction -> appliedRemedialActions.addAppliedRangeActions(state, Map.of(rangeAction, raoResult.getOptimizedSetPointOnState(state, rangeAction))));
            }
        );
        return appliedRemedialActions;
    }

    CompletableFuture<RaoResult> run(final RaoInput raoInput,
                                     final RaoParameters parameters,
                                     final Instant targetEndInstant,
                                     final ReportNode reportNode,
                                     final RaoStopCondition raoStopCondition) {
        try {
            RaoUtil.initData(raoInput, parameters, reportNode);
        } catch (OpenRaoException e) {
            String failure = String.format("Data initialisation failed: %s", e);
            CommonReports.reportExceptionMessage(reportNode, failure);
            RaoResult raoResult = RaoResultImpl.builder(raoInput.getCrac()).build();
            MetadataHelper.fillAndAddWithGlobalFailure(raoInput.getCrac(), raoResult, failure);
            return CompletableFuture.completedFuture(raoResult);
        }

        return CompletableFuture.completedFuture(launchFastRaoOptimization(raoInput, parameters, targetEndInstant, new HashSet<>(), reportNode, raoStopCondition));
    }
}
