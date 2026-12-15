/*
 * Copyright (c) 2022, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.impl;

import com.powsybl.action.Action;
import com.powsybl.action.GeneratorActionBuilder;
import com.powsybl.action.LoadActionBuilder;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.Load;
import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.crac.api.range.StandardRange;
import com.powsybl.openrao.data.crac.api.rangeaction.InjectionRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.VariationDirection;
import com.powsybl.openrao.data.crac.api.usagerule.UsageRule;
import com.powsybl.openrao.data.crac.api.virtualnetwork.VirtualNetwork;
import com.powsybl.openrao.data.crac.io.commons.iidm.IidmInjectionHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * @author Baptiste Seguinot {@literal <baptiste.seguinot at rte-france.com>}
 */
public class InjectionRangeActionImpl extends AbstractRangeAction<InjectionRangeAction> implements InjectionRangeAction {

    private final Map<String, Double> injectionDistributionKeys;
    private final List<StandardRange> ranges;
    private final Double initialSetpoint;

    InjectionRangeActionImpl(String id, String name, String operator, String groupId, Set<UsageRule> usageRules,
                             List<StandardRange> ranges, Double initialSetpoint, Map<String, Double> injectionDistributionKeys,
                             Integer speed, Double activationCost, Map<VariationDirection, Double> variationCosts) {
        super(id, name, operator, usageRules, groupId, speed, activationCost, variationCosts);
        this.ranges = ranges;
        this.initialSetpoint = initialSetpoint;
        this.injectionDistributionKeys = injectionDistributionKeys;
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
    public List<StandardRange> getRanges() {
        return ranges;
    }

    @Override
    public double getMinAdmissibleSetpoint(double previousInstantSetPoint) {
        return StandardRangeActionUtils.getMinAdmissibleSetpoint(previousInstantSetPoint, ranges, initialSetpoint);
    }

    @Override
    public double getMaxAdmissibleSetpoint(double previousInstantSetPoint) {
        return StandardRangeActionUtils.getMaxAdmissibleSetpoint(previousInstantSetPoint, ranges, initialSetpoint);
    }

    @Override
    public Double getInitialSetpoint() {
        return initialSetpoint;
    }

    @Override
    public void apply(Network network, double targetSetpoint) {
        toActions(targetSetpoint, network).forEach(action -> action.toModification().apply(network, true, ReportNode.NO_OP));
    }

    // same computation as the one on a network: each injection's value divided by its key must be the same
    @Override
    public double getCurrentSetpoint(VirtualNetwork network) {
        double[] setpoints = injectionDistributionKeys.entrySet().stream()
            .mapToDouble(entry -> {
                Double targetP = network.getGeneratorTargetP(entry.getKey());
                if (targetP != null) {
                    return targetP / entry.getValue();
                }
                Double p0 = network.getLoadP0(entry.getKey());
                if (p0 == null) {
                    throw new OpenRaoException(String.format("Injection %s not found in network", entry.getKey()));
                }
                return -p0 / entry.getValue();
            })
            .sorted()
            .toArray();
        if (setpoints.length > 1 && Math.abs(setpoints[0] - setpoints[setpoints.length - 1]) >= 1) {
            throw new OpenRaoException("Cannot evaluate reference setpoint of InjectionRangeAction, as the injections are not distributed according to their key");
        }
        return setpoints[0];
    }

    // same convention as on a network: a generator produces the setpoint, a load consumes its opposite
    @Override
    public VirtualNetwork apply(VirtualNetwork network, double targetSetpoint) {
        VirtualNetwork newNetwork = network;
        for (Map.Entry<String, Double> entry : injectionDistributionKeys.entrySet()) {
            if (newNetwork.getGeneratorTargetP(entry.getKey()) != null) {
                newNetwork = newNetwork.withGeneratorTargetP(entry.getKey(), targetSetpoint * entry.getValue());
            } else if (newNetwork.getLoadP0(entry.getKey()) != null) {
                newNetwork = newNetwork.withLoadP0(entry.getKey(), -targetSetpoint * entry.getValue());
            }
        }
        return newNetwork;
    }

    @Override
    public List<Action> toActions(double setpoint, Network network) {
        List<Action> actions = new ArrayList<>();
        injectionDistributionKeys.forEach((ne, key) -> actions.add(buildInjectionAction(network, ne, setpoint * key)));
        return actions;
    }

    private static Action buildInjectionAction(Network network, String injectionId, double targetSetpoint) {
        Generator generator = network.getGenerator(injectionId);
        if (generator != null) {
            return new GeneratorActionBuilder()
                .withId(injectionId)
                .withGeneratorId(injectionId)
                .withActivePowerRelativeValue(false)
                .withActivePowerValue(targetSetpoint)
                .build();
        }
        Load load = network.getLoad(injectionId);
        if (load != null) {
            return new LoadActionBuilder()
                .withId(injectionId)
                .withLoadId(injectionId)
                .withRelativeValue(false)
                .withActivePowerValue(-targetSetpoint)
                .build();
        }
        if (network.getIdentifiable(injectionId) == null) {
            throw new OpenRaoException(String.format("Injection %s not found in network", injectionId));
        }
        throw new OpenRaoException(String.format("%s refers to an object of the network which is not an handled Injection (not a Load, not a Generator)", injectionId));
    }

    // When injection range action has several generators/loads, each generator/load's value divided by its key
    // must be equal because an injection range action has a unique setpoint.
    // For instance : gen1 has a production of 10 in network with key 1, gen2 has a production of 20 with key 2
    // In this case, current setpoint = 10.
    @Override
    public double getCurrentSetpoint(Network network) {
        return IidmInjectionHelper.getCurrentSetpoint(
            network,
            injectionDistributionKeys
        );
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
        return this.getInjectionDistributionKeysIds().equals(((InjectionRangeAction) o).getInjectionDistributionKeysIds())
            && this.ranges.equals(((InjectionRangeAction) o).getRanges());
    }

    @Override
    public int hashCode() {
        int hashCode = super.hashCode();
        for (StandardRange range : ranges) {
            hashCode += 31 * range.hashCode();
        }
        hashCode += 31 * injectionDistributionKeys.hashCode();
        return hashCode;
    }
}
