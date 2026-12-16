/*
 * Copyright (c) 2021, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.sensitivityanalysis;

import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.openrao.data.crac.api.virtualnetwork.VirtualNetwork;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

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
    }

    /**
     * The situation once the remedial actions applied on the state are applied on the given one: they are not applied
     * on any network, the virtual network keeps track of them.
     */
    public VirtualNetwork applyOn(VirtualNetwork network, State state) {
        AppliedRemedialActionsPerState appliedRemedialActionsForThisState = appliedRa.get(state);
        if (appliedRemedialActionsForThisState == null) {
            return network;
        }
        // in the order of their ids: the result does not depend on the order in which they have been added
        return network
            .withNetworkActions(appliedRemedialActionsForThisState.networkActions.stream().sorted(Comparator.comparing(NetworkAction::getId)).toList())
            .withSetpoints(appliedRemedialActionsForThisState.rangeActions);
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
