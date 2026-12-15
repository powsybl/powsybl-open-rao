/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package com.powsybl.openrao.sensitivityanalysis;

import com.powsybl.action.HvdcAction;
import com.powsybl.iidm.network.HvdcLine;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.extensions.HvdcAngleDroopActivePowerControl;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.api.virtualnetwork.VirtualNetwork;

import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * State of the HVDC lines in the situation on which a sensitivity analysis is run. It is given by the caller, so that
 * the sensitivity analysis does not have to read it in the network.
 *
 * @param linesInAcEmulation          ids of the HVDC lines operated in AC emulation (angle-droop active power control enabled)
 * @param linesWithInvertedConverters ids of the HVDC lines whose converters mode is SIDE_1_INVERTER_SIDE_2_RECTIFIER
 * @param acEmulationSetpoints        signed active power set-point (positive from side 1 to side 2) at which a line
 *                                    is operated once its AC emulation is deactivated, by HVDC line id, when it is
 *                                    not the set-point held by the network: the active power the line has in AC
 *                                    emulation, which is not written in the network
 */
public record HvdcLinesState(Set<String> linesInAcEmulation, Set<String> linesWithInvertedConverters, Map<String, Double> acEmulationSetpoints) {

    public HvdcLinesState {
        linesInAcEmulation = Set.copyOf(linesInAcEmulation);
        linesWithInvertedConverters = Set.copyOf(linesWithInvertedConverters);
        acEmulationSetpoints = Map.copyOf(acEmulationSetpoints);
    }

    public HvdcLinesState(Set<String> linesInAcEmulation, Set<String> linesWithInvertedConverters) {
        this(linesInAcEmulation, linesWithInvertedConverters, Map.of());
    }

    public HvdcLinesState withAcEmulationSetpoints(Map<String, Double> newAcEmulationSetpoints) {
        return new HvdcLinesState(linesInAcEmulation, linesWithInvertedConverters, newAcEmulationSetpoints);
    }

    /**
     * Reads the state of the HVDC lines in the network. It must only be used when the network is known to be in the
     * situation on which the sensitivity analysis is run (e.g. initial network).
     */
    public static HvdcLinesState fromNetwork(Network network) {
        Set<String> linesInAcEmulation = new HashSet<>();
        Set<String> linesWithInvertedConverters = new HashSet<>();
        for (HvdcLine hvdcLine : network.getHvdcLines()) {
            HvdcAngleDroopActivePowerControl control = hvdcLine.getExtension(HvdcAngleDroopActivePowerControl.class);
            if (control != null && control.isEnabled()) {
                linesInAcEmulation.add(hvdcLine.getId());
            }
            if (hvdcLine.getConvertersMode() == HvdcLine.ConvertersMode.SIDE_1_INVERTER_SIDE_2_RECTIFIER) {
                linesWithInvertedConverters.add(hvdcLine.getId());
            }
        }
        return new HvdcLinesState(linesInAcEmulation, linesWithInvertedConverters);
    }

    /**
     * State of the HVDC lines of a virtual network. The converters mode is the one held by its base network, which
     * is never modified: the sensitivity provider reads it in the network to orientate the sensitivities to the HVDC
     * set-points, even when it simulates another set-point.
     */
    public static HvdcLinesState of(VirtualNetwork network) {
        HvdcLinesState baseState = fromNetwork(network.getBaseNetwork());
        Set<String> linesInAcEmulation = new HashSet<>();
        for (HvdcLine hvdcLine : network.getBaseNetwork().getHvdcLines()) {
            if (network.isInAcEmulation(hvdcLine.getId())) {
                linesInAcEmulation.add(hvdcLine.getId());
            }
        }
        return new HvdcLinesState(linesInAcEmulation, baseState.linesWithInvertedConverters(), network.getHvdcSetpoints());
    }

    public boolean isInAcEmulation(String hvdcLineId) {
        return linesInAcEmulation.contains(hvdcLineId);
    }

    public boolean hasInvertedConverters(String hvdcLineId) {
        return linesWithInvertedConverters.contains(hvdcLineId);
    }

    /**
     * State of the HVDC lines once the network actions are applied, in the given order: the HVDC actions which
     * enable or disable the AC emulation are taken into account.
     */
    public HvdcLinesState withNetworkActions(Collection<NetworkAction> networkActions) {
        Set<String> newLinesInAcEmulation = new HashSet<>(linesInAcEmulation);
        boolean modified = false;
        for (NetworkAction networkAction : networkActions) {
            for (var elementaryAction : networkAction.getElementaryActions()) {
                if (elementaryAction instanceof HvdcAction hvdcAction && hvdcAction.isAcEmulationEnabled().isPresent()) {
                    if (Boolean.TRUE.equals(hvdcAction.isAcEmulationEnabled().get())) {
                        modified |= newLinesInAcEmulation.add(hvdcAction.getHvdcId());
                    } else {
                        modified |= newLinesInAcEmulation.remove(hvdcAction.getHvdcId());
                    }
                }
            }
        }
        return modified ? new HvdcLinesState(newLinesInAcEmulation, linesWithInvertedConverters, acEmulationSetpoints) : this;
    }
}
