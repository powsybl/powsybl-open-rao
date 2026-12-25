/*
 * Copyright (c) 2022, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.algorithms;

import com.powsybl.commons.report.ReportNode;
import com.powsybl.iidm.network.Network;
import com.powsybl.loadflow.LoadFlowParameters;
import com.powsybl.openrao.commons.Unit;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.Instant;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.raoresult.api.ComputationStatus;
import com.powsybl.openrao.data.raoresult.api.OptimizationStepsExecuted;
import com.powsybl.openrao.data.raoresult.api.RaoResult;
import com.powsybl.openrao.data.raoresult.api.TerminationReason;
import com.powsybl.openrao.data.raoresult.api.extension.CostResult;
import com.powsybl.openrao.data.raoresult.api.extension.Metadata;
import com.powsybl.openrao.data.raoresult.impl.RaoResultImpl;
import com.powsybl.openrao.raoapi.RaoInput;
import com.powsybl.openrao.raoapi.RaoInterruptedException;
import com.powsybl.openrao.raoapi.RaoInterruptionKind;
import com.powsybl.openrao.raoapi.RaoStopCondition;
import com.powsybl.openrao.raoapi.parameters.ObjectiveFunctionParameters;
import com.powsybl.openrao.raoapi.parameters.RaoParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.LoadFlowAndSensitivityParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoPreSolveParameters;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.inputs.CounterTradeRuntimeData;
import com.powsybl.openrao.raoimpl.algorithms.searchtree.parameters.SearchTreeParameters;
import com.powsybl.openrao.raoimpl.commons.RaoUtil;
import com.powsybl.openrao.raoimpl.commons.ToolProvider;
import com.powsybl.openrao.raoimpl.commons.objectivefunction.ObjectiveFunction;
import com.powsybl.openrao.raoimpl.commons.optimizationperimeters.PreventiveOptimizationPerimeter;
import com.powsybl.openrao.raoimpl.commons.parameters.TreeParameters;
import com.powsybl.openrao.raoimpl.reports.CastorReports;
import com.powsybl.openrao.raoimpl.reports.CommonReports;
import com.powsybl.openrao.raoimpl.reports.MostLimitingElementsReports;
import com.powsybl.openrao.raoimpl.result.api.OptimizationResult;
import com.powsybl.openrao.raoimpl.result.api.PrePerimeterResult;
import com.powsybl.openrao.raoimpl.result.impl.NetworkActionsResultImpl;
import com.powsybl.openrao.raoimpl.result.impl.OptimizationResultImpl;
import com.powsybl.openrao.raoimpl.result.impl.PostPerimeterResult;
import com.powsybl.openrao.raoimpl.result.impl.RangeActionActivationResultImpl;
import com.powsybl.openrao.raoimpl.result.impl.RaoResultGenerator;
import com.powsybl.openrao.raoimpl.result.impl.RemedialActionActivationResultImpl;
import com.powsybl.openrao.sensitivityanalysis.AppliedRemedialActions;
import org.jspecify.annotations.NonNull;

import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import static com.powsybl.openrao.raoimpl.algorithms.CastorSearchTreeHelper.buildSearchTreeParameters;
import static com.powsybl.openrao.raoimpl.algorithms.CastorSearchTreeHelper.injectPreSolveCombination;
import static com.powsybl.openrao.raoimpl.algorithms.CastorSearchTreeHelper.runSearchTree;
import static com.powsybl.openrao.raoimpl.commons.RaoUtil.applyRemedialActions;
import static com.powsybl.openrao.raoimpl.commons.RaoUtil.getFlowUnit;

/**
 * @author Joris Mancini {@literal <joris.mancini at rte-france.com>}
 * @author Philippe Edwards {@literal <philippe.edwards at rte-france.com>}
 * @author Peter Mitri {@literal <peter.mitri at rte-france.com>}
 * @author Godelaine de Montmorillon {@literal <godelaine.demontmorillon at rte-france.com>}
 * @author Baptiste Seguinot {@literal <baptiste.seguinot at rte-france.com>}
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
class CastorFullOptimization {
    private static final String INITIAL_SCENARIO = "InitialScenario";
    private static final String PREVENTIVE_SCENARIO = "PreventiveScenario";
    private static final String SECOND_PREVENTIVE_SCENARIO_BEFORE_OPT = "SecondPreventiveScenario";
    private static final int NUMBER_LOGGED_ELEMENTS_DURING_RAO = 2;
    private static final int NUMBER_LOGGED_ELEMENTS_END_RAO = 10;
    private static final double EPSILON = 1e-6;

    private final RaoInput raoInput;
    private final Crac crac;
    private final Network network;
    private final RaoParameters raoParameters;
    private final java.time.Instant targetEndInstant;
    private final ReportNode reportNode;
    private final RaoStopCondition raoStopCondition;
    private RaoInterrupter raoInterrupter;

    CastorFullOptimization(final RaoInput raoInput,
                           final RaoParameters raoParameters,
                           final java.time.Instant targetEndInstant,
                           final ReportNode reportNode,
                           final RaoStopCondition raoStopCondition) {
        this.raoInput = raoInput;
        this.crac = raoInput.getCrac();
        this.network = raoInput.getNetwork();
        this.raoParameters = raoParameters;
        this.targetEndInstant = targetEndInstant;
        this.reportNode = reportNode;
        this.raoStopCondition = raoStopCondition;
        this.raoInterrupter = new RaoInterrupter(() -> raoStopCondition.getInterruptionKind() == RaoInterruptionKind.AS_SOON_AS_POSSIBLE);
    }

    CompletableFuture<RaoResult> run() {
        final ReportNode optimizationReportNode = CastorReports.reportCastorFullOptimization(reportNode);
        String currentStep = "data initialization";
        String initialVariantName = network.getVariantManager().getWorkingVariantId();
        Unit flowUnit = RaoUtil.getFlowUnit(raoParameters);

        RaoResult intermediateRaoResult = RaoResultImpl.builder(crac).build();
        String earlyStoppingStep = "RAO was interrupted before any result could be produced.";
        TerminationReason terminationReason = TerminationReason.INTERRUPTED_WITHOUT_RESULTS;

        try {
            RaoUtil.initData(raoInput, raoParameters, reportNode);
            boolean costOptimization = raoParameters.getObjectiveFunctionParameters().getType().costOptimization();
            RaoRunContext context = createContext();
            if (crac.getFlowCnecs().isEmpty()) {
                PrePerimeterResult initialResult = new PrePerimeterSensitivityAnalysis(crac, crac.getFlowCnecs(), crac.getRangeActions(), raoParameters,
                    context.getMainSolve().getToolProvider(), true, raoInterrupter)
                    .runInitialSensitivityAnalysis(network, optimizationReportNode);
                RaoResult raoResult = RaoResultGenerator.empty(crac, OptimizationStepsExecuted.FIRST_PREVENTIVE_ONLY, initialResult, raoParameters);
                return CompletableFuture.completedFuture(raoResult);
            }

            context.setStateTree(new StateTree(crac, optimizationReportNode));
            if (isPreSolveUsable()) {
                context.setPreSolveEnabled(true);
                buildPreSolveToolProvider(context);
            }

            currentStep = "initial sensitivity analysis";
            // ----- INITIAL SENSI -----
            // compute initial sensitivity on all CNECs
            // (this is necessary to have initial flows for MNEC and loopflow constraints on CNECs, in preventive and curative perimeters)

            runInitialSensitivityAnalysis(context, optimizationReportNode);
            if (context.getMainSolve().getInitialOutput().getSensitivityStatus() == ComputationStatus.FAILURE) {
                CommonReports.reportInitialSensitivityAnalysisFailed(optimizationReportNode);
                RaoResult raoResult = RaoResultGenerator.failed(crac, "Initial sensitivity analysis failed");
                return CompletableFuture.completedFuture(raoResult);
            }
            CastorReports.reportCastorInitialSensitivityAnalysisResults(optimizationReportNode,
                context.getPrePerimeterSensitivityAnalysis().getObjectiveFunction(),
                RemedialActionActivationResultImpl.empty(context.getMainSolve().getInitialOutput()),
                context.getMainSolve().getInitialOutput(),
                raoParameters,
                NUMBER_LOGGED_ELEMENTS_DURING_RAO);

            // ----- PREVENTIVE PERIMETER OPTIMIZATION -----
            // run search tree on preventive perimeter
            currentStep = "first preventive";

            final ReportNode preventivePerimeterOptimReportNode = CastorReports.reportPreventivePerimeterOptimization(optimizationReportNode);
            runFirstPreventiveOptimization(context, preventivePerimeterOptimReportNode);
            CastorReports.reportPreventivePerimeterOptimizationEnd();

            // ----- SENSI POST-PRA -----
            // mutualise the pre-perimeter sensi analysis for all contingency scenario + get after-PRA result over all CNECs
            currentStep = "post-PRA sensitivity analysis";
            final ReportNode postPraSensiAnalysisReportNode = CastorReports.reportPostPraSensiAnalysis(optimizationReportNode);
            computePostPraSensitivity(context, postPraSensiAnalysisReportNode);
            if (context.getPreCurativeSensitivityAnalysisOutput().getSensitivityStatus() == ComputationStatus.FAILURE) {
                CastorReports.reportSystematicSensitivityAnalysisAfterPraFailed(postPraSensiAnalysisReportNode);
                RaoResult raoResult = RaoResultGenerator.failed(crac, "Systematic sensitivity analysis after preventive remedial actions failed");
                return CompletableFuture.completedFuture(raoResult);
            }
            CastorReports.reportCastorSystematicSensitivityAnalysisAfterPraResults(optimizationReportNode,
                context.getPrePerimeterSensitivityAnalysis().getObjectiveFunction(),
                new RemedialActionActivationResultImpl(context.getPreventiveResult(), context.getPreventiveResult()),
                context.getPreCurativeSensitivityAnalysisOutput(),
                raoParameters,
                NUMBER_LOGGED_ELEMENTS_DURING_RAO);

            if (context.getStateTree().getContingencyScenarios().isEmpty()) {
                return generateRaoResultWithPrasOnly(
                    preventivePerimeterOptimReportNode,
                    context.getPreventiveResult(),
                    context.getStateTree(),
                    context.getMainSolve().getInitialOutput(),
                    context.getPostPreventiveResult(),
                    context.getPreCurativeSensitivityAnalysisOutput(),
                    costOptimization,
                    flowUnit,
                    optimizationReportNode
                );
            }

            // ----- CURATIVE PERIMETERS OPTIMIZATION -----
            // optimize contingency scenarios (auto + curative instants)
            currentStep = "contingency scenarios";

            final ReportNode curativePerimeterOptimReportNode = CastorReports.reportCurativePerimeterOptimization(optimizationReportNode);

            // If stop criterion is SECURE and preventive perimeter was not secure, do not run post-contingency RAOs
            // (however RAO could continue depending on parameter enforce-curative-if-basecase-unsecure)
            double preventiveOptimalCost = context.getPreventiveResult().getCost();
            if (shouldStopOptimisationIfPreventiveUnsecure(preventiveOptimalCost)) {
                return generateUnsecureRaoResultWithPrasOnly(
                    curativePerimeterOptimReportNode,
                    context.getStateTree(),
                    context.getMainSolve().getInitialOutput(),
                    context.getPostPreventiveResult(),
                    context.getPreCurativeSensitivityAnalysisOutput(),
                    context.getPreventiveResult(),
                    costOptimization,
                    flowUnit,
                    optimizationReportNode
                );
            }

            final ReportNode postContingencyPerimeterOptimReportNode = CastorReports.reportPostContingencyPerimeterOptimization(curativePerimeterOptimReportNode);
            runCurativePerimeterOptimization(context, postContingencyPerimeterOptimReportNode);
            CastorReports.reportPostContingencyPerimeterOptimizationEnd();

            earlyStoppingStep = "RAO was interrupted after contingency scenarios optimization.";
            terminationReason = TerminationReason.INTERRUPTED_WITH_RESULTS;
            intermediateRaoResult = RaoResultGenerator.preventiveAndCurative(
                crac,
                terminationReason,
                earlyStoppingStep,
                context.getMainSolve().getInitialOutput(),
                context.getPostPreventiveResult(),
                context.getPostContingencyResults(),
                raoParameters,
                context.getStateTree(),
                reportNode
            );

            // results have been produced => RAO can be hard stopped from now on
            raoInterrupter = new RaoInterrupter(() -> raoStopCondition.getInterruptionKind() != RaoInterruptionKind.DO_NOT_STOP);

            // ----- SECOND PREVENTIVE PERIMETER OPTIMIZATION -----
            currentStep = "second preventive optimization";

            boolean secondPreventiveRan = runSecondPreventiveOptimization(context, optimizationReportNode);
            // Log final results
            if (context.isLogFinalResultsOutsideOfSecondPreventive()) {
                final ReportNode finalResultsReportNode = CastorReports.reportMergingPreventiveAndPostContingencyRaoResults(optimizationReportNode);
                MostLimitingElementsReports.reportBusinessMostLimitingElements(
                    finalResultsReportNode,
                    context.getStateTree().getBasecaseScenario(),
                    context.getFinalSecondPreventiveResult().optimizationResult(),
                    context.getStateTree().getContingencyScenarios(),
                    context.getFinalPostContingencyResults(),
                    raoParameters.getObjectiveFunctionParameters().getType(),
                    getFlowUnit(raoParameters),
                    NUMBER_LOGGED_ELEMENTS_END_RAO
                );
                CastorReports.reportIfMostLimitingElementIsFictional(
                    finalResultsReportNode,
                    context.getStateTree().getBasecaseScenario(),
                    context.getFinalSecondPreventiveResult().optimizationResult(),
                    context.getStateTree().getContingencyScenarios(),
                    context.getFinalPostContingencyResults(),
                    raoParameters.getObjectiveFunctionParameters().getType(),
                    getFlowUnit(raoParameters)
                );
            }

            return postCheckResults(context.getMergedRaoResults(), context.getMainSolve().getInitialOutput(), raoParameters.getObjectiveFunctionParameters(), true,
                    optimizationReportNode, flowUnit, secondPreventiveRan);
        } catch (RaoInterruptedException interruptedException) {
            throw RaoUtil.handleRaoInterruptedException(intermediateRaoResult, terminationReason, earlyStoppingStep);
        } catch (Exception e) {
            CastorReports.reportExceptionMessageAndStacktrace(optimizationReportNode, e);
            RaoResult raoResult = RaoResultGenerator.failed(crac, String.format("RAO failed during %s : %s", currentStep, e.getMessage()));
            return CompletableFuture.completedFuture(raoResult);
        } finally {
            network.getVariantManager().setWorkingVariant(initialVariantName);
        }
    }

    private @NonNull RaoRunContext createContext() {
        return new RaoRunContext(new SearchTreeRunContext(ToolProvider.buildFromRaoInputAndParameters(raoInput, raoParameters), raoParameters));
    }

    // no pre-solve if the pre-solve-parameters block is absent, both search-tree depth parameters are set to 0, no network action or the RAO already runs on DC sensitivities
    private boolean isPreSolveUsable() {
        boolean preSolveDepthRequested = SearchTreeRaoPreSolveParameters.getMaxPreventiveSearchTreeDepth(raoParameters) > 0
            || SearchTreeRaoPreSolveParameters.getMaxCurativeSearchTreeDepth(raoParameters) > 0;
        return SearchTreeRaoPreSolveParameters.isActivated(raoParameters)
            && preSolveDepthRequested
            && !crac.getNetworkActions().isEmpty()
            && !LoadFlowAndSensitivityParameters.getSensitivityWithLoadFlowParameters(raoParameters).getLoadFlowParameters().isDc();
    }

    private void buildPreSolveToolProvider(final RaoRunContext context) {
        RaoParameters preSolveRaoParameters = raoParameters.copy();
        LoadFlowAndSensitivityParameters.getSensitivityWithLoadFlowParameters(preSolveRaoParameters).getLoadFlowParameters().setDc(true);
        context.setPresolve(new SearchTreeRunContext(ToolProvider.buildFromRaoInputAndParameters(raoInput, preSolveRaoParameters), preSolveRaoParameters));
    }

    /**
     * Compute initial sensitivity on all CNECs (necessary to have initial flows for MNEC and loopflow
     * constraints on CNECs, in preventive and curative perimeters).
     */
    private void runInitialSensitivityAnalysis(final RaoRunContext context, final ReportNode optimizationReportNode) {
        PrePerimeterSensitivityAnalysis prePerimeterSensitivityAnalysis = new PrePerimeterSensitivityAnalysis(
            crac, crac.getFlowCnecs(), crac.getRangeActions(), raoParameters, context.getMainSolve().getToolProvider(), true, raoInterrupter);
        context.setPrePerimeterSensitivityAnalysis(prePerimeterSensitivityAnalysis);

        context.getMainSolve().setInitialOutput(prePerimeterSensitivityAnalysis.runInitialSensitivityAnalysis(network, optimizationReportNode));

        if (context.isPreSolveEnabled()) {
            SearchTreeRunContext presolve = context.getPresolve();
            PrePerimeterSensitivityAnalysis preSolvePrePerimeterSensitivityAnalysis = new PrePerimeterSensitivityAnalysis(
                crac, crac.getFlowCnecs(), crac.getRangeActions(), presolve.getRaoParameters(), presolve.getToolProvider(), true, raoInterrupter);
            PrePerimeterResult preSolveInitialOutput = preSolvePrePerimeterSensitivityAnalysis.runInitialSensitivityAnalysis(network, optimizationReportNode);
            if (preSolveInitialOutput.getSensitivityStatus() == ComputationStatus.FAILURE) {
                context.setPreSolveEnabled(false);
                CastorReports.reportInitialDcSensitivityAnalysisFailed(optimizationReportNode);
            } else {
                presolve.setInitialOutput(preSolveInitialOutput);
            }
        }
    }

    private void runFirstPreventiveOptimization(final RaoRunContext context, final ReportNode preventivePerimeterOptimReportNode) {
        java.time.Instant preventiveRaoStartInstant = java.time.Instant.now();

        network.getVariantManager().cloneVariant(network.getVariantManager().getWorkingVariantId(), INITIAL_SCENARIO);
        network.getVariantManager().cloneVariant(network.getVariantManager().getWorkingVariantId(), PREVENTIVE_SCENARIO);
        network.getVariantManager().cloneVariant(network.getVariantManager().getWorkingVariantId(), SECOND_PREVENTIVE_SCENARIO_BEFORE_OPT);
        network.getVariantManager().setWorkingVariant(PREVENTIVE_SCENARIO);

        PrePerimeterResult initialOutput = context.getMainSolve().getInitialOutput();
        OptimizationResult preventiveResult;
        if (Objects.isNull(crac.getPreventiveState())) {
            ObjectiveFunction objectiveFunction = ObjectiveFunction.buildForInitialSensitivityComputation(Collections.emptySet(), raoParameters, Collections.emptySet());
            preventiveResult = new OptimizationResultImpl(
                objectiveFunction.evaluate(initialOutput, RemedialActionActivationResultImpl.empty(initialOutput), reportNode),
                initialOutput,
                initialOutput,
                new NetworkActionsResultImpl(Collections.emptyMap()),
                new RangeActionActivationResultImpl(initialOutput)
            );
        } else {
            preventiveResult = optimizePreventivePerimeter(context, initialOutput, preventivePerimeterOptimReportNode);
        }
        java.time.Instant preventiveRaoEndInstant = java.time.Instant.now();
        context.setPreventiveRaoTime(ChronoUnit.SECONDS.between(preventiveRaoStartInstant, preventiveRaoEndInstant));

        context.setPreventiveResult(preventiveResult);
    }

    private void computePostPraSensitivity(final RaoRunContext context, final ReportNode postPraSensiAnalysisReportNode) {
        PrePerimeterResult initialOutput = context.getMainSolve().getInitialOutput();
        OptimizationResult preventiveResult = context.getPreventiveResult();

        network.getVariantManager().setWorkingVariant(INITIAL_SCENARIO);
        network.getVariantManager().cloneVariant(network.getVariantManager().getWorkingVariantId(), PREVENTIVE_SCENARIO, true);
        network.getVariantManager().setWorkingVariant(PREVENTIVE_SCENARIO);
        applyRemedialActions(network, preventiveResult, crac.getPreventiveState());

        PostPerimeterResult postPreventiveResult = new PostPerimeterSensitivityAnalysis(
                crac, crac.getFlowCnecs(), crac.getRangeActions(), raoParameters, context.getMainSolve().getToolProvider(), true, raoInterrupter)
            .runBasedOnInitialPreviousAndOptimizationResults(
                network, initialOutput, initialOutput, Collections.emptySet(),
                preventiveResult, null, postPraSensiAnalysisReportNode);
        context.setPostPreventiveResult(postPreventiveResult);
        context.setPreCurativeSensitivityAnalysisOutput(postPreventiveResult.prePerimeterResultForAllFollowingStates());
    }

    private void runCurativePerimeterOptimization(final RaoRunContext context, final ReportNode postContingencyPerimeterOptimReportNode) {
        TreeParameters curativeTreeParameters = TreeParameters.buildForCurativePerimeter(raoParameters, context.getPreventiveResult().getCost());
        CastorContingencyScenarios castorContingencyScenarios = new CastorContingencyScenarios(crac, raoParameters, context, curativeTreeParameters, raoInterrupter);
        context.setCastorContingencyScenarios(castorContingencyScenarios);

        context.setPostContingencyResults(castorContingencyScenarios.optimizeContingencyScenarios(
            network,
            context.getPreCurativeSensitivityAnalysisOutput(),
            false,
            postContingencyPerimeterOptimReportNode
        ));
    }

    /**
     * Run the second preventive RAO (and, where relevant, re-run auto/curative perimeters) when the first
     * preventive and post-contingency results warrant it, and merge the results. Falls back to the first
     * preventive + post-contingency merged result when second preventive does not improve it.
     */
    private boolean runSecondPreventiveOptimization(final RaoRunContext context, final ReportNode optimizationReportNode) {
        StateTree stateTree = context.getStateTree();
        PrePerimeterResult initialOutput = context.getMainSolve().getInitialOutput();
        PostPerimeterResult postPreventiveResult = context.getPostPreventiveResult();
        Map<State, PostPerimeterResult> postContingencyResults = context.getPostContingencyResults();

        final ReportNode secondPreventivePerimeterOptimReportNode = CastorReports.reportSecondPreventivePerimeterOptimization(optimizationReportNode);
        RaoResult mergedRaoResults = RaoResultGenerator.preventiveAndCurative(
            crac,
            OptimizationStepsExecuted.FIRST_PREVENTIVE_ONLY,
            initialOutput,
            postPreventiveResult,
            postContingencyResults,
            raoParameters,
            stateTree,
            secondPreventivePerimeterOptimReportNode
        );

        context.setLogFinalResultsOutsideOfSecondPreventive(true);

        // Run second preventive when necessary
        CastorSecondPreventive castorSecondPreventive = new CastorSecondPreventive(
            crac, raoParameters, network, context, targetEndInstant, secondPreventivePerimeterOptimReportNode, raoInterrupter);

        // define variables to set with second preventive results only if it improves first
        PostPerimeterResult finalSecondPreventiveResult = postPreventiveResult;
        PostPerimeterResult intermediateSecondPreventiveResult = postPreventiveResult;
        Map<State, PostPerimeterResult> finalPostContingencyResults = new HashMap<>(postContingencyResults);

        boolean secondPreventiveRan = false;
        String executionDetails = OptimizationStepsExecuted.FIRST_PREVENTIVE_ONLY;
        if (castorSecondPreventive.shouldRunSecondPreventiveRao(context.getPreventiveResult(), postContingencyResults.values(), mergedRaoResults, context.getPreventiveRaoTime())) {
            RaoResult secondPreventiveRaoResults = mergedRaoResults;
            CastorSecondPreventive.SecondPreventiveRaoResultsHolder secondPreventiveRaoResultsHolder = castorSecondPreventive.runSecondPreventiveAndAutoRao(
                context.getCastorContingencyScenarios(), context.getPrePerimeterSensitivityAnalysis(), initialOutput, postPreventiveResult, postContingencyResults);
            secondPreventiveRan = true;
            if (secondPreventiveRaoResultsHolder.hasFailed()) {
                context.setMergedRaoResults(RaoResultGenerator.failed(crac, secondPreventiveRaoResultsHolder.errorMessage()));
            } else {
                intermediateSecondPreventiveResult = new PostPerimeterResult(
                    secondPreventiveRaoResultsHolder.secondPreventiveRaoResult().perimeterResult(),
                    secondPreventiveRaoResultsHolder.secondPreventiveRaoResult().postPraSensitivityAnalysisOutput()
                );
                secondPreventiveRaoResults = RaoResultGenerator.preventiveAndCurative(
                    crac,
                    OptimizationStepsExecuted.SECOND_PREVENTIVE_IMPROVED_FIRST,
                    initialOutput,
                    intermediateSecondPreventiveResult,
                    secondPreventiveRaoResultsHolder.postContingencyResults(),
                    raoParameters,
                    stateTree,
                    secondPreventivePerimeterOptimReportNode
                );
            }

            if (secondPreventiveImprovesResults(secondPreventiveRaoResults, mergedRaoResults, secondPreventivePerimeterOptimReportNode)) {
                finalSecondPreventiveResult = intermediateSecondPreventiveResult;
                finalPostContingencyResults = new HashMap<>(secondPreventiveRaoResultsHolder.postContingencyResults());
                mergedRaoResults = secondPreventiveRaoResults;
                executionDetails = OptimizationStepsExecuted.SECOND_PREVENTIVE_IMPROVED_FIRST;
                context.setLogFinalResultsOutsideOfSecondPreventive(false);
            } else {
                executionDetails = OptimizationStepsExecuted.SECOND_PREVENTIVE_FELLBACK_TO_FIRST_PREVENTIVE_SITUATION;
            }
            // Log final results
            if (context.isLogFinalResultsOutsideOfSecondPreventive()) {
                logFinalResults(optimizationReportNode, stateTree, finalSecondPreventiveResult, finalPostContingencyResults);
            }
        }

        Metadata metadata = mergedRaoResults.getExtension(Metadata.class);
        if (metadata != null) {
            mergedRaoResults.removeExtension(Metadata.class);
            metadata = new Metadata(metadata, executionDetails);
            mergedRaoResults.addExtension(Metadata.class, metadata);
        }

        context.setFinalSecondPreventiveResult(finalSecondPreventiveResult);
        context.setFinalPostContingencyResults(finalPostContingencyResults);
        context.setMergedRaoResults(mergedRaoResults);
        return secondPreventiveRan;
    }

    private void logFinalResults(ReportNode optimizationReportNode,
                                 StateTree stateTree,
                                 PostPerimeterResult finalSecondPreventiveResult,
                                 Map<State, PostPerimeterResult> finalPostContingencyResults) {
        final ReportNode finalResultsReportNode = CastorReports.reportMergingPreventiveAndPostContingencyRaoResults(optimizationReportNode);
        MostLimitingElementsReports.reportBusinessMostLimitingElements(
            finalResultsReportNode,
            stateTree.getBasecaseScenario(),
            finalSecondPreventiveResult.optimizationResult(),
            stateTree.getContingencyScenarios(),
            finalPostContingencyResults,
            raoParameters.getObjectiveFunctionParameters().getType(),
            getFlowUnit(raoParameters),
            NUMBER_LOGGED_ELEMENTS_END_RAO
        );
        CastorReports.reportIfMostLimitingElementIsFictional(
            finalResultsReportNode,
            stateTree.getBasecaseScenario(),
            finalSecondPreventiveResult.optimizationResult(),
            stateTree.getContingencyScenarios(),
            finalPostContingencyResults,
            raoParameters.getObjectiveFunctionParameters().getType(),
            getFlowUnit(raoParameters)
        );
    }

    private @NonNull CompletableFuture<RaoResult> generateRaoResultWithPrasOnly(ReportNode preventivePerimeterOptimReportNode,
                                                                                OptimizationResult preventiveResult,
                                                                                StateTree stateTree,
                                                                                PrePerimeterResult initialOutput,
                                                                                PostPerimeterResult postPreventiveResult,
                                                                                PrePerimeterResult preCurativeSensitivityAnalysisOutput,
                                                                                boolean costOptimization,
                                                                                Unit flowUnit,
                                                                                ReportNode optimizationReportNode) {
        // log final result
        MostLimitingElementsReports.reportTechnicalMostLimitingElements(
            preventivePerimeterOptimReportNode,
            preventiveResult,
            preventiveResult,
            null,
            raoParameters.getObjectiveFunctionParameters().getType(),
            getFlowUnit(raoParameters),
            NUMBER_LOGGED_ELEMENTS_END_RAO
        );
        CastorReports.reportIfMostLimitingElementIsFictional(preventivePerimeterOptimReportNode, preventiveResult);
        RaoResult raoResult = RaoResultGenerator.preventive(crac, initialOutput, postPreventiveResult, raoParameters, optimizationReportNode);
        return postCheckResults(
            raoResult,
            initialOutput,
            raoParameters.getObjectiveFunctionParameters(),
            true,
            optimizationReportNode,
            flowUnit,
            false
        );
    }

    private @NonNull CompletableFuture<RaoResult> generateUnsecureRaoResultWithPrasOnly(ReportNode curativePerimeterOptimReportNode,
                                                                                        StateTree stateTree,
                                                                                        PrePerimeterResult initialOutput,
                                                                                        PostPerimeterResult postPreventiveResult,
                                                                                        PrePerimeterResult preCurativeSensitivityAnalysisOutput,
                                                                                        OptimizationResult preventiveResult,
                                                                                        boolean costOptimization,
                                                                                        Unit flowUnit,
                                                                                        ReportNode optimizationReportNode) {
        CastorReports.reportPreventivePerimeterNotSecure(curativePerimeterOptimReportNode);
        RaoResult mergedRaoResults = RaoResultGenerator.preventive(crac, initialOutput, postPreventiveResult, raoParameters, optimizationReportNode);
        // log results
        MostLimitingElementsReports.reportBusinessMostLimitingElements(
            curativePerimeterOptimReportNode,
            preCurativeSensitivityAnalysisOutput,
            preCurativeSensitivityAnalysisOutput,
            raoParameters.getObjectiveFunctionParameters().getType(),
            getFlowUnit(raoParameters),
            NUMBER_LOGGED_ELEMENTS_END_RAO
        );
        CastorReports.reportIfMostLimitingElementIsFictional(curativePerimeterOptimReportNode, preCurativeSensitivityAnalysisOutput);
        return postCheckResults(mergedRaoResults, initialOutput, raoParameters.getObjectiveFunctionParameters(),
            true, optimizationReportNode, flowUnit, false);
    }

    private PostPerimeterResult computePostPreventiveResult(final ToolProvider toolProvider,
                                                            final PrePerimeterResult initialOutput,
                                                            final OptimizationResult preventiveResult,
                                                            final ReportNode reportNode) {
        PostPerimeterResult postPreventiveResult;
        postPreventiveResult = new PostPerimeterSensitivityAnalysis(crac, crac.getFlowCnecs(), crac.getRangeActions(), raoParameters, toolProvider, true, raoInterrupter)
            .runBasedOnInitialPreviousAndOptimizationResults(network, initialOutput, initialOutput, Collections.emptySet(), preventiveResult, null, reportNode);
        return postPreventiveResult;
    }

    private boolean shouldStopOptimisationIfPreventiveUnsecure(double preventiveOptimalCost) {
        return raoParameters.getObjectiveFunctionParameters().getType().equals(ObjectiveFunctionParameters.ObjectiveFunctionType.SECURE_FLOW)
            && preventiveOptimalCost > 0
            && !raoParameters.getObjectiveFunctionParameters().getEnforceCurativeSecurity();
    }

    /**
     * Return true if 2P has decreased cost
     */
    private boolean secondPreventiveImprovesResults(final RaoResult secondPreventiveRaoResults,
                                                    final RaoResult mergedRaoResults,
                                                    final ReportNode secondPreventiveReportNode) {
        Metadata metadata = secondPreventiveRaoResults.getExtension(Metadata.class);
        if (metadata != null && metadata.getComputationStatus() == ComputationStatus.FAILURE) {
            CastorReports.reportSecondPreventiveFailed(secondPreventiveReportNode);
            return false;
        }

        Instant curativeInstant = crac.getLastInstant();

        double firstPreventiveCost = mergedRaoResults.getExtension(CostResult.class).getCost(curativeInstant);
        double secondPreventiveCost = secondPreventiveRaoResults.getExtension(CostResult.class).getCost(curativeInstant);
        if (secondPreventiveCost > firstPreventiveCost + EPSILON) {
            CastorReports.reportSecondPreventiveIncreasedOverallCost(
                secondPreventiveReportNode, firstPreventiveCost, secondPreventiveCost, curativeInstant, mergedRaoResults, secondPreventiveRaoResults
            );
            return false;
        }
        return true;
    }

    /**
     * Return initial result if RAO has increased cost and handleCostIncrease is set to true
     */
    private CompletableFuture<RaoResult> postCheckResults(final RaoResult raoResult,
                                                          final PrePerimeterResult initialResult,
                                                          final ObjectiveFunctionParameters objectiveFunctionParameters,
                                                          final boolean handleCostIncrease,
                                                          final ReportNode optimizationReportNode,
                                                          final Unit flowUnit,
                                                          final boolean secondPreventiveRan) {
        RaoResult finalRaoResult = raoResult;

        double initialCost = initialResult.getCost();
        double initialFunctionalCost = initialResult.getFunctionalCost();
        double initialVirtualCost = initialResult.getVirtualCost();
        Instant lastInstant = crac.getLastInstant();
        double finalCost = finalRaoResult.getExtension(CostResult.class).getCost(lastInstant);
        double finalFunctionalCost = finalRaoResult.getExtension(CostResult.class).getFunctionalCost(lastInstant);
        double finalVirtualCost = finalRaoResult.getExtension(CostResult.class).getVirtualCost(lastInstant);

        if (handleCostIncrease && finalCost > initialCost + EPSILON) {
            CastorReports.reportRaoIncreasedOverallCost(optimizationReportNode, initialCost, initialFunctionalCost, initialVirtualCost, finalCost, finalFunctionalCost, finalVirtualCost);
            // log results
            MostLimitingElementsReports.reportBusinessMostLimitingElements(
                optimizationReportNode,
                initialResult,
                initialResult,
                objectiveFunctionParameters.getType(),
                flowUnit,
                NUMBER_LOGGED_ELEMENTS_END_RAO
            );
            String executionDetails = secondPreventiveRan
                ? OptimizationStepsExecuted.SECOND_PREVENTIVE_FELLBACK_TO_INITIAL_SITUATION
                : OptimizationStepsExecuted.FIRST_PREVENTIVE_FELLBACK_TO_INITIAL_SITUATION;
            // FIXME: initialResult might have been filtered if a curative failure occurred during 2P
            finalRaoResult = RaoResultGenerator.empty(crac, executionDetails, initialResult, raoParameters);

            finalCost = initialCost;
            finalFunctionalCost = initialFunctionalCost;
            finalVirtualCost = initialVirtualCost;
        }

        // Log costs before and after RAO
        CastorReports.reportCostsBeforeAndAfterRao(
            optimizationReportNode,
            initialCost,
            initialFunctionalCost,
            initialVirtualCost,
            initialResult,
            finalCost,
            finalFunctionalCost,
            finalVirtualCost,
            finalRaoResult,
            crac.getLastInstant()
        );

        return CompletableFuture.completedFuture(finalRaoResult);
    }

    private OptimizationResult optimizePreventivePerimeter(final RaoRunContext context,
                                                           final PrePerimeterResult initialResult,
                                                           final ReportNode preventivePerimeterOptimReportNode) {
        StateTree stateTree = context.getStateTree();

        PreventiveOptimizationPerimeter optPerimeter = PreventiveOptimizationPerimeter.buildFromBasecaseScenario(
            stateTree.getBasecaseScenario(),
            crac,
            network,
            raoParameters,
            initialResult,
            preventivePerimeterOptimReportNode
        );

        SearchTreeParameters searchTreeParameters = buildSearchTreeParameters(
            raoParameters, TreeParameters.buildForPreventivePerimeter(raoParameters), crac, network,
            stateTree.getOperatorsNotSharingCras(), preventivePerimeterOptimReportNode);

        Set<NetworkAction> preSolveCombination = Set.of();
        if (context.isPreSolveEnabled() && SearchTreeRaoPreSolveParameters.getMaxPreventiveSearchTreeDepth(raoParameters) > 0) {
            preSolveCombination = runPreventivePreSolve(context, preventivePerimeterOptimReportNode);
            injectPreSolveCombination(searchTreeParameters, preSolveCombination,
                SearchTreeRaoPreSolveParameters.getPreventiveSolutionUsage(raoParameters));
        }

        Set<State> statesToOptimize = new HashSet<>(optPerimeter.getMonitoredStates());
        statesToOptimize.add(optPerimeter.getMainOptimizationState());

        ObjectiveFunction objectiveFunction = ObjectiveFunction.build(
            optPerimeter.getFlowCnecs(),
            optPerimeter.getLoopFlowCnecs(),
            initialResult,
            initialResult,
            Collections.emptySet(),
            raoParameters,
            statesToOptimize
        );
        LoadFlowParameters loadFlowParameters = loadFlowParametersOf(searchTreeParameters);
        CounterTradeRuntimeData counterTradeRuntimeData = RaoUtil.computeCounterTradeRuntimeData(
                crac,
                network,
                loadFlowParameters,
                LoadFlowAndSensitivityParameters.getLoadFlowProvider(raoParameters),
                preventivePerimeterOptimReportNode);

        context.setCounterTradeRuntimeData(counterTradeRuntimeData);
        OptimizationResult optResult = runSearchTree(network, optPerimeter, objectiveFunction,
            initialResult, initialResult, counterTradeRuntimeData, new AppliedRemedialActions(), context.getMainSolve().getToolProvider(), crac.getOutageInstant(), searchTreeParameters,
            true, preventivePerimeterOptimReportNode, raoInterrupter);
        if (!preSolveCombination.isEmpty()) {
            CastorReports.reportDcPreSolveCombinationRetained(preventivePerimeterOptimReportNode, optResult.getActivatedNetworkActions().containsAll(preSolveCombination));
        }
        applyRemedialActions(network, optResult, crac.getPreventiveState());
        return optResult;
    }

    /**
     * obtain the lod flow parameters for the load flow computation needed to determine the initial border exchanges
     */
    static LoadFlowParameters loadFlowParametersOf(SearchTreeParameters searchTreeParameters) {
        return searchTreeParameters.getLoadFlowAndSensitivityParameters()
                .map(parameters -> parameters.getSensitivityWithLoadFlowParameters().getLoadFlowParameters())
                .orElseGet(LoadFlowParameters::new);
    }

    /**
     * Run a smaller DC search tree to get a network action combination C to hint/force into the AC search above.
     */
    private Set<NetworkAction> runPreventivePreSolve(final RaoRunContext context, final ReportNode reportNode) {
        StateTree stateTree = context.getStateTree();
        SearchTreeRunContext presolve = context.getPresolve();
        RaoParameters preSolveRaoParameters = presolve.getRaoParameters();
        PrePerimeterResult preSolveInitialOutput = presolve.getInitialOutput();

        PreventiveOptimizationPerimeter preSolveOptPerimeter = PreventiveOptimizationPerimeter.buildFromBasecaseScenario(
            stateTree.getBasecaseScenario(), crac, network, preSolveRaoParameters, preSolveInitialOutput, reportNode);

        SearchTreeParameters preSolveSearchTreeParameters = buildSearchTreeParameters(
            preSolveRaoParameters, TreeParameters.buildForPreventivePerimeterPreSolve(preSolveRaoParameters), crac, network,
            stateTree.getOperatorsNotSharingCras(), reportNode);

        Set<State> preSolveStatesToOptimize = new HashSet<>(preSolveOptPerimeter.getMonitoredStates());
        preSolveStatesToOptimize.add(preSolveOptPerimeter.getMainOptimizationState());

        ObjectiveFunction preSolveObjectiveFunction = ObjectiveFunction.build(
            preSolveOptPerimeter.getFlowCnecs(),
            preSolveOptPerimeter.getLoopFlowCnecs(),
            preSolveInitialOutput,
            preSolveInitialOutput,
            Collections.emptySet(),
            preSolveRaoParameters,
            preSolveStatesToOptimize
        );

        OptimizationResult preSolveResult = runSearchTree(network, preSolveOptPerimeter, preSolveObjectiveFunction,
            preSolveInitialOutput, preSolveInitialOutput, new AppliedRemedialActions(), presolve.getToolProvider(), crac.getOutageInstant(),
            preSolveSearchTreeParameters, false, reportNode, raoInterrupter);
        CastorReports.reportDcPreSolveProposal(reportNode, preSolveResult.getActivatedNetworkActions());
        return preSolveResult.getActivatedNetworkActions();
    }
}
