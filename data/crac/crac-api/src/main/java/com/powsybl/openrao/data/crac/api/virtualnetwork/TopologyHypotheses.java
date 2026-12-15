/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package com.powsybl.openrao.data.crac.api.virtualnetwork;

import com.powsybl.contingency.Contingency;
import com.powsybl.contingency.ContingencyElement;
import com.powsybl.iidm.network.Connectable;
import com.powsybl.iidm.network.HvdcLine;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.Switch;
import com.powsybl.iidm.network.Terminal;
import com.powsybl.iidm.network.ThreeSides;
import com.powsybl.iidm.network.TieLine;
import com.powsybl.iidm.network.util.SwitchPredicates;
import com.powsybl.iidm.network.util.TopologyHypothesis;
import com.powsybl.openrao.commons.OpenRaoException;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Builds the topology hypotheses which describe the effect of remedial actions and contingencies on the topology of
 * a network, so that this effect can be evaluated without applying them on the network.
 * <p>
 * Nothing here depends on the kind of topology of the voltage levels: the hypotheses describe intentions (open a
 * switch, connect or disconnect an element), which powsybl-core translates.
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
final class TopologyHypotheses {

    // the switches which are operated by the modifications of the terminals connection actions, see
    // TerminalsConnectionAction::toModification (planned disconnection, and connection operating breakers only)
    private static final Predicate<Switch> OPENABLE_SWITCHES = SwitchPredicates.IS_OPEN.negate().and(SwitchPredicates.IS_NONFICTIONAL);
    private static final Predicate<Switch> CLOSABLE_SWITCHES = SwitchPredicates.IS_NON_NULL.and(SwitchPredicates.IS_NONFICTIONAL).and(SwitchPredicates.IS_BREAKER);

    private TopologyHypotheses() {
        // utility class
    }

    /**
     * The switches which may be operated to connect or disconnect an element, as the modifications of the terminals
     * connection actions do
     */
    static Predicate<Switch> getOperableSwitches(boolean connect) {
        return connect ? CLOSABLE_SWITCHES : OPENABLE_SWITCHES;
    }

    /**
     * Terminals of a network element on a given side (all of them if the side is null), as the connection
     * modifications of powsybl-core select them. Empty if the element does not exist or cannot be connected.
     */
    static List<Terminal> getTerminals(Network network, String elementId, ThreeSides side) {
        List<Terminal> terminals = new ArrayList<>();
        switch (network.getIdentifiable(elementId)) {
            case Connectable<?> connectable -> connectable.getTerminals().stream()
                .filter(terminal -> side == null || side.equals(terminal.getSide()))
                .forEach(terminals::add);
            case TieLine tieLine -> {
                if (side == null || side == ThreeSides.ONE) {
                    terminals.add(tieLine.getBoundaryLine1().getTerminal());
                }
                if (side == null || side == ThreeSides.TWO) {
                    terminals.add(tieLine.getBoundaryLine2().getTerminal());
                }
            }
            case HvdcLine hvdcLine -> {
                if (side == null || side == ThreeSides.ONE) {
                    terminals.add(hvdcLine.getConverterStation1().getTerminal());
                }
                if (side == null || side == ThreeSides.TWO) {
                    terminals.add(hvdcLine.getConverterStation2().getTerminal());
                }
            }
            case null, default -> {
                // nothing to connect or disconnect
            }
        }
        return terminals;
    }

    /**
     * Adds the switches which would be opened and the terminals which would be disconnected by the tripping of the
     * elements of the contingency. They are given by powsybl-core, which does not modify the network to find them.
     */
    static void addContingency(Network network, Contingency contingency, TopologyHypothesis.Builder builder) {
        if (!contingency.isValid(network)) {
            throw new OpenRaoException("Unable to apply contingency " + contingency.getId());
        }
        Set<Switch> switchesToOpen = new HashSet<>();
        Set<Terminal> terminalsToDisconnect = new HashSet<>();
        for (ContingencyElement element : contingency.getElements()) {
            element.toModification().traverse(network, switchesToOpen, terminalsToDisconnect);
        }
        switchesToOpen.forEach(aSwitch -> builder.withSwitchOpen(aSwitch.getId(), true));
        // these terminals have no switch to open: the predicate is not used
        terminalsToDisconnect.forEach(terminal -> builder.withTerminalConnected(terminal, false, SwitchPredicates.IS_NON_NULL));
    }
}
