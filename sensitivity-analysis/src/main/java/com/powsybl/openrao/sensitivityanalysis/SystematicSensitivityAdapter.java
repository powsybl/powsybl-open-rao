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

    private record RunConfig(SensitivityAnalysisRunParameters params, Map<SensitivityState, Integer> instantOrderByState) {
    }

    static SystematicSensitivityResult runSensitivity(Network network,
                                                      CnecSensitivityProvider cnecSensitivityProvider,
                                                      HvdcLinesState hvdcLinesState,
                                                      NetworkConnectivity networkConnectivity,
                                                      SensitivityAnalysisParameters sensitivityComputationParameters,
                                                      String sensitivityProvider,
                                                      Instant outageInstant,
                                                      ComputationManager computationManager) {
        return runSensitivityWithoutAppliedRemedialActions(network, cnecSensitivityProvider, SimulatedRemedialActions.none(), hvdcLinesState, networkConnectivity,
            sensitivityComputationParameters,
            sensitivityProvider, outageInstant, computationManager, ActionPool.empty());
    }

    /**
     * @param baseCaseRemedialActions remedial actions of the situation on which the analysis is run which are NOT
     *                                applied on the network: the sensitivity provider simulates them (the HVDC state
     *                                and the connectivity given here must take them into account)
     */
    private static SystematicSensitivityResult runSensitivityWithoutAppliedRemedialActions(Network network,
                                                      CnecSensitivityProvider cnecSensitivityProvider,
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
        if (!baseCaseRemedialActions.isEmpty()) {
            // same analysis as below (same factors, same contingencies, even without any factor: the status of the
            // contingencies matters), the network actions being simulated by the provider on the base case and after
            // each contingency
            TECHNICAL_LOGS.debug("Systematic sensitivity analysis with simulated remedial actions [start]");
            SystematicSensitivityResult simulatedResult;
            try {
                final List<SensitivityFactor> allFactors = cnecSensitivityProvider.getAllFactors(network); // This must be done before getting variable sets
                RunConfig config = configureWithBaseCaseActions(cnecSensitivityProvider.getVariableSets(), sensitivityComputationParameters,
                    cnecSensitivityProvider.getContingencies(network), baseCaseRemedialActions.toPowsyblActions(network), outageInstant, computationManager,
                    hasBaseCaseFactors(allFactors));
                SensitivityAnalysisResult sensiResult = run(sensitivityProvider, network, allFactors, config.params(), actionPool);
                simulatedResult = new SystematicSensitivityResult().completeData(sensiResult, config.instantOrderByState());
            } catch (PowsyblException | OpenRaoException | CompletionException e) {
                TECHNICAL_LOGS.error(String.format("Systematic sensitivity analysis failed: %s", e.getMessage()));
                return new SystematicSensitivityResult(SystematicSensitivityResult.SensitivityComputationStatus.FAILURE);
            }
            TECHNICAL_LOGS.debug("Systematic sensitivity analysis with simulated remedial actions [end]");
            return simulatedResult.postTreatIntensities().postTreatHvdcs(hvdcLinesState, cnecSensitivityProvider.getHvdcs());
        }
        TECHNICAL_LOGS.debug(String.format("Systematic sensitivity analysis (%s) [start]", sensitivityComputationParameters.getLoadFlowParameters().isDc() ? "DC" : "AC"));
        SensitivityAnalysisResult result;
        try {
            final List<SensitivityFactor> allFactors = cnecSensitivityProvider.getAllFactors(network); // This must be done before getting variable sets
            final SensitivityAnalysisRunParameters sensitivityAnalysisRunParameters = new SensitivityAnalysisRunParameters()
                .setContingencies(cnecSensitivityProvider.getContingencies(network))
                .setVariableSets(cnecSensitivityProvider.getVariableSets())
                .setParameters(copy(sensitivityComputationParameters))
                .setComputationManager(computationManager);
            result = run(sensitivityProvider, network, allFactors, sensitivityAnalysisRunParameters, actionPool);
        } catch (PowsyblException | OpenRaoException | CompletionException e) {
            TECHNICAL_LOGS.error(String.format("Systematic sensitivity analysis failed: %s", e.getMessage()));
            return new SystematicSensitivityResult(SystematicSensitivityResult.SensitivityComputationStatus.FAILURE);
        }
        TECHNICAL_LOGS.debug(String.format("Systematic sensitivity analysis (%s) [end]", sensitivityComputationParameters.getLoadFlowParameters().isDc() ? "DC" : "AC"));
        return new SystematicSensitivityResult().completeData(result, outageInstant.getOrder()).postTreatIntensities().postTreatHvdcs(hvdcLinesState, cnecSensitivityProvider.getHvdcs());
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
     * @param actionPool actions declared to every analysis, in addition to the ones it simulates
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
        if (appliedRemedialActions == null || appliedRemedialActions.isEmpty()) {
            return runSensitivityWithoutAppliedRemedialActions(network, cnecSensitivityProvider, baseCaseRemedialActions, hvdcLinesState, networkConnectivity,
                sensitivityComputationParameters, sensitivityProvider, outageInstant, computationManager, actionPool);
        }

        cnecSensitivityProvider.setHvdcLinesState(hvdcLinesState);
        cnecSensitivityProvider.setNetworkConnectivity(networkConnectivity);
        TECHNICAL_LOGS.debug(String.format("Systematic sensitivity analysis with applied RA (%s) [start]", sensitivityComputationParameters.getLoadFlowParameters().isDc() ? "DC" : "AC"));
        // Information : for contingencies with auto RA but no curative RA, SystematicSensitivityResult::getCnecStateResult will
        // retrieve sensi information for curative state from auto state to take into account auto RAs.
        // (When auto AND curative RAs are applied, they will both be included in statesWithRa and both sensis
        // are computed.)
        Set<State> statesWithRa = appliedRemedialActions.getStatesWithRa();
        Set<State> statesWithoutRa = cnecSensitivityProvider.getFlowCnecs().stream().map(Cnec::getState).collect(Collectors.toSet());
        statesWithoutRa.removeAll(statesWithRa);

        TECHNICAL_LOGS.debug("{} state(s) without RA", statesWithoutRa.size());
        SystematicSensitivityResult result = runWithoutRemedialActions(network, cnecSensitivityProvider, baseCaseRemedialActions,
            sensitivityComputationParameters, sensitivityProvider, outageInstant, statesWithoutRa, computationManager, actionPool);
        if (result.getStatus() == SystematicSensitivityResult.SensitivityComputationStatus.FAILURE) {
            return result;
        }

        TECHNICAL_LOGS.debug("{} state(s) with RA", statesWithRa.size());
        cnecSensitivityProvider.disableFactorsForBaseCaseSituation();
        runWithRemedialActions(result, network, cnecSensitivityProvider, baseCaseRemedialActions, hvdcLinesState, networkConnectivity, sensitivityComputationParameters,
            sensitivityProvider, statesWithRa, appliedRemedialActions, computationManager, actionPool);
        cnecSensitivityProvider.enableFactorsForBaseCaseSituation();
        cnecSensitivityProvider.setHvdcLinesState(hvdcLinesState);
        cnecSensitivityProvider.setNetworkConnectivity(networkConnectivity);

        TECHNICAL_LOGS.debug(String.format("Systematic sensitivity analysis with applied RA (%s) [end]", sensitivityComputationParameters.getLoadFlowParameters().isDc() ? "DC" : "AC"));
        return result.postTreatIntensities().postTreatHvdcs(hvdcLinesState, cnecSensitivityProvider.getHvdcs());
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
                // as for one situation: the factors must be got before the variable sets
                List<SensitivityFactor> situationFactors = cnecSensitivityProvider.getAllFactors(network);
                RunConfig config = configureWithBaseCaseActions(cnecSensitivityProvider.getVariableSets(), sensitivityComputationParameters,
                    cnecSensitivityProvider.getContingencies(network), situation.simulatedRemedialActions().toPowsyblActions(network), outageInstant,
                    computationManager, hasBaseCaseFactors(situationFactors));

                Set<FactorKey> situationFactorKeys = new HashSet<>();
                for (SensitivityFactor factor : situationFactors) {
                    FactorKey key = FactorKey.of(factor);
                    situationFactorKeys.add(key);
                    factors.putIfAbsent(key, factor);
                }
                factorsOfSituations.add(situationFactorKeys);
                instantOrdersOfSituations.add(config.instantOrderByState());
                config.params().getContingencies().forEach(contingency -> contingencies.putIfAbsent(contingency.getId(), contingency));
                config.params().getVariableSets().forEach(variableSet -> variableSets.putIfAbsent(variableSet.getId(), variableSet));
                for (Action action : config.params().getActions()) {
                    Action previousAction = actions.putIfAbsent(action.getId(), action);
                    if (previousAction != null && !previousAction.equals(action)) {
                        // two situations use different actions with the same id
                        return null;
                    }
                }
                for (OperatorStrategy operatorStrategy : config.params().getOperatorStrategies()) {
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

    private static SystematicSensitivityResult runWithoutRemedialActions(Network network,
                                                                         CnecSensitivityProvider cnecSensitivityProvider,
                                                                         SimulatedRemedialActions baseCaseRemedialActions,
                                                                         SensitivityAnalysisParameters sensitivityComputationParameters,
                                                                         String sensitivityProvider,
                                                                         Instant outageInstant,
                                                                         Set<State> statesWithoutRa,
                                                                         ComputationManager computationManager,
                                                                         ActionPool actionPool) {
        List<Contingency> contingenciesWithoutRa = statesWithoutRa.stream()
            .flatMap(state -> state.getContingency().stream())
            .distinct()
            .toList();
        List<SensitivityFactor> factors = cnecSensitivityProvider.getBasecaseFactors(network);
        factors.addAll(cnecSensitivityProvider.getContingencyFactors(network, contingenciesWithoutRa));
        if (factors.isEmpty()) {
            // an empty run would be reported as a FAILURE
            return new SystematicSensitivityResult();
        }
        try {
            if (!baseCaseRemedialActions.isEmpty()) {
                // the network actions are simulated by the provider, on the base case and after each contingency
                RunConfig config = configureWithBaseCaseActions(cnecSensitivityProvider.getVariableSets(), sensitivityComputationParameters,
                    contingenciesWithoutRa, baseCaseRemedialActions.toPowsyblActions(network), outageInstant, computationManager,
                    hasBaseCaseFactors(factors));
                SensitivityAnalysisResult sensiResult = run(sensitivityProvider, network, factors, config.params(), actionPool);
                return new SystematicSensitivityResult().completeData(sensiResult, config.instantOrderByState());
            }
            SensitivityAnalysisResult sensiResult = run(sensitivityProvider, network, factors,
                new SensitivityAnalysisRunParameters()
                    .setContingencies(contingenciesWithoutRa)
                    .setVariableSets(cnecSensitivityProvider.getVariableSets())
                    .setParameters(copy(sensitivityComputationParameters))
                    .setComputationManager(computationManager),
                actionPool);
            return new SystematicSensitivityResult().completeData(sensiResult, outageInstant.getOrder());
        } catch (PowsyblException | OpenRaoException | CompletionException e) {
            TECHNICAL_LOGS.error(String.format("Systematic sensitivity analysis without RA failed: %s", e.getMessage()));
            return new SystematicSensitivityResult(SystematicSensitivityResult.SensitivityComputationStatus.FAILURE);
        }
    }

    private static void runWithRemedialActions(SystematicSensitivityResult result,
                                               Network network,
                                               CnecSensitivityProvider cnecSensitivityProvider,
                                               SimulatedRemedialActions baseCaseRemedialActions,
                                               HvdcLinesState hvdcLinesState,
                                               NetworkConnectivity networkConnectivity,
                                               SensitivityAnalysisParameters sensitivityComputationParameters,
                                               String sensitivityProvider,
                                               Set<State> statesWithRa,
                                               AppliedRemedialActions appliedRemedialActions,
                                               ComputationManager computationManager,
                                               ActionPool actionPool) {
        // operator strategies of a contingency accumulate the actions of its successive states, so a contingency is
        // simulated with operator strategies only if the actions of all its states with RA are supported
        OperatorStrategySupport.Mode mode = OperatorStrategySupport.Mode.of(sensitivityComputationParameters);
        Map<State, List<Action>> actionsPerState = new HashMap<>();
        Set<Optional<Contingency>> unsupportedContingencies = new HashSet<>();
        for (State state : statesWithRa) {
            convertToOperatorStrategyActions(state, appliedRemedialActions, network, mode, hvdcLinesState.acEmulationSetpoints()).ifPresentOrElse(
                actions -> actionsPerState.put(state, actions),
                () -> unsupportedContingencies.add(state.getContingency()));
        }
        Map<Boolean, Set<State>> statesBySupport = statesWithRa.stream()
            .collect(Collectors.partitioningBy(state -> !unsupportedContingencies.contains(state.getContingency()), Collectors.toSet()));
        Set<State> statesAsOperatorStrategies = statesBySupport.get(true);
        Set<State> statesWithUnsupportedRemedialActions = statesBySupport.get(false);

        if (!statesAsOperatorStrategies.isEmpty()) {
            TECHNICAL_LOGS.debug("{} state(s) with RA simulated as operator strategies in a single sensitivity analysis", statesAsOperatorStrategies.size());
            runWithRemedialActionsAsOperatorStrategies(result, network, cnecSensitivityProvider, baseCaseRemedialActions.toPowsyblActions(network),
                sensitivityComputationParameters, sensitivityProvider, statesAsOperatorStrategies, actionsPerState, computationManager, actionPool);
        }
        if (!statesWithUnsupportedRemedialActions.isEmpty()) {
            failStatesWithUnsupportedRemedialActions(result, network, cnecSensitivityProvider, sensitivityProvider, statesWithUnsupportedRemedialActions);
        }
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

    private static void runWithRemedialActionsAsOperatorStrategies(SystematicSensitivityResult result,
                                                                   Network network,
                                                                   CnecSensitivityProvider cnecSensitivityProvider,
                                                                   List<Action> baseCaseActions,
                                                                   SensitivityAnalysisParameters sensitivityComputationParameters,
                                                                   String sensitivityProvider,
                                                                   Set<State> statesWithRa,
                                                                   Map<State, List<Action>> actionsPerState,
                                                                   ComputationManager computationManager,
                                                                   ActionPool actionPool) {
        RunConfig config = configureWithRemedialActions(cnecSensitivityProvider.getVariableSets(),
            sensitivityComputationParameters, statesWithRa, baseCaseActions, actionsPerState, computationManager);
        List<SensitivityFactor> factors = cnecSensitivityProvider.getContingencyFactors(network, config.params().getContingencies());
        try {
            SensitivityAnalysisResult sensiResult = run(sensitivityProvider, network, factors, config.params(), actionPool);
            result.completeData(sensiResult, config.instantOrderByState());
        } catch (PowsyblException | OpenRaoException | CompletionException e) {
            TECHNICAL_LOGS.error(String.format("Systematic sensitivity analysis with RA failed: %s", e.getMessage()));
            SensitivityAnalysisResult failedResult = new SensitivityAnalysisResult(
                factors,
                config.instantOrderByState().keySet().stream()
                    .map(state -> new SensitivityAnalysisResult.SensitivityStateStatus(state, SensitivityAnalysisResult.Status.FAILURE))
                    .toList(),
                config.params().getContingencies().stream().map(Contingency::getId).toList(),
                config.params().getOperatorStrategies().stream().map(OperatorStrategy::getId).toList(),
                List.of()
            );
            result.completeData(failedResult, config.instantOrderByState());
        }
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
     * The actions of the base case are simulated in an operator strategy on the base case, and in one operator
     * strategy per contingency. The base case is only simulated if results are requested on it: nothing says that
     * actions meant for a post-contingency situation can be simulated without the contingency.
     */
    private static RunConfig configureWithBaseCaseActions(List<SensitivityVariableSet> variableSets,
                                                          SensitivityAnalysisParameters sensitivityComputationParameters,
                                                          List<Contingency> contingencies,
                                                          List<Action> baseCaseActions,
                                                          Instant outageInstant,
                                                          ComputationManager computationManager,
                                                          boolean withBaseCase) {
        Map<String, Action> actionsById = new LinkedHashMap<>();
        baseCaseActions.forEach(action -> actionsById.putIfAbsent(action.getId(), action));
        List<String> actionIds = new ArrayList<>(actionsById.keySet());
        List<OperatorStrategy> operatorStrategies = new ArrayList<>();
        Map<SensitivityState, Integer> instantOrderByState = new HashMap<>();
        if (withBaseCase || contingencies.isEmpty()) {
            operatorStrategies.add(new OperatorStrategy(BASE_CASE_OPERATOR_STRATEGY_ID, ContingencyContext.none(), new TrueCondition(), actionIds));
            instantOrderByState.put(new SensitivityState(null, BASE_CASE_OPERATOR_STRATEGY_ID), outageInstant.getOrder());
        }
        for (Contingency contingency : contingencies) {
            String operatorStrategyId = BASE_CASE_OPERATOR_STRATEGY_ID + "-" + contingency.getId();
            List<String> contingencyActionIds = withoutReconnectionOfContingencyElements(new ArrayList<>(actionsById.values()), contingency).stream().map(Action::getId).toList();
            operatorStrategies.add(new OperatorStrategy(operatorStrategyId, ContingencyContext.specificContingency(contingency.getId()), new TrueCondition(), contingencyActionIds));
            instantOrderByState.put(new SensitivityState(contingency.getId(), operatorStrategyId), outageInstant.getOrder());
        }
        SensitivityAnalysisParameters runParameters = copy(sensitivityComputationParameters)
            .setOperatorStrategiesCalculationMode(SensitivityOperatorStrategiesCalculationMode.ONLY_OPERATOR_STRATEGIES);
        return new RunConfig(
            new SensitivityAnalysisRunParameters()
                .setParameters(runParameters)
                .setContingencies(contingencies)
                .setOperatorStrategies(operatorStrategies)
                .setActions(new ArrayList<>(actionsById.values()))
                .setVariableSets(variableSets)
                .setComputationManager(computationManager),
            instantOrderByState);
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

    private static RunConfig configureWithRemedialActions(List<SensitivityVariableSet> variableSets,
                                                          SensitivityAnalysisParameters sensitivityComputationParameters,
                                                          Set<State> statesWithRa,
                                                          List<Action> baseCaseActions,
                                                          Map<State, List<Action>> actionsPerState,
                                                          ComputationManager computationManager) {
        List<Contingency> contingencies = new ArrayList<>();
        Set<Action> actions = new LinkedHashSet<>(baseCaseActions);
        List<OperatorStrategy> operatorStrategies = new ArrayList<>();
        Map<SensitivityState, Integer> instantOrderByState = new HashMap<>();

        // multi-curative: one contingency, one operator strategy per state, with the actions of the previous instants
        Map<Contingency, List<State>> statesByContingency = new LinkedHashMap<>();
        for (State state : statesWithRa) {
            Contingency contingency = state.getContingency().orElseThrow(() ->
                new OpenRaoException("Sensitivity analysis with applied RA does not handle preventive RA.")
            );
            statesByContingency.computeIfAbsent(contingency, c -> new ArrayList<>()).add(state);
        }

        for (Map.Entry<Contingency, List<State>> entry : statesByContingency.entrySet()) {
            Contingency contingency = entry.getKey();
            contingencies.add(contingency);
            // start from the simulated actions of the base case, then accumulate the ones of the successive states
            // (an action replaces the previous ones on the same target)
            List<Action> contingencyActions = new ArrayList<>(withoutReconnectionOfContingencyElements(baseCaseActions, contingency));
            List<State> orderedStates = entry.getValue().stream()
                .sorted(Comparator.comparingInt(state -> state.getInstant().getOrder()))
                .toList();
            for (State state : orderedStates) {
                List<Action> actionsForState = actionsPerState.getOrDefault(state, Collections.emptyList());
                actions.addAll(actionsForState);
                contingencyActions.addAll(actionsForState);
                contingencyActions = SimulatedRemedialActions.keepLastActionPerTarget(contingencyActions);
                String operatorStrategyId = "OS-" + contingency.getId() + "-" + state.getInstant().getOrder();
                operatorStrategies.add(new OperatorStrategy(operatorStrategyId,
                    ContingencyContext.specificContingency(contingency.getId()),
                    new TrueCondition(),
                    contingencyActions.stream().map(Action::getId).distinct().toList()));
                instantOrderByState.put(new SensitivityState(contingency.getId(), operatorStrategyId), state.getInstant().getOrder());
            }
        }

        SensitivityAnalysisParameters runParameters = copy(sensitivityComputationParameters)
            .setOperatorStrategiesCalculationMode(SensitivityOperatorStrategiesCalculationMode.ONLY_OPERATOR_STRATEGIES);

        return new RunConfig(
            new SensitivityAnalysisRunParameters()
                .setParameters(runParameters)
                .setContingencies(contingencies)
                .setOperatorStrategies(operatorStrategies)
                .setActions(new ArrayList<>(actions))
                .setVariableSets(variableSets)
                .setComputationManager(computationManager),
            instantOrderByState);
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
