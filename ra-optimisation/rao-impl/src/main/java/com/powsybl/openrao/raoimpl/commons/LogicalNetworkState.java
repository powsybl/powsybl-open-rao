/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package com.powsybl.openrao.raoimpl.commons;

import com.powsybl.action.Action;
import com.powsybl.contingency.Contingency;
import com.powsybl.iidm.network.ComponentConstants;
import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.api.rangeaction.HvdcRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.openrao.raoimpl.result.api.OptimizationResult;
import com.powsybl.openrao.raoimpl.result.api.RangeActionSetpointResult;
import com.powsybl.openrao.raoimpl.result.impl.RangeActionSetpointResultImpl;
import com.powsybl.openrao.sensitivityanalysis.HvdcLinesState;
import com.powsybl.openrao.sensitivityanalysis.NetworkConnectivity;
import com.powsybl.openrao.sensitivityanalysis.SimulatedRemedialActions;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * State of the network as the RAO knows it, without reading it in the network: the state of the initial network
 * (read once) on top of which the remedial actions applied since then are tracked. What depends on the topology
 * (connection of the network elements) is evaluated by powsybl-core on the network itself, which is never modified
 * and stays in its initial state.
 * <p>
 * It makes the RAO independent of whether the remedial actions are actually applied on the network object or not.
 * This object is immutable: applying remedial actions returns a new state.
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
public final class LogicalNetworkState {

    // state of the HVDC lines in the initial network (AC emulation and converters mode)
    private final HvdcLinesState initialHvdcLinesState;
    // set-points of the range actions
    private final RangeActionSetpointResult setpoints;
    // network actions applied since the initial network, in the order of their application
    private final List<NetworkAction> appliedNetworkActions;
    // state of the network elements targeted by the remedial actions (switches, taps, injections...)
    private final NetworkElementsState elementsState;
    // topology of the network: reference network and topological changes applied since then
    private final TopologyState topologyState;

    // network actions of this state which are NOT applied on the network: they have to be simulated by the computations
    private final List<NetworkAction> networkActionsNotOnNetwork;

    // set-points held by the network when it does not follow the ones of this state (null if it follows them): the
    // set-points which differ have to be simulated by the computations
    private final RangeActionSetpointResult setpointsOnNetwork;

    private LogicalNetworkState(HvdcLinesState initialHvdcLinesState, RangeActionSetpointResult setpoints, List<NetworkAction> appliedNetworkActions,
                                NetworkElementsState elementsState, TopologyState topologyState) {
        this(initialHvdcLinesState, setpoints, appliedNetworkActions, elementsState, topologyState, List.of(), null);
    }

    private LogicalNetworkState(HvdcLinesState initialHvdcLinesState, RangeActionSetpointResult setpoints, List<NetworkAction> appliedNetworkActions,
                                NetworkElementsState elementsState, TopologyState topologyState, List<NetworkAction> networkActionsNotOnNetwork,
                                RangeActionSetpointResult setpointsOnNetwork) {
        this.networkActionsNotOnNetwork = networkActionsNotOnNetwork;
        this.setpointsOnNetwork = setpointsOnNetwork;
        this.initialHvdcLinesState = initialHvdcLinesState;
        this.setpoints = setpoints;
        this.appliedNetworkActions = appliedNetworkActions;
        this.elementsState = elementsState;
        this.topologyState = topologyState;
    }

    /**
     * Reads the state in the network. This must only be used on a network whose state is known, i.e. the initial
     * network of the RAO: afterwards, the state must be deduced from this one with the {@code with...} methods.
     *
     * @param crac      the CRAC whose remedial actions define the network elements to track
     * @param setpoints set-points of the range actions in this network
     */
    public static LogicalNetworkState fromNetwork(Network network, Crac crac, RangeActionSetpointResult setpoints) {
        // the network is the reference for everything which depends on the topology: it must not be modified afterwards
        return new LogicalNetworkState(readHvdcLinesState(network, crac.getHvdcRangeActions()), setpoints, List.of(), NetworkElementsState.fromNetwork(network, crac),
            TopologyState.fromNetwork(network));
    }

    /**
     * Same as {@link #fromNetwork(Network, Crac, RangeActionSetpointResult)}, without tracking the network elements
     * targeted by the network actions: {@link #hasImpact} and {@link #canBeApplied} cannot be used on such a state.
     */
    public static LogicalNetworkState fromNetwork(Network network, RangeActionSetpointResult setpoints) {
        Set<HvdcRangeAction> hvdcRangeActions = new HashSet<>();
        setpoints.getRangeActions().forEach(rangeAction -> {
            if (rangeAction instanceof HvdcRangeAction hvdcRangeAction) {
                hvdcRangeActions.add(hvdcRangeAction);
            }
        });
        return new LogicalNetworkState(readHvdcLinesState(network, hvdcRangeActions), setpoints, List.of(), NetworkElementsState.empty(), TopologyState.none());
    }

    /**
     * State of the HVDC lines of the network. The network is never modified: the active power that the lines operated
     * in AC emulation have at the beginning of the RAO is not written in it, it is the set-point of their range
     * actions. It is the set-point the lines are operated at once their AC emulation is deactivated.
     */
    private static HvdcLinesState readHvdcLinesState(Network network, Collection<HvdcRangeAction> hvdcRangeActions) {
        HvdcLinesState hvdcLinesState = HvdcLinesState.fromNetwork(network);
        Map<String, Double> acEmulationSetpoints = new HashMap<>();
        for (HvdcRangeAction hvdcRangeAction : hvdcRangeActions) {
            if (hvdcLinesState.isInAcEmulation(hvdcRangeAction.getNetworkElementId())) {
                acEmulationSetpoints.put(hvdcRangeAction.getNetworkElementId(), hvdcRangeAction.getCurrentSetpoint(network));
            }
        }
        return acEmulationSetpoints.isEmpty() ? hvdcLinesState : hvdcLinesState.withAcEmulationSetpoints(acEmulationSetpoints);
    }

    /**
     * Same state, whose topology is computed again on the network: to be used when the network is one which is
     * released and loaded again between two uses of the state (time-coupled optimization).
     */
    public LogicalNetworkState forReloadedNetwork() {
        return new LogicalNetworkState(initialHvdcLinesState, setpoints, appliedNetworkActions, elementsState, topologyState.withoutComputedTopology(),
            networkActionsNotOnNetwork, setpointsOnNetwork);
    }

    /**
     * Builds a state from an explicit description of the network, without reading any network.
     *
     * @param hvdcLinesState state of the HVDC lines
     * @param setpoints      set-points of the range actions
     */
    public static LogicalNetworkState of(HvdcLinesState hvdcLinesState, RangeActionSetpointResult setpoints) {
        return new LogicalNetworkState(hvdcLinesState, setpoints, List.of(), NetworkElementsState.empty(), TopologyState.none());
    }

    /**
     * State once the network actions are applied, in the given order. As on a network, a network action which cannot
     * be applied has no effect.
     * <p>
     * The set-points of the range actions acting on a PST or an injection modified by a network action are updated.
     */
    public LogicalNetworkState withNetworkActions(Collection<NetworkAction> networkActions) {
        if (networkActions.isEmpty()) {
            return this;
        }
        if (setpointsOnNetwork != null) {
            // the remedial actions of this state are not applied on the network
            return withNetworkActionsNotOnNetwork(networkActions);
        }
        return applyNetworkActions(networkActions);
    }

    private LogicalNetworkState applyNetworkActions(Collection<NetworkAction> networkActions) {
        List<NetworkAction> newAppliedNetworkActions = new ArrayList<>(appliedNetworkActions);
        NetworkElementsState newElementsState = elementsState;
        TopologyState newTopologyState = topologyState;
        Set<String> modifiedElements = new HashSet<>();
        for (NetworkAction networkAction : networkActions) {
            if (!newElementsState.isEmpty()) {
                Set<String> hvdcLinesInAcEmulation = initialHvdcLinesState.withNetworkActions(newAppliedNetworkActions).linesInAcEmulation();
                // as on a network, a network action which cannot be applied changes nothing
                if (newElementsState.canBeApplied(networkAction, hvdcLinesInAcEmulation, newTopologyState)) {
                    newElementsState = newElementsState.withNetworkAction(networkAction, hvdcLinesInAcEmulation, newTopologyState, modifiedElements);
                    newTopologyState = newTopologyState.withNetworkAction(networkAction);
                }
            }
            newAppliedNetworkActions.add(networkAction);
        }
        RangeActionSetpointResult newSetpoints = setpoints;
        if (!modifiedElements.isEmpty()) {
            Map<RangeAction<?>, Double> modifiedSetpoints = new HashMap<>();
            for (RangeAction<?> rangeAction : setpoints.getRangeActions()) {
                if (newElementsState.isTargetedBy(rangeAction, modifiedElements)) {
                    modifiedSetpoints.put(rangeAction, newElementsState.getSetpoint(rangeAction));
                }
            }
            newSetpoints = RangeActionSetpointResultImpl.buildFromPreviousSetpoints(setpoints, modifiedSetpoints);
        }
        return new LogicalNetworkState(initialHvdcLinesState, newSetpoints, newAppliedNetworkActions, newElementsState, newTopologyState, networkActionsNotOnNetwork, setpointsOnNetwork);
    }

    /**
     * Same as {@link #withNetworkActions}, for network actions which are not applied on the network: the computations
     * run on the network have to simulate them (see {@link #getNetworkActionsNotOnNetwork}).
     */
    public LogicalNetworkState withNetworkActionsNotOnNetwork(Collection<NetworkAction> networkActions) {
        if (networkActions.isEmpty()) {
            return this;
        }
        LogicalNetworkState newState = applyNetworkActions(networkActions);
        List<NetworkAction> newNetworkActionsNotOnNetwork = new ArrayList<>(networkActionsNotOnNetwork);
        newNetworkActionsNotOnNetwork.addAll(networkActions);
        return new LogicalNetworkState(newState.initialHvdcLinesState, newState.setpoints, newState.appliedNetworkActions, newState.elementsState,
            newState.topologyState, Collections.unmodifiableList(newNetworkActionsNotOnNetwork), setpointsOnNetwork);
    }

    /**
     * Network actions of this state which are not applied on the network, in the order of their application
     */
    public List<NetworkAction> getNetworkActionsNotOnNetwork() {
        return networkActionsNotOnNetwork;
    }

    /**
     * Same state, the remedial actions being from now on NOT applied on the network: the network stays as it is in
     * this state. The states deduced from this one keep track of the network actions which are not applied (see
     * {@link #withNetworkActions}) and of the set-points which differ from the ones held by the network, and the
     * computations run on the network have to simulate them (see {@link #getSimulatedRemedialActions}).
     */
    public LogicalNetworkState withRemedialActionsNotAppliedOnNetwork() {
        return withSetpointsNotAppliedOnNetwork();
    }

    /**
     * Same as {@link #withRemedialActionsNotAppliedOnNetwork()}
     */
    public LogicalNetworkState withSetpointsNotAppliedOnNetwork() {
        if (setpointsOnNetwork != null) {
            return this;
        }
        return new LogicalNetworkState(initialHvdcLinesState, setpoints, appliedNetworkActions, elementsState, topologyState, networkActionsNotOnNetwork, setpoints);
    }

    /**
     * Whether the set-points of the range actions are simulated by the computations, instead of being applied on the
     * network
     */
    public boolean simulatesSetpoints() {
        return setpointsOnNetwork != null;
    }

    /**
     * Remedial actions of this state which are not applied on the network: the network actions declared as such, and
     * the set-points which differ from the ones held by the network.
     */
    public SimulatedRemedialActions getSimulatedRemedialActions() {
        Map<RangeAction<?>, Double> setpointsNotOnNetwork = new HashMap<>();
        if (setpointsOnNetwork != null) {
            for (RangeAction<?> rangeAction : setpoints.getRangeActions()) {
                double setpoint = setpoints.getSetpoint(rangeAction);
                if (Math.abs(setpoint - setpointsOnNetwork.getSetpoint(rangeAction)) > 1e-6) {
                    setpointsNotOnNetwork.put(rangeAction, setpoint);
                }
            }
        }
        if (networkActionsNotOnNetwork.isEmpty() && setpointsNotOnNetwork.isEmpty()) {
            return SimulatedRemedialActions.none();
        }
        return new SimulatedRemedialActions(networkActionsNotOnNetwork, setpointsNotOnNetwork, initialHvdcLinesState.acEmulationSetpoints());
    }

    /**
     * State once the set-points are applied. A range action which is not in {@code newSetpoints} keeps its set-point,
     * unless it acts on the same network elements as a range action of {@code newSetpoints}.
     */
    public LogicalNetworkState withSetpoints(Map<RangeAction<?>, Double> newSetpoints) {
        if (newSetpoints.isEmpty()) {
            return this;
        }
        return new LogicalNetworkState(initialHvdcLinesState, RangeActionSetpointResultImpl.buildFromPreviousSetpoints(setpoints, newSetpoints), appliedNetworkActions,
            elementsState.withSetpoints(newSetpoints), topologyState, networkActionsNotOnNetwork, setpointsOnNetwork);
    }

    /**
     * State once the remedial actions of an optimization result are applied on a given state, in the order they
     * would be applied on a network: the activated network actions, then the optimized set-points of the range
     * actions activated on this state.
     */
    public LogicalNetworkState withOptimizationResult(OptimizationResult optimizationResult, State state) {
        Map<RangeAction<?>, Double> activatedSetpoints = new HashMap<>();
        optimizationResult.getActivatedRangeActions(state).forEach(rangeAction -> activatedSetpoints.put(rangeAction, optimizationResult.getOptimizedSetpoint(rangeAction, state)));
        return withNetworkActions(optimizationResult.getActivatedNetworkActions()).withSetpoints(activatedSetpoints);
    }

    /**
     * Whether the topology of the network is known, i.e. whether {@link #getConnectedComponentCount} can be used
     */
    public boolean knowsTopology() {
        return topologyState.isAvailable();
    }

    /**
     * Number of connected components of the network in this state, followed by a contingency if any. It is computed
     * on the reference network, without reading the network on which the remedial actions are applied.
     *
     * @throws OpenRaoException if the contingency cannot be applied on the network
     */
    public int getConnectedComponentCount(Optional<Contingency> contingency) {
        return contingency.isPresent()
            ? topologyState.getTopologyAfterContingency(contingency.get()).getConnectedComponentCount()
            : topologyState.getTopology().getConnectedComponentCount();
    }

    /**
     * Number of buses of the main connected component of the network in this state. It can only be used if
     * {@link #knowsTopology()}.
     */
    public int getMainConnectedComponentSize() {
        return topologyState.getTopology().getConnectedComponentSize(ComponentConstants.MAIN_NUM);
    }

    /**
     * Whether the network elements targeted by the network actions are tracked, i.e. whether {@link #hasImpact} and
     * {@link #canBeApplied} can be used
     */
    public boolean tracksNetworkElements() {
        return !elementsState.isEmpty();
    }

    /**
     * Whether the network action would modify the network. Same as {@code NetworkAction::hasImpactOnNetwork}, without
     * reading the network.
     */
    public boolean hasImpact(NetworkAction networkAction) {
        return elementsState.hasImpact(networkAction, getHvdcLinesInAcEmulation(), topologyState);
    }

    /**
     * Whether an elementary action would modify the network
     */
    public boolean hasImpact(Action elementaryAction) {
        return elementsState.hasImpact(elementaryAction, getHvdcLinesInAcEmulation(), topologyState);
    }

    /**
     * Whether the network action can be applied. Same as {@code NetworkAction::canBeApplied}, without reading the
     * network.
     */
    public boolean canBeApplied(NetworkAction networkAction) {
        return elementsState.canBeApplied(networkAction, getHvdcLinesInAcEmulation(), topologyState);
    }

    /**
     * Set-points of all the range actions
     */
    public RangeActionSetpointResult getSetpoints() {
        return setpoints;
    }

    /**
     * Set-points of the given range actions
     */
    public RangeActionSetpointResult getSetpoints(Set<RangeAction<?>> rangeActions) {
        return RangeActionSetpointResultImpl.buildFromPreviousSetpoints(rangeActions, setpoints, Map.of());
    }

    public double getSetpoint(RangeAction<?> rangeAction) {
        return getSetpoints(Set.of(rangeAction)).getSetpoint(rangeAction);
    }

    public List<NetworkAction> getAppliedNetworkActions() {
        return appliedNetworkActions;
    }

    /**
     * Whether the HVDC line of the range action is operated in AC emulation (in which case its set-point cannot be
     * optimized)
     */
    public boolean isInAcEmulation(HvdcRangeAction hvdcRangeAction) {
        return getHvdcLinesInAcEmulation().contains(hvdcRangeAction.getNetworkElementId());
    }

    private Set<String> getHvdcLinesInAcEmulation() {
        return initialHvdcLinesState.withNetworkActions(appliedNetworkActions).linesInAcEmulation();
    }

    /**
     * Connection of the network elements, to be given to the sensitivity analyses. It is evaluated on the reference
     * network.
     *
     * @param network only read when this state does not know the topology (i.e. outside of Castor): it must then be
     *                in the situation described by this state
     */
    public NetworkConnectivity getNetworkConnectivity(Network network) {
        return knowsTopology() ? new LogicalNetworkConnectivity(this) : NetworkConnectivity.ofNetwork(network);
    }

    private record LogicalNetworkConnectivity(LogicalNetworkState state) implements NetworkConnectivity {
        @Override
        public boolean isConnected(String networkElementId) {
            return state.topologyState.isConnected(networkElementId);
        }

        @Override
        public boolean isConnectedToMainSynchronousComponent(String networkElementId) {
            return state.topologyState.isConnectedToMainSynchronousComponent(networkElementId);
        }

        @Override
        public boolean isInMainConnectedComponent(String networkElementId) {
            return state.topologyState.isInMainConnectedComponent(networkElementId);
        }

        @Override
        public NetworkConnectivity withNetworkActions(Collection<NetworkAction> networkActions) {
            return networkActions.isEmpty() ? this : new LogicalNetworkConnectivity(state.withNetworkActions(networkActions));
        }
    }

    /**
     * State of the HVDC lines, to be given to the sensitivity analyses.
     * <p>
     * The converters mode of a line targeted by a HVDC range action is deduced from the sign of its set-point: a
     * negative set-point (including -0.0, which is the set-point read on a line with inverted converters and a null
     * active power) means that the converters are inverted. The mode of the other lines is the initial one.
     * <p>
     * The converters mode is the one held by the network: when the set-points are not applied on the network, it is
     * deduced from the set-points of the network. The sensitivity provider reads it in the network to orientate the
     * sensitivities to the HVDC set-points, even when it simulates another set-point.
     */
    public HvdcLinesState getHvdcLinesState() {
        if (setpointsOnNetwork != null) {
            // The remedial actions are not applied on the network, which is never modified: its converters mode is
            // the one read at the beginning. It is the one sensitivity providers refer to.
            return new HvdcLinesState(getHvdcLinesInAcEmulation(), initialHvdcLinesState.linesWithInvertedConverters(), initialHvdcLinesState.acEmulationSetpoints());
        }
        Set<String> linesWithInvertedConverters = new HashSet<>(initialHvdcLinesState.linesWithInvertedConverters());
        RangeActionSetpointResult networkSetpoints = setpoints;
        for (RangeAction<?> rangeAction : networkSetpoints.getRangeActions()) {
            if (rangeAction instanceof HvdcRangeAction hvdcRangeAction) {
                if (Double.compare(networkSetpoints.getSetpoint(rangeAction), 0.0) < 0) {
                    linesWithInvertedConverters.add(hvdcRangeAction.getNetworkElementId());
                } else {
                    linesWithInvertedConverters.remove(hvdcRangeAction.getNetworkElementId());
                }
            }
        }
        return new HvdcLinesState(getHvdcLinesInAcEmulation(), linesWithInvertedConverters, initialHvdcLinesState.acEmulationSetpoints());
    }
}
