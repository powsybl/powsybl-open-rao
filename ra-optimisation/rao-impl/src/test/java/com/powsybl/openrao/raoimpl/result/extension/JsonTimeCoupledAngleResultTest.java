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
import com.powsybl.openrao.data.crac.api.cnec.AngleCnec;
import com.powsybl.openrao.data.raoresult.api.extension.AngleResult;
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
class JsonTimeCoupledAngleResultTest {
    private static final OffsetDateTime TIMESTAMP_1 = OffsetDateTime.parse("2026-01-01T00:00Z");
    private static final OffsetDateTime TIMESTAMP_2 = OffsetDateTime.parse("2026-01-01T01:00Z");

    private Crac crac;
    private AngleCnec angleCnec;

    @BeforeEach
    void setUp() {
        crac = mock(Crac.class);
        angleCnec = mock(AngleCnec.class);
        when(angleCnec.getId()).thenReturn("cnec1");
        when(crac.getAngleCnecs()).thenReturn(Set.of(angleCnec));
        when(crac.getAngleCnec("cnec1")).thenReturn(angleCnec);
        when(crac.getSortedInstants()).thenReturn(List.of());
    }

    private String serialize(TimeCoupledAngleResult result) throws IOException {
        SerializerProvider serializerProvider = mock(SerializerProvider.class);
        when(serializerProvider.getAttribute("crac")).thenReturn(crac);
        StringWriter writer = new StringWriter();
        try (JsonGenerator jsonGenerator = new JsonFactory().createGenerator(writer)) {
            new JsonTimeCoupledAngleResult().serialize(result, jsonGenerator, serializerProvider);
        }
        return writer.toString();
    }

    private TimeCoupledAngleResult deserialize(String json) throws IOException {
        DeserializationContext context = mock(DeserializationContext.class);
        when(context.getAttribute("crac")).thenReturn(crac);
        try (JsonParser parser = new JsonFactory().createParser(json)) {
            parser.nextToken();
            return new JsonTimeCoupledAngleResult().deserialize(parser, context);
        }
    }

    @Test
    void testMetadata() {
        JsonTimeCoupledAngleResult serializer = new JsonTimeCoupledAngleResult();
        assertEquals("time-coupled-angle-results", serializer.getExtensionName());
        assertEquals("rao-result", serializer.getCategoryName());
        assertEquals(TimeCoupledAngleResult.class, serializer.getExtensionClass());
    }

    @Test
    void testSerializeEmpty() throws IOException {
        assertEquals("{}", serialize(TimeCoupledAngleResult.builder().build()));
    }

    @Test
    void testSerializeAndDeserialize() throws IOException {
        TimeCoupledAngleResult result = TimeCoupledAngleResult.builder()
            .addAngleResult(TIMESTAMP_1, AngleResult.builder()
                .addMeasurement(10.0, null, angleCnec, Unit.DEGREE)
                .build())
            .addAngleResult(TIMESTAMP_2, AngleResult.builder()
                .addMeasurement(20.0, null, angleCnec, Unit.DEGREE)
                .build())
            .build();
        String json = serialize(result);
        assertEquals(List.of(TIMESTAMP_1, TIMESTAMP_2), deserialize(json).getTimestamps());
        assertEquals(10.0, deserialize(json).get(TIMESTAMP_1).getAngle(null, angleCnec, Unit.DEGREE));
        assertEquals(20.0, deserialize(json).get(TIMESTAMP_2).getAngle(null, angleCnec, Unit.DEGREE));
    }

    @Test
    void testDeserializeEmpty() throws IOException {
        assertTrue(deserialize("{}").getTimestamps().isEmpty());
    }
}
