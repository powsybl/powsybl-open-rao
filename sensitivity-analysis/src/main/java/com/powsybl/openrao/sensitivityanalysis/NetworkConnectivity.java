/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package com.powsybl.openrao.sensitivityanalysis;

import com.powsybl.iidm.network.Bus;
import com.powsybl.iidm.network.Connectable;
import com.powsybl.iidm.network.Identifiable;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.Terminal;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.api.virtualnetwork.VirtualNetwork;

import java.util.Collection;
import java.util.List;

/**
 * Connection of the network elements in the situation on which a sensitivity analysis is run (before any
 * contingency). It is given by the caller, so that the sensitivity analysis does not have to read it in the network.
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
public interface NetworkConnectivity {

    /**
     * Whether all the terminals of the network element are connected. True for an element without terminal.
     */
    boolean isConnected(String networkElementId);

    /**
     * Whether all the terminals of the network element are connected, to the main synchronous component
     */
    boolean isConnectedToMainSynchronousComponent(String networkElementId);

    /**
     * Whether all the terminals of the network element are in the main connected component
     */
    boolean isInMainConnectedComponent(String networkElementId);

    /**
     * The connectivity once the network actions are applied on this situation
     */
    NetworkConnectivity withNetworkActions(Collection<NetworkAction> networkActions);

    /**
     * The connection of the network elements of a virtual network
     */
    static NetworkConnectivity of(VirtualNetwork network) {
        return new NetworkConnectivity() {
            @Override
            public boolean isConnected(String networkElementId) {
                return network.isConnected(networkElementId);
            }

            @Override
            public boolean isConnectedToMainSynchronousComponent(String networkElementId) {
                return network.isConnectedToMainSynchronousComponent(networkElementId);
            }

            @Override
            public boolean isInMainConnectedComponent(String networkElementId) {
                return network.isInMainConnectedComponent(networkElementId);
            }

            @Override
            public NetworkConnectivity withNetworkActions(Collection<NetworkAction> networkActions) {
                return networkActions.isEmpty() ? this : of(network.withNetworkActions(networkActions));
            }
        };
    }

    /**
     * Reads the connection of the network elements in the network, each time it is asked for. It must only be used
     * when the network is known to be in the situation on which the sensitivity analysis is run: in particular, the
     * network actions of {@link #withNetworkActions} are supposed to be applied on the network by the caller.
     */
    static NetworkConnectivity ofNetwork(Network network) {
        return new NetworkConnectivity() {
            private List<? extends Terminal> getTerminals(String networkElementId) {
                Identifiable<?> identifiable = network.getIdentifiable(networkElementId);
                return identifiable instanceof Connectable<?> connectable ? connectable.getTerminals() : List.of();
            }

            @Override
            public boolean isConnected(String networkElementId) {
                return getTerminals(networkElementId).stream().allMatch(Terminal::isConnected);
            }

            @Override
            public boolean isConnectedToMainSynchronousComponent(String networkElementId) {
                return getTerminals(networkElementId).stream()
                    .allMatch(terminal -> terminal.isConnected() && terminal.getBusBreakerView().getBus().isInMainSynchronousComponent());
            }

            @Override
            public boolean isInMainConnectedComponent(String networkElementId) {
                return getTerminals(networkElementId).stream().allMatch(terminal -> {
                    // if the terminal is disconnected, it has no bus
                    Bus bus = terminal.getBusView().getBus();
                    return bus != null && bus.isInMainConnectedComponent();
                });
            }

            @Override
            public NetworkConnectivity withNetworkActions(Collection<NetworkAction> networkActions) {
                return this;
            }
        };
    }
}
