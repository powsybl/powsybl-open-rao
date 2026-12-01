/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.io.json.deserializers;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.Load;
import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.commons.logs.OpenRaoLoggerProvider;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.rangeaction.RedispatchingMethod;
import com.powsybl.openrao.data.crac.api.rangeaction.RedispatchingRangeActionAdder;
import com.powsybl.openrao.data.crac.io.commons.iidm.IidmInjectionHelper;
import com.powsybl.openrao.data.crac.io.json.JsonSerializationConstants;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Deserializes redispatching range actions and captures their per-injection baseline powers from the network.
 */
//TODO: put more things in commmon with InjectionRangeActions
public final class RedispatchingRangeActionArrayDeserializer {
    private RedispatchingRangeActionArrayDeserializer() {
    }

    public static void deserialize(JsonParser jsonParser, String version, Crac crac, Network network) throws IOException {
        while (jsonParser.nextToken() != JsonToken.END_ARRAY) {
            RedispatchingRangeActionAdder adder = crac.newRedispatchingRangeAction();
            String actionId = null;
            Map<String, Double> distributionKeys = new HashMap<>();
            while (!jsonParser.nextToken().isStructEnd()) {
                String fieldName = jsonParser.currentName();
                if (JsonSerializationConstants.ID.equals(fieldName)) {
                    actionId = jsonParser.nextTextValue();
                    adder.withId(actionId);
                } else if (JsonSerializationConstants.REDISPATCHING_METHOD.equals(fieldName)) {
                    String methodName = jsonParser.nextTextValue();
                    if (methodName == null) {
                        throw new OpenRaoException(String.format("Invalid redispatching method '%s' for action %s", methodName, actionId));
                    }
                    try {
                        adder.withRedispatchingMethod(RedispatchingMethod.valueOf(methodName));
                    } catch (IllegalArgumentException e) {
                        throw new OpenRaoException(String.format("Invalid redispatching method '%s' for action %s", methodName, actionId), e);
                    }
                } else if (StandardRangeActionDeserializer.addCommonElement(adder, jsonParser, version)) {
                    continue;
                } else if (JsonSerializationConstants.NETWORK_ELEMENT_IDS_AND_KEYS.equals(fieldName)) {
                    jsonParser.nextToken();
                    deserializeInjectionDistributionKeys(jsonParser, adder, distributionKeys);
                } else {
                    throw new OpenRaoException("Unexpected field in RedispatchingRangeAction: " + fieldName);
                }
            }

            distributionKeys.forEach((injectionId, key) -> adder.withInitialPower(
                injectionId,
                IidmInjectionHelper.getInjectionSetpoint(network, injectionId, 1d)
            ));

            Set<String> disconnectedInjections = distributionKeys.keySet().stream()
                .filter(injectionId -> {
                    Generator generator = network.getGenerator(injectionId);
                    if (generator != null) {
                        return !generator.getTerminal().isConnected();
                    }
                    Load load = network.getLoad(injectionId);
                    return !load.getTerminal().isConnected();
                })
                .collect(Collectors.toSet());
            if (!disconnectedInjections.isEmpty()) {
                OpenRaoLoggerProvider.BUSINESS_WARNS.warn(
                    "The redispatching range action {} will not be imported because it uses disconnected generator(s)/load(s): {}.",
                    actionId,
                    String.join(",", disconnectedInjections)
                );
            } else {
                adder.add();
            }
        }
    }

    private static void deserializeInjectionDistributionKeys(JsonParser jsonParser, RedispatchingRangeActionAdder adder,
                                                               Map<String, Double> distributionKeys) throws IOException {
        while (!jsonParser.nextToken().isStructEnd()) {
            String networkElementId = jsonParser.currentName();
            if (distributionKeys.containsKey(networkElementId)) {
                throw new OpenRaoException(String.format("RedispatchingRangeAction contains duplicate injection %s", networkElementId));
            }
            jsonParser.nextToken();
            double key = jsonParser.getDoubleValue();
            adder.withNetworkElementAndKey(key, networkElementId);
            distributionKeys.put(networkElementId, key);
        }
    }
}
