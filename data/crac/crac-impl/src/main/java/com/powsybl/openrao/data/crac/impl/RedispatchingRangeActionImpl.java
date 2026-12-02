/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.impl;

import com.powsybl.action.GeneratorActionBuilder;
import com.powsybl.action.LoadActionBuilder;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.Load;
import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.crac.api.range.StandardRange;
import com.powsybl.openrao.data.crac.api.rangeaction.RedispatchingRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.VariationDirection;
import com.powsybl.openrao.data.crac.api.usagerule.UsageRule;
import com.powsybl.openrao.data.crac.io.commons.iidm.IidmInjectionHelper;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Shared redispatching range action implementation. Its setpoint is a delta from the
 * independently stored initial power of each injection.
 */
public class RedispatchingRangeActionImpl extends AbstractRangeAction<RedispatchingRangeAction> implements RedispatchingRangeAction {

    private final Map<String, Double> injectionDistributionKeys;
    private final Map<String, Double> initialPowers;
    private final List<StandardRange> ranges;
    private final VariationDirection variationDirection;

    RedispatchingRangeActionImpl(String id, String name, String operator, String groupId, Set<UsageRule> usageRules,
                                 List<StandardRange> ranges, Map<String, Double> injectionDistributionKeys,
                                 Map<String, Double> initialPowers,
                                 Integer speed, Double activationCost, Map<VariationDirection, Double> variationCosts, VariationDirection variationDirection) {
        super(id, name, operator, usageRules, groupId, speed, activationCost, variationCosts);
        this.ranges = List.copyOf(ranges);
        this.injectionDistributionKeys = Map.copyOf(injectionDistributionKeys);
        this.initialPowers = Map.copyOf(initialPowers);
        this.variationDirection = variationDirection;
    }

    @Override
    public Set<String> getNetworkElementsIds() {
        return injectionDistributionKeys.keySet();
    }

    @Override
    public Map<String, Double> getInjectionDistributionKeysIds() {
        return injectionDistributionKeys;
    }

    @Override
    public Map<String, Double> getInitialPowers() {
        return initialPowers;
    }

    @Override
    public List<StandardRange> getRanges() {
        return ranges;
    }

    @Override
    public Double getInitialSetpoint() {
        return 0d;
    }

    @Override
    public double getMinAdmissibleSetpoint(double previousInstantSetPoint) {
        double min = StandardRangeActionUtils.getMinAdmissibleSetpoint(previousInstantSetPoint, ranges, 0d);
        return min;
    }

    @Override
    public double getMaxAdmissibleSetpoint(double previousInstantSetPoint) {
        double max = StandardRangeActionUtils.getMaxAdmissibleSetpoint(previousInstantSetPoint, ranges, 0d);
        return max;
    }

    @Override
    public VariationDirection getVariationDirection() {
        return variationDirection;
    }

    @Override
    public void apply(Network network, double targetSetpoint) {
        injectionDistributionKeys.forEach((injectionId, key) -> applyInjection(
            network,
            injectionId,
            initialPowers.get(injectionId) + targetSetpoint * key
        ));
    }

    //TODO: put in common with injection range action
    private static void applyInjection(Network network, String injectionId, double generatorConventionPower) {
        Generator generator = network.getGenerator(injectionId);
        if (generator != null) {
            new GeneratorActionBuilder()
                .withId("id")
                .withGeneratorId(injectionId)
                .withActivePowerRelativeValue(false)
                .withActivePowerValue(generatorConventionPower)
                .build()
                .toModification()
                .apply(network, true, ReportNode.NO_OP);
            return;
        }

        Load load = network.getLoad(injectionId);
        if (load != null) {
            new LoadActionBuilder()
                .withId("id")
                .withLoadId(injectionId)
                .withRelativeValue(false)
                .withActivePowerValue(-generatorConventionPower)
                .build()
                .toModification()
                .apply(network, true, ReportNode.NO_OP);
            return;
        }

        if (network.getIdentifiable(injectionId) == null) {
            throw new OpenRaoException(String.format("Injection %s not found in network", injectionId));
        }
        throw new OpenRaoException(String.format("%s refers to an object of the network which is not an handled Injection (not a Load, not a Generator)", injectionId));
    }

    @Override
    public double getCurrentSetpoint(Network network) {
        TreeSet<Double> currentDeltas = new TreeSet<>();
        injectionDistributionKeys.forEach((injectionId, key) -> {
            double currentPower = IidmInjectionHelper.getInjectionSetpoint(network, injectionId, 1d);
            currentDeltas.add((currentPower - initialPowers.get(injectionId)) / key);
        });

        if (currentDeltas.size() == 1 || Math.abs(currentDeltas.first() - currentDeltas.last()) < 1d) {
            if (currentDeltas.first() > 0 && variationDirection.equals(VariationDirection.UP) || currentDeltas.first() < 0 && variationDirection.equals(VariationDirection.DOWN)) {
                return currentDeltas.first();
            } else {
                return 0;
            }
        }
        throw new OpenRaoException("Cannot evaluate reference setpoint of RedispatchingRangeAction, as the injections are not distributed according to their key");
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        if (!super.equals(o)) {
            return false;
        }
        RedispatchingRangeActionImpl other = (RedispatchingRangeActionImpl) o;
        return injectionDistributionKeys.equals(other.injectionDistributionKeys)
            && initialPowers.equals(other.initialPowers)
            && ranges.equals(other.ranges);
    }

    @Override
    public int hashCode() {
        int hashCode = super.hashCode();
        hashCode = 31 * hashCode + injectionDistributionKeys.hashCode();
        hashCode = 31 * hashCode + initialPowers.hashCode();
        return 31 * hashCode + ranges.hashCode();
    }
}
