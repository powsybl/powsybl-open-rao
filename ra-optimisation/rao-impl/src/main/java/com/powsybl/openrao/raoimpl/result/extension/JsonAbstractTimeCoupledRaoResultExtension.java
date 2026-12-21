/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.result.extension;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.powsybl.commons.extensions.AbstractExtension;
import com.powsybl.openrao.commons.TemporalData;
import com.powsybl.openrao.commons.TemporalDataImpl;
import com.powsybl.openrao.data.raoresult.api.RaoResult;
import com.powsybl.openrao.data.raoresult.io.json.RaoResultJsonUtils;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
public abstract class JsonAbstractTimeCoupledRaoResultExtension<T extends AbstractExtension<RaoResult>, U extends AbstractTimeCoupledRaoResultExtension<T>> implements RaoResultJsonUtils.ExtensionSerializer<U> {
    @Override
    public void serialize(U extension, JsonGenerator jsonGenerator, SerializerProvider serializerProvider) throws IOException {
        jsonGenerator.writeStartObject();
        for (OffsetDateTime timestamp : extension.getTimestamps()) {
            jsonGenerator.writeFieldName(DateTimeFormatter.ISO_DATE_TIME.format(timestamp));
            getIndividualSerializer().serialize(extension.get(timestamp), jsonGenerator, serializerProvider);
        }
        jsonGenerator.writeEndObject();
    }

    @Override
    public String getCategoryName() {
        return "rao-result";
    }

    protected TemporalData<T> deserializeAsTemporalData(JsonParser jsonParser, DeserializationContext deserializationContext) throws IOException {
        TemporalData<T> resultPerTimestamp = new TemporalDataImpl<>();
        while (jsonParser.nextToken() != JsonToken.END_OBJECT) {
            OffsetDateTime timestamp = OffsetDateTime.parse(jsonParser.currentName(), DateTimeFormatter.ISO_DATE_TIME);
            jsonParser.nextToken();
            T individualResult =getIndividualSerializer().deserialize(jsonParser, deserializationContext);
            resultPerTimestamp.put(timestamp, individualResult);
        }
        return resultPerTimestamp;
    }

    protected abstract RaoResultJsonUtils.ExtensionSerializer<T> getIndividualSerializer();
}
