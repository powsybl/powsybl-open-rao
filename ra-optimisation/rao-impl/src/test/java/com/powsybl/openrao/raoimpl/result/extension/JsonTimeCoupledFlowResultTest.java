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
import com.powsybl.iidm.network.TwoSides;
import com.powsybl.openrao.commons.Unit;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.cnec.FlowCnec;
import com.powsybl.openrao.data.raoresult.api.extension.FlowResult;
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
class JsonTimeCoupledFlowResultTest {
    private static final OffsetDateTime TIMESTAMP_1 = OffsetDateTime.parse("2026-01-01T00:00Z");
    private static final OffsetDateTime TIMESTAMP_2 = OffsetDateTime.parse("2026-01-01T01:00Z");

    private Crac crac;
    private FlowCnec flowCnec;

    @BeforeEach
    void setUp() {
        crac = mock(Crac.class);
        flowCnec = mock(FlowCnec.class);
        when(flowCnec.getId()).thenReturn("cnec1");
        when(crac.getFlowCnecs()).thenReturn(Set.of(flowCnec));
        when(crac.getFlowCnec("cnec1")).thenReturn(flowCnec);
        when(crac.getSortedInstants()).thenReturn(List.of());
    }

    private String serialize(TimeCoupledFlowResult result) throws IOException {
        SerializerProvider serializerProvider = mock(SerializerProvider.class);
        when(serializerProvider.getAttribute("crac")).thenReturn(crac);
        when(serializerProvider.getAttribute("flowUnits")).thenReturn(Set.of(Unit.MEGAWATT));
        StringWriter writer = new StringWriter();
        try (JsonGenerator jsonGenerator = new JsonFactory().createGenerator(writer)) {
            new JsonTimeCoupledFlowResult().serialize(result, jsonGenerator, serializerProvider);
        }
        return writer.toString();
    }

    private TimeCoupledFlowResult deserialize(String json) throws IOException {
        DeserializationContext context = mock(DeserializationContext.class);
        when(context.getAttribute("crac")).thenReturn(crac);
        try (JsonParser parser = new JsonFactory().createParser(json)) {
            parser.nextToken();
            return new JsonTimeCoupledFlowResult().deserialize(parser, context);
        }
    }

    @Test
    void testMetadata() {
        JsonTimeCoupledFlowResult serializer = new JsonTimeCoupledFlowResult();
        assertEquals("time-coupled-flow-results", serializer.getExtensionName());
        assertEquals("rao-result", serializer.getCategoryName());
        assertEquals(TimeCoupledFlowResult.class, serializer.getExtensionClass());
    }

    @Test
    void testSerializeEmpty() throws IOException {
        assertEquals("{}", serialize(TimeCoupledFlowResult.builder().build()));
    }

    @Test
    void testSerializeAndDeserialize() throws IOException {
        TimeCoupledFlowResult result = TimeCoupledFlowResult.builder()
            .addFlowResult(TIMESTAMP_1, FlowResult.builder()
                .addFlowMeasurement(100.0, null, flowCnec, TwoSides.ONE, Unit.MEGAWATT)
                .build())
            .addFlowResult(TIMESTAMP_2, FlowResult.builder()
                .addFlowMeasurement(200.0, null, flowCnec, TwoSides.ONE, Unit.MEGAWATT)
                .build())
            .build();
        String json = serialize(result);
        assertEquals(List.of(TIMESTAMP_1, TIMESTAMP_2), deserialize(json).getTimestamps());
        assertEquals(100.0, deserialize(json).get(TIMESTAMP_1).getFlow(null, flowCnec, TwoSides.ONE, Unit.MEGAWATT));
        assertEquals(200.0, deserialize(json).get(TIMESTAMP_2).getFlow(null, flowCnec, TwoSides.ONE, Unit.MEGAWATT));
    }

    @Test
    void testDeserializeEmpty() throws IOException {
        assertTrue(deserialize("{}").getTimestamps().isEmpty());
    }
}
