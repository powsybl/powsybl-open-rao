/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package com.powsybl.openrao.data.crac.api.virtualnetwork;

import com.powsybl.iidm.network.ThreeSides;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What differs between a {@link VirtualNetwork} and its base network: the values of the attributes of the network
 * elements which have been modified, and the connections and disconnections of elements, in the order of their
 * application. A value is here only once it has been set: the other ones are those of the base network.
 * <p>
 * This object only holds data, and is immutable: a modified delta is built with {@link #toBuilder()}.
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
final class NetworkDelta {

    /**
     * Connection or disconnection of a network element (on one side, or on all of them if the side is null)
     */
    record ConnectionChange(String elementId, ThreeSides side, boolean connect) {
    }

    static final NetworkDelta EMPTY = new NetworkDelta(Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of());

    // positions of the switches; for a given switch, the last change prevails
    private final Map<String, Boolean> switchOpen;
    // connections and disconnections, in the order of their application; for a given element side, the last change prevails
    private final Map<String, ConnectionChange> connectionChanges;
    private final Map<String, Integer> pstTap;
    private final Map<String, Double> generatorTargetP;
    private final Map<String, Double> loadP0;
    private final Map<String, Double> boundaryLineP0;
    private final Map<String, Integer> shuntSectionCount;
    // whether the AC emulation of a HVDC line is enabled
    private final Map<String, Boolean> hvdcAcEmulation;
    // active power set-point of a HVDC line, positive from side 1 to side 2: its sign gives the converters mode
    private final Map<String, Double> hvdcSetpoint;

    private NetworkDelta(Map<String, Boolean> switchOpen, Map<String, ConnectionChange> connectionChanges, Map<String, Integer> pstTap,
                         Map<String, Double> generatorTargetP, Map<String, Double> loadP0, Map<String, Double> boundaryLineP0,
                         Map<String, Integer> shuntSectionCount, Map<String, Boolean> hvdcAcEmulation, Map<String, Double> hvdcSetpoint) {
        this.switchOpen = switchOpen;
        this.connectionChanges = connectionChanges;
        this.pstTap = pstTap;
        this.generatorTargetP = generatorTargetP;
        this.loadP0 = loadP0;
        this.boundaryLineP0 = boundaryLineP0;
        this.shuntSectionCount = shuntSectionCount;
        this.hvdcAcEmulation = hvdcAcEmulation;
        this.hvdcSetpoint = hvdcSetpoint;
    }

    // ----- values which have been set (null if the value is the one of the base network)

    Boolean getSwitchOpen(String switchId) {
        return switchOpen.get(switchId);
    }

    Integer getPstTap(String transformerId) {
        return pstTap.get(transformerId);
    }

    Double getGeneratorTargetP(String generatorId) {
        return generatorTargetP.get(generatorId);
    }

    Double getLoadP0(String loadId) {
        return loadP0.get(loadId);
    }

    Double getBoundaryLineP0(String boundaryLineId) {
        return boundaryLineP0.get(boundaryLineId);
    }

    Integer getShuntSectionCount(String shuntCompensatorId) {
        return shuntSectionCount.get(shuntCompensatorId);
    }

    Boolean getHvdcAcEmulation(String hvdcLineId) {
        return hvdcAcEmulation.get(hvdcLineId);
    }

    Double getHvdcSetpoint(String hvdcLineId) {
        return hvdcSetpoint.get(hvdcLineId);
    }

    // ----- all the values which have been set, by id of network element

    Map<String, Integer> getPstTaps() {
        return pstTap;
    }

    Map<String, Double> getGeneratorTargetPs() {
        return generatorTargetP;
    }

    Map<String, Double> getLoadP0s() {
        return loadP0;
    }

    Map<String, Double> getBoundaryLineP0s() {
        return boundaryLineP0;
    }

    Map<String, Integer> getShuntSectionCounts() {
        return shuntSectionCount;
    }

    /**
     * Signed active power set-points of the HVDC lines (positive from side 1 to side 2)
     */
    Map<String, Double> getHvdcSetpoints() {
        return hvdcSetpoint;
    }

    /**
     * Positions of the switches which have been set
     */
    Map<String, Boolean> getSwitchOpen() {
        return switchOpen;
    }

    /**
     * Connections and disconnections, in the order of their application
     */
    Iterable<ConnectionChange> getConnectionChanges() {
        return connectionChanges.values();
    }

    /**
     * Whether the AC emulation of the HVDC lines is enabled, for the lines on which it has been set
     */
    Map<String, Boolean> getHvdcAcEmulation() {
        return hvdcAcEmulation;
    }

    /**
     * Whether this delta describes the same topology as another one, built from it or from which it has been built
     */
    boolean hasSameTopologyAs(NetworkDelta other) {
        // a builder only replaces the maps it modifies
        return switchOpen == other.switchOpen && connectionChanges == other.connectionChanges;
    }

    Builder toBuilder() {
        return new Builder(this);
    }

    /**
     * Builds a delta from another one. The values set in the builder can be read back, so that changes which depend
     * on the previous ones (relative values) can be chained.
     */
    static final class Builder {
        private final NetworkDelta base;
        // the maps of the base delta, replaced by a copy when modified
        private Map<String, Boolean> switchOpen;
        private Map<String, ConnectionChange> connectionChanges;
        private Map<String, Integer> pstTap;
        private Map<String, Double> generatorTargetP;
        private Map<String, Double> loadP0;
        private Map<String, Double> boundaryLineP0;
        private Map<String, Integer> shuntSectionCount;
        private Map<String, Boolean> hvdcAcEmulation;
        private Map<String, Double> hvdcSetpoint;

        private Builder(NetworkDelta base) {
            this.base = base;
            this.switchOpen = base.switchOpen;
            this.connectionChanges = base.connectionChanges;
            this.pstTap = base.pstTap;
            this.generatorTargetP = base.generatorTargetP;
            this.loadP0 = base.loadP0;
            this.boundaryLineP0 = base.boundaryLineP0;
            this.shuntSectionCount = base.shuntSectionCount;
            this.hvdcAcEmulation = base.hvdcAcEmulation;
            this.hvdcSetpoint = base.hvdcSetpoint;
        }

        Builder setSwitchOpen(String switchId, boolean open) {
            if (switchOpen == base.switchOpen) {
                switchOpen = new LinkedHashMap<>(switchOpen);
            }
            switchOpen.put(switchId, open);
            return this;
        }

        Builder setConnected(String elementId, ThreeSides side, boolean connect) {
            if (connectionChanges == base.connectionChanges) {
                connectionChanges = new LinkedHashMap<>(connectionChanges);
            }
            String key = elementId + "/" + side;
            // the change is put at the end: the changes are evaluated in the order of their application
            connectionChanges.remove(key);
            connectionChanges.put(key, new ConnectionChange(elementId, side, connect));
            return this;
        }

        Integer getPstTap(String transformerId) {
            return pstTap.get(transformerId);
        }

        Builder setPstTap(String transformerId, int tap) {
            if (pstTap == base.pstTap) {
                pstTap = new HashMap<>(pstTap);
            }
            pstTap.put(transformerId, tap);
            return this;
        }

        Double getGeneratorTargetP(String generatorId) {
            return generatorTargetP.get(generatorId);
        }

        Builder setGeneratorTargetP(String generatorId, double targetP) {
            if (generatorTargetP == base.generatorTargetP) {
                generatorTargetP = new HashMap<>(generatorTargetP);
            }
            generatorTargetP.put(generatorId, targetP);
            return this;
        }

        Double getLoadP0(String loadId) {
            return loadP0.get(loadId);
        }

        Builder setLoadP0(String loadId, double p0) {
            if (loadP0 == base.loadP0) {
                loadP0 = new HashMap<>(loadP0);
            }
            loadP0.put(loadId, p0);
            return this;
        }

        Double getBoundaryLineP0(String boundaryLineId) {
            return boundaryLineP0.get(boundaryLineId);
        }

        Builder setBoundaryLineP0(String boundaryLineId, double p0) {
            if (boundaryLineP0 == base.boundaryLineP0) {
                boundaryLineP0 = new HashMap<>(boundaryLineP0);
            }
            boundaryLineP0.put(boundaryLineId, p0);
            return this;
        }

        Builder setShuntSectionCount(String shuntCompensatorId, int sectionCount) {
            if (shuntSectionCount == base.shuntSectionCount) {
                shuntSectionCount = new HashMap<>(shuntSectionCount);
            }
            shuntSectionCount.put(shuntCompensatorId, sectionCount);
            return this;
        }

        Builder setHvdcAcEmulation(String hvdcLineId, boolean enabled) {
            if (hvdcAcEmulation == base.hvdcAcEmulation) {
                hvdcAcEmulation = new HashMap<>(hvdcAcEmulation);
            }
            hvdcAcEmulation.put(hvdcLineId, enabled);
            return this;
        }

        Builder setHvdcSetpoint(String hvdcLineId, double signedSetpoint) {
            if (hvdcSetpoint == base.hvdcSetpoint) {
                hvdcSetpoint = new HashMap<>(hvdcSetpoint);
            }
            hvdcSetpoint.put(hvdcLineId, signedSetpoint);
            return this;
        }

        NetworkDelta build() {
            return new NetworkDelta(switchOpen, connectionChanges, pstTap, generatorTargetP, loadP0, boundaryLineP0, shuntSectionCount, hvdcAcEmulation, hvdcSetpoint);
        }
    }
}
