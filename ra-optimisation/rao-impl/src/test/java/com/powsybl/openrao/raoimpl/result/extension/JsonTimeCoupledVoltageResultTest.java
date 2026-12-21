/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.result.extension;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.powsybl.openrao.commons.Unit;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.cnec.VoltageCnec;
import com.powsybl.openrao.data.raoresult.api.extension.VoltageResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringWriter;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
class JsonTimeCoupledVoltageResultTest {
    private static final OffsetDateTime TIMESTAMP_1 = OffsetDateTime.parse("2026-01-01T00:00Z");
    private static final OffsetDateTime TIMESTAMP_2 = OffsetDateTime.parse("2026-01-01T01:00Z");

    private Crac crac;
    private VoltageCnec voltageCnec;

    @BeforeEach
    void setUp() {
        crac = mock(Crac.class);
        voltageCnec = mock(VoltageCnec.class);
        when(voltageCnec.getId()).thenReturn("cnec1");
        when(crac.getVoltageCnecs()).thenReturn(Set.of(voltageCnec));
        when(crac.getVoltageCnec("cnec1")).thenReturn(voltageCnec);
        when(crac.getSortedInstants()).thenReturn(List.of());
    }

    private String serialize(TimeCoupledVoltageResult result) throws IOException {
        SerializerProvider serializerProvider = mock(SerializerProvider.class);
        when(serializerProvider.getAttribute("crac")).thenReturn(crac);
        StringWriter writer = new StringWriter();
        try (JsonGenerator jsonGenerator = new JsonFactory().createGenerator(writer)) {
            new JsonTimeCoupledVoltageResult().serialize(result, jsonGenerator, serializerProvider);
        }
        return writer.toString();
    }

    private TimeCoupledVoltageResult deserialize(String json) throws IOException {
        DeserializationContext context = mock(DeserializationContext.class);
        when(context.getAttribute("crac")).thenReturn(crac);
        try (JsonParser parser = new JsonFactory().createParser(json)) {
            parser.nextToken();
            return new JsonTimeCoupledVoltageResult().deserialize(parser, context);
        }
    }

    @Test
    void testMetadata() {
        JsonTimeCoupledVoltageResult serializer = new JsonTimeCoupledVoltageResult();
        assertEquals("time-coupled-voltage-results", serializer.getExtensionName());
        assertEquals("rao-result", serializer.getCategoryName());
        assertEquals(TimeCoupledVoltageResult.class, serializer.getExtensionClass());
    }

    @Test
    void testSerializeEmpty() throws IOException {
        assertEquals("{}", serialize(TimeCoupledVoltageResult.builder().build()));
    }

    @Test
    void testSerializeAndDeserialize() throws IOException {
        TimeCoupledVoltageResult result = TimeCoupledVoltageResult.builder()
            .addVoltageResult(TIMESTAMP_1, VoltageResult.builder()
                .addMeasurement(100.0, 110.0, null, voltageCnec, Unit.KILOVOLT)
                .build())
            .addVoltageResult(TIMESTAMP_2, VoltageResult.builder()
                .addMeasurement(200.0, 210.0, null, voltageCnec, Unit.KILOVOLT)
                .build())
            .build();
        String json = serialize(result);
        assertEquals(List.of(TIMESTAMP_1, TIMESTAMP_2), deserialize(json).getTimestamps());
        assertEquals(100.0, deserialize(json).get(TIMESTAMP_1).getMinVoltage(null, voltageCnec, Unit.KILOVOLT));
        assertEquals(210.0, deserialize(json).get(TIMESTAMP_2).getMaxVoltage(null, voltageCnec, Unit.KILOVOLT));
    }

    @Test
    void testDeserializeEmpty() throws IOException {
        assertTrue(deserialize("{}").getTimestamps().isEmpty());
    }
}
