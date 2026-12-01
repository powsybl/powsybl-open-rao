/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.impl;

import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.crac.api.rangeaction.RedispatchingMethod;
import com.powsybl.openrao.data.crac.api.rangeaction.RedispatchingRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RedispatchingRangeActionAdder;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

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
    private RedispatchingMethod redispatchingMethod = RedispatchingMethod.SHARED;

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
            distributionKeysPerNetworkElement.merge(networkElementId, key, Double::sum);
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
    public RedispatchingRangeActionAdder withRedispatchingMethod(RedispatchingMethod method) {
        this.redispatchingMethod = Objects.requireNonNull(method, "Redispatching method must not be null");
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
    public RedispatchingRangeAction add() {
        runCheckBeforeAdding();
        if (!distributionKeysPerNetworkElement.keySet().equals(initialPowers.keySet())) {
            throw new OpenRaoException("RedispatchingRangeAction must define one initial power for each injection distribution key");
        }
        if (redispatchingMethod != RedispatchingMethod.SHARED) {
            throw new OpenRaoException(String.format("Redispatching method %s is not supported yet", redispatchingMethod));
        }

        RedispatchingRangeAction redispatchingRangeAction = new RedispatchingRangeActionImpl(
            id, name, operator, groupId, usageRules, ranges, distributionKeysPerNetworkElement, initialPowers, redispatchingMethod,
            speed, activationCost, variationCosts
        );

        getCrac().getRedispatchingRangeActions().forEach(rd -> {
            if (!Collections.disjoint(rd.getNetworkElementsIds(), distributionKeysPerNetworkElement.keySet())) {
                throw new OpenRaoException("Two different redispatching range actions in the CRAC can not be defined on the same network element");
            }
        });

        getCrac().addRedispatchingRangeAction(redispatchingRangeAction);
        return redispatchingRangeAction;
    }

    private void runCheckBeforeAdding() {
        checkId();
        checkAutoUsageRules();
        if (getCrac().getRemedialAction(id) != null) {
            throw new OpenRaoException(String.format("A remedial action with id %s already exists", id));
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
    }
}
