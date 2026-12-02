/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.impl;

import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.crac.api.rangeaction.RedispatchingRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RedispatchingRangeActionAdder;
import com.powsybl.openrao.data.crac.api.rangeaction.VariationDirection;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static com.powsybl.openrao.commons.logs.OpenRaoLoggerProvider.BUSINESS_WARNS;
import static com.powsybl.openrao.data.crac.impl.AdderUtils.assertAttributeNotEmpty;
import static com.powsybl.openrao.data.crac.impl.AdderUtils.assertAttributeNotNull;

/**
 * Adder for shared redispatching range actions.
 */
public class RedispatchingRangeActionAdderImpl extends AbstractStandardRangeActionAdder<RedispatchingRangeActionAdder> implements RedispatchingRangeActionAdder {

    private static final String REDISPATCHING_RANGE_ACTION = "RedispatchingRangeAction";
    private final Map<String, Double> distributionKeysPerNetworkElement = new HashMap<>();
    private final Map<String, Double> initialPowers = new HashMap<>();
    private VariationDirection variationDirection = null;

    RedispatchingRangeActionAdderImpl(CracImpl owner) {
        super(owner);
        this.initialSetpoint = 0d;
    }

    @Override
    protected String getTypeDescription() {
        return REDISPATCHING_RANGE_ACTION;
    }

    @Override
    public RedispatchingRangeActionAdder withNetworkElementAndKey(double key, String networkElementId) {
        if (!Double.isFinite(key) || key == 0d) {
            throw new OpenRaoException("RedispatchingRangeAction distribution keys must be finite and non-zero");
        }
        if (distributionKeysPerNetworkElement.containsKey(networkElementId)) {
            if (key != distributionKeysPerNetworkElement.get(networkElementId)) {
                throw new OpenRaoException(String.format("Cannot define distribution key on the same network element %s twice with two different keys: %f and %f",
                    networkElementId, key, distributionKeysPerNetworkElement.get(networkElementId)));
            }
        } else {
            distributionKeysPerNetworkElement.put(networkElementId, key);
        }
        if (networkElementId != null) {
            getCrac().addNetworkElement(networkElementId);
        }
        return this;
    }

    @Override
    public RedispatchingRangeActionAdder withNetworkElement(String networkElementId) {
        if (!distributionKeysPerNetworkElement.isEmpty()) {
            throw new OpenRaoException("There are already NetworkElements tied to this redispatching action. Use instead withNetworkElementAndKey() to add multiple NetworkElements");
        }
        return withNetworkElementAndKey(1d, networkElementId);
    }

    @Override
    public RedispatchingRangeActionAdder withInitialPower(String networkElementId, double initialPower) {
        assertAttributeNotNull(networkElementId, REDISPATCHING_RANGE_ACTION, "network element", "withInitialPower()");
        if (networkElementId.isBlank()) {
            throw new OpenRaoException("RedispatchingRangeAction injection ids must not be empty");
        }
        if (!Double.isFinite(initialPower)) {
            throw new OpenRaoException("RedispatchingRangeAction initial powers must be finite");
        }
        Double previousPower = initialPowers.putIfAbsent(networkElementId, initialPower);
        if (previousPower != null && Double.compare(previousPower, initialPower) != 0) {
            throw new OpenRaoException(String.format("RedispatchingRangeAction has conflicting initial powers for injection %s", networkElementId));
        }
        return this;
    }

    @Override
    public RedispatchingRangeActionAdder withInitialSetpoint(Double initialSetpoint) {
        if (initialSetpoint != null && Double.compare(initialSetpoint, 0d) != 0) {
            throw new OpenRaoException("RedispatchingRangeAction initial setpoint must be zero");
        }
        this.initialSetpoint = 0d;
        return this;
    }

    @Override
    public RedispatchingRangeActionAdder withVariationDirection(VariationDirection variationDirection) {
        this.variationDirection = variationDirection;
        return this;
    }

    @Override
    public RedispatchingRangeAction add() {
        runCheckBeforeAdding();

        RedispatchingRangeAction redispatchingRangeAction = new RedispatchingRangeActionImpl(
            id, name, operator, groupId, usageRules, ranges, distributionKeysPerNetworkElement, initialPowers,
            speed, activationCost, variationCosts, variationDirection
        );

        getCrac().addRedispatchingRangeAction(redispatchingRangeAction);
        return redispatchingRangeAction;
    }

    private void runCheckBeforeAdding() {
        checkId();
        checkAutoUsageRules();
        if (getCrac().getRemedialAction(id) != null) {
            throw new OpenRaoException(String.format("A remedial action with id %s already exists", id));
        }

        if (!distributionKeysPerNetworkElement.keySet().equals(initialPowers.keySet())) {
            throw new OpenRaoException("RedispatchingRangeAction must define one initial power for each injection distribution key");
        }

        assertAttributeNotEmpty(distributionKeysPerNetworkElement.keySet(), REDISPATCHING_RANGE_ACTION, "injection distribution key", "withNetworkElementAndKey()");
        distributionKeysPerNetworkElement.forEach((networkElementId, distributionKey) -> {
            assertAttributeNotNull(networkElementId, REDISPATCHING_RANGE_ACTION, "network element", "withNetworkElementAndKey()");
            if (networkElementId.isBlank()) {
                throw new OpenRaoException("RedispatchingRangeAction injection ids must not be empty");
            }
        });
        assertAttributeNotEmpty(ranges, REDISPATCHING_RANGE_ACTION, "range", "newRange()");
        if (usageRules.isEmpty()) {
            BUSINESS_WARNS.warn("RedispatchingRangeAction {} does not contain any usage rule, by default it will never be available", id);
        }

        assertAttributeNotNull(variationDirection, REDISPATCHING_RANGE_ACTION, "variation direction", "withVariationDirection()");

        getCrac().getRedispatchingRangeActions().forEach(rd -> {
            if (!Collections.disjoint(rd.getNetworkElementsIds(), distributionKeysPerNetworkElement.keySet())) {

                if (!checkIfAvailableOnSameStateButOppositeVariationDirection(rd)) {
                    throw new OpenRaoException("Two different redispatching range actions in the CRAC can not be defined on the same network " +
                        "element available on two different states or on the same state with same variation direction");
                }
            }
        });
    }

    private boolean checkIfAvailableOnSameStateButOppositeVariationDirection(RedispatchingRangeAction redispatchingRangeAction) {
        return getCrac().getStates().stream().allMatch(state -> {
            if (redispatchingRangeAction.isAvailableForState(state) &&
                usageRules.stream().anyMatch(usageRule -> usageRule.isDefinedForState(state)) &&
                !redispatchingRangeAction.getVariationDirection().equals(variationDirection)) {
                // if range actions are available on the same state but in a different variation direction it's okay
                return true;
            }
            // In all other cases it's not okay
            return false;
        });
    }
}
