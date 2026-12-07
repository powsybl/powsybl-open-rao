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
import com.powsybl.glsk.commons.ZonalData;
import com.powsybl.iidm.modification.scalable.Scalable;
import com.powsybl.iidm.network.Network;
import com.powsybl.loadflow.LoadFlowParameters;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.commons.PhysicalParameter;
import com.powsybl.openrao.commons.Unit;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.cnec.Cnec;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.openrao.data.raoresult.api.RaoResult;
import com.powsybl.openrao.monitoring.results.CnecMonitoringResult;
import com.powsybl.openrao.monitoring.results.MonitoringResult;
import com.powsybl.openrao.sensitivityanalysis.OperatorStrategySupport;
import com.powsybl.openrao.sensitivityanalysis.SimulatedRemedialActions;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static com.powsybl.openrao.commons.logs.OpenRaoLoggerProvider.*;

/**
 * @author Godelaine de Montmorillon {@literal <godelaine.demontmorillon at rte-france.com>}
 * @author Peter Mitri {@literal <peter.mitri at rte-france.com>}
 * @author Mohamed Ben Rejeb {@literal <mohamed.ben-rejeb at rte-france.com>}
 *
 * This class contains everything that is common between voltage and angle monitoring.
 */
public abstract class AbstractMonitoring<I extends Cnec<?>> {

    private final String loadFlowProvider;
    private final LoadFlowParameters loadFlowParameters;
    private ComputationManager computationManager;
    private final Map<PhysicalParameter, Unit> parameterToUnitMap = new EnumMap<>(PhysicalParameter.class);

    protected AbstractMonitoring(String loadFlowProvider, LoadFlowParameters loadFlowParameters) {
        this.loadFlowProvider = loadFlowProvider;
        this.loadFlowParameters = loadFlowParameters;
        parameterToUnitMap.put(PhysicalParameter.ANGLE, Unit.DEGREE);
        parameterToUnitMap.put(PhysicalParameter.VOLTAGE, Unit.KILOVOLT);
    }

    /**
     * The computation manager can be used by the caller to execute actions before and/or after running the loadflow.
     * In particular, GridCapa relies on it to inject task-id in the MDC in order to bind logs with tasks.
     */
    protected AbstractMonitoring(String loadFlowProvider, LoadFlowParameters loadFlowParameters, ComputationManager computationManager) {
        this(loadFlowProvider, loadFlowParameters);
        this.computationManager = computationManager;
    }

    /**
     * Executes the monitoring process for a given {@link MonitoringInput} to evaluate the security status
     * of a power network for preventive and curative states. It monitors the network constraints and
     * applies remedial actions to optimize system performance under various conditions.
     *
     * @param monitoringInput The input data required for monitoring, including network, physical parameters,
     *                        results, and zonal data.
     * @param numberOfLoadFlowsInParallel The maximum number of load flow computations to be performed in parallel
     *                                    for curative state evaluations.
     * @return The results of the monitoring process encapsulated in a {@link MonitoringResult} object
     */
    public MonitoringResult runMonitoring(MonitoringInput monitoringInput, int numberOfLoadFlowsInParallel) {
        // Initialize variables
        PhysicalParameter physicalParameter = monitoringInput.getPhysicalParameter();
        Network inputNetwork = monitoringInput.getNetwork();
        Crac crac = monitoringInput.getCrac();
        RaoResult raoResult = monitoringInput.getRaoResult();
        ZonalData<Scalable> scalableZonalData = monitoringInput.getScalableZonalData();

        // Create an empty monitoring result
        MonitoringResult monitoringResult = new MonitoringResult(physicalParameter, Collections.emptySet(), Collections.emptyMap(), Cnec.SecurityStatus.SECURE);

        BUSINESS_LOGS.info("----- {} monitoring [start]", physicalParameter);

        Set<Cnec> cnecs = crac.getCnecs(physicalParameter);
        if (cnecs.isEmpty()) {
            BUSINESS_WARNS.warn("No Cnecs of type '{}' defined.", physicalParameter);
            BUSINESS_LOGS.info("----- {} monitoring [end]", physicalParameter);
            return monitoringResult;
        }

        // The network is neither modified nor copied: the contingency and the remedial actions of each state are
        // simulated by a security analysis, in which the voltages and the angles are read.
        // I) preventive state, II) curative states
        State preventiveState = crac.getPreventiveState();
        List<State> states = new ArrayList<>();
        if (Objects.nonNull(preventiveState)) {
            states.add(preventiveState);
        }
        crac.getCnecs(physicalParameter).stream()
            .map(Cnec::getState)
            .filter(state -> !state.isPreventive())
            .distinct()
            .sorted(Comparator.comparing(State::getId))
            .forEach(states::add);

        try {
            MonitoringSecurityAnalysis.checkProvider(loadFlowProvider);
            Map<State, MonitoringResult> stateResults = monitorStates(states, crac, inputNetwork, raoResult, physicalParameter, scalableZonalData, numberOfLoadFlowsInParallel);
            states.forEach(state -> {
                MonitoringResult stateResult = stateResults.get(state);
                stateResult.printConstraints().forEach(BUSINESS_LOGS::info);
                monitoringResult.combine(stateResult);
            });
        } catch (OpenRaoException e) {
            BUSINESS_LOGS.error(e.getMessage());
            monitoringResult.setStatusToFailure();
        }

        BUSINESS_LOGS.info("----- {} monitoring [end]", physicalParameter);
        if (states.size() > 1) {
            monitoringResult.printConstraints().forEach(BUSINESS_LOGS::info);
        }
        return monitoringResult;
    }

    /**
     * A state being monitored: its CNECs, the actions simulating its remedial actions, and its results so far.
     */
    private final class MonitoredState {
        private final State state;
        private final Set<I> cnecs;
        private List<Action> actions;
        private final Set<CnecMonitoringResult<?>> cnecResults = new HashSet<>();
        private final Set<NetworkAction> networkActionsToApply = new HashSet<>();

        private MonitoredState(State state, Set<I> cnecs, List<Action> actions) {
            this.state = state;
            this.cnecs = cnecs;
            this.actions = actions;
        }
    }

    /**
     * Monitors the given states. This involves evaluating the load flow of each of them (after its contingency and
     * its remedial actions), analyzing the CNECs, detecting overloads, simulating network actions if necessary (if the
     * state is curative), and generating for each state a monitoring result that summarizes the findings.
     */
    private Map<State, MonitoringResult> monitorStates(List<State> states, Crac crac, Network network, RaoResult raoResult,
                                                       PhysicalParameter physicalParameter, ZonalData<Scalable> scalableZonalData,
                                                       int numberOfLoadFlowsInParallel) {
        Unit unit = parameterToUnitMap.get(physicalParameter);
        Map<State, MonitoringResult> results = new HashMap<>();

        // states to compute
        List<MonitoredState> monitoredStates = new ArrayList<>();
        for (State state : states) {
            prepareState(state, crac, network, raoResult, physicalParameter, results).ifPresent(monitoredStates::add);
        }
        Set<String> voltageLevelIds = monitoredStates.stream()
            .flatMap(monitoredState -> monitoredState.cnecs.stream())
            .flatMap(cnec -> getVoltageLevelIds(cnec, network).stream())
            .collect(Collectors.toSet());

        // first computation: after the contingency and the remedial actions of the RAO
        Map<State, MonitoringSecurityAnalysis.NetworkValues> values = computeValues(network, monitoredStates, voltageLevelIds, numberOfLoadFlowsInParallel);
        List<MonitoredState> statesWithNetworkActions = new ArrayList<>();
        for (MonitoredState monitoredState : monitoredStates) {
            State state = monitoredState.state;
            MonitoringSecurityAnalysis.NetworkValues stateValues = values.get(state);
            if (!stateValues.converged()) {
                String failureReason = String.format("Load flow computation failed at state %s. Skipping this state.", state);
                results.put(state, makeFailedMonitoringResultForStateWithNaNCnecResults(crac, physicalParameter, state, failureReason));
                continue;
            }

            // Fill monitoringResult
            monitoredState.cnecs.forEach(cnec -> monitoredState.cnecResults.add(computeCnecResult(cnec, network, stateValues, unit)));

            // Get overloaded CNECs
            Set<Cnec> overloadedCnecs = monitoredState.cnecResults.stream().filter(cnecResult -> cnecResult.getMargin() < 0).map(CnecMonitoringResult::getCnec).collect(Collectors.toSet());

            if (state.isPreventive()) {
                if (!overloadedCnecs.isEmpty()) {
                    BUSINESS_WARNS.warn("{} {} CNEC(s) are constrained in preventive state but it cannot be secured.", overloadedCnecs.size(), physicalParameter);
                }
            } else {
                try {
                    // Get all network actions associated with overloaded CNECs that can be used to solve the overload
                    overloadedCnecs.forEach(cnec ->
                        monitoredState.networkActionsToApply.addAll(getValidNetworkActionsAssociatedToCnec(network, crac, cnec, physicalParameter, scalableZonalData)));
                    if (!monitoredState.networkActionsToApply.isEmpty()) {
                        // the network actions are not applied on the network: they are added to the simulated actions
                        List<Action> actions = new ArrayList<>(monitoredState.actions);
                        actions.addAll(simulateNetworkActions(network, monitoredState.actions, monitoredState.networkActionsToApply, scalableZonalData, state));
                        monitoredState.actions = SimulatedRemedialActions.keepLastActionPerTarget(actions);
                        checkActionsCanBeSimulated(monitoredState.actions, network, state);
                        statesWithNetworkActions.add(monitoredState);
                        continue;
                    }
                } catch (Exception e) {
                    String failureReason = String.format("Unable to apply remedial actions at state %s", state.getId());
                    TECHNICAL_LOGS.error(failureReason);
                    results.put(state, makeFailedMonitoringResultForState(physicalParameter, state, failureReason, monitoredState.cnecResults));
                    continue;
                }
            }
            results.put(state, makeMonitoringResult(monitoredState, physicalParameter));
        }

        // second computation, for the states on which network actions are taken: recompute load flow
        Map<State, MonitoringSecurityAnalysis.NetworkValues> valuesAfterNetworkActions = computeValues(network, statesWithNetworkActions, voltageLevelIds, numberOfLoadFlowsInParallel);
        for (MonitoredState monitoredState : statesWithNetworkActions) {
            State state = monitoredState.state;
            MonitoringSecurityAnalysis.NetworkValues stateValues = valuesAfterNetworkActions.get(state);
            if (!stateValues.converged()) {
                String failureReason = String.format("Load flow computation failed at state %s after applying RAs. Skipping this state.", state);
                results.put(state, makeFailedMonitoringResultForState(physicalParameter, state, failureReason, monitoredState.cnecResults));
                continue;
            }
            monitoredState.cnecResults.clear();
            monitoredState.cnecs.forEach(cnec -> monitoredState.cnecResults.add(computeCnecResult(cnec, network, stateValues, unit)));
            results.put(state, makeMonitoringResult(monitoredState, physicalParameter));
        }
        return results;
    }

    /**
     * Checks that the state can be monitored and collects what its computation needs. If it does not need any
     * computation, its result is put in the results and nothing is returned.
     */
    private Optional<MonitoredState> prepareState(State state, Crac crac, Network network, RaoResult raoResult,
                                                  PhysicalParameter physicalParameter, Map<State, MonitoringResult> results) {
        // Check contingency
        Optional<Contingency> contingency = state.getContingency();
        if (contingency.isPresent() && !contingency.get().isValid(network)) {
            results.put(state, makeFailedMonitoringResultForStateWithNaNCnecResults(crac, physicalParameter, state,
                "Unable to apply contingency " + contingency.get().getId()));
            return Optional.empty();
        }

        BUSINESS_LOGS.info("-- '{}' Monitoring at state '{}' [start]", physicalParameter, state);

        // Check state validity
        if (!(state.isPreventive() || state.getInstant().equals(crac.getLastInstant()))) {
            TECHNICAL_LOGS.warn(String.format(
                "State %s is not valid. Monitoring is only allowed on preventive state or curative states defined on the last curative instant %s.",
                state.getId(), crac.getLastInstant()
            ));
            results.put(state, new MonitoringResult(physicalParameter, Collections.emptySet(), Collections.emptyMap(), Cnec.SecurityStatus.SECURE));
            return Optional.empty();
        }

        Set<I> consideredCnecs = getCnecs(crac, state);
        if (consideredCnecs.isEmpty()) {
            BUSINESS_WARNS.warn("No {} CNECs in state '{}' defined.", physicalParameter, state);
            results.put(state, new MonitoringResult(physicalParameter, Collections.emptySet(), Collections.emptyMap(), Cnec.SecurityStatus.SECURE));
            return Optional.empty();
        }

        try {
            return Optional.of(new MonitoredState(state, consideredCnecs, getOptimalRemedialActions(state, crac, network, raoResult)));
        } catch (OpenRaoException | UnsupportedOperationException e) {
            results.put(state, makeFailedMonitoringResultForStateWithNaNCnecResults(crac, physicalParameter, state,
                String.format("Unable to simulate the remedial actions of state %s (%s). Skipping this state.", state, e.getMessage())));
            return Optional.empty();
        }
    }

    private Map<State, MonitoringSecurityAnalysis.NetworkValues> computeValues(Network network, List<MonitoredState> monitoredStates,
                                                                               Set<String> voltageLevelIds, int numberOfLoadFlowsInParallel) {
        Map<State, List<Action>> actionsPerState = new LinkedHashMap<>();
        monitoredStates.forEach(monitoredState -> actionsPerState.put(monitoredState.state, monitoredState.actions));
        return MonitoringSecurityAnalysis.run(network, actionsPerState, voltageLevelIds, loadFlowProvider, loadFlowParameters, computationManager, numberOfLoadFlowsInParallel);
    }

    private MonitoringResult makeMonitoringResult(MonitoredState monitoredState, PhysicalParameter physicalParameter) {
        // Combine all CnecMonitoringResult into a MonitoringResult
        Cnec.SecurityStatus monitoringResultStatus = computeMonitoringResultStatus(monitoredState.cnecResults);

        BUSINESS_LOGS.info("-- '{}' Monitoring at state '{}' [end]", physicalParameter, monitoredState.state);
        return new MonitoringResult(physicalParameter,
            monitoredState.cnecResults,
            Map.of(monitoredState.state, new HashSet<>(monitoredState.networkActionsToApply)),
            monitoringResultStatus);
    }

    private Cnec.SecurityStatus computeMonitoringResultStatus(Set<CnecMonitoringResult<?>> cnecMonitoringResults) {
        if (cnecMonitoringResults.stream().anyMatch(cnecResult -> cnecResult.getMargin() < 0)) {
            return MonitoringResult.combineStatuses(
                cnecMonitoringResults.stream()
                    .map(CnecMonitoringResult::getCnecSecurityStatus)
                    .toArray(Cnec.SecurityStatus[]::new));
        }
        return Cnec.SecurityStatus.SECURE;
    }

    /**
     * The remedial actions of the RAO in the situation of the state (the preventive ones, and the ones of the state),
     * as actions to simulate: they are not applied on the network.
     */
    private List<Action> getOptimalRemedialActions(State state, Crac crac, Network network, RaoResult raoResult) {
        List<State> raStates = new ArrayList<>();
        if (!state.isPreventive() && Objects.nonNull(crac.getPreventiveState())) {
            raStates.add(crac.getPreventiveState());
        }
        raStates.add(state);
        List<NetworkAction> networkActions = new ArrayList<>();
        Map<RangeAction<?>, Double> setpoints = new HashMap<>();
        for (State raState : raStates) {
            raoResult.getActivatedNetworkActionsDuringState(raState).stream()
                .sorted(Comparator.comparing(NetworkAction::getId))
                .forEach(networkActions::add);
            raoResult.getActivatedRangeActionsDuringState(raState)
                .forEach(rangeAction -> setpoints.put(rangeAction, raoResult.getOptimizedSetPointOnState(raState, rangeAction)));
        }
        // set-point of the HVDC lines operated in AC emulation once their AC emulation is deactivated: it is not held by the network
        Map<String, Double> hvdcAcEmulationSetpoints = new HashMap<>();
        crac.getHvdcRangeActions().stream()
            .filter(hvdcRangeAction -> hvdcRangeAction.isAngleDroopActivePowerControlEnabled(network))
            .forEach(hvdcRangeAction -> hvdcAcEmulationSetpoints.put(hvdcRangeAction.getNetworkElementId(), hvdcRangeAction.getCurrentSetpoint(network)));
        List<Action> actions = new SimulatedRemedialActions(networkActions, setpoints, hvdcAcEmulationSetpoints).toPowsyblActions(network);
        checkActionsCanBeSimulated(actions, network, state);
        return actions;
    }

    private void checkActionsCanBeSimulated(List<Action> actions, Network network, State state) {
        OperatorStrategySupport.Mode mode = new OperatorStrategySupport.Mode(
            loadFlowParameters.isDc(), loadFlowParameters.isDistributedSlack(), loadFlowParameters.isHvdcAcEmulation());
        List<String> unsupportedActionIds = actions.stream()
            .filter(action -> !OperatorStrategySupport.isSupported(action, network, mode))
            .map(Action::getId)
            .toList();
        if (!unsupportedActionIds.isEmpty()) {
            throw new OpenRaoException(String.format("actions %s of state %s cannot be simulated by %s", unsupportedActionIds, state.getId(), loadFlowProvider));
        }
    }

    private MonitoringResult makeFailedMonitoringResultForStateWithNaNCnecResults(Crac crac, PhysicalParameter physicalParameter, State state, String failureReason) {
        Set<CnecMonitoringResult<?>> cnecMonitoringResults = new HashSet<>();
        getCnecs(crac, state).stream()
            .filter(cnec -> cnec.getPhysicalParameter() == physicalParameter)
            .forEach(cnec -> cnecMonitoringResults.add(makeFailedCnecResult(cnec)));
        return makeFailedMonitoringResultForState(physicalParameter, state, failureReason, cnecMonitoringResults);
    }

    private MonitoringResult makeFailedMonitoringResultForState(PhysicalParameter physicalParameter, State state, String failureReason, Set<CnecMonitoringResult<?>> cnecMonitoringResults) {
        BUSINESS_WARNS.warn(failureReason);
        return new MonitoringResult(physicalParameter, cnecMonitoringResults, Map.of(state, Collections.emptySet()), Cnec.SecurityStatus.FAILURE);
    }

    protected Set<I> getCnecs(Crac crac, State state) {
        return getCnecs(crac).stream().filter(cnec -> state.equals(cnec.getState())).collect(Collectors.toSet());
    }

    protected static void checkPhysicalParameter(MonitoringInput monitoringInput, PhysicalParameter expectedPhysicalParameter) {
        if (!monitoringInput.getPhysicalParameter().equals(expectedPhysicalParameter)) {
            throw new OpenRaoException(String.format("Can't run %s monitoring if physical parameter is %s in the monitoring input",
                expectedPhysicalParameter.toString(), monitoringInput.getPhysicalParameter().toString()));
        }
    }

    // Functions to override

    protected abstract Set<NetworkAction> getValidNetworkActionsAssociatedToCnec(Network network, Crac crac, Cnec cnec, PhysicalParameter physicalParameter, ZonalData<Scalable> scalableZonalData);

    /**
     * The network actions are not applied on the network: this gives the actions simulating them.
     *
     * @param simulatedActions the actions already simulated in the situation of the state, which are not applied on
     *                         the network either
     */
    protected abstract List<Action> simulateNetworkActions(Network network, List<Action> simulatedActions,
                                                           Set<NetworkAction> networkActionsToApply, ZonalData<Scalable> scalableZonalData, State state);

    /**
     * @param network only its structure is read
     * @param values  the computed voltages and angles
     */
    protected abstract CnecMonitoringResult<I> computeCnecResult(I cnec, Network network, MonitoringSecurityAnalysis.NetworkValues values, Unit unit);

    /**
     * The voltage levels whose voltages or angles are needed to monitor the CNEC
     */
    protected abstract Set<String> getVoltageLevelIds(I cnec, Network network);

    protected abstract Set<I> getCnecs(Crac crac);

    protected abstract CnecMonitoringResult<I> makeFailedCnecResult(I cnec);

}
