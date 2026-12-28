/*
 * Copyright (c) 2023, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.impl;

import com.powsybl.action.GeneratorActionBuilder;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.iidm.network.*;
import com.powsybl.openrao.commons.CounterTradeGeneratorOrdering;
import com.powsybl.openrao.commons.GeneratorOrderingComputer;
import com.powsybl.openrao.commons.GlskGeneratorAllocation;
import com.powsybl.openrao.commons.MeritOrderGlsk;
import com.powsybl.openrao.commons.MeritOrderTranche;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.crac.api.ConnectedArea;
import com.powsybl.openrao.data.crac.api.range.StandardRange;
import com.powsybl.openrao.data.crac.api.rangeaction.CounterTradeRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.VariationDirection;
import com.powsybl.openrao.data.crac.api.usagerule.UsageRule;

import java.util.*;

import static com.powsybl.openrao.commons.logs.OpenRaoLoggerProvider.BUSINESS_WARNS;

/**
 * @author Gabriel Plante {@literal <gabriel.plante_externe at rte-france.com>}
 */
public class CounterTradeRangeActionImpl extends AbstractRangeAction<CounterTradeRangeAction> implements CounterTradeRangeAction {

    private static final double TARGET_P_TOLERANCE = 1e-3;

    private final List<StandardRange> ranges;
    private final String area;
    private final List<ConnectedArea> connectedAreas;
    private final Double initialSetpoint;
    private Map<String, Map<String, Double>> glsk;
    private CounterTradeGeneratorOrdering generatorOrdering;

    CounterTradeRangeActionImpl(String id,
                                String name,
                                String operator,
                                String groupId,
                                Set<UsageRule> usageRules,
                                List<StandardRange> ranges,
                                Double initialSetpoint,
                                Integer speed,
                                Double activationCost,
                                Map<VariationDirection, Double> variationCosts,
                                String area,
                                List<ConnectedArea> connectedAreas) {
        super(id, name, operator, usageRules, groupId, speed, activationCost, variationCosts);
        this.ranges = ranges;
        this.initialSetpoint = initialSetpoint;
        this.area = area;
        this.connectedAreas = connectedAreas;
        this.glsk = null;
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
    public Set<String> getNetworkElementsIds() {
        return Collections.emptySet();
        // modified instead the method: concatenateNetworkElementsIds.
    }

    @Override
    public String getAreaId() {
        return area;
    }

    @Override
    public List<ConnectedArea> getConnectedAreas() {
        return connectedAreas;
    }

    @Override
    public void apply(Network network, double setpoint) {
        if (generatorOrdering == null) {
            throw new OpenRaoException(String.format("Can't apply a counter trade range action on area %s because no ordering has been provided", getAreaId()));
        }
        checkNetworkMatchesOrdering(network);
        computeTargetPs(setpoint).forEach((generatorId, targetP) -> applyCT(network, generatorId, targetP));
    }

    private Map<String, Double> computeTargetPs(double setpoint) {
        boolean upward = setpoint >= 0;
        List<GlskGeneratorAllocation> order = upward ? generatorOrdering.upwardOrder() : generatorOrdering.downwardOrder();
        Map<String, Double> dispatch;
        if (generatorOrdering.meritOrder()) {
            dispatch = GeneratorOrderingComputer.meritOrderDispatchQuantity(
                order, GeneratorOrderingComputer.layerAllocationByStage(order, Math.abs(setpoint)));
        } else {
            dispatch = GeneratorOrderingComputer.computeDispatchQuantity(
                order, GeneratorOrderingComputer.layerAllocation(order, Math.abs(setpoint)));
        }
        double sign = upward ? 1.0 : -1.0;
        Map<String, Double> targetPs = new HashMap<>();
        generatorOrdering.initialTargetP().forEach((generatorId, p0) ->
            targetPs.put(generatorId, p0 + sign * dispatch.getOrDefault(generatorId, 0.0)));
        return targetPs;
    }

    // apply()  refuse a network whose generators were moved
    // by something other than the current action since the ordering was computed
    private void checkNetworkMatchesOrdering(Network network) {
        computeTargetPs(getCurrentSetpoint(network)).forEach((generatorId, expectedTargetP) -> {
            Generator generator = network.getGenerator(generatorId);
            if (generator != null && Math.abs(generator.getTargetP() - expectedTargetP) > TARGET_P_TOLERANCE) {
                throw new OpenRaoException(String.format(
                    "Can't apply counter trade range action %s: targetP of generator %s " +
                            "(%.3f MW) differs from the %.3f MW expected by its generator ordering, the network changed since the ordering was computed",
                    getId(), generatorId, generator.getTargetP(), expectedTargetP));
            }
        });
    }

    private void applyCT(Network network, String generatorId, double targetSetpoint) {
        Generator generator = network.getGenerator(generatorId);
        if (generator != null) {
            new GeneratorActionBuilder().withId("counterTrade-" + generatorId)
                                        .withGeneratorId(generatorId)
                                        .withActivePowerRelativeValue(false)
                                        .withActivePowerValue(targetSetpoint)
                                        .build()
                                        .toModification()
                                        .apply(network, true, ReportNode.NO_OP);
            return;
        }
        Load load = network.getLoad(generatorId);
        if (load != null) {
            // loads are not yet included in the model.
            BUSINESS_WARNS.warn("Loads are not yet included in the model. Counter trade action will not be applied to load {}.", generatorId);
        }

        if (network.getIdentifiable(generatorId) == null) {
            throw new OpenRaoException(String.format("Injection %s not found in network", generatorId));
        } else {
            throw new OpenRaoException(
                    String.format("%s refers to an object of the network which is not an handled Injection (not a Load, not a Generator)",
                                  generatorId));
        }
    }

    /**
     * The current set point of a counter-trade action is considered in delta mode: variation w.r.t. initial value
     */
    @Override
    public double getCurrentSetpoint(Network network) {
        if (generatorOrdering == null) {
            throw new OpenRaoException("Generator ordering of " + getId() + " has not been computed");
        }
        return generatorOrdering.initialTargetP().entrySet().stream()
                .mapToDouble(e -> network.getGenerator(e.getKey()).getTargetP() - e.getValue())
                .sum();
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

        return this.ranges.equals(((CounterTradeRangeAction) o).getRanges())
                && this.area.equals(((CounterTradeRangeAction) o).getAreaId())
                && this.connectedAreas.equals(((CounterTradeRangeAction) o).getConnectedAreas());
    }

    @Override
    public int hashCode() {
        int hashCode = super.hashCode();
        for (StandardRange range : ranges) {
            hashCode += 31 * range.hashCode();
        }
        for (ConnectedArea connectedArea : connectedAreas) {
            hashCode += 31 * connectedArea.hashCode();
        }
        hashCode += 31 * area.hashCode();
        return hashCode;
    }

    @Override
    public void initCounterTrading(Map<String, Double> weights, CounterTradeGeneratorOrdering generatorOrdering) {
        Objects.requireNonNull(weights);
        Objects.requireNonNull(generatorOrdering);
        if (weights.isEmpty()) {
            throw new OpenRaoException("Empty GLSK for counter-trade action " + getId());
        }
        weights.forEach((generatorId, weight) -> {
            if (weight == null || weight.isNaN() || weight < 0) {
                throw new OpenRaoException(String.format(
                        "Invalid GLSK weight for generator %s of counter-trade action %s (negative weights are not supported)",
                        generatorId, getId()));
            }
        });
        this.glsk = Map.of(area, Map.copyOf(weights));
        this.generatorOrdering = generatorOrdering;
    }

    public Map<String, Map<String, Double>> getGlsk() {
        return glsk;
    }

    public CounterTradeGeneratorOrdering getGeneratorOrdering() {
        return generatorOrdering;
    }

    @Override
    public void computeGeneratorOrdering(MeritOrderGlsk meritOrderGlsk, Network network) {
        if (getMaxAdmissibleSetpoint(0) > 0 && meritOrderGlsk.upward().isEmpty()) {
            BUSINESS_WARNS.warn("Counter trade range action {} allows an increase but its merit order has no upward tranche", getId());
        }
        if (getMinAdmissibleSetpoint(0) < 0 && meritOrderGlsk.downward().isEmpty()) {
            BUSINESS_WARNS.warn("Counter trade range action {} allows a decrease but its merit order has no downward tranche", getId());
        }
        this.generatorOrdering = GeneratorOrderingComputer.computeFromMeritOrder(
                meritOrderGlsk,
                network,
                getMinAdmissibleSetpoint(0),
                getMaxAdmissibleSetpoint(0)
        );
        warnAboutNetworkLimits(network);
    }

    private void warnAboutNetworkLimits(Network network) {
        for (String generatorId : new TreeSet<>(generatorOrdering.outOfRangeGeneratorIds())) {
            Generator generator = network.getGenerator(generatorId);
            BUSINESS_WARNS.warn("Counter trade range action {}: generator {} is ignored because its targetP {} MW is outside its [minP, maxP] range [{}, {}] MW in the network",
                getId(), generatorId, generator.getTargetP(), generator.getMinP(), generator.getMaxP());
        }
        for (CounterTradeGeneratorOrdering.AdjustedTranche adjusted : generatorOrdering.adjustedTranches()) {
            MeritOrderTranche tranche = adjusted.tranche();
            BUSINESS_WARNS.warn("Counter trade range action {}: {} tranche [{}, {}] of generator {} exceeds its [minP, maxP] range in the network, {} MW kept",
                getId(), adjusted.upward() ? "upward" : "downward", tranche.minP(), tranche.maxP(), tranche.generatorId(), adjusted.keptCapacity());
        }
    }
}
