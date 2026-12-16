/*
 * Copyright (c) 2020, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.sensitivityanalysis;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.powsybl.action.Action;
import com.powsybl.action.SwitchAction;
import com.powsybl.action.TerminalsConnectionAction;
import com.powsybl.commons.PowsyblException;
import com.powsybl.computation.ComputationManager;
import com.powsybl.contingency.Contingency;
import com.powsybl.contingency.ContingencyContext;
import com.powsybl.contingency.ContingencyContextType;
import com.powsybl.contingency.ContingencyElement;
import com.powsybl.contingency.strategy.OperatorStrategy;
import com.powsybl.contingency.strategy.condition.TrueCondition;
import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.crac.api.Instant;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.cnec.Cnec;
import com.powsybl.sensitivity.*;
import com.powsybl.sensitivity.json.JsonSensitivityAnalysisParameters;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletionException;
import java.util.stream.Collectors;

import static com.powsybl.openrao.commons.logs.OpenRaoLoggerProvider.TECHNICAL_LOGS;

/**
 * @author Pengbo Wang {@literal <pengbo.wang at rte-international.com>}
 * @author Sebastien Murgey {@literal <sebastien.murgey at rte-france.com>}
 */
final class SystematicSensitivityAdapter {
    private SystematicSensitivityAdapter() {
    }

    private static final String BASE_CASE_OPERATOR_STRATEGY_ID = "OS-base-case";

    static SystematicSensitivityResult runSensitivity(Network network,
                                                      CnecSensitivityProvider cnecSensitivityProvider,
                                                      HvdcLinesState hvdcLinesState,
                                                      NetworkConnectivity networkConnectivity,
                                                      SensitivityAnalysisParameters sensitivityComputationParameters,
                                                      String sensitivityProvider,
                                                      Instant outageInstant,
                                                      ComputationManager computationManager) {
        return runSensitivity(network, cnecSensitivityProvider, null, SimulatedRemedialActions.none(), hvdcLinesState, networkConnectivity,
            sensitivityComputationParameters, sensitivityProvider, outageInstant, computationManager, ActionPool.empty());
    }

    static SystematicSensitivityResult runSensitivity(Network network,
                                                      CnecSensitivityProvider cnecSensitivityProvider,
                                                      AppliedRemedialActions appliedRemedialActions,
                                                      HvdcLinesState hvdcLinesState,
                                                      NetworkConnectivity networkConnectivity,
                                                      SensitivityAnalysisParameters sensitivityComputationParameters,
                                                      String sensitivityProvider,
                                                      Instant outageInstant,
                                                      ComputationManager computationManager) {
        return runSensitivity(network, cnecSensitivityProvider, appliedRemedialActions, SimulatedRemedialActions.none(), hvdcLinesState, networkConnectivity,
            sensitivityComputationParameters, sensitivityProvider, outageInstant, computationManager);
    }

    static SystematicSensitivityResult runSensitivity(Network network,
                                                      CnecSensitivityProvider cnecSensitivityProvider,
                                                      AppliedRemedialActions appliedRemedialActions,
                                                      SimulatedRemedialActions baseCaseRemedialActions,
                                                      HvdcLinesState hvdcLinesState,
                                                      NetworkConnectivity networkConnectivity,
                                                      SensitivityAnalysisParameters sensitivityComputationParameters,
                                                      String sensitivityProvider,
                                                      Instant outageInstant,
                                                      ComputationManager computationManager) {
        return runSensitivity(network, cnecSensitivityProvider, appliedRemedialActions, baseCaseRemedialActions, hvdcLinesState, networkConnectivity,
            sensitivityComputationParameters, sensitivityProvider, outageInstant, computationManager, ActionPool.empty());
    }

    /**
     * Runs ONE analysis of the sensitivity provider, whatever the remedial actions are: the base case, the
     * contingencies and the states on which remedial actions are applied are the scenarios of a single
     * {@link AnalysisPlan}.
     *
     * @param appliedRemedialActions  remedial actions applied after some contingencies (may be null)
     * @param baseCaseRemedialActions remedial actions of the situation on which the analysis is run which are NOT
     *                                applied on the network: the sensitivity provider simulates them (the HVDC state
     *                                and the connectivity given here must take them into account)
     * @param actionPool              actions declared to every analysis, in addition to the ones it simulates
     */
    static SystematicSensitivityResult runSensitivity(Network network,
                                                      CnecSensitivityProvider cnecSensitivityProvider,
                                                      AppliedRemedialActions appliedRemedialActions,
                                                      SimulatedRemedialActions baseCaseRemedialActions,
                                                      HvdcLinesState hvdcLinesState,
                                                      NetworkConnectivity networkConnectivity,
                                                      SensitivityAnalysisParameters sensitivityComputationParameters,
                                                      String sensitivityProvider,
                                                      Instant outageInstant,
                                                      ComputationManager computationManager,
                                                      ActionPool actionPool) {
        cnecSensitivityProvider.setHvdcLinesState(hvdcLinesState);
        cnecSensitivityProvider.setNetworkConnectivity(networkConnectivity);
        String loadFlowModel = sensitivityComputationParameters.getLoadFlowParameters().isDc() ? "DC" : "AC";
        StatesWithRemedialActions statesWithRemedialActions = StatesWithRemedialActions.of(cnecSensitivityProvider, appliedRemedialActions, network,
            hvdcLinesState, sensitivityComputationParameters);

        TECHNICAL_LOGS.debug("Systematic sensitivity analysis ({}) [start]", loadFlowModel);
        AnalysisPlan plan;
        SensitivityAnalysisResult sensiResult;
        try {
            plan = AnalysisPlan.of(network, cnecSensitivityProvider, statesWithRemedialActions, baseCaseRemedialActions.toPowsyblActions(), outageInstant);
            TECHNICAL_LOGS.debug("{} contingencies, {} operator strategies", plan.contingencies().size(), plan.operatorStrategies().size());
            sensiResult = run(sensitivityProvider, network, plan.factors(), plan.toRunParameters(sensitivityComputationParameters, computationManager), actionPool);
        } catch (PowsyblException | OpenRaoException | CompletionException e) {
            TECHNICAL_LOGS.error(String.format("Systematic sensitivity analysis failed: %s", e.getMessage()));
            return new SystematicSensitivityResult(SystematicSensitivityResult.SensitivityComputationStatus.FAILURE);
        }
        TECHNICAL_LOGS.debug("Systematic sensitivity analysis ({}) [end]", loadFlowModel);

        SystematicSensitivityResult result = new SystematicSensitivityResult().completeData(sensiResult, plan.instantOrderByState());
        if (!statesWithRemedialActions.unsupported().isEmpty()) {
            failStatesWithUnsupportedRemedialActions(result, network, cnecSensitivityProvider, sensitivityProvider, statesWithRemedialActions.unsupported());
        }
        return result.postTreatIntensities().postTreatHvdcs(hvdcLinesState, cnecSensitivityProvider.getHvdcs());
    }

    /**
     * The states on which remedial actions are applied, with the actions which simulate them.
     *
     * @param actionsPerState          the actions of the states whose remedial actions can be simulated by the
     *                                 sensitivity provider
     * @param unsupported              the other states: the remedial actions are never applied on the network, so
     *                                 these states fail
     * @param outageResultContingencies the contingencies after which a result without the remedial actions applied
     *                                 after them is expected, null if it is all of them
     */
    private record StatesWithRemedialActions(Map<State, List<Action>> actionsPerState, Set<State> unsupported, Set<Contingency> outageResultContingencies) {

        private static final StatesWithRemedialActions NONE = new StatesWithRemedialActions(Map.of(), Set.of(), null);

        static StatesWithRemedialActions of(CnecSensitivityProvider cnecSensitivityProvider, AppliedRemedialActions appliedRemedialActions, Network network,
                                            HvdcLinesState hvdcLinesState, SensitivityAnalysisParameters sensitivityComputationParameters) {
            if (appliedRemedialActions == null || appliedRemedialActions.isEmpty()) {
                return NONE;
            }
            // Information : for contingencies with auto RA but no curative RA, SystematicSensitivityResult::getCnecStateResult will
            // retrieve sensi information for curative state from auto state to take into account auto RAs.
            // (When auto AND curative RAs are applied, they will both be included in statesWithRa and both sensis
            // are computed.)
            Set<State> statesWithRa = appliedRemedialActions.getStatesWithRa();
            Set<State> statesWithoutRa = cnecSensitivityProvider.getFlowCnecs().stream().map(Cnec::getState).collect(Collectors.toSet());
            statesWithoutRa.removeAll(statesWithRa);
            TECHNICAL_LOGS.debug("{} state(s) without RA, {} state(s) with RA", statesWithoutRa.size(), statesWithRa.size());

            // operator strategies of a contingency accumulate the actions of its successive states, so a contingency is
            // simulated with operator strategies only if the actions of all its states with RA are supported
            OperatorStrategySupport.Mode mode = OperatorStrategySupport.Mode.of(sensitivityComputationParameters);
            Map<State, List<Action>> actionsPerState = new HashMap<>();
            Set<Contingency> unsupportedContingencies = new HashSet<>();
            for (State state : statesWithRa) {
                Contingency contingency = getContingency(state);
                convertToOperatorStrategyActions(state, appliedRemedialActions, network, mode, hvdcLinesState.acEmulationSetpoints()).ifPresentOrElse(
                    actions -> actionsPerState.put(state, actions),
                    () -> unsupportedContingencies.add(contingency));
            }
            Set<State> unsupported = statesWithRa.stream().filter(state -> unsupportedContingencies.contains(getContingency(state))).collect(Collectors.toSet());
            actionsPerState.keySet().removeAll(unsupported);
            return new StatesWithRemedialActions(actionsPerState, unsupported,
                statesWithoutRa.stream().flatMap(state -> state.getContingency().stream()).collect(Collectors.toSet()));
        }

        private static Contingency getContingency(State state) {
            return state.getContingency().orElseThrow(() -> new OpenRaoException("Sensitivity analysis with applied RA does not handle preventive RA."));
        }

        boolean hasOutageResult(Contingency contingency) {
            return outageResultContingencies == null || outageResultContingencies.contains(contingency);
        }

        /**
         * The states of a contingency whose remedial actions are simulated, in the order of their instants
         */
        Map<Contingency, List<State>> getStatesByContingency() {
            Map<Contingency, List<State>> statesByContingency = new HashMap<>();
            actionsPerState.keySet().forEach(state -> statesByContingency.computeIfAbsent(getContingency(state), contingency -> new ArrayList<>()).add(state));
            statesByContingency.values().forEach(states -> states.sort(Comparator.comparingInt(state -> state.getInstant().getOrder())));
            return statesByContingency;
        }
    }

    /**
     * What is asked to the sensitivity provider in one analysis, and the instant of the results of each state it
     * computes.
     * <ul>
     *     <li>The base case and each contingency are computed with the actions of the base case, which are applied
     *     before the contingency but simulated in an operator strategy.</li>
     *     <li>Each state on which remedial actions are applied is one more operator strategy of its contingency, with
     *     the actions of the base case and the ones of the states of the previous instants.</li>
     *     <li>Without any action to simulate, a state is the plain one of the provider, without operator strategy.</li>
     * </ul>
     */
    private record AnalysisPlan(List<SensitivityFactor> factors,
                                List<SensitivityVariableSet> variableSets,
                                List<Contingency> contingencies,
                                List<Action> actions,
                                List<OperatorStrategy> operatorStrategies,
                                Map<SensitivityState, Integer> instantOrderByState,
                                SensitivityOperatorStrategiesCalculationMode calculationMode) {

        static AnalysisPlan of(Network network, CnecSensitivityProvider cnecSensitivityProvider, StatesWithRemedialActions statesWithRemedialActions,
                               List<Action> baseCaseActions, Instant outageInstant) {
            Map<Contingency, List<State>> statesWithRaByContingency = statesWithRemedialActions.getStatesByContingency();
            List<Contingency> contingencies = cnecSensitivityProvider.getContingencies(network).stream()
                .filter(contingency -> statesWithRemedialActions.hasOutageResult(contingency) || statesWithRaByContingency.containsKey(contingency))
                .toList();
            // the factors must be got before the variable sets
            List<SensitivityFactor> factors = new ArrayList<>(cnecSensitivityProvider.getBasecaseFactors(network));
            factors.addAll(cnecSensitivityProvider.getContingencyFactors(network, contingencies));
            List<SensitivityVariableSet> variableSets = cnecSensitivityProvider.getVariableSets();
            boolean hasBaseCaseFactors = hasBaseCaseFactors(factors);

            Map<String, Action> baseCaseActionsById = new LinkedHashMap<>();
            baseCaseActions.forEach(action -> baseCaseActionsById.putIfAbsent(action.getId(), action));
            List<Action> distinctBaseCaseActions = new ArrayList<>(baseCaseActionsById.values());
            Set<Action> actions = new LinkedHashSet<>(distinctBaseCaseActions);
            List<OperatorStrategy> operatorStrategies = new ArrayList<>();
            Map<SensitivityState, Integer> instantOrderByState = new HashMap<>();
            boolean hasPlainState = false;

            if (distinctBaseCaseActions.isEmpty()) {
                instantOrderByState.put(SensitivityState.PRE_CONTINGENCY, outageInstant.getOrder());
                hasPlainState = hasBaseCaseFactors;
            } else if (hasBaseCaseFactors || contingencies.isEmpty()) {
                // the base case is only simulated if results are requested on it: nothing says that actions meant
                // for a post-contingency situation can be simulated without the contingency
                operatorStrategies.add(new OperatorStrategy(BASE_CASE_OPERATOR_STRATEGY_ID, ContingencyContext.none(), new TrueCondition(),
                    new ArrayList<>(baseCaseActionsById.keySet())));
                instantOrderByState.put(new SensitivityState(null, BASE_CASE_OPERATOR_STRATEGY_ID), outageInstant.getOrder());
            }
            for (Contingency contingency : contingencies) {
                List<Action> contingencyActions = withoutReconnectionOfContingencyElements(distinctBaseCaseActions, contingency);
                if (statesWithRemedialActions.hasOutageResult(contingency)) {
                    if (distinctBaseCaseActions.isEmpty()) {
                        instantOrderByState.put(SensitivityState.postContingency(contingency.getId()), outageInstant.getOrder());
                        hasPlainState = true;
                    } else {
                        String operatorStrategyId = BASE_CASE_OPERATOR_STRATEGY_ID + "-" + contingency.getId();
                        operatorStrategies.add(new OperatorStrategy(operatorStrategyId, ContingencyContext.specificContingency(contingency.getId()), new TrueCondition(),
                            contingencyActions.stream().map(Action::getId).toList()));
                        instantOrderByState.put(new SensitivityState(contingency.getId(), operatorStrategyId), outageInstant.getOrder());
                    }
                }
                // multi-curative: one operator strategy per state, with the actions of the previous instants (an
                // action replaces the previous ones on the same target)
                List<Action> accumulatedActions = new ArrayList<>(contingencyActions);
                for (State state : statesWithRaByContingency.getOrDefault(contingency, List.of())) {
                    List<Action> stateActions = statesWithRemedialActions.actionsPerState().get(state);
                    actions.addAll(stateActions);
                    accumulatedActions.addAll(stateActions);
                    accumulatedActions = SimulatedRemedialActions.keepLastActionPerTarget(accumulatedActions);
                    String operatorStrategyId = "OS-" + contingency.getId() + "-" + state.getInstant().getOrder();
                    operatorStrategies.add(new OperatorStrategy(operatorStrategyId, ContingencyContext.specificContingency(contingency.getId()), new TrueCondition(),
                        accumulatedActions.stream().map(Action::getId).distinct().toList()));
                    instantOrderByState.put(new SensitivityState(contingency.getId(), operatorStrategyId), state.getInstant().getOrder());
                }
            }

            SensitivityOperatorStrategiesCalculationMode calculationMode;
            if (operatorStrategies.isEmpty()) {
                calculationMode = SensitivityOperatorStrategiesCalculationMode.NONE;
            } else if (hasPlainState) {
                calculationMode = SensitivityOperatorStrategiesCalculationMode.CONTINGENCIES_AND_OPERATOR_STRATEGIES;
            } else {
                calculationMode = SensitivityOperatorStrategiesCalculationMode.ONLY_OPERATOR_STRATEGIES;
            }
            return new AnalysisPlan(factors, variableSets, contingencies, new ArrayList<>(actions), operatorStrategies, instantOrderByState, calculationMode);
        }

        /**
         * @param sensitivityComputationParameters they are copied: the analysis sets its own calculation mode
         */
        SensitivityAnalysisRunParameters toRunParameters(SensitivityAnalysisParameters sensitivityComputationParameters, ComputationManager computationManager) {
            return new SensitivityAnalysisRunParameters()
                .setParameters(copy(sensitivityComputationParameters).setOperatorStrategiesCalculationMode(calculationMode))
                .setContingencies(contingencies)
                .setOperatorStrategies(operatorStrategies)
                .setActions(actions)
                .setVariableSets(variableSets)
                .setComputationManager(computationManager);
        }
    }

    /**
     * A situation on which a sensitivity analysis is run: the remedial actions which are not applied on the network
     * and are simulated by the sensitivity provider, the state of the HVDC lines and the connectivity with them.
     */
    record Situation(HvdcLinesState hvdcLinesState, NetworkConnectivity networkConnectivity, SimulatedRemedialActions simulatedRemedialActions) {
    }

    private record FactorKey(SensitivityFunctionType functionType, String functionId, SensitivityVariableType variableType, String variableId,
                             boolean variableSet, ContingencyContextType contingencyContextType, String contingencyId) {
        static FactorKey of(SensitivityFactor factor) {
            return new FactorKey(factor.getFunctionType(), factor.getFunctionId(), factor.getVariableType(), factor.getVariableId(), factor.isVariableSet(),
                factor.getContingencyContext().getContextType(), factor.getContingencyContext().getContingencyId());
        }
    }

    private static final String SITUATION_OPERATOR_STRATEGY_PREFIX = "situation-";

    /**
     * Runs one sensitivity analysis for several situations of the same network, which only differ by their simulated
     * remedial actions: each situation has its own operator strategies, so that the model of the sensitivity provider,
     * the factors and the contingencies are prepared only once. The result of each situation is the one
     * {@link #runSensitivity} gives for it alone.
     *
     * @return the result of each situation, or null if the situations cannot be run together (they are then run one by
     * one)
     */
    static List<SystematicSensitivityResult> runSensitivityOnSituations(Network network,
                                                                        CnecSensitivityProvider cnecSensitivityProvider,
                                                                        List<Situation> situations,
                                                                        SensitivityAnalysisParameters sensitivityComputationParameters,
                                                                        String sensitivityProvider,
                                                                        Instant outageInstant,
                                                                        ComputationManager computationManager,
                                                                        ActionPool actionPool) {
        Map<FactorKey, SensitivityFactor> factors = new LinkedHashMap<>();
        Map<String, Contingency> contingencies = new LinkedHashMap<>();
        Map<String, SensitivityVariableSet> variableSets = new LinkedHashMap<>();
        Map<String, Action> actions = new LinkedHashMap<>();
        List<OperatorStrategy> operatorStrategies = new ArrayList<>();
        List<Set<FactorKey>> factorsOfSituations = new ArrayList<>();
        List<Map<SensitivityState, Integer>> instantOrdersOfSituations = new ArrayList<>();
        SensitivityAnalysisResult sensiResult;
        try {
            for (int i = 0; i < situations.size(); i++) {
                Situation situation = situations.get(i);
                if (situation.simulatedRemedialActions().isEmpty()) {
                    return null;
                }
                cnecSensitivityProvider.setHvdcLinesState(situation.hvdcLinesState());
                cnecSensitivityProvider.setNetworkConnectivity(situation.networkConnectivity());
                // every state of the plan of a situation with simulated remedial actions is an operator strategy
                AnalysisPlan plan = AnalysisPlan.of(network, cnecSensitivityProvider, StatesWithRemedialActions.NONE,
                    situation.simulatedRemedialActions().toPowsyblActions(), outageInstant);

                Set<FactorKey> situationFactorKeys = new HashSet<>();
                for (SensitivityFactor factor : plan.factors()) {
                    FactorKey key = FactorKey.of(factor);
                    situationFactorKeys.add(key);
                    factors.putIfAbsent(key, factor);
                }
                factorsOfSituations.add(situationFactorKeys);
                instantOrdersOfSituations.add(plan.instantOrderByState());
                plan.contingencies().forEach(contingency -> contingencies.putIfAbsent(contingency.getId(), contingency));
                plan.variableSets().forEach(variableSet -> variableSets.putIfAbsent(variableSet.getId(), variableSet));
                for (Action action : plan.actions()) {
                    Action previousAction = actions.putIfAbsent(action.getId(), action);
                    if (previousAction != null && !previousAction.equals(action)) {
                        // two situations use different actions with the same id
                        return null;
                    }
                }
                for (OperatorStrategy operatorStrategy : plan.operatorStrategies()) {
                    operatorStrategies.add(new OperatorStrategy(getSituationOperatorStrategyId(i, operatorStrategy.getId()),
                        operatorStrategy.getContingencyContext(), operatorStrategy.getConditionalActions()));
                }
            }
            SensitivityAnalysisParameters runParameters = copy(sensitivityComputationParameters)
                .setOperatorStrategiesCalculationMode(SensitivityOperatorStrategiesCalculationMode.ONLY_OPERATOR_STRATEGIES);
            TECHNICAL_LOGS.debug("Systematic sensitivity analysis of {} situations with simulated remedial actions [start]", situations.size());
            sensiResult = run(sensitivityProvider, network, new ArrayList<>(factors.values()),
                new SensitivityAnalysisRunParameters()
                    .setParameters(runParameters)
                    .setContingencies(new ArrayList<>(contingencies.values()))
                    .setOperatorStrategies(operatorStrategies)
                    .setActions(new ArrayList<>(actions.values()))
                    .setVariableSets(new ArrayList<>(variableSets.values()))
                    .setComputationManager(computationManager),
                actionPool);
            TECHNICAL_LOGS.debug("Systematic sensitivity analysis of {} situations with simulated remedial actions [end]", situations.size());
        } catch (PowsyblException | OpenRaoException | CompletionException e) {
            TECHNICAL_LOGS.debug("Systematic sensitivity analysis of {} situations together failed, they are run one by one: {}", situations.size(), e.getMessage());
            return null;
        }

        List<SystematicSensitivityResult> results = new ArrayList<>();
        for (int i = 0; i < situations.size(); i++) {
            final int situationIndex = i;
            Situation situation = situations.get(i);
            Set<FactorKey> situationFactorKeys = factorsOfSituations.get(i);
            cnecSensitivityProvider.setHvdcLinesState(situation.hvdcLinesState());
            cnecSensitivityProvider.setNetworkConnectivity(situation.networkConnectivity());
            results.add(new SystematicSensitivityResult()
                .completeData(sensiResult, instantOrdersOfSituations.get(i),
                    state -> new SensitivityState(state.contingencyId(), getSituationOperatorStrategyId(situationIndex, state.operatorStrategyId())),
                    factor -> situationFactorKeys.contains(FactorKey.of(factor)))
                .postTreatIntensities()
                .postTreatHvdcs(situation.hvdcLinesState(), cnecSensitivityProvider.getHvdcs()));
        }
        return results;
    }

    private static String getSituationOperatorStrategyId(int situationIndex, String operatorStrategyId) {
        return SITUATION_OPERATOR_STRATEGY_PREFIX + situationIndex + "-" + operatorStrategyId;
    }

    /**
     * Empty if a remedial action applied on the state is not supported by operator strategies.
     */
    static Optional<List<Action>> convertToOperatorStrategyActions(State state,
                                                                   AppliedRemedialActions appliedRemedialActions,
                                                                   Network network,
                                                                   OperatorStrategySupport.Mode mode) {
        return convertToOperatorStrategyActions(state, appliedRemedialActions, network, mode, Map.of());
    }

    static Optional<List<Action>> convertToOperatorStrategyActions(State state,
                                                                   AppliedRemedialActions appliedRemedialActions,
                                                                   Network network,
                                                                   OperatorStrategySupport.Mode mode,
                                                                   Map<String, Double> hvdcAcEmulationSetpoints) {
        List<Action> actions;
        try {
            actions = appliedRemedialActions.toActions(state, network, hvdcAcEmulationSetpoints);
        } catch (OpenRaoException | UnsupportedOperationException e) {
            TECHNICAL_LOGS.debug("Remedial actions applied on state {} cannot be converted to actions: {}", state.getId(), e.getMessage());
            return Optional.empty();
        }
        Optional<Action> unsupportedAction = actions.stream().filter(action -> !OperatorStrategySupport.isSupported(action, network, mode)).findFirst();
        if (unsupportedAction.isPresent()) {
            TECHNICAL_LOGS.debug("Action {} of type {} applied on state {} is not supported by operator strategies in {} mode",
                unsupportedAction.get().getId(), unsupportedAction.get().getType(), state.getId(), mode);
            return Optional.empty();
        }
        return Optional.of(actions);
    }

    /**
     * The remedial actions are never applied on the network: the states whose remedial actions cannot be simulated
     * by the sensitivity provider fail.
     */
    private static void failStatesWithUnsupportedRemedialActions(SystematicSensitivityResult result,
                                                                 Network network,
                                                                 CnecSensitivityProvider cnecSensitivityProvider,
                                                                 String sensitivityProvider,
                                                                 Set<State> statesWithRa) {
        for (State state : statesWithRa) {
            Contingency contingency = state.getContingency().orElseThrow(() ->
                new OpenRaoException("Sensitivity analysis with applied RA does not handle preventive RA.")
            );
            TECHNICAL_LOGS.error("Systematic sensitivity analysis failed for state {}: the sensitivity provider {} cannot simulate its remedial actions",
                state.getId(), sensitivityProvider);
            List<Contingency> contingencyList = Collections.singletonList(contingency);
            List<SensitivityFactor> factors = cnecSensitivityProvider.getContingencyFactors(network, contingencyList);
            SensitivityAnalysisResult failedResult = new SensitivityAnalysisResult(
                factors,
                List.of(new SensitivityAnalysisResult.SensitivityStateStatus(SensitivityState.postContingency(contingency.getId()), SensitivityAnalysisResult.Status.FAILURE)),
                contingencyList.stream().map(Contingency::getId).toList(),
                List.of(),
                List.of()
            );
            result.completeData(failedResult, state.getInstant().getOrder());
        }
    }

    /**
     * The actions of the base case are applied before the contingency, but they are simulated in an operator strategy,
     * which is applied after it: an action of the base case which reconnects an element tripped by the contingency
     * must not be simulated with this contingency, the element is out of service.
     */
    static List<Action> withoutReconnectionOfContingencyElements(List<Action> baseCaseActions, Contingency contingency) {
        Set<String> contingencyElementIds = contingency.getElements().stream().map(ContingencyElement::getId).collect(Collectors.toSet());
        return baseCaseActions.stream()
            .filter(action -> !(action instanceof TerminalsConnectionAction connection && !connection.isOpen() && contingencyElementIds.contains(connection.getElementId())
                || action instanceof SwitchAction switchAction && !switchAction.isOpen() && contingencyElementIds.contains(switchAction.getSwitchId())))
            .toList();
    }

    private static boolean hasBaseCaseFactors(List<SensitivityFactor> factors) {
        return factors.stream().anyMatch(factor -> factor.getContingencyContext().getContextType() != ContingencyContextType.SPECIFIC);
    }

    /**
     * Runs one analysis: its parameters must be its own (see {@link #copy}).
     */
    private static SensitivityAnalysisResult run(String sensitivityProvider, Network network, List<SensitivityFactor> factors,
                                                 SensitivityAnalysisRunParameters runParameters, ActionPool actionPool) {
        actionPool.declareIn(runParameters);
        try (SensitivityRunCustomizer.Run ignored = SensitivityRunCustomizer.findAll().prepare(network, sensitivityProvider, runParameters.getSensitivityAnalysisParameters())) {
            return SensitivityAnalysis.find(sensitivityProvider).run(network, network.getVariantManager().getWorkingVariantId(), factors, runParameters);
        }
    }

    /**
     * Deep copy (extensions included): the parameters are shared by concurrent analyses, each one setting its own
     * operator strategies calculation mode.
     */
    static SensitivityAnalysisParameters copy(SensitivityAnalysisParameters parameters) {
        ObjectMapper objectMapper = JsonSensitivityAnalysisParameters.createObjectMapper();
        try (ByteArrayOutputStream outputStream = new ByteArrayOutputStream()) {
            objectMapper.writeValue(outputStream, parameters);
            try (ByteArrayInputStream inputStream = new ByteArrayInputStream(outputStream.toByteArray())) {
                return JsonSensitivityAnalysisParameters.read(inputStream);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
