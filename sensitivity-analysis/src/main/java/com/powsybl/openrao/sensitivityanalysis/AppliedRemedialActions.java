/*
 * Copyright (c) 2021, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.sensitivityanalysis;

import com.powsybl.action.Action;
import com.powsybl.action.HvdcAction;
import com.powsybl.action.HvdcActionBuilder;
import com.powsybl.action.SwitchActionBuilder;
import com.powsybl.iidm.network.HvdcLine;
import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.api.networkaction.SwitchPair;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * @author Baptiste Seguinot {@literal <baptiste.seguinot at rte-france.com>}
 */
public class AppliedRemedialActions {

    private final Map<State, AppliedRemedialActionsPerState> appliedRa = new HashMap<>();
    // set-points of the range actions in the base case (i.e. without the remedial actions of this object)
    private final Map<RangeAction<?>, Double> baseCaseSetpoints = new HashMap<>();

    private static final class AppliedRemedialActionsPerState {
        private final Set<NetworkAction> networkActions = new HashSet<>();
        private final Map<RangeAction<?>, Double> rangeActions = new HashMap<>();

        private List<Action> toActions(Network network, Map<String, Double> hvdcAcEmulationSetpoints) {
            List<Action> actions = new ArrayList<>(networkActions.size() + rangeActions.size());
            actions.addAll(networkActions.stream().flatMap(a -> a.getElementaryActions().stream()).flatMap(a -> toPowsyblActions(a, network, hvdcAcEmulationSetpoints)).toList());
            actions.addAll(rangeActions.entrySet().stream().flatMap(e -> e.getKey().toActions(e.getValue(), network).stream()).toList());
            return actions;
        }

        /**
         * {@link SwitchPair} is an OpenRAO action, unknown to sensitivity providers: it is replaced by its two switch actions.
         */
        private static Stream<Action> toPowsyblActions(Action elementaryAction, Network network, Map<String, Double> hvdcAcEmulationSetpoints) {
            if (elementaryAction instanceof HvdcAction hvdcAction && !hvdcAction.isAcEmulationEnabled().orElse(true) && hvdcAction.getActivePowerSetpoint().isEmpty()) {
                // On a network, a line whose AC emulation is deactivated is operated at its active power set-point.
                // A sensitivity provider simulating the deactivation would instead keep the active power the line
                // had in AC emulation: the set-point of the line is given explicitly. It is the one of the network,
                // unless another one is known for the line (the network is never modified: the active power the line
                // has in AC emulation at the beginning of the RAO is not written in it).
                HvdcLine hvdcLine = network.getHvdcLine(hvdcAction.getHvdcId());
                Double signedSetpoint = hvdcAcEmulationSetpoints.get(hvdcAction.getHvdcId());
                if (hvdcLine != null) {
                    return Stream.of(new HvdcActionBuilder()
                        .withId(hvdcAction.getId())
                        .withHvdcId(hvdcAction.getHvdcId())
                        .withAcEmulationEnabled(false)
                        .withActivePowerSetpoint(signedSetpoint != null ? Math.abs(signedSetpoint) : hvdcLine.getActivePowerSetpoint())
                        .withConverterMode(getConvertersMode(signedSetpoint, hvdcLine))
                        .withRelativeValue(false)
                        .build());
                }
            }
            if (elementaryAction instanceof SwitchPair switchPair) {
                return Stream.of(
                    new SwitchActionBuilder()
                        .withId(switchPair.getId() + "_open")
                        .withNetworkElementId(switchPair.getSwitchToOpenId())
                        .withOpen(true)
                        .build(),
                    new SwitchActionBuilder()
                        .withId(switchPair.getId() + "_close")
                        .withNetworkElementId(switchPair.getSwitchToCloseId())
                        .withOpen(false)
                        .build());
            }
            return Stream.of(elementaryAction);
        }
    }

    /**
     * The network actions as powsybl actions, as sensitivity providers know them. The set-point of the HVDC lines whose
     * AC emulation is deactivated is read in the network.
     */
    static List<Action> toPowsyblActions(Collection<NetworkAction> networkActions, Network network) {
        return toPowsyblActions(networkActions, network, Map.of());
    }

    /**
     * @param hvdcAcEmulationSetpoints signed active power set-point at which a HVDC line is operated once its AC
     *                                 emulation is deactivated, when it is not the one held by the network
     */
    static List<Action> toPowsyblActions(Collection<NetworkAction> networkActions, Network network, Map<String, Double> hvdcAcEmulationSetpoints) {
        return networkActions.stream().flatMap(a -> a.getElementaryActions().stream())
            .flatMap(a -> AppliedRemedialActionsPerState.toPowsyblActions(a, network, hvdcAcEmulationSetpoints)).toList();
    }

    private static HvdcLine.ConvertersMode getConvertersMode(Double signedSetpoint, HvdcLine hvdcLine) {
        if (signedSetpoint == null) {
            return hvdcLine.getConvertersMode();
        }
        return signedSetpoint > 0 ? HvdcLine.ConvertersMode.SIDE_1_RECTIFIER_SIDE_2_INVERTER : HvdcLine.ConvertersMode.SIDE_1_INVERTER_SIDE_2_RECTIFIER;
    }

    /**
     * The remedial actions applied on the state, as powsybl actions.
     */
    List<Action> toActions(State state, Network network) {
        return toActions(state, network, Map.of());
    }

    List<Action> toActions(State state, Network network, Map<String, Double> hvdcAcEmulationSetpoints) {
        AppliedRemedialActionsPerState appliedRemedialActionsForThisState = appliedRa.get(state);
        if (appliedRemedialActionsForThisState == null) {
            return Collections.emptyList();
        }
        return appliedRemedialActionsForThisState.toActions(network, hvdcAcEmulationSetpoints);
    }

    public void addAppliedNetworkAction(State state, NetworkAction networkAction) {
        if (networkAction != null) {
            checkState(state);
            appliedRa.get(state).networkActions.add(networkAction);
        }
    }

    public void addAppliedNetworkActions(State state, Set<NetworkAction> networkActions) {
        if (!networkActions.isEmpty()) {
            checkState(state);
            appliedRa.get(state).networkActions.addAll(networkActions);
        }
    }

    public void addAppliedRangeAction(State state, RangeAction<?> rangeAction, double setpoint) {
        if (rangeAction != null) {
            checkState(state);
            appliedRa.get(state).rangeActions.put(rangeAction, setpoint);
        }
    }

    public void addAppliedRangeActions(State state, Map<RangeAction<?>, Double> rangeActions) {
        if (!rangeActions.isEmpty()) {
            checkState(state);
            appliedRa.get(state).rangeActions.putAll(rangeActions);
        }
    }

    /**
     * Declares the set-point of a range action in the base case. It makes it possible to detect that an applied range
     * action does not change anything compared to the base case, without reading the set-point in the network.
     */
    public void setBaseCaseSetpoint(RangeAction<?> rangeAction, double setpoint) {
        baseCaseSetpoints.put(rangeAction, setpoint);
    }

    public boolean isEmpty() {
        return getStatesWithRa().isEmpty();
    }

    public Set<State> getStatesWithRa() {
        // state with at least one network action applied
        // or state with at least one range action whose setpoint is different from the one of the base case
        // (a range action whose base case set-point is unknown is considered as different)
        return appliedRa.entrySet().stream()
            .filter(stateE -> !stateE.getValue().networkActions.isEmpty() || stateE.getValue().rangeActions.entrySet().stream()
                .anyMatch(raE -> !baseCaseSetpoints.containsKey(raE.getKey()) || Math.abs(baseCaseSetpoints.get(raE.getKey()) - raE.getValue()) > 1e-6))
            .map(Map.Entry::getKey)
            .collect(Collectors.toSet());
    }

    public Set<NetworkAction> getAppliedNetworkActions(State state) {
        if (appliedRa.containsKey(state)) {
            return appliedRa.get(state).networkActions;
        } else {
            return new HashSet<>();
        }
    }

    public Map<RangeAction<?>, Double> getAppliedRangeActions(State state) {
        if (appliedRa.containsKey(state)) {
            return appliedRa.get(state).rangeActions;
        } else {
            return new HashMap<>();
        }
    }

    /**
     * State of the HVDC lines once the remedial actions of the given state (and of the states before it) are applied
     * on a situation whose state of the HVDC lines is {@code baseCaseHvdcLinesState}. Only the AC emulation is
     * updated: the converters mode remains the one of the base case.
     */
    public HvdcLinesState getHvdcLinesState(State state, HvdcLinesState baseCaseHvdcLinesState) {
        List<NetworkAction> networkActions = new ArrayList<>();
        getStatesBeforeOrEqualTo(state).forEach(stateBefore -> networkActions.addAll(appliedRa.get(stateBefore).networkActions));
        return baseCaseHvdcLinesState.withNetworkActions(networkActions);
    }

    /**
     * Connection of the network elements once the network actions of the given state (and of the states before it)
     * are applied on a situation whose connectivity is {@code baseCaseConnectivity}.
     */
    public NetworkConnectivity getNetworkConnectivity(State state, NetworkConnectivity baseCaseConnectivity) {
        List<NetworkAction> networkActions = new ArrayList<>();
        getStatesBeforeOrEqualTo(state).forEach(stateBefore -> networkActions.addAll(appliedRa.get(stateBefore).networkActions));
        return baseCaseConnectivity.withNetworkActions(networkActions);
    }

    private List<State> getStatesBeforeOrEqualTo(State state) {
        return appliedRa.keySet().stream().filter(stateBefore ->
                (stateBefore.getInstant().comesBefore(state.getInstant()) || stateBefore.getInstant().equals(state.getInstant()))
                    && (stateBefore.getContingency().isEmpty() || stateBefore.getContingency().equals(state.getContingency())))
            .sorted(Comparator.comparingInt(stateBefore -> stateBefore.getInstant().getOrder()))
            .toList();
    }

    public void applyOnNetwork(State state, Network network) {
        // Apply remedial actions from all states before or equal to given state
        appliedRa.keySet().stream().filter(stateBefore ->
            (stateBefore.getInstant().comesBefore(state.getInstant()) || stateBefore.getInstant().equals(state.getInstant()))
                && (stateBefore.getContingency().isEmpty() || stateBefore.getContingency().equals(state.getContingency())))
            .sorted(Comparator.comparingInt(stateBefore -> stateBefore.getInstant().getOrder()))
            .forEach(stateBefore -> {
                // network actions need to be applied BEFORE range actions because to apply HVDC range actions we need to apply AC emulation deactivation network actions beforehand
                appliedRa.get(stateBefore).networkActions.forEach(networkAction -> networkAction.apply(network));
                appliedRa.get(stateBefore).rangeActions.forEach((rangeAction, setPoint) -> rangeAction.apply(network, setPoint));
            });
    }

    public AppliedRemedialActions copy() {
        AppliedRemedialActions ara = new AppliedRemedialActions();
        appliedRa.forEach((state, appliedRaOnState) -> {
            ara.addAppliedNetworkActions(state, appliedRaOnState.networkActions);
            ara.addAppliedRangeActions(state, appliedRaOnState.rangeActions);
        });
        ara.baseCaseSetpoints.putAll(baseCaseSetpoints);
        return ara;
    }

    public AppliedRemedialActions copyNetworkActionsAndAutomaticRangeActions() {
        AppliedRemedialActions ara = new AppliedRemedialActions();
        appliedRa.forEach((state, appliedRaOnState) -> ara.addAppliedNetworkActions(state, appliedRaOnState.networkActions));
        appliedRa.forEach((state, appliedRaOnState) -> {
            if (state.getInstant().isAuto()) {
                ara.addAppliedRangeActions(state, appliedRaOnState.rangeActions);
            }
        });
        return ara;
    }

    private void checkState(State state) {
        if (!state.getInstant().isCurative() && !state.getInstant().isAuto()) {
            throw new OpenRaoException("Sensitivity analysis with applied remedial actions only work with CURATIVE and AUTO remedial actions.");
        }
        appliedRa.putIfAbsent(state, new AppliedRemedialActionsPerState());
    }

    public AppliedRemedialActions copyCurative() {
        Map<State, AppliedRemedialActionsPerState> curativeMap = appliedRa.entrySet().stream().filter(entry -> entry.getKey().getInstant().isCurative())
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        AppliedRemedialActions ara = new AppliedRemedialActions();
        curativeMap.forEach((state, appliedRaOnState) -> {
            ara.addAppliedNetworkActions(state, appliedRaOnState.networkActions);
            ara.addAppliedRangeActions(state, appliedRaOnState.rangeActions);
        });
        return ara;
    }
}
