/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.monitoring.voltage;

import com.powsybl.iidm.network.Bus;
import com.powsybl.iidm.network.BusbarSection;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.VoltageLevel;
import com.powsybl.openrao.commons.MeasurementRounding;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.commons.Unit;
import com.powsybl.openrao.data.crac.api.cnec.Cnec;
import com.powsybl.openrao.data.crac.api.cnec.VoltageCnec;
import com.powsybl.openrao.monitoring.results.AbstractCnecMonitoringResult;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.DoubleStream;

/**
 * @author Roxane Chen {@literal <roxane.chen at rte-france.com>}
 */
public class VoltageCnecMonitoringResult extends AbstractCnecMonitoringResult<VoltageCnec> {
    private Double minVoltage;
    private Double maxVoltage;

    public VoltageCnecMonitoringResult(VoltageCnec voltageCnec, Unit unit, Network network) {
        super(voltageCnec, unit, network);
    }

    /**
     * The voltages are not read in the network (only its structure is): they are given by the voltages of the
     * energized buses of each voltage level, as a computation gives them.
     */
    public VoltageCnecMonitoringResult(VoltageCnec voltageCnec, Unit unit, Network network, Function<String, DoubleStream> voltagesOfVoltageLevel) {
        super(voltageCnec, unit);
        VoltageLevel voltageLevel = network.getVoltageLevel(cnec.getNetworkElementId());
        if (voltageLevel == null) {
            throw new OpenRaoException("Voltage level is missing on network element " + cnec.getNetworkElementId());
        }
        this.minVoltage = voltagesOfVoltageLevel.apply(voltageLevel.getId()).min().orElse(Double.NEGATIVE_INFINITY);
        this.maxVoltage = voltagesOfVoltageLevel.apply(voltageLevel.getId()).max().orElse(Double.POSITIVE_INFINITY);
        computeMargin();
    }

    public VoltageCnecMonitoringResult(VoltageCnec voltageCnec, Unit unit, Double minVoltage, Double maxVoltage) {
        super(voltageCnec, unit);
        this.minVoltage = minVoltage;
        this.maxVoltage = maxVoltage;
        computeMargin();
    }

    @Override
    public String print() {
        return String.format("Network element %s at state %s has a min voltage of %s kV and a max voltage of %s kV.",
            cnec.getNetworkElementId(),
            cnec.getState().getId(),
            MeasurementRounding.roundValueBasedOnMargin(minVoltage, margin, 2).doubleValue(),
            MeasurementRounding.roundValueBasedOnMargin(maxVoltage, margin, 2).doubleValue());
    }

    @Override
    protected void computeValue(Network network) {
        VoltageLevel voltageLevel = network.getVoltageLevel(cnec.getNetworkElementId());
        if (voltageLevel == null) {
            throw new OpenRaoException("Voltage level is missing on network element " + cnec.getNetworkElementId());
        }
        Set<Double> voltages = new HashSet<>();
        BusbarSection busbarSection = network.getBusbarSection(cnec.getNetworkElementId());
        if (busbarSection != null) {
            Double busBarVoltages = busbarSection.getV();
            voltages.add(busBarVoltages);
        } else {
            voltages.addAll(voltageLevel.getBusView().getBusStream().map(Bus::getV).collect(Collectors.toSet()));
        }
        this.minVoltage = voltages.stream().min(Double::compareTo).orElse(Double.NEGATIVE_INFINITY);
        this.maxVoltage = voltages.stream().max(Double::compareTo).orElse(Double.POSITIVE_INFINITY);
    }

    @Override
    protected void computeMargin() {
        double marginLowerBound = minVoltage - cnec.getLowerBound(unit).orElse(Double.NEGATIVE_INFINITY);
        double marginUpperBound = cnec.getUpperBound(unit).orElse(Double.POSITIVE_INFINITY) - maxVoltage;
        this.margin = Math.min(marginLowerBound, marginUpperBound);
    }

    @Override
    public Cnec.SecurityStatus getCnecSecurityStatus() {
        if (minVoltage.isNaN() || maxVoltage.isNaN()) {
            return Cnec.SecurityStatus.FAILURE;
        }
        if (margin >= 0) {
            return Cnec.SecurityStatus.SECURE;

        }
        boolean highVoltageConstraints = cnec.getUpperBound(unit).orElse(Double.POSITIVE_INFINITY) - maxVoltage < 0;
        boolean lowVoltageConstraints = minVoltage - cnec.getLowerBound(unit).orElse(Double.NEGATIVE_INFINITY) < 0;

        return getSecurityStatus(highVoltageConstraints, lowVoltageConstraints);
    }

    public double getMinVoltage() {
        return minVoltage;
    }

    public double getMaxVoltage() {
        return maxVoltage;
    }

    protected void checkUnit() {
        if (unit != Unit.KILOVOLT) {
            throw new OpenRaoException("A voltageCnecMonitoringResult must be in KILOVOLT");
        }
    }

}
