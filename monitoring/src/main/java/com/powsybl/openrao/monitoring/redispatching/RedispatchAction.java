/*
 * Copyright (c) 2024, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.monitoring.redispatching;

import com.powsybl.action.Action;
import com.powsybl.action.GeneratorActionBuilder;
import com.powsybl.action.LoadActionBuilder;
import com.powsybl.iidm.modification.scalable.Scalable;
import com.powsybl.iidm.modification.scalable.ScalingParameters;
import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.Injection;
import com.powsybl.iidm.network.Load;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.TopologyKind;
import com.powsybl.iidm.network.VoltageLevel;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static com.powsybl.openrao.commons.logs.OpenRaoLoggerProvider.BUSINESS_WARNS;

/**
 * A redispatch action collects a quantity of power to be redispatched (powerToBeRedispatched) in country (countryName)
 * according to glsks that exclude networkElementsToBeExcluded.
 *
 * @author Godelaine de Montmorillon {@literal <godelaine.demontmorillon at rte-france.com>}
 */
public class RedispatchAction {
    private final double powerToBeRedispatched;
    private final Set<String> networkElementsToBeExcluded;
    private final Scalable scalable;

    private static final String ACTION_ID_PREFIX = "redispatching-";
    private static final String BUS_ID = "B";

    public RedispatchAction(double powerToBeRedispatched, Set<String> networkElementsToBeExcluded, Scalable scalable) {
        this.powerToBeRedispatched = powerToBeRedispatched; // positive for generation, negative for load
        this.networkElementsToBeExcluded = networkElementsToBeExcluded;
        this.scalable = Objects.requireNonNull(scalable);
    }

    /**
     * Scales power to redispatch (positive for generation, negative for load), without modifying the network: the
     * scaling is computed on a working network which only contains the injections of the scalable, and is returned
     * as actions giving the new active power of the injections it changes.
     *
     * @param network               its generators and loads are read, it is not modified
     * @param simulatedActivePowers active power of the injections whose value is not the one of the network (remedial
     *                              actions which are not applied on the network), by injection id
     */
    public List<Action> toActions(Network network, Map<String, Double> simulatedActivePowers) {
        Network workingNetwork = createWorkingNetwork(network, simulatedActivePowers);
        Map<String, Double> initialGeneratorTargetPs = workingNetwork.getGeneratorStream().collect(Collectors.toMap(Generator::getId, Generator::getTargetP));
        Map<String, Double> initialLoadP0s = workingNetwork.getLoadStream().collect(Collectors.toMap(Load::getId, Load::getP0));
        Map<String, Double> initialLoadQ0s = workingNetwork.getLoadStream().collect(Collectors.toMap(Load::getId, Load::getQ0));

        ScalingParameters scalingParameters = new ScalingParameters().setIgnoredInjectionIds(networkElementsToBeExcluded);
        double redispatchedPower = scalable.scale(workingNetwork, powerToBeRedispatched, scalingParameters);
        if (Math.abs(redispatchedPower - powerToBeRedispatched) > 1) {
            BUSINESS_WARNS.warn("Redispatching failed: asked={} MW, applied={} MW", powerToBeRedispatched, redispatchedPower);
        }

        List<Action> actions = new ArrayList<>();
        workingNetwork.getGeneratorStream()
            .filter(generator -> generator.getTargetP() != initialGeneratorTargetPs.get(generator.getId()))
            .sorted(Comparator.comparing(Generator::getId))
            .forEach(generator -> actions.add(new GeneratorActionBuilder()
                .withId(ACTION_ID_PREFIX + generator.getId())
                .withGeneratorId(generator.getId())
                .withActivePowerRelativeValue(false)
                .withActivePowerValue(generator.getTargetP())
                .build()));
        workingNetwork.getLoadStream()
            .filter(load -> load.getP0() != initialLoadP0s.get(load.getId()) || load.getQ0() != initialLoadQ0s.get(load.getId()))
            .sorted(Comparator.comparing(Load::getId))
            .forEach(load -> {
                LoadActionBuilder builder = new LoadActionBuilder()
                    .withId(ACTION_ID_PREFIX + load.getId())
                    .withLoadId(load.getId())
                    .withRelativeValue(false)
                    .withActivePowerValue(load.getP0());
                if (load.getQ0() != initialLoadQ0s.get(load.getId())) {
                    builder.withReactivePowerValue(load.getQ0());
                }
                actions.add(builder.build());
            });
        return actions;
    }

    /**
     * A network with a single bus, which only contains the generators and the loads of the scalable: what a scaling
     * reads and writes.
     */
    private Network createWorkingNetwork(Network network, Map<String, Double> simulatedActivePowers) {
        Network workingNetwork = Network.create("redispatching", "virtual");
        VoltageLevel voltageLevel = workingNetwork.newVoltageLevel()
            .setId("VL")
            .setNominalV(400)
            .setTopologyKind(TopologyKind.BUS_BREAKER)
            .add();
        voltageLevel.getBusBreakerView().newBus().setId(BUS_ID).add();
        for (Injection<?> injection : scalable.filterInjections(network)) {
            // an injection which is not connected is not scaled
            String connectedBusId = injection.getTerminal().isConnected() ? BUS_ID : null;
            if (injection instanceof Generator generator && workingNetwork.getGenerator(generator.getId()) == null) {
                voltageLevel.newGenerator()
                    .setId(generator.getId())
                    .setBus(connectedBusId)
                    .setConnectableBus(BUS_ID)
                    .setMinP(generator.getMinP())
                    .setMaxP(generator.getMaxP())
                    .setTargetP(simulatedActivePowers.getOrDefault(generator.getId(), generator.getTargetP()))
                    .setVoltageRegulatorOn(false)
                    .setTargetQ(0)
                    .add();
            } else if (injection instanceof Load load && workingNetwork.getLoad(load.getId()) == null) {
                voltageLevel.newLoad()
                    .setId(load.getId())
                    .setBus(connectedBusId)
                    .setConnectableBus(BUS_ID)
                    .setP0(simulatedActivePowers.getOrDefault(load.getId(), load.getP0()))
                    .setQ0(load.getQ0())
                    .add();
            }
        }
        return workingNetwork;
    }
}
