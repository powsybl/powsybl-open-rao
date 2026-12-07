/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package com.powsybl.openrao.raoimpl.commons;

import com.powsybl.action.Action;
import com.powsybl.action.SwitchAction;
import com.powsybl.action.TerminalsConnectionAction;
import com.powsybl.contingency.Contingency;
import com.powsybl.iidm.modification.NetworkModificationImpact;
import com.powsybl.iidm.network.Connectable;
import com.powsybl.iidm.network.Identifiable;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.Terminal;
import com.powsybl.iidm.network.ThreeSides;
import com.powsybl.iidm.network.util.HypotheticalTopology;
import com.powsybl.iidm.network.util.TopologyHypothesis;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.api.networkaction.SwitchPair;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Topology of the network as the RAO knows it: the network itself, which the RAO never modifies and which therefore
 * stays in its initial state, and the topological changes of the network actions since then (positions of switches,
 * connections and disconnections of elements).
 * <p>
 * The topology which results from these changes is computed by powsybl-core on the network, without modifying it and
 * whatever the kind of topology of its voltage levels. The network must not be modified as long as this object, or
 * a state deduced from it, is used.
 * <p>
 * This object is immutable: applying a network action returns a new state.
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
final class TopologyState {

    /**
     * Connection or disconnection of a network element (on one side, or on all of them if the side is null)
     */
    private record ConnectionChange(String elementId, ThreeSides side, boolean connect) {
    }

    private static final TopologyState NONE = new TopologyState(null, Map.of(), Map.of());

    private final Network referenceNetwork;
    // changes since the reference network; for a given switch or element side, the last change prevails
    private final Map<String, Boolean> switchOpen;
    private final Map<String, ConnectionChange> connectionChanges;
    // computed on demand
    private volatile HypotheticalTopology topology;

    private TopologyState(Network referenceNetwork, Map<String, Boolean> switchOpen, Map<String, ConnectionChange> connectionChanges) {
        this.referenceNetwork = referenceNetwork;
        this.switchOpen = switchOpen;
        this.connectionChanges = connectionChanges;
    }

    /**
     * A state without reference network, which cannot answer any question
     */
    static TopologyState none() {
        return NONE;
    }

    /**
     * Takes the network as reference: the RAO never modifies it, so it stays in the state it has when this method is
     * called, i.e. its initial state. No copy is made.
     */
    static TopologyState fromNetwork(Network network) {
        return new TopologyState(network, Map.of(), Map.of());
    }

    /**
     * Same topology, to be computed again on the reference network: needed when the reference network is a network
     * which is released and loaded again (its objects are then not the ones the topology was computed with).
     */
    TopologyState withoutComputedTopology() {
        return referenceNetwork == null ? this : new TopologyState(referenceNetwork, switchOpen, connectionChanges);
    }

    boolean isAvailable() {
        return referenceNetwork != null;
    }

    /**
     * State once the network action is applied (it is up to the caller to check that it can be applied)
     */
    TopologyState withNetworkAction(NetworkAction networkAction) {
        if (!isAvailable()) {
            return this;
        }
        Map<String, Boolean> newSwitchOpen = null;
        Map<String, ConnectionChange> newConnectionChanges = null;
        for (Action action : networkAction.getElementaryActions()) {
            if (action instanceof SwitchAction switchAction) {
                newSwitchOpen = newSwitchOpen != null ? newSwitchOpen : new LinkedHashMap<>(switchOpen);
                newSwitchOpen.put(switchAction.getSwitchId(), switchAction.isOpen());
            } else if (action instanceof SwitchPair switchPair) {
                newSwitchOpen = newSwitchOpen != null ? newSwitchOpen : new LinkedHashMap<>(switchOpen);
                newSwitchOpen.put(switchPair.getSwitchToOpenId(), true);
                newSwitchOpen.put(switchPair.getSwitchToCloseId(), false);
            } else if (action instanceof TerminalsConnectionAction terminalsAction) {
                newConnectionChanges = newConnectionChanges != null ? newConnectionChanges : new LinkedHashMap<>(connectionChanges);
                ThreeSides side = terminalsAction.getSide().orElse(null);
                String key = terminalsAction.getElementId() + "/" + side;
                // the change is put at the end: the changes are evaluated in the order of their application
                newConnectionChanges.remove(key);
                newConnectionChanges.put(key, new ConnectionChange(terminalsAction.getElementId(), side, !terminalsAction.isOpen()));
            }
        }
        if (newSwitchOpen == null && newConnectionChanges == null) {
            return this;
        }
        return new TopologyState(referenceNetwork, newSwitchOpen != null ? newSwitchOpen : switchOpen, newConnectionChanges != null ? newConnectionChanges : connectionChanges);
    }

    /**
     * The topology of the reference network once all the changes are applied
     */
    HypotheticalTopology getTopology() {
        checkAvailable();
        HypotheticalTopology result = topology;
        if (result == null) {
            result = HypotheticalTopology.compute(referenceNetwork, newHypothesisBuilder().build());
            topology = result;
        }
        return result;
    }

    /**
     * The topology of the reference network once all the changes are applied, followed by a contingency
     *
     * @throws OpenRaoException if the contingency cannot be applied on the network
     */
    HypotheticalTopology getTopologyAfterContingency(Contingency contingency) {
        checkAvailable();
        TopologyHypothesis.Builder builder = newHypothesisBuilder();
        TopologyHypotheses.addContingency(referenceNetwork, contingency, builder);
        return HypotheticalTopology.compute(referenceNetwork, builder.build());
    }

    /**
     * The changes since the reference network, as a hypothesis on the reference network
     */
    private TopologyHypothesis.Builder newHypothesisBuilder() {
        TopologyHypothesis.Builder builder = TopologyHypothesis.builder();
        switchOpen.forEach((switchId, open) -> {
            if (referenceNetwork.getSwitch(switchId) != null) {
                builder.withSwitchOpen(switchId, open);
            }
        });
        connectionChanges.values().forEach(change -> {
            List<Terminal> terminals = TopologyHypotheses.getTerminals(referenceNetwork, change.elementId, change.side);
            if (!terminals.isEmpty()) {
                builder.withTerminalsConnected(terminals, change.connect, TopologyHypotheses.getOperableSwitches(change.connect));
            }
        });
        return builder;
    }

    /**
     * Mirrors the impact on the network of the modification of a terminals connection action (see
     * {@code AbstractConnectDisconnectModification::hasImpactOnNetwork} in powsybl-core): it cannot be applied on an
     * element which cannot be connected or which does not have the requested side, and it has no impact if the
     * terminals are already in the requested state.
     */
    NetworkModificationImpact getImpact(TerminalsConnectionAction terminalsAction) {
        checkAvailable();
        ThreeSides side = terminalsAction.getSide().orElse(null);
        List<Terminal> terminals = TopologyHypotheses.getTerminals(referenceNetwork, terminalsAction.getElementId(), side);
        if (terminals.isEmpty()) {
            return NetworkModificationImpact.CANNOT_BE_APPLIED;
        }
        HypotheticalTopology currentTopology = getTopology();
        boolean connecting = !terminalsAction.isOpen();
        boolean noImpact = terminals.stream().allMatch(terminal -> currentTopology.isConnected(terminal) == connecting);
        return noImpact ? NetworkModificationImpact.NO_IMPACT_ON_NETWORK : NetworkModificationImpact.HAS_IMPACT_ON_NETWORK;
    }

    /**
     * Whether all the terminals of the network element are connected (true for an element without terminal)
     */
    boolean isConnected(String networkElementId) {
        HypotheticalTopology currentTopology = getTopology();
        return getTerminals(networkElementId).stream().allMatch(currentTopology::isConnected);
    }

    /**
     * Whether all the terminals of the network element are connected, to the main synchronous component
     */
    boolean isConnectedToMainSynchronousComponent(String networkElementId) {
        HypotheticalTopology currentTopology = getTopology();
        return getTerminals(networkElementId).stream()
            .allMatch(terminal -> currentTopology.isConnected(terminal) && currentTopology.isInMainSynchronousComponent(terminal));
    }

    /**
     * Whether all the terminals of the network element are in the main connected component
     */
    boolean isInMainConnectedComponent(String networkElementId) {
        HypotheticalTopology currentTopology = getTopology();
        return getTerminals(networkElementId).stream().allMatch(currentTopology::isInMainConnectedComponent);
    }

    private List<? extends Terminal> getTerminals(String networkElementId) {
        Identifiable<?> identifiable = referenceNetwork.getIdentifiable(networkElementId);
        return identifiable instanceof Connectable<?> connectable ? connectable.getTerminals() : List.of();
    }

    private void checkAvailable() {
        if (!isAvailable()) {
            throw new OpenRaoException("The topology of the network is unknown: the network state has been built without reference network");
        }
    }
}
