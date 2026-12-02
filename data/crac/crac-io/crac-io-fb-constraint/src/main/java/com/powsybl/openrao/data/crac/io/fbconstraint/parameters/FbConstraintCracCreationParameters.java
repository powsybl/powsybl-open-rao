/*
 * Copyright (c) 2025, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.io.fbconstraint.parameters;

import com.powsybl.commons.extensions.AbstractExtension;
import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.data.crac.api.parameters.CracCreationParameters;
import com.powsybl.openrao.virtualhubs.HvdcConverter;
import com.powsybl.openrao.virtualhubs.InternalHvdc;
import com.powsybl.openrao.virtualhubs.VirtualHub;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;

import static com.powsybl.openrao.commons.logs.OpenRaoLoggerProvider.BUSINESS_WARNS;

/**
 * @author Roxane Chen {@literal <roxane.chen at rte-france.com>}
 */
public class FbConstraintCracCreationParameters extends AbstractExtension<CracCreationParameters> {
    private static final double DEFAULT_ICS_COST_UP = 10.0;
    private static final double DEFAULT_ICS_COST_DOWN = 10.0;
    private static final String DEFAULT = "default";

    private OffsetDateTime timestamp;
    private double icsCostUp = DEFAULT_ICS_COST_UP;
    private double icsCostDown = DEFAULT_ICS_COST_DOWN;
    private final Map<String, String> hvdcConverters = new TreeMap<>(); // node ID -> station name
    private final List<HvdcLine> hvdcLines = new ArrayList<>();

    @Override
    public String getName() {
        return "FbConstraintCracCreatorParameters";
    }

    public void setTimestamp(OffsetDateTime timestamp) {
        this.timestamp = timestamp;
    }

    public OffsetDateTime getTimestamp() {
        return timestamp;
    }

    public void setIcsCostUp(double icsCostUp) {
        this.icsCostUp = icsCostUp;
    }

    public double getIcsCostUp() {
        return icsCostUp;
    }

    public void setIcsCostDown(double icsCostDown) {
        this.icsCostDown = icsCostDown;
    }

    public double getIcsCostDown() {
        return icsCostDown;
    }

    public void addHvdcConverter(final String node, final String station) {
        this.hvdcConverters.put(node, station);
    }

    public void addHvdcConverters(final Map<String, String> hvdcConverters) {
        this.hvdcConverters.putAll(hvdcConverters);
    }

    public Map<String, String> getHvdcConverters() {
        return new TreeMap<>(hvdcConverters);
    }

    public void addHvdcLine(final HvdcLine hvdcLine) {
        this.hvdcLines.add(hvdcLine);
    }

    public void addHvdcLines(final List<HvdcLine> hvdcLines) {
        this.hvdcLines.addAll(hvdcLines);
    }

    public List<HvdcLine> getHvdcLines() {
        return new ArrayList<>(hvdcLines);
    }

    public void addHvdcElementsFromInternalHvdcs(final List<InternalHvdc> internalHvdcs) {
        final Map<String, String> converters = internalHvdcs.stream()
            .flatMap(hvdc -> hvdc.poles().stream())
            .flatMap(pole -> pole.converters().stream())
            .collect(Collectors.toMap(HvdcConverter::node, HvdcConverter::station));
        final List<HvdcLine> lines = internalHvdcs.stream()
            .flatMap(hvdc -> hvdc.poles().stream())
            .flatMap(pole -> pole.lines().stream())
            .map(line -> new HvdcLine(line.from(), line.to()))
            .toList();

        addHvdcConverters(converters);
        addHvdcLines(lines);
    }

    public void addHvdcElementsFromVirtualHubs(final List<VirtualHub> virtualHubs,
                                               final List<String> hvdcCodesToAdd,
                                               final Network network) {

        final List<VirtualHub> virtualHubsToAdd = virtualHubs.stream()
            .filter(vh -> hvdcCodesToAdd.contains(vh.code()))
            .collect(Collectors.toList()); // We need modifiable list here

        for (int i = 0; i < virtualHubsToAdd.size(); i++) {
            final VirtualHub virtualHub = virtualHubsToAdd.get(i);
            final String virtualHubCode = virtualHub.code();
            final String oppositeHubCode = virtualHub.oppositeHub();
            if (oppositeHubCode == null) {
                BUSINESS_WARNS.warn("VirtualHub {} has no opposite hub, it will be ignored", virtualHubCode);
            } else {
                final Optional<VirtualHub> oppositeVirtualHubOpt = virtualHubsToAdd.stream()
                    .filter(vh -> oppositeHubCode.equals(vh.code()))
                    .findFirst();
                if (oppositeVirtualHubOpt.isEmpty()) {
                    BUSINESS_WARNS.warn("Opposite hub {} couldn't be found, VirtualHub {} will be ignored", oppositeHubCode, virtualHubCode);
                } else {
                    // For now we work with monopolar HVDC. Bipolar mode will be implemented in the future.
                    final VirtualHub oppositeVirtualHub = oppositeVirtualHubOpt.get();

                    final String fromNode = virtualHub.nodeName();
                    final String toNode = oppositeVirtualHub.nodeName();

                    final String fromStation = getStation(network, fromNode);
                    final String toStation = getStation(network, toNode);

                    addHvdcConverter(fromNode, fromStation);
                    addHvdcConverter(toNode, toStation);

                    addHvdcLine(new HvdcLine(fromNode, toNode));

                    virtualHubsToAdd.remove(oppositeVirtualHub);
                }
            }
        }
    }

    private static String getStation(final Network network, final String fromNode) {
        return network.getBoundaryLineStream()
            .filter(l -> l.getPairingKey().equals(fromNode))
            .map(l -> l.getTerminal().getVoltageLevel().getId())
            .findFirst().orElse(DEFAULT);
    }
}
