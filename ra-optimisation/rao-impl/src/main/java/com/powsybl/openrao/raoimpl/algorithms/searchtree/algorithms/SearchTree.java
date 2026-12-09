/*
 * Copyright (c) 2019, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.algorithms.searchtree.algorithms;

import com.google.common.hash.Hashing;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.contingency.Contingency;
import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.cnec.FlowCnec;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.openrao.raoapi.parameters.RaoParameters;
import com.powsybl.openrao.raoimpl.algorithms.searchtree.inputs.SearchTreeInput;
import com.powsybl.openrao.raoimpl.algorithms.searchtree.parameters.SearchTreeParameters;
import com.powsybl.openrao.raoimpl.commons.LogicalNetworkState;
import com.powsybl.openrao.raoimpl.commons.MdcAwareForkJoinPool;
import com.powsybl.openrao.raoimpl.commons.NetworkActionCombination;
import com.powsybl.openrao.raoimpl.commons.RaoUtil;
import com.powsybl.openrao.raoimpl.commons.SensitivityComputer;
import com.powsybl.openrao.raoimpl.commons.optimizationperimeters.GlobalOptimizationPerimeter;
import com.powsybl.openrao.raoimpl.commons.optimizationperimeters.OptimizationPerimeter;
import com.powsybl.openrao.raoimpl.commons.parameters.TreeParameters;
import com.powsybl.openrao.raoimpl.reports.MostLimitingElementsReports;
import com.powsybl.openrao.raoimpl.reports.OptimizationSummaryReports;
import com.powsybl.openrao.raoimpl.reports.SearchTreeReports;
import com.powsybl.openrao.raoimpl.reports.VirtualCostReports;
import com.powsybl.openrao.raoimpl.result.api.OptimizationResult;
import com.powsybl.openrao.raoimpl.result.api.PrePerimeterResult;
import com.powsybl.openrao.raoimpl.result.api.RangeActionActivationResult;
import com.powsybl.openrao.raoimpl.result.impl.RangeActionActivationResultImpl;
import com.powsybl.openrao.sensitivityanalysis.AppliedRemedialActions;
import com.powsybl.openrao.sensitivityanalysis.OperatorStrategySupport;
import com.powsybl.openrao.sensitivityanalysis.SystematicSensitivityResult;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.atomic.AtomicInteger;

import static com.powsybl.openrao.commons.logs.OpenRaoLoggerProvider.TECHNICAL_LOGS;
import static com.powsybl.openrao.raoapi.parameters.extensions.LoadFlowAndSensitivityParameters.getSensitivityProvider;
import static com.powsybl.openrao.raoapi.parameters.extensions.LoadFlowAndSensitivityParameters.getSensitivityWithLoadFlowParameters;
import static com.powsybl.openrao.raoimpl.commons.RaoUtil.getNumberOfConnectedComponent;

/**
 * The "tree" is one of the core object of the search-tree algorithm.
 * It aims at finding a good combination of Network Actions.
 * <p>
 * The tree is composed of leaves which evaluate the impact of Network Actions,
 * one by one. The tree is orchestrating the leaves : it looks for a smart
 * routing among the leaves in order to converge as quickly as possible to a local
 * minimum of the objective function.
 * <p>
 * The leaves of a same depth can be evaluated simultaneously.
 *
 * @author Joris Mancini {@literal <joris.mancini at rte-france.com>}
 * @author Baptiste Seguinot {@literal <baptiste.seguinot at rte-france.com>}
 */
public class SearchTree {
    private static final double EPSILON = 1e-6;
    private static final int NUMBER_LOGGED_ELEMENTS_DURING_TREE = 2;
    private static final int NUMBER_LOGGED_ELEMENTS_END_TREE = 5;

    /**
     * attribute defined in constructor of the search tree class
     */

    /**
     * System property to set to false to always apply the network actions of the leaves on the network
     */

    private final SearchTreeInput input;
    private final SearchTreeParameters parameters;
    private final boolean verbose;

    /**
     * attribute defined and used within the class
     */

    private final boolean purelyVirtual;
    private final SearchTreeBloomer bloomer;
    private final ReportNode reportNode;

    private Leaf rootLeaf;
    private Leaf optimalLeaf;
    private Leaf previousDepthOptimalLeaf;
    private Integer initialNumberOfConnectedComponent;
    // state of the network before the optimization of the perimeter, as given to the leaves: the remedial actions of
    // the leaves are not applied on the network, the sensitivity analyses simulate them
    private final LogicalNetworkState leavesPrePerimeterNetworkState;

    private Optional<NetworkActionCombination> combinationFulfillingStopCriterion = Optional.empty();

    // above this number of contingencies in the perimeter, each leaf has its own sensitivity analysis
    private static final int MAX_CONTINGENCIES_TO_EVALUATE_LEAVES_TOGETHER = 5;

    // leaves of the depth which is being explored, evaluated together (see preEvaluateLeaves)
    private final Map<NetworkActionCombination, PreEvaluatedLeaf> preEvaluatedLeaves = Collections.synchronizedMap(new IdentityHashMap<>());

    public SearchTree(final SearchTreeInput input,
                      final SearchTreeParameters parameters,
                      final boolean verbose,
                      final ReportNode reportNode) {
        // inputs
        this.input = input;
        this.parameters = parameters;
        this.verbose = verbose;
        this.reportNode = reportNode;

        // build from inputs
        this.purelyVirtual = input.getOptimizationPerimeter().getOptimizedFlowCnecs().isEmpty();
        this.bloomer = new SearchTreeBloomer(input, parameters, this::getBloomingNetworkState);
        checkRemedialActionsCanBeSimulated();
        this.leavesPrePerimeterNetworkState = input.getNetworkState() != null ? input.getNetworkState().withSetpointsNotAppliedOnNetwork() : null;
        this.initialNumberOfConnectedComponent = null;
        if (!parameters.getNetworkActionParameters().isAllowElectricalIslandCreation()) {
            // the network is only read when the state does not know the topology, i.e. outside of Castor
            this.initialNumberOfConnectedComponent = input.getNetworkState() != null && input.getNetworkState().knowsTopology()
                ? input.getNetworkState().getConnectedComponentCount(Optional.empty())
                : getNumberOfConnectedComponent(input.getNetwork());
        }
    }

    public CompletableFuture<OptimizationResult> run() {
        // The network is not modified by the search tree: the remedial actions of the leaves are simulated by the
        // sensitivity analyses. All the leaves work on the same network, in the same variant.
        initLeaves(input);

        TECHNICAL_LOGS.debug("Evaluating root leaf");

        rootLeaf.evaluate(input.getObjectiveFunction(), getSensitivityComputerForEvaluation(true, reportNode), reportNode);
        if (rootLeaf.getStatus().equals(Leaf.Status.ERROR)) {
            SearchTreeReports.reportCouldNotEvaluateLeaf(reportNode, verbose, rootLeaf);
            reportOptimizationSummary(rootLeaf);
            rootLeaf.finalizeOptimization();

            return CompletableFuture.completedFuture(rootLeaf);
        } else if (stopCriterionReached(rootLeaf)) {
            SearchTreeReports.reportStopCriterionReachedOnLeaf(reportNode, verbose, rootLeaf);
            reportMostLimitingElementsWithVerbose(rootLeaf, NUMBER_LOGGED_ELEMENTS_END_TREE);
            reportOptimizationSummary(rootLeaf);
            rootLeaf.finalizeOptimization();
            return CompletableFuture.completedFuture(rootLeaf);
        }

        SearchTreeReports.reportRootLeaf(reportNode, false, rootLeaf);
        reportTechnicalMostLimitingElements(rootLeaf, NUMBER_LOGGED_ELEMENTS_DURING_TREE);

        SearchTreeReports.reportLinearOptimizationOnRootLeaf(reportNode);
        optimizeLeaf(rootLeaf, reportNode);

        SearchTreeReports.reportRootLeaf(reportNode, verbose, rootLeaf);
        SearchTreeReports.reportRangeActions(reportNode, optimalLeaf, input.getOptimizationPerimeter());
        reportMostLimitingElementsWithVerbose(optimalLeaf, NUMBER_LOGGED_ELEMENTS_DURING_TREE);
        reportVirtualCostInformation(reportNode, rootLeaf, false);

        if (stopCriterionReached(rootLeaf)) {
            reportOptimizationSummary(rootLeaf);
            rootLeaf.finalizeOptimization();
            return CompletableFuture.completedFuture(rootLeaf);
        }

        iterateOnTree();

        SearchTreeReports.reportSearchTreeRaoCompletedWithStatus(reportNode, optimalLeaf.getSensitivityStatus());

        SearchTreeReports.reportBestLeaf(reportNode, optimalLeaf);
        SearchTreeReports.reportBestLeafRangeActions(reportNode, optimalLeaf, input.getOptimizationPerimeter());
        reportTechnicalMostLimitingElements(optimalLeaf, NUMBER_LOGGED_ELEMENTS_END_TREE);

        reportOptimizationSummary(optimalLeaf);
        optimalLeaf.finalizeOptimization();
        return CompletableFuture.completedFuture(optimalLeaf);
    }

    void initLeaves(SearchTreeInput input) {
        rootLeaf = makeLeaf(input.getOptimizationPerimeter(), input.getNetwork(), input.getPrePerimeterResult(), input.getPreOptimizationAppliedRemedialActions());
        optimalLeaf = rootLeaf;
        previousDepthOptimalLeaf = rootLeaf;
    }

    /**
     * State of the network on which the impact of the network actions is evaluated when blooming: the state before
     * the optimization of the perimeter, on which the range actions optimized on the root leaf are applied (as the
     * root leaf is optimized on the network of the search tree).
     */
    private LogicalNetworkState getBloomingNetworkState() {
        LogicalNetworkState networkState = input.getNetworkState();
        if (rootLeaf == null || !rootLeaf.getStatus().equals(Leaf.Status.OPTIMIZED)) {
            return networkState;
        }
        return networkState.withSetpoints(rootLeaf.getOptimizedSetpointsOnState(input.getOptimizationPerimeter().getMainOptimizationState()));
    }

    Leaf makeLeaf(OptimizationPerimeter optimizationPerimeter, Network network, PrePerimeterResult prePerimeterOutput, AppliedRemedialActions appliedRemedialActionsInSecondaryStates) {
        return new Leaf(optimizationPerimeter, network, leavesPrePerimeterNetworkState, prePerimeterOutput, appliedRemedialActionsInSecondaryStates);
    }

    private void iterateOnTree() {
        int depth = 0;
        boolean hasImproved = true;
        if (input.getOptimizationPerimeter().getNetworkActions().isEmpty()) {
            SearchTreeReports.reportNoNetworkActionAvailable(reportNode, verbose);
            return;
        }

        int leavesInParallel = Math.min(input.getOptimizationPerimeter().getNetworkActions().size(), parameters.getTreeParameters().leavesInParallel());
        TECHNICAL_LOGS.debug("Evaluating {} leaves in parallel", leavesInParallel);
        // The leaves evaluated in parallel all read the same network, which nobody modifies: neither open-rao (the
        // remedial actions are simulated) nor the sensitivity provider (it works on a hypothetical topology). What
        // the network computes lazily is made available first.
        warmUpNetwork(input.getNetwork());
        ForkJoinPool leavesExecutor = makeLeavesExecutor(leavesInParallel);
        try {
            while (depth < parameters.getTreeParameters().maximumSearchDepth() && hasImproved && !stopCriterionReached(optimalLeaf)) {
                final int depthForLogs = depth + 1;
                final ReportNode searchDepthReportNode = SearchTreeReports.reportSearchDepth(reportNode, depthForLogs);
                previousDepthOptimalLeaf = optimalLeaf;
                updateOptimalLeafWithNextDepthBestLeaf(leavesExecutor, depth == 0, searchDepthReportNode);
                hasImproved = previousDepthOptimalLeaf != optimalLeaf; // It means this depth evaluation has improved the global cost
                if (hasImproved) {
                    SearchTreeReports.reportSearchDepthEnd(depthForLogs);

                    SearchTreeReports.reportSearchDepthBestLeaf(reportNode, verbose, depthForLogs, optimalLeaf);
                    SearchTreeReports.reportSearchDepthBestLeafRangeActions(reportNode, depthForLogs, optimalLeaf, input.getOptimizationPerimeter());
                    reportMostLimitingElementsWithVerbose(optimalLeaf, NUMBER_LOGGED_ELEMENTS_DURING_TREE);
                } else {
                    SearchTreeReports.reportNoBetterResultFoundInSearchDepth(reportNode, verbose, depthForLogs);
                }
                depth += 1;
                if (depth >= parameters.getTreeParameters().maximumSearchDepth()) {
                    SearchTreeReports.reportMaxSearchDepthReached(reportNode, verbose);
                }
            }
        } catch (InterruptedException e) {
            TECHNICAL_LOGS.warn("A computation thread was interrupted");
            Thread.currentThread().interrupt();
        } finally {
            leavesExecutor.shutdown();
        }
    }

    /**
     * Evaluate all the leaves, in parallel, on the same network
     */
    private void updateOptimalLeafWithNextDepthBestLeaf(final ForkJoinPool leavesExecutor, final boolean firstDepth, final ReportNode reportNode) throws InterruptedException {

        TreeSet<NetworkActionCombination> naCombinationsSorted = new TreeSet<>(this::deterministicNetworkActionCombinationComparison);
        List<NetworkActionCombination> forcedCombinations = parameters.getNetworkActionParameters().getForcedCombinations();
        if (firstDepth && !forcedCombinations.isEmpty()) {
            naCombinationsSorted.addAll(forcedCombinations);
        } else {
            naCombinationsSorted.addAll(bloomer.bloom(optimalLeaf, input.getOptimizationPerimeter().getNetworkActions(), reportNode));
        }
        int numberOfCombinations = naCombinationsSorted.size();

        if (naCombinationsSorted.isEmpty()) {
            SearchTreeReports.reportNoMoreNetworkActionAvailable(reportNode);
            return;
        } else {
            SearchTreeReports.reportLeavesToEvaluate(reportNode, numberOfCombinations);
        }
        AtomicInteger remainingLeaves = new AtomicInteger(numberOfCombinations);
        String workingVariantId = input.getNetwork().getVariantManager().getWorkingVariantId();
        preEvaluateLeaves(naCombinationsSorted, reportNode);
        List<ForkJoinTask<Object>> tasks = naCombinationsSorted.stream().map(naCombination -> {
                final ReportNode leafOptimizationReportNode = SearchTreeReports.reportLeafOptimization(reportNode, verbose, naCombination.getConcatenatedId());
                return leavesExecutor.submit(() -> optimizeOneLeaf(workingVariantId, naCombination, remainingLeaves, leafOptimizationReportNode));
            }
        ).toList();
        for (ForkJoinTask<Object> task : tasks) {
            try {
                task.get();
            } catch (ExecutionException e) {
                throw new OpenRaoException(e);
            }
        }
    }

    /**
     * A leaf which has been created, and whose sensitivity analysis has been run, with the other leaves of its depth.
     */
    private record PreEvaluatedLeaf(Leaf leaf, boolean shouldRangeActionBeRemoved, SystematicSensitivityResult sensitivityResult) {
    }

    /**
     * When the perimeter has few contingencies (a curative perimeter has one), most of the time of the sensitivity
     * analysis of a leaf is spent preparing it (model of the sensitivity provider, factors, connectivity), which is the
     * same for all the leaves: the leaves of the depth are evaluated in one analysis, each one being a situation with
     * its own simulated remedial actions. The leaves are then processed as usual, in parallel and in the same order,
     * with their sensitivity result already available.
     */
    private void preEvaluateLeaves(Collection<NetworkActionCombination> naCombinations, ReportNode reportNode) {
        preEvaluatedLeaves.clear();
        if (naCombinations.size() < 2 || !areLeavesEvaluatedTogether()) {
            return;
        }
        Network network = input.getNetwork();
        Map<Boolean, List<NetworkActionCombination>> combinationsByRangeActionRemoval = new LinkedHashMap<>();
        Map<NetworkActionCombination, Leaf> leaves = new IdentityHashMap<>();
        for (NetworkActionCombination naCombination : naCombinations) {
            try {
                boolean shouldRangeActionBeRemoved = bloomer.shouldRangeActionsBeRemovedToApplyNa(naCombination, optimalLeaf);
                leaves.put(naCombination, createChildLeaf(network, naCombination, shouldRangeActionBeRemoved));
                combinationsByRangeActionRemoval.computeIfAbsent(shouldRangeActionBeRemoved, k -> new ArrayList<>()).add(naCombination);
            } catch (OpenRaoException e) {
                // the leaf cannot be created: it is reported when the leaf is processed
            }
        }
        combinationsByRangeActionRemoval.forEach((shouldRangeActionBeRemoved, combinations) ->
            preEvaluateLeaves(combinations, shouldRangeActionBeRemoved, leaves, reportNode));
    }

    private void preEvaluateLeaves(List<NetworkActionCombination> combinations, boolean shouldRangeActionBeRemoved,
                                   Map<NetworkActionCombination, Leaf> leaves, ReportNode reportNode) {
        if (combinations.size() < 2) {
            return;
        }
        List<LogicalNetworkState> evaluationNetworkStates = new ArrayList<>();
        for (NetworkActionCombination combination : combinations) {
            LogicalNetworkState evaluationNetworkState = leaves.get(combination).getEvaluationNetworkState();
            if (evaluationNetworkState == null) {
                return;
            }
            evaluationNetworkStates.add(evaluationNetworkState);
        }
        SensitivityComputer sensitivityComputer = getSensitivityComputerForEvaluation(shouldRangeActionBeRemoved, reportNode);
        Optional<List<SystematicSensitivityResult>> results = sensitivityComputer.computeOnStates(input.getNetwork(), evaluationNetworkStates);
        if (results.isPresent()) {
            for (int i = 0; i < combinations.size(); i++) {
                NetworkActionCombination combination = combinations.get(i);
                preEvaluatedLeaves.put(combination, new PreEvaluatedLeaf(leaves.get(combination), shouldRangeActionBeRemoved, results.get().get(i)));
            }
        }
    }

    /**
     * With many contingencies, the analysis of a leaf is dominated by the computation of its states, which the leaves
     * evaluated in parallel share between threads: they are kept separate.
     */
    private boolean areLeavesEvaluatedTogether() {
        if (input.getToolProvider() == null) {
            return false;
        }
        long contingencyCount = input.getOptimizationPerimeter().getFlowCnecs().stream()
            .map(FlowCnec::getState)
            .filter(Objects::nonNull)
            .map(State::getContingency)
            .flatMap(Optional::stream)
            .map(Contingency::getId)
            .distinct()
            .count();
        return contingencyCount <= MAX_CONTINGENCIES_TO_EVALUATE_LEAVES_TOGETHER;
    }

    private Object optimizeOneLeaf(final String workingVariantId,
                                   final NetworkActionCombination naCombination,
                                   final AtomicInteger remainingLeaves,
                                   final ReportNode reportNode) throws InterruptedException {
        // every leaf reads the same network, which is never modified
        Network network = input.getNetwork();
        network.getVariantManager().setWorkingVariant(workingVariantId);
        try {
            if (combinationFulfillingStopCriterion.isEmpty() || deterministicNetworkActionCombinationComparison(naCombination, combinationFulfillingStopCriterion.get()) < 0) {
                boolean shouldRangeActionBeRemoved = bloomer.shouldRangeActionsBeRemovedToApplyNa(naCombination, optimalLeaf);
                // the set-points of the range actions the leaf starts from are not applied on the network: the leaf
                // simulates them
                optimizeNextLeafAndUpdate(naCombination, shouldRangeActionBeRemoved, network, reportNode);

            } else {
                SearchTreeReports.reportSkippingOptimization(reportNode, verbose, naCombination.getConcatenatedId());
            }
        } catch (OpenRaoException e) {
            SearchTreeReports.reportCanNotOptimizeRemedialActionCombination(reportNode, naCombination.getConcatenatedId(), e.getMessage());
        }
        SearchTreeReports.reportRemainingLeavesToEvaluate(reportNode, remainingLeaves.decrementAndGet());
        return null;
    }

    int deterministicNetworkActionCombinationComparison(NetworkActionCombination ra1, NetworkActionCombination ra2) {
        // 1. First priority given to combinations detected during RAO
        // 2. Second priority given to pre-defined combinations
        // 3. Third priority given to large combinations
        // 4. Last priority is random but deterministic
        Comparator<NetworkActionCombination> networkActionCombinationComparator =
            Comparator.<NetworkActionCombination, NetworkActionCombination>comparing(ra -> ra, this::compareIsDetectedDuringRao)
                .thenComparing(ra -> ra, this::compareIsPreDefined)
                .thenComparing(ra -> ra, this::compareSize)
                .thenComparingInt(ra -> Hashing.crc32().hashString(ra.getConcatenatedId(), StandardCharsets.UTF_8).asInt());

        return networkActionCombinationComparator.compare(ra1, ra2);
    }

    /**
     * Prioritizes the better network action combination that was detected by the RAO
     */
    private int compareIsDetectedDuringRao(NetworkActionCombination ra1, NetworkActionCombination ra2) {
        return -Boolean.compare(ra1.isDetectedDuringRao(), ra2.isDetectedDuringRao());
    }

    /**
     * Prioritizes the network action combination that pre-defined by the user
     */
    private int compareIsPreDefined(NetworkActionCombination ra1, NetworkActionCombination ra2) {
        return -Boolean.compare(this.bloomer.hasPreDefinedNetworkActionCombination(ra1), this.bloomer.hasPreDefinedNetworkActionCombination(ra2));
    }

    /**
     * Prioritizes the bigger network action combination
     */
    private int compareSize(NetworkActionCombination ra1, NetworkActionCombination ra2) {
        return -Integer.compare(ra1.getNetworkActionSet().size(), ra2.getNetworkActionSet().size());
    }

    ForkJoinPool makeLeavesExecutor(int leavesInParallel) {
        return new MdcAwareForkJoinPool(leavesInParallel);
    }

    /**
     * Computes what the network computes lazily and caches (buses, connected components), so that the leaves evaluated
     * in parallel only read it.
     */
    void warmUpNetwork(Network network) {
        RaoUtil.warmUpNetwork(network);
    }

    void optimizeNextLeafAndUpdate(final NetworkActionCombination naCombination,
                                   final boolean shouldRangeActionBeRemoved,
                                   final Network network,
                                   final ReportNode reportNode) {
        Leaf leaf;
        SystematicSensitivityResult precomputedSensitivityResult = null;
        try {
            PreEvaluatedLeaf preEvaluatedLeaf = preEvaluatedLeaves.remove(naCombination);
            if (preEvaluatedLeaf != null && preEvaluatedLeaf.shouldRangeActionBeRemoved() == shouldRangeActionBeRemoved) {
                // the leaf has been created and its sensitivity analysis run with the other leaves of the depth
                leaf = preEvaluatedLeaf.leaf();
                precomputedSensitivityResult = preEvaluatedLeaf.sensitivityResult();
            } else {
                // We get initial range action results from the previous optimal leaf
                leaf = createChildLeaf(network, naCombination, shouldRangeActionBeRemoved);
            }
        } catch (OpenRaoException e) {
            Set<NetworkAction> networkActions = new HashSet<>(previousDepthOptimalLeaf.getActivatedNetworkActions());
            networkActions.addAll(naCombination.getNetworkActionSet());
            SearchTreeReports.reportCouldNotEvaluateNetworkActionCombination(reportNode, verbose, networkActions, e);
            return;
        }
        // We evaluate the leaf with taking the results of the previous optimal leaf if we do not want to update some results
        SensitivityComputer sensitivityComputer = getSensitivityComputerForEvaluation(shouldRangeActionBeRemoved, reportNode);
        if (precomputedSensitivityResult != null) {
            sensitivityComputer.setPrecomputedResult(precomputedSensitivityResult);
        }
        leaf.evaluate(input.getObjectiveFunction(), sensitivityComputer, reportNode);

        SearchTreeReports.reportEvaluatedLeaf(reportNode, verbose, leaf);
        if (!leaf.getStatus().equals(Leaf.Status.ERROR)) {
            if (!stopCriterionReached(leaf)) {
                if (combinationFulfillingStopCriterion.isPresent() && deterministicNetworkActionCombinationComparison(naCombination, combinationFulfillingStopCriterion.get()) > 0) {
                    SearchTreeReports.reportSkippingOptimization(reportNode, verbose, naCombination.getConcatenatedId());
                } else {
                    optimizeLeaf(leaf, reportNode);

                    SearchTreeReports.reportOptimizedLeaf(reportNode, verbose, leaf);
                    reportVirtualCostInformation(reportNode, leaf, true);
                }
            } else {
                SearchTreeReports.reportOptimizedLeaf(reportNode, verbose, leaf);
            }
            updateOptimalLeaf(leaf, naCombination, reportNode);
        } else {
            SearchTreeReports.reportCouldNotEvaluateLeaf(reportNode, verbose, leaf);
        }
    }

    Leaf createChildLeaf(Network network, NetworkActionCombination naCombination, boolean shouldRangeActionBeRemoved) throws OpenRaoException {
        return new Leaf(
            input.getOptimizationPerimeter(),
            network,
            leavesPrePerimeterNetworkState,
            previousDepthOptimalLeaf.getActivatedNetworkActions(),
            naCombination,
            shouldRangeActionBeRemoved ? new RangeActionActivationResultImpl(input.getPrePerimeterResult()) : previousDepthOptimalLeaf.getRangeActionActivationResult(),
            input.getPrePerimeterResult(),
            shouldRangeActionBeRemoved ? input.getPreOptimizationAppliedRemedialActions() : getPreviousDepthAppliedRemedialActionsBeforeNewLeafEvaluation(previousDepthOptimalLeaf),
            parameters.getNetworkActionParameters().isAllowElectricalIslandCreation(),
            initialNumberOfConnectedComponent);
    }

    /**
     * The remedial actions of the leaves are simulated by the sensitivity analyses, never applied on the network: the
     * sensitivity provider must support all the remedial actions of the perimeter.
     */
    private void checkRemedialActionsCanBeSimulated() {
        if (input.getNetworkState() == null || input.getToolProvider() == null || input.getToolProvider().getRaoParameters() == null) {
            // outside of a RAO (unit tests): nothing to check against
            return;
        }
        RaoParameters raoParameters = input.getToolProvider().getRaoParameters();
        String sensitivityProvider = getSensitivityProvider(raoParameters);
        for (NetworkAction networkAction : input.getOptimizationPerimeter().getNetworkActions()) {
            if (!OperatorStrategySupport.canSimulate(List.of(networkAction), input.getNetwork(), sensitivityProvider, getSensitivityWithLoadFlowParameters(raoParameters))) {
                throw new OpenRaoException(String.format("The sensitivity provider %s cannot simulate the network action %s", sensitivityProvider, networkAction.getId()));
            }
        }
        for (RangeAction<?> rangeAction : input.getOptimizationPerimeter().getRangeActions()) {
            Map<RangeAction<?>, Double> setpoint = Map.of(rangeAction, input.getNetworkState().getSetpoint(rangeAction));
            if (!OperatorStrategySupport.canSimulate(setpoint, input.getNetwork(), sensitivityProvider, getSensitivityWithLoadFlowParameters(raoParameters))) {
                throw new OpenRaoException(String.format("The sensitivity provider %s cannot simulate the range action %s", sensitivityProvider, rangeAction.getId()));
            }
        }
    }

    private void optimizeLeaf(final Leaf leaf, final ReportNode reportNode) {
        if (!input.getOptimizationPerimeter().getRangeActions().isEmpty()) {
            leaf.optimize(input, parameters, reportNode);
            if (!leaf.getStatus().equals(Leaf.Status.OPTIMIZED)) {
                SearchTreeReports.reportFailedToOptimizeLeaf(reportNode, verbose, leaf);
            }
        } else {
            SearchTreeReports.reportNoRangeActionToOptimize(reportNode);
        }
    }

    private SensitivityComputer getSensitivityComputerForEvaluation(final boolean isRootLeaf, final ReportNode reportNode) {

        SensitivityComputer.SensitivityComputerBuilder sensitivityComputerBuilder = SensitivityComputer.create(reportNode)
            .withToolProvider(input.getToolProvider())
            .withCnecs(input.getOptimizationPerimeter().getFlowCnecs())
            .withRangeActions(input.getOptimizationPerimeter().getRangeActions())
            .withOutageInstant(input.getOutageInstant());

        if (isRootLeaf) {
            sensitivityComputerBuilder.withAppliedRemedialActions(input.getPreOptimizationAppliedRemedialActions());
        } else {
            sensitivityComputerBuilder.withAppliedRemedialActions(getPreviousDepthAppliedRemedialActionsBeforeNewLeafEvaluation(previousDepthOptimalLeaf));
        }

        if (parameters.getObjectiveFunction().relativePositiveMargins()) {
            if (parameters.getMaxMinRelativeMarginParameters().getPtdfApproximation().shouldUpdatePtdfWithTopologicalChange()) {
                sensitivityComputerBuilder.withPtdfsResults(input.getToolProvider().getAbsolutePtdfSumsComputation(), input.getOptimizationPerimeter().getFlowCnecs());
            } else {
                sensitivityComputerBuilder.withPtdfsResults(input.getInitialFlowResult());
            }
        }

        if (parameters.getLoopFlowParametersExtension() != null) {
            if (parameters.getLoopFlowParametersExtension().getPtdfApproximation().shouldUpdatePtdfWithTopologicalChange()) {
                sensitivityComputerBuilder.withCommercialFlowsResults(input.getToolProvider().getLoopFlowComputation(), input.getOptimizationPerimeter().getLoopFlowCnecs());
            } else {
                sensitivityComputerBuilder.withCommercialFlowsResults(input.getInitialFlowResult());
            }
        }

        return sensitivityComputerBuilder.build();
    }

    private synchronized void updateOptimalLeaf(final Leaf leaf,
                                                final NetworkActionCombination networkActionCombination,
                                                final ReportNode reportNode) {
        if (improvedEnough(leaf)) {
            // nominal case: stop criterion hasn't been reached yet
            if (combinationFulfillingStopCriterion.isEmpty() && leaf.getCost() < optimalLeaf.getCost()) {
                optimalLeaf = leaf;
                if (stopCriterionReached(leaf)) {
                    SearchTreeReports.reportStopCriterionReached(reportNode);
                    combinationFulfillingStopCriterion = Optional.of(networkActionCombination);
                }
            }
            // special case: stop criterion has been reached
            if (combinationFulfillingStopCriterion.isPresent()
                && stopCriterionReached(leaf)
                && deterministicNetworkActionCombinationComparison(networkActionCombination, combinationFulfillingStopCriterion.get()) < 0) {
                optimalLeaf = leaf;
                combinationFulfillingStopCriterion = Optional.of(networkActionCombination);
            }
        }
    }

    /**
     * This method evaluates stop criterion on the leaf.
     *
     * @param leaf Leaf to evaluate.
     * @return True if the stop criterion has been reached on this leaf.
     */
    private boolean stopCriterionReached(final Leaf leaf) {
        if (leaf.getVirtualCost() > EPSILON) {
            return false;
        }
        if (purelyVirtual && leaf.getVirtualCost() < EPSILON) {
            TECHNICAL_LOGS.debug("Perimeter is purely virtual and virtual cost is zero. Exiting search tree.");
            return true;
        }
        return costSatisfiesStopCriterion(leaf.getCost(), parameters);
    }

    /**
     * Returns true if a given cost value satisfies the stop criterion
     */
    public static boolean costSatisfiesStopCriterion(double cost, SearchTreeParameters parameters) {
        if (parameters.getObjectiveFunction().costOptimization()) {
            return cost < EPSILON;
        } else if (parameters.getTreeParameters().stopCriterion().equals(TreeParameters.StopCriterion.MIN_OBJECTIVE)) {
            return false;
        } else if (parameters.getTreeParameters().stopCriterion().equals(TreeParameters.StopCriterion.AT_TARGET_OBJECTIVE_VALUE)) {
            return cost < parameters.getTreeParameters().targetObjectiveValue();
        } else {
            throw new OpenRaoException("Unexpected stop criterion: " + parameters.getTreeParameters().stopCriterion());
        }
    }

    /**
     * This method checks if the leaf's cost respects the minimum impact thresholds
     * (absolute and relative) compared to the previous depth's optimal leaf.
     *
     * @param leaf Leaf that has to be compared with the optimal leaf.
     * @return True if the leaf cost diminution is enough compared to optimal leaf.
     */
    private boolean improvedEnough(final Leaf leaf) {
        double relativeImpact = Math.max(parameters.getNetworkActionParameters().getRelativeNetworkActionMinimumImpactThreshold(), 0);
        double absoluteImpact = Math.max(parameters.getNetworkActionParameters().getAbsoluteNetworkActionMinimumImpactThreshold(), 0);

        double previousDepthBestCost = previousDepthOptimalLeaf.getCost();
        double newCost = leaf.getCost();

        if (previousDepthBestCost > newCost && stopCriterionReached(leaf)) {
            return true;
        }

        return previousDepthBestCost - absoluteImpact > newCost // enough absolute impact
            && (1 - Math.signum(previousDepthBestCost) * relativeImpact) * previousDepthBestCost > newCost; // enough relative impact
    }

    private AppliedRemedialActions getPreviousDepthAppliedRemedialActionsBeforeNewLeafEvaluation(RangeActionActivationResult previousDepthRangeActionActivations) {
        AppliedRemedialActions alreadyAppliedRa = input.getPreOptimizationAppliedRemedialActions().copy();
        if (input.getOptimizationPerimeter() instanceof GlobalOptimizationPerimeter) {
            input.getOptimizationPerimeter().getRangeActionsPerState().entrySet().stream()
                .filter(e -> !e.getKey().equals(input.getOptimizationPerimeter().getMainOptimizationState()))
                .forEach(e -> e.getValue().stream()
                    .filter(ra -> previousDepthRangeActionActivations.getActivatedRangeActions(e.getKey()).contains(ra))
                    .forEach(ra -> alreadyAppliedRa.addAppliedRangeAction(
                        e.getKey(),
                        ra,
                        previousDepthRangeActionActivations.getOptimizedSetpoint(ra, e.getKey())
                    )));
        }
        return alreadyAppliedRa;
    }

    private void reportVirtualCostInformation(final ReportNode reportNode, final Leaf rootLeaf, final boolean optimized) {
        VirtualCostReports.reportVirtualCostInformation(reportNode, verbose, rootLeaf, parameters.getFlowUnit(), previousDepthOptimalLeaf.getFunctionalCost(), parameters, optimized);
    }

    private void reportTechnicalMostLimitingElements(final Leaf rootLeaf, final int numberLoggedElementsDuringTree) {
        MostLimitingElementsReports.reportTechnicalMostLimitingElements(reportNode, rootLeaf, rootLeaf, parameters.getObjectiveFunction(), parameters.getFlowUnit(), numberLoggedElementsDuringTree);
    }

    private void reportOptimizationSummary(final Leaf leaf) {
        OptimizationSummaryReports.reportOptimizationSummary(reportNode, leaf, input, rootLeaf.getPreOptimObjectiveFunctionResult());
        VirtualCostReports.reportVirtualCostInformation(reportNode, verbose, leaf, parameters.getFlowUnit(), previousDepthOptimalLeaf.getFunctionalCost(), parameters, false);
    }

    private void reportMostLimitingElementsWithVerbose(final Leaf leaf, final int numberLoggedElementsDuringTree) {
        if (verbose) {
            MostLimitingElementsReports.reportBusinessMostLimitingElements(reportNode, leaf, leaf, parameters.getObjectiveFunction(), parameters.getFlowUnit(), numberLoggedElementsDuringTree);
        } else {
            reportTechnicalMostLimitingElements(leaf, numberLoggedElementsDuringTree);
        }
    }
}
