/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.io.json.serializers;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.powsybl.openrao.data.crac.api.rangeaction.RedispatchingRangeAction;
import com.powsybl.openrao.data.crac.io.json.JsonSerializationConstants;

import java.io.IOException;
import java.util.List;

/**
 * Serializes a redispatching range action.
 */
public class RedispatchingRangeActionSerializer extends AbstractJsonSerializer<RedispatchingRangeAction> {

    @Override
    public void serialize(RedispatchingRangeAction value, JsonGenerator gen, SerializerProvider serializers) throws IOException {
        gen.writeStartObject();
        StandardRangeActionSerializer.serializeCommon(value, gen);
        gen.writeFieldName(JsonSerializationConstants.NETWORK_ELEMENT_IDS_AND_KEYS);
        gen.writeStartObject();
        List<String> sortedNetworkElementList = value.getInjectionDistributionKeysIds().keySet().stream().sorted().toList();
        for (String networkElementId : sortedNetworkElementList) {
            gen.writeNumberField(networkElementId, value.getInjectionDistributionKeysIds().get(networkElementId));
        }
        gen.writeEndObject();
        serializeRemedialActionSpeed(value, gen);
        gen.writeStringField(JsonSerializationConstants.VARIATION_DIRECTION, value.getVariationDirection().toString().toLowerCase());
        gen.writeEndObject();
    }
}
