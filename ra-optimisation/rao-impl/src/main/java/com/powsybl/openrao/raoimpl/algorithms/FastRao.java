/*
 * Copyright (c) 2020, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.algorithms;

import com.powsybl.commons.report.ReportNode;
import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.commons.PhysicalParameter;
import com.powsybl.openrao.commons.Unit;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.Identifiable;
import com.powsybl.openrao.data.crac.api.InstantKind;
import com.powsybl.openrao.data.crac.api.RemedialAction;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.cnec.FlowCnec;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.api.parameters.CracCreationParameters;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.openrao.data.crac.api.usagerule.OnConstraint;
import com.powsybl.openrao.data.crac.api.usagerule.OnContingencyState;
import com.powsybl.openrao.data.crac.api.usagerule.UsageRule;
import com.powsybl.openrao.data.crac.io.json.JsonExport;
import com.powsybl.openrao.data.crac.io.json.JsonImport;
import com.powsybl.openrao.data.raoresult.api.ComputationStatus;
import com.powsybl.openrao.data.raoresult.api.OptimizationStepsExecuted;
import com.powsybl.openrao.data.raoresult.api.RaoResult;
import com.powsybl.openrao.data.raoresult.api.extension.CostResult;
import com.powsybl.openrao.data.raoresult.api.extension.CriticalCnecsResult;
import com.powsybl.openrao.data.raoresult.api.extension.Metadata;
import com.powsybl.openrao.data.raoresult.impl.RaoResultImpl;
import com.powsybl.openrao.raoapi.RaoInput;
import com.powsybl.openrao.raoapi.parameters.RaoParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.FastRaoParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.OpenRaoSearchTreeParameters;
import com.powsybl.openrao.raoimpl.commons.FlowResultExtensionHelper;
import com.powsybl.openrao.raoimpl.commons.LogicalNetworkState;
import com.powsybl.openrao.raoimpl.commons.RaoUtil;
import com.powsybl.openrao.raoimpl.commons.ToolProvider;
import com.powsybl.openrao.raoimpl.reports.CommonReports;
import com.powsybl.openrao.raoimpl.reports.FastRaoReports;
import com.powsybl.openrao.raoimpl.result.api.*;
import com.powsybl.openrao.raoimpl.result.impl.*;
import com.powsybl.openrao.sensitivityanalysis.AppliedRemedialActions;
import org.jgrapht.alg.util.Pair;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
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
                                               final ReportNode reportNode) {

        if (!parameters.hasExtension(FastRaoParameters.class)) {
            FastRaoReports.reportMissingFastRaoParametersExtension(reportNode);
            parameters.addExtension(FastRaoParameters.class, new FastRaoParameters());
        }

        if (raoInput.getCrac().getInstants(InstantKind.CURATIVE).size() > 1) {
            FastRaoReports.reportFastRaoDoesNotSupportMultiCurativeOptimization(reportNode);
            return RaoResultGenerator.failed(raoInput.getCrac(), "Fast Rao does not support multi-curative optimization");
        }

        try {
            // Retrieve input data
            Crac crac = raoInput.getCrac();

            ToolProvider toolProvider = ToolProvider.buildFromRaoInputAndParameters(raoInput, parameters);

            PrePerimeterSensitivityAnalysis prePerimeterSensitivityAnalysis = new PrePerimeterSensitivityAnalysis(
                crac,
                crac.getFlowCnecs(),
                crac.getRangeActions().isEmpty() ? new HashSet<>() : Set.of(crac.getRangeActions().stream().findFirst().orElseThrow()),
                parameters,
                toolProvider,
                false);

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
                RaoResult raoResult = RaoResultImpl.builder(raoInput.getCrac()).build();
                MetadataHelper.fillAndAddWithGlobalFailure(raoInput.getCrac(), raoResult, failureReason);
                return raoResult;
            }

            FastRaoReports.reportFastRaoInitialSensitivityAnalysisResults(reportNode,
                prePerimeterSensitivityAnalysis.getObjectiveFunction(),
                RemedialActionActivationResultImpl.empty(initialResult),
                initialResult,
                parameters,
                NUMBER_LOGGED_ELEMENTS_DURING_RAO);

            PrePerimeterResult stepResult = initialResult;
            FlowCnec worstCnec;
            RaoResultImpl raoResult;
            int counter = 1;

            do {
                final ReportNode iterationReportNode = FastRaoReports.reportFastRaoIteration(reportNode, counter);
                addWorstCnecs(consideredCnecs, parameters.getExtension(FastRaoParameters.class).getNumberOfCnecsToAdd(), stepResult);
                if (parameters.getExtension(FastRaoParameters.class).getAddUnsecureCnecs()) {
                    consideredCnecs.addAll(getUnsecureFunctionalCnecs(stepResult, getFlowUnit(parameters), parameters.getExtension(FastRaoParameters.class).getMarginLimit()));
                }
                consideredCnecs.addAll(getCostlyVirtualCnecs(stepResult));
                // no variant is created by the RAO: only the working variant has to be set back
                raoInput.getNetwork().getVariantManager().setWorkingVariant(raoInput.getNetworkVariantId());

                Pair<RaoResultImpl, PrePerimeterResult> filteredRaoResults = runFilteredRao(
                    raoInput,
                    parameters,
                    targetEndInstant,
                    consideredCnecs,
                    toolProvider,
                    initialResult,
                    initialRangeActionSetpointResult,
                    counter,
                    iterationReportNode
                );
                raoResult = filteredRaoResults.getFirst();
                stepResult = filteredRaoResults.getSecond();

                FastRaoReports.reportFastRaoIterationIntermediateResult(iterationReportNode, counter, stepResult, parameters, NUMBER_LOGGED_ELEMENTS_DURING_RAO);

                worstCnec = stepResult.getMostLimitingElements(1).getFirst();
                counter++;
            } while (!(consideredCnecs.contains(worstCnec) && consideredCnecs.containsAll(getCostlyVirtualCnecs(stepResult))));

            FastRaoReports.reportFastRaoFinalResult(reportNode, stepResult, parameters, NUMBER_LOGGED_ELEMENTS_DURING_RAO);

            raoResult.addExtension(
                CriticalCnecsResult.class,
                new CriticalCnecsResult(consideredCnecs.stream().map(FlowCnec::getId).collect(Collectors.toSet()))
            );
            return raoResult;
        } catch (InterruptedException | ExecutionException e) {
            Thread.currentThread().interrupt();
            throw new OpenRaoException("Error while running full FAST RAO loop", e);
        }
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
                                                                          final int counter,
                                                                          final ReportNode reportNode) throws ExecutionException, InterruptedException {
        Crac crac = raoInput.getCrac();

        // Filter CRAC to only keep flowCnecsToKeep
        Crac filteredCrac = copyCrac(crac, raoInput.getNetwork(), flowCnecsToKeep);
        removeFlowCnecsFromCrac(filteredCrac, flowCnecsToKeep);

        final ReportNode filteredRaoReportNode = FastRaoReports.reportFastRaoIterationRunFilteredRao(reportNode, counter, flowCnecsToKeep.size(), crac.getFlowCnecs().size());

        RaoInput filteredRaoInput = createFilteredRaoInput(raoInput, filteredCrac);
        RaoResult raoResult;
        try {
            raoResult = new CastorFullOptimization(filteredRaoInput, parameters, targetEndInstant, filteredRaoReportNode).run().get();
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
        } catch (InterruptedException | ExecutionException e) {
            Thread.currentThread().interrupt();
            throw new OpenRaoException("Error while running filtered RAO", e);

        }

        FastRaoReports.reportFastRaoIterationRunFilteredRaoEnd(counter);

        String finalVariantId = raoInput.getNetwork().getVariantManager().getWorkingVariantId();
        raoInput.getNetwork().getVariantManager().setWorkingVariant(raoInput.getNetworkVariantId());

        final ReportNode fullSensiAnalysisReportNode = FastRaoReports.reportFastRaoIterationRunFullSensitivityAnalysis(reportNode, counter);

        // Compute sensitivity analyses after PRA, after ARA, after CRA to build RaoResult. They all read the same
        // network, which is neither copied nor modified: the preventive remedial actions are described by the state
        // of the network after PRA, and simulated by the sensitivity analyses.
        Network network = raoInput.getNetwork();
        RaoUtil.warmUpNetwork(network);
        LogicalNetworkState postPraNetworkState = LogicalNetworkState.fromNetwork(network, crac, initialRangeActionSetpointResult)
            .withRemedialActionsNotAppliedOnNetwork();
        if (!Objects.isNull(crac.getPreventiveState())) {
            State preventiveState = crac.getPreventiveState();
            Map<RangeAction<?>, Double> preventiveSetpoints = new HashMap<>();
            raoResult.getActivatedRangeActionsDuringState(preventiveState)
                .forEach(rangeAction -> preventiveSetpoints.put(rangeAction, raoResult.getOptimizedSetPointOnState(preventiveState, rangeAction)));
            // network actions first: a HVDC range action needs the AC emulation to be deactivated beforehand
            postPraNetworkState = postPraNetworkState
                .withNetworkActions(raoResult.getActivatedNetworkActionsDuringState(preventiveState))
                .withSetpoints(preventiveSetpoints);
        }
        Set<String> operatorsNotSharingCras = crac.findOperatorsNotSharingCras();

        // 1) Post PRA
        CompletableFuture<PostPerimeterResult> postPraSensi = runPostPerimeterAnalysis(
            network,
            postPraNetworkState,
            crac,
            raoResult,
            initialResult,
            initialRangeActionSetpointResult,
            CompletableFuture.completedFuture(initialResult),
            operatorsNotSharingCras,
            parameters,
            toolProvider,
            InstantKind.PREVENTIVE,
            fullSensiAnalysisReportNode
        );

        // 2) Post ARA
        CompletableFuture<PostPerimeterResult> postAraSensi = runPostPerimeterAnalysis(
            network,
            postPraNetworkState,
            crac,
            raoResult,
            initialResult,
            initialRangeActionSetpointResult,
            postPraSensi.thenApply(PostPerimeterResult::prePerimeterResultForAllFollowingStates),
            operatorsNotSharingCras,
            parameters,
            toolProvider,
            InstantKind.AUTO,
            fullSensiAnalysisReportNode
        );

        // 3) Post CRA
        CompletableFuture<PostPerimeterResult> postCraSensi = runPostPerimeterAnalysis(
            network,
            postPraNetworkState,
            crac,
            raoResult,
            initialResult,
            initialRangeActionSetpointResult,
            postAraSensi.thenApply(PostPerimeterResult::prePerimeterResultForAllFollowingStates),
            operatorsNotSharingCras,
            parameters,
            toolProvider,
            InstantKind.CURATIVE,
            fullSensiAnalysisReportNode
        );

        // Wait for all futures to finish before releasing the network
        for (Future<?> future : List.of(postPraSensi, postAraSensi, postCraSensi)) {
            try {
                future.get(); // This blocks until the task is complete
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (ExecutionException e) {
                throw new OpenRaoException(e);
            }
        }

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
        crac.getStates().forEach(state -> {
            raoResult.getActivatedNetworkActionsDuringState(state)
                .forEach(networkAction -> fastRaoResultBuilder.addNetworkActionActivation(networkAction, state));
            raoResult.getActivatedRangeActionsDuringState(state)
                .forEach(rangeAction -> fastRaoResultBuilder.addRangeActionActivation(
                    rangeAction, state, raoResult.getOptimizedSetPointOnState(state, rangeAction)));
        });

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
        Metadata metadata = raoResult.getExtension(Metadata.class);
        if (metadata != null) {
            executionDetails = metadata.getExecutionDetails().orElse(null);
        }
        fastRaoResult.addExtension(Metadata.class, regenerateMetadata(
            executionDetails,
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
                                               Crac crac,
                                               PrePerimeterResult postPraSensi,
                                               PrePerimeterResult postAraSensi,
                                               PrePerimeterResult postCraSensi) {
        Metadata.MetadataBuilder metadataBuilder = Metadata.builder().withExecutionDetails(executionDetails);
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
        LogicalNetworkState postPraNetworkState,
        Crac crac,
        RaoResult raoResult,
        PrePerimeterResult initialResult,
        RangeActionSetpointResult initialRangeActionSetpointResult,
        CompletableFuture<PrePerimeterResult> previousSensiFuture,
        Set<String> operatorsNotSharingCras,
        RaoParameters parameters,
        ToolProvider toolProvider,
        InstantKind instantKind,
        final ReportNode reportNode) {

        // Collect all activated remedial actions (for costly evaluation)
        RemedialActionActivationResult remedialActionActivationResult = createRemedialActionsActivationResults(instantKind, raoResult, crac, initialRangeActionSetpointResult);

        AppliedRemedialActions appliedRemedialActions;
        if (instantKind.equals(InstantKind.PREVENTIVE)) {
            // the preventive RAs are in the state of the network after PRA
            appliedRemedialActions = new AppliedRemedialActions();
        } else {
            // Collect non preventive applied remedial actions until instantKind
            appliedRemedialActions = createAppliedRemedialActions(crac, raoResult, instantKind);
        }

        // After the preventive instant, the analyses are run on the state of the network after PRA: when no remedial
        // action has been applied since the previous analysis (no ARA, or no CRA), its results are the same
        boolean sameSituationAsPreviousResults = !instantKind.equals(InstantKind.PREVENTIVE) && appliedRemedialActions.isEmpty();

        // Build sensitivity analysis
        PostPerimeterSensitivityAnalysis perimeterSensiAnalysis = new PostPerimeterSensitivityAnalysis(
            crac,
            crac.getFlowCnecs(),
            crac.getRangeActions().isEmpty() ? new HashSet<>() : Set.of(crac.getRangeActions().stream().findFirst().orElseThrow()),
            parameters,
            toolProvider,
            false);

        // Run asynchronously
        return perimeterSensiAnalysis.runAsyncBasedOnInitialPreviousAndActivatedRa(
            networkCopy,
            initialResult,
            previousSensiFuture,
            operatorsNotSharingCras,
            remedialActionActivationResult,
            appliedRemedialActions,
            postPraNetworkState,
            sameSituationAsPreviousResults,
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

    /**
     * Copies the CRAC without what the removal of the flow CNECs which are not kept makes useless, instead of copying
     * everything and removing it afterwards:
     * <ul>
     *     <li>the network actions which are not available for any of the states the filtered CRAC keeps (its
     *     preventive state, the states of the kept flow CNECs and the ones on-contingency-state usage rules refer to):
     *     they could not be used;</li>
     *     <li>the flow CNECs which are neither kept nor referred to by a usage rule of a copied remedial action. The
     *     latter are copied for the usage rules to be, and removed afterwards as they have always been.</li>
     * </ul>
     */
    private static Crac copyCrac(Crac crac, Network network, Collection<FlowCnec> flowCnecsToKeep) {
        // states of the filtered CRAC
        Set<State> keptStates = new HashSet<>();
        if (crac.getPreventiveState() != null) {
            keptStates.add(crac.getPreventiveState());
        }
        Set<String> flowCnecIdsToCopy = new HashSet<>();
        for (FlowCnec flowCnec : crac.getFlowCnecs()) {
            if (flowCnecsToKeep.contains(flowCnec)) {
                flowCnecIdsToCopy.add(flowCnec.getId());
                keptStates.add(flowCnec.getState());
            }
        }
        crac.getAngleCnecs().forEach(cnec -> keptStates.add(cnec.getState()));
        crac.getVoltageCnecs().forEach(cnec -> keptStates.add(cnec.getState()));
        for (RemedialAction<?> remedialAction : crac.getRemedialActions()) {
            for (UsageRule usageRule : remedialAction.getUsageRules()) {
                if (usageRule instanceof OnContingencyState onContingencyState) {
                    keptStates.add(onContingencyState.getState());
                }
            }
        }
        // the range actions are all copied, with the flow CNECs their usage rules refer to
        for (RangeAction<?> rangeAction : crac.getRangeActions()) {
            for (UsageRule usageRule : rangeAction.getUsageRules()) {
                if (usageRule instanceof OnConstraint<?> onConstraint && onConstraint.getCnec() instanceof FlowCnec flowCnec) {
                    flowCnecIdsToCopy.add(flowCnec.getId());
                }
            }
        }
        // network actions available for one of the states, and the flow CNECs their usage rules refer to
        Set<String> networkActionIdsToCopy = new HashSet<>();
        for (State state : keptStates) {
            for (NetworkAction networkAction : crac.getNetworkActions(state)) {
                if (networkActionIdsToCopy.add(networkAction.getId())) {
                    for (UsageRule usageRule : networkAction.getUsageRules()) {
                        if (usageRule instanceof OnConstraint<?> onConstraint && onConstraint.getCnec() instanceof FlowCnec flowCnec) {
                            flowCnecIdsToCopy.add(flowCnec.getId());
                        }
                    }
                }
            }
        }

        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        new JsonExport().exportData(crac, outputStream,
            flowCnec -> flowCnecIdsToCopy.contains(flowCnec.getId()),
            networkAction -> networkActionIdsToCopy.contains(networkAction.getId()));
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
                                     final ReportNode reportNode) {
        try {
            RaoUtil.initData(raoInput, parameters, reportNode);
        } catch (OpenRaoException e) {
            String failure = String.format("Data initialisation failed: %s", e);
            CommonReports.reportExceptionMessage(reportNode, failure);
            RaoResult raoResult = RaoResultImpl.builder(raoInput.getCrac()).build();
            MetadataHelper.fillAndAddWithGlobalFailure(raoInput.getCrac(), raoResult, failure);
            return CompletableFuture.completedFuture(raoResult);
        }

        return CompletableFuture.completedFuture(launchFastRaoOptimization(raoInput, parameters, targetEndInstant, new HashSet<>(), reportNode));
    }
}
