/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.monitoring;

import com.powsybl.action.Action;
import com.powsybl.computation.ComputationManager;
import com.powsybl.contingency.Contingency;
import com.powsybl.contingency.ContingencyContext;
import com.powsybl.contingency.strategy.OperatorStrategy;
import com.powsybl.contingency.strategy.condition.TrueCondition;
import com.powsybl.iidm.network.Network;
import com.powsybl.loadflow.LoadFlowParameters;
import com.powsybl.loadflow.LoadFlowResult;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.raoimpl.commons.MdcAwareForkJoinPool;
import com.powsybl.openrao.raoimpl.commons.RaoUtil;
import com.powsybl.security.PostContingencyComputationStatus;
import com.powsybl.security.SecurityAnalysis;
import com.powsybl.security.SecurityAnalysisParameters;
import com.powsybl.security.SecurityAnalysisResult;
import com.powsybl.security.SecurityAnalysisRunParameters;
import com.powsybl.security.monitor.StateMonitor;
import com.powsybl.security.results.BusResult;
import com.powsybl.security.results.NetworkResult;
import com.powsybl.security.results.OperatorStrategyResult;
import com.powsybl.security.results.PostContingencyResult;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.stream.Collectors;
import java.util.stream.DoubleStream;

import static com.powsybl.openrao.commons.logs.OpenRaoLoggerProvider.BUSINESS_WARNS;
import static com.powsybl.openrao.commons.logs.OpenRaoLoggerProvider.TECHNICAL_LOGS;

/**
 * Computes the voltages and the angles of the network after the contingency and the remedial actions of states,
 * without modifying nor copying the network: the contingencies and the remedial actions are simulated by a security
 * analysis (the remedial actions in operator strategies), and the values are read in its results.
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
public final class MonitoringSecurityAnalysis {

    private static final String PROVIDER = "OpenLoadFlow";

    /**
     * Voltages and angles of the monitored voltage levels in the situation of a state.
     *
     * @param converged                 whether the load flow of the situation converged
     * @param busResultsPerVoltageLevel results of the buses of the monitored voltage levels which are energized
     */
    public record NetworkValues(boolean converged, Map<String, List<BusResult>> busResultsPerVoltageLevel) {

        static NetworkValues failed() {
            return new NetworkValues(false, Map.of());
        }

        public DoubleStream voltages(String voltageLevelId) {
            return busResultsPerVoltageLevel.getOrDefault(voltageLevelId, List.of()).stream().mapToDouble(BusResult::getV);
        }

        /**
         * Angles in degrees
         */
        public DoubleStream angles(String voltageLevelId) {
            return busResultsPerVoltageLevel.getOrDefault(voltageLevelId, List.of()).stream().mapToDouble(BusResult::getAngle);
        }
    }

    private MonitoringSecurityAnalysis() {
    }

    static void checkProvider(String loadFlowProvider) {
        if (!PROVIDER.equals(loadFlowProvider)) {
            // the network is never modified nor cloned: the computation needs a provider able to simulate the
            // contingencies and the remedial actions, and to give the voltages and the angles
            throw new OpenRaoException(String.format("Monitoring can only be run with %s, not with %s", PROVIDER, loadFlowProvider));
        }
    }

    /**
     * @param actionsPerState     the states to compute, with the actions (remedial actions) of their situation
     * @param voltageLevelIds     the voltage levels whose voltages and angles are needed
     * @param numberOfComputationsInParallel maximum number of security analyses run at the same time
     * @return the values of each state
     */
    static Map<State, NetworkValues> run(Network network,
                                         Map<State, List<Action>> actionsPerState,
                                         Set<String> voltageLevelIds,
                                         String provider,
                                         LoadFlowParameters loadFlowParameters,
                                         ComputationManager computationManager,
                                         int numberOfComputationsInParallel) {
        if (actionsPerState.isEmpty()) {
            return Map.of();
        }
        checkProvider(provider);
        List<Map<State, List<Action>>> batches = makeBatches(actionsPerState, Math.max(1, numberOfComputationsInParallel));
        Map<State, NetworkValues> values = new ConcurrentHashMap<>();
        if (batches.size() == 1) {
            values.putAll(runBatch(network, batches.get(0), voltageLevelIds, provider, loadFlowParameters, computationManager));
            return values;
        }
        // the analyses all read the same network, at the same time: what it computes lazily has to be computed before
        RaoUtil.warmUpNetwork(network);
        ForkJoinPool executor = new MdcAwareForkJoinPool(Math.min(batches.size(), numberOfComputationsInParallel));
        try {
            List<ForkJoinTask<?>> tasks = batches.stream()
                .<ForkJoinTask<?>>map(batch -> executor.submit(() ->
                    values.putAll(runBatch(network, batch, voltageLevelIds, provider, loadFlowParameters, computationManager))))
                .toList();
            for (ForkJoinTask<?> task : tasks) {
                task.get();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new OpenRaoException(e);
        } catch (ExecutionException e) {
            throw new OpenRaoException(e);
        } finally {
            executor.shutdown();
        }
        return values;
    }

    /**
     * The states are spread in at most {@code count} groups run in parallel. In a security analysis an action is
     * known by its id: two states whose actions have the same id but not the same content (a PST at two different
     * taps for instance) cannot be in the same analysis, so a group is itself split when needed.
     */
    private static List<Map<State, List<Action>>> makeBatches(Map<State, List<Action>> actionsPerState, int count) {
        int groupCount = Math.min(count, actionsPerState.size());
        List<List<Map<State, List<Action>>>> groups = new ArrayList<>();
        List<Map<String, Action>> lastBatchActionsOfGroups = new ArrayList<>();
        for (int i = 0; i < groupCount; i++) {
            groups.add(new ArrayList<>());
            lastBatchActionsOfGroups.add(new HashMap<>());
        }
        int index = 0;
        for (Map.Entry<State, List<Action>> e : actionsPerState.entrySet()) {
            int group = index++ % groupCount;
            List<Map<State, List<Action>>> batchesOfGroup = groups.get(group);
            Map<String, Action> lastBatchActions = lastBatchActionsOfGroups.get(group);
            boolean conflict = e.getValue().stream().anyMatch(action -> {
                Action other = lastBatchActions.get(action.getId());
                return other != null && !other.equals(action);
            });
            if (batchesOfGroup.isEmpty() || conflict) {
                batchesOfGroup.add(new LinkedHashMap<>());
                lastBatchActions.clear();
            }
            batchesOfGroup.get(batchesOfGroup.size() - 1).put(e.getKey(), e.getValue());
            e.getValue().forEach(action -> lastBatchActions.put(action.getId(), action));
        }
        // the batches of a group are independent of each other: they are all run in parallel
        return groups.stream().flatMap(List::stream).toList();
    }

    private static String getOperatorStrategyId(State state) {
        return "monitoring-" + state.getId();
    }

    private static Map<State, NetworkValues> runBatch(Network network,
                                                      Map<State, List<Action>> actionsPerState,
                                                      Set<String> voltageLevelIds,
                                                      String provider,
                                                      LoadFlowParameters loadFlowParameters,
                                                      ComputationManager computationManager) {
        Map<String, Contingency> contingencies = new LinkedHashMap<>();
        Map<String, Action> actions = new LinkedHashMap<>();
        List<OperatorStrategy> operatorStrategies = new ArrayList<>();
        actionsPerState.forEach((state, stateActions) -> {
            state.getContingency().ifPresent(contingency -> contingencies.putIfAbsent(contingency.getId(), contingency));
            if (!stateActions.isEmpty()) {
                stateActions.forEach(action -> actions.putIfAbsent(action.getId(), action));
                ContingencyContext context = state.getContingency()
                    .map(contingency -> ContingencyContext.specificContingency(contingency.getId()))
                    .orElseGet(ContingencyContext::none);
                operatorStrategies.add(new OperatorStrategy(getOperatorStrategyId(state), context, new TrueCondition(),
                    stateActions.stream().map(Action::getId).distinct().toList()));
            }
        });

        SecurityAnalysisRunParameters runParameters = new SecurityAnalysisRunParameters()
            .setSecurityAnalysisParameters(new SecurityAnalysisParameters().setLoadFlowParameters(loadFlowParameters))
            .setMonitors(List.of(new StateMonitor(ContingencyContext.all(), Set.of(), voltageLevelIds, Set.of())))
            .setActions(new ArrayList<>(actions.values()))
            .setOperatorStrategies(operatorStrategies);
        if (computationManager != null) {
            runParameters.setComputationManager(computationManager);
        }

        Map<State, NetworkValues> values = new HashMap<>();
        SecurityAnalysisResult result;
        try {
            TECHNICAL_LOGS.info("Load flow computation [start]");
            result = SecurityAnalysis.find(provider)
                .run(network, new ArrayList<>(contingencies.values()), runParameters)
                .getResult();
            TECHNICAL_LOGS.info("Load flow computation [end]");
        } catch (Exception e) {
            BUSINESS_WARNS.warn("Load flow error: {}", e.getMessage());
            TECHNICAL_LOGS.debug("Load flow error", e);
            actionsPerState.keySet().forEach(state -> values.put(state, NetworkValues.failed()));
            return values;
        }

        Map<String, OperatorStrategyResult> operatorStrategyResults = result.getOperatorStrategyResults().stream()
            .collect(Collectors.toMap(r -> r.getOperatorStrategy().getId(), r -> r, (r1, r2) -> r1));
        Map<String, PostContingencyResult> postContingencyResults = result.getPostContingencyResults().stream()
            .collect(Collectors.toMap(r -> r.getContingency().getId(), r -> r, (r1, r2) -> r1));
        boolean baseCaseConverged = result.getPreContingencyResult() != null
            && result.getPreContingencyResult().getStatus() == LoadFlowResult.ComponentResult.Status.CONVERGED;

        actionsPerState.forEach((state, stateActions) -> {
            NetworkValues stateValues = NetworkValues.failed();
            if (baseCaseConverged && !stateActions.isEmpty()) {
                OperatorStrategyResult operatorStrategyResult = operatorStrategyResults.get(getOperatorStrategyId(state));
                if (operatorStrategyResult != null && !operatorStrategyResult.getConditionalActionsResults().isEmpty()) {
                    OperatorStrategyResult.ConditionalActionsResult actionsResult = operatorStrategyResult.getConditionalActionsResults().get(0);
                    stateValues = toValues(actionsResult.getStatus() == PostContingencyComputationStatus.CONVERGED, actionsResult.getNetworkResult());
                }
            } else if (baseCaseConverged && state.getContingency().isPresent()) {
                PostContingencyResult postContingencyResult = postContingencyResults.get(state.getContingency().get().getId());
                if (postContingencyResult != null) {
                    stateValues = toValues(postContingencyResult.getStatus() == PostContingencyComputationStatus.CONVERGED, postContingencyResult.getNetworkResult());
                }
            } else if (baseCaseConverged) {
                stateValues = toValues(true, result.getPreContingencyResult().getNetworkResult());
            }
            values.put(state, stateValues);
        });
        return values;
    }

    private static NetworkValues toValues(boolean converged, NetworkResult networkResult) {
        if (!converged || networkResult == null) {
            return NetworkValues.failed();
        }
        return new NetworkValues(true, networkResult.getBusResults().stream().collect(Collectors.groupingBy(BusResult::getVoltageLevelId)));
    }
}
