/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.raoresult.io.json.extension;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.powsybl.contingency.Contingency;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.Instant;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.raoresult.api.ComputationStatus;
import com.powsybl.openrao.data.raoresult.api.TerminationReason;
import com.powsybl.openrao.data.raoresult.api.extension.Metadata;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mockito;

import java.io.IOException;
import java.io.StringWriter;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;

import static com.powsybl.openrao.data.raoresult.io.json.deserializers.TestUtils.parserFrom;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
public class JsonMetadataTest {
    @Test
    void testSerialize() throws IOException {
        Crac crac = Mockito.mock(Crac.class);

        SerializerProvider serializerProvider = mock(SerializerProvider.class);
        when(serializerProvider.getAttribute("crac")).thenReturn(crac);

        Instant instant1 = Mockito.mock(Instant.class);
        when(instant1.getId()).thenReturn("i1");
        State state1 = Mockito.mock(State.class);
        when(state1.getInstant()).thenReturn(instant1);
        when(state1.getContingency()).thenReturn(Optional.empty());
        when(state1.getTimestamp()).thenReturn(Optional.empty());
        when(state1.compareTo(Mockito.any())).thenAnswer(invocation -> {
            State other = invocation.getArgument(0);
            return instant1.getOrder() - other.getInstant().getOrder();
        });

        Instant instant2 = Mockito.mock(Instant.class);
        when(instant2.getId()).thenReturn("i2");
        Contingency contingency2 = Mockito.mock(Contingency.class);
        when(contingency2.getId()).thenReturn("c2");
        State state2 = Mockito.mock(State.class);
        when(state2.getInstant()).thenReturn(instant2);
        when(state2.getContingency()).thenReturn(Optional.of(contingency2));
        when(state2.getTimestamp()).thenReturn(Optional.empty());
        when(state2.compareTo(Mockito.any())).thenAnswer(invocation -> {
            State other = invocation.getArgument(0);
            return instant2.getOrder() - other.getInstant().getOrder();
        });

        Instant instant3 = Mockito.mock(Instant.class);
        when(instant3.getId()).thenReturn("i3");
        OffsetDateTime timestamp3 = OffsetDateTime.of(2026, 8, 18, 10, 0, 0, 0, ZoneOffset.UTC);
        State state3 = Mockito.mock(State.class);
        when(state3.getInstant()).thenReturn(instant3);
        when(state3.getContingency()).thenReturn(Optional.empty());
        when(state3.getTimestamp()).thenReturn(Optional.of(timestamp3));
        when(state3.compareTo(Mockito.any())).thenAnswer(invocation -> {
            State other = invocation.getArgument(0);
            return instant3.getOrder() - other.getInstant().getOrder();
        });

        Instant instant4 = Mockito.mock(Instant.class);
        when(instant4.getId()).thenReturn("i4");
        Contingency contingency4 = Mockito.mock(Contingency.class);
        when(contingency4.getId()).thenReturn("c4");
        OffsetDateTime timestamp4 = OffsetDateTime.of(2026, 8, 18, 11, 0, 0, 0, ZoneOffset.UTC);
        State state4 = Mockito.mock(State.class);
        when(state4.getInstant()).thenReturn(instant4);
        when(state4.getContingency()).thenReturn(Optional.of(contingency4));
        when(state4.getTimestamp()).thenReturn(Optional.of(timestamp4));
        when(state4.compareTo(Mockito.any())).thenAnswer(invocation -> {
            State other = invocation.getArgument(0);
            return instant4.getOrder() - other.getInstant().getOrder();
        });

        // Configure comparison for sorting
        when(instant1.getOrder()).thenReturn(1);
        when(instant2.getOrder()).thenReturn(2);
        when(instant3.getOrder()).thenReturn(3);
        when(instant4.getOrder()).thenReturn(4);

        when(crac.getStates()).thenReturn(Set.of(state1, state2, state3, state4));

        Metadata metadata = Metadata.builder()
            .withTerminationReason(TerminationReason.INTERRUPTED_WITH_RESULTS)
            .addComputationStatus(state1, ComputationStatus.DEFAULT)
            .addComputationStatus(state2, ComputationStatus.FAILURE)
            .addComputationStatus(state3, ComputationStatus.PARTIAL_FAILURE)
            .addComputationStatus(state4, ComputationStatus.DEFAULT)
            .withExecutionDetails("Some details")
            .build();

        StringWriter writer = new StringWriter();
        JsonFactory factory = new JsonFactory();
        try (JsonGenerator jsonGenerator = factory.createGenerator(writer)) {
            new JsonMetadata().serialize(metadata, jsonGenerator, serializerProvider);
        }

        String expectedJson = "{"
            + "\"computationStatus\":\"partial-failure\","
            + "\"terminationReason\":\"interrupted-with-results\","
            + "\"executionDetails\":\"Some details\","
            + "\"computationStatusMap\":["
            + "{\"computationStatus\":\"failure\",\"instant\":\"i2\",\"contingency\":\"c2\"},"
            + "{\"computationStatus\":\"partial-failure\",\"instant\":\"i3\",\"timestamp\":\"2026-08-18T10:00:00Z\"}"
            + "]"
            + "}";
        assertEquals(expectedJson, writer.toString());
    }

    @Test
    void testSerializeWithoutCracInProvider() throws IOException {
        SerializerProvider serializerProvider = mock(SerializerProvider.class);
        when(serializerProvider.getAttribute("crac")).thenReturn(null);

        Metadata metadata = Metadata.builder().build();
        StringWriter writer = new StringWriter();
        JsonFactory factory = new JsonFactory();
        try (JsonGenerator jsonGenerator = factory.createGenerator(writer)) {
            new JsonMetadata().serialize(metadata, jsonGenerator, serializerProvider);
        }
        assertEquals("", writer.toString());
    }

    @Test
    void testDeserializeFull() throws IOException {
        Crac crac = mock(Crac.class);
        Instant instant1 = mock(Instant.class);
        when(instant1.getId()).thenReturn("i1");
        when(instant1.isPreventive()).thenReturn(true);
        State state1 = mock(State.class);
        when(crac.getInstant("i1")).thenReturn(instant1);
        when(crac.getPreventiveState()).thenReturn(state1);

        Instant instant2 = mock(Instant.class);
        when(instant2.getId()).thenReturn("i2");
        when(instant2.isPreventive()).thenReturn(false);
        Contingency contingency2 = mock(Contingency.class);
        when(contingency2.getId()).thenReturn("c2");
        State state2 = mock(State.class);
        when(crac.getInstant("i2")).thenReturn(instant2);
        when(crac.getContingency("c2")).thenReturn(contingency2);
        when(crac.getState(contingency2, instant2)).thenReturn(state2);

        Instant instant3 = mock(Instant.class);
        when(instant3.getId()).thenReturn("i3");
        when(instant3.isPreventive()).thenReturn(false);
        Contingency contingency3 = mock(Contingency.class);
        when(contingency3.getId()).thenReturn("c3");
        State state3 = mock(State.class);
        when(crac.getInstant("i3")).thenReturn(instant3);
        when(crac.getContingency("c3")).thenReturn(contingency3);
        when(crac.getState(contingency3, instant3)).thenReturn(state3);

        DeserializationContext context = mock(DeserializationContext.class);
        when(context.getAttribute("crac")).thenReturn(crac);

        String json = "{"
            + "\"computationStatus\":\"partial-failure\","
            + "\"terminationReason\":\"interrupted-with-results\","
            + "\"executionDetails\":\"Some details\","
            + "\"computationStatusMap\":["
            + "{\"computationStatus\":\"default\",\"instant\":\"i1\"},"
            + "{\"computationStatus\":\"failure\",\"instant\":\"i2\",\"contingency\":\"c2\"},"
            + "{\"computationStatus\":\"partial-failure\",\"instant\":\"i3\",\"contingency\":\"c3\",\"timestamp\":\"2026-08-18T10:00:00Z\"}"
            + "]"
            + "}";

        try (JsonParser parser = parserFrom(json)) {
            Metadata metadata = new JsonMetadata().deserialize(parser, context);
            assertEquals(TerminationReason.INTERRUPTED_WITH_RESULTS, metadata.getTerminationReason());
            assertTrue(metadata.getExecutionDetails().isPresent());
            assertEquals("Some details", metadata.getExecutionDetails().get());
            assertEquals(ComputationStatus.DEFAULT, metadata.getComputationStatus(state1));
            assertEquals(ComputationStatus.FAILURE, metadata.getComputationStatus(state2));
            assertEquals(ComputationStatus.PARTIAL_FAILURE, metadata.getComputationStatus(state3));
        }
    }

    @Test
    void testDeserializeEmptyObject() throws IOException {
        Crac crac = mock(Crac.class);
        DeserializationContext context = mock(DeserializationContext.class);
        when(context.getAttribute("crac")).thenReturn(crac);

        try (JsonParser parser = parserFrom("{}")) {
            Metadata metadata = new JsonMetadata().deserialize(parser, context);
            assertEquals(TerminationReason.FINISHED, metadata.getTerminationReason());
            assertFalse(metadata.getExecutionDetails().isPresent());
            assertEquals(ComputationStatus.DEFAULT, metadata.getComputationStatus());
        }
    }

    @ParameterizedTest
    @CsvSource({
        "finished, FINISHED",
        "interrupted-with-results, INTERRUPTED_WITH_RESULTS",
        "interrupted-without-results, INTERRUPTED_WITHOUT_RESULTS"
    })
    void testDeserializeTerminationReasons(String jsonReason, TerminationReason expectedReason) throws IOException {
        Crac crac = mock(Crac.class);
        DeserializationContext context = mock(DeserializationContext.class);
        when(context.getAttribute("crac")).thenReturn(crac);

        String json = "{\"terminationReason\":\"" + jsonReason + "\"}";
        try (JsonParser parser = parserFrom(json)) {
            Metadata metadata = new JsonMetadata().deserialize(parser, context);
            assertEquals(expectedReason, metadata.getTerminationReason());
        }
    }

    @ParameterizedTest
    @CsvSource({
        "default, DEFAULT",
        "partial-failure, PARTIAL_FAILURE",
        "failure, FAILURE"
    })
    void testDeserializeComputationStatuses(String jsonStatus, ComputationStatus expectedStatus) throws IOException {
        Crac crac = mock(Crac.class);
        Instant instant = mock(Instant.class);
        when(instant.getId()).thenReturn("i1");
        when(instant.isPreventive()).thenReturn(true);
        State state = mock(State.class);
        when(crac.getInstant("i1")).thenReturn(instant);
        when(crac.getPreventiveState()).thenReturn(state);

        DeserializationContext context = mock(DeserializationContext.class);
        when(context.getAttribute("crac")).thenReturn(crac);

        String json = "{\"computationStatusMap\":[{\"computationStatus\":\"" + jsonStatus + "\",\"instant\":\"i1\"}]}";
        try (JsonParser parser = parserFrom(json)) {
            Metadata metadata = new JsonMetadata().deserialize(parser, context);
            assertEquals(expectedStatus, metadata.getComputationStatus(state));
        }
    }

    @Test
    void testDeserializeMissingCracAttributeThrows() throws IOException {
        DeserializationContext context = mock(DeserializationContext.class);
        when(context.getAttribute("crac")).thenReturn(null);

        try (JsonParser parser = parserFrom("{}")) {
            OpenRaoException ex = assertThrows(OpenRaoException.class,
                () -> new JsonMetadata().deserialize(parser, context));
            assertEquals("Metadata cannot be deserialized because the deserializationContext does not contain a 'crac' attribute.", ex.getMessage());
        }
    }

    @Test
    void testDeserializeUnknownMetadataFieldThrows() throws IOException {
        Crac crac = mock(Crac.class);
        DeserializationContext context = mock(DeserializationContext.class);
        when(context.getAttribute("crac")).thenReturn(crac);

        try (JsonParser parser = parserFrom("{\"unknownField\":\"value\"}")) {
            OpenRaoException ex = assertThrows(OpenRaoException.class,
                () -> new JsonMetadata().deserialize(parser, context));
            assertEquals("Unknown metadata field: unknownField.", ex.getMessage());
        }
    }

    @Test
    void testDeserializeUnknownTerminationReasonThrows() throws IOException {
        Crac crac = mock(Crac.class);
        DeserializationContext context = mock(DeserializationContext.class);
        when(context.getAttribute("crac")).thenReturn(crac);

        try (JsonParser parser = parserFrom("{\"terminationReason\":\"invalid-reason\"}")) {
            OpenRaoException ex = assertThrows(OpenRaoException.class,
                () -> new JsonMetadata().deserialize(parser, context));
            assertEquals("Unknown termination reason: invalid-reason", ex.getMessage());
        }
    }

    @Test
    void testDeserializeUnknownComputationStatusThrows() throws IOException {
        Crac crac = mock(Crac.class);
        Instant instant = mock(Instant.class);
        when(instant.getId()).thenReturn("i1");
        when(instant.isPreventive()).thenReturn(true);
        when(crac.getInstant("i1")).thenReturn(instant);

        DeserializationContext context = mock(DeserializationContext.class);
        when(context.getAttribute("crac")).thenReturn(crac);

        String json = "{\"computationStatusMap\":[{\"computationStatus\":\"invalid-status\",\"instant\":\"i1\"}]}";
        try (JsonParser parser = parserFrom(json)) {
            OpenRaoException ex = assertThrows(OpenRaoException.class,
                () -> new JsonMetadata().deserialize(parser, context));
            assertEquals("Unknown computation status: invalid-status", ex.getMessage());
        }
    }

    @Test
    void testDeserializeUnknownComputationStatusMapFieldThrows() throws IOException {
        Crac crac = mock(Crac.class);
        DeserializationContext context = mock(DeserializationContext.class);
        when(context.getAttribute("crac")).thenReturn(crac);

        String json = "{\"computationStatusMap\":[{\"unknownMapField\":\"value\"}]}";
        try (JsonParser parser = parserFrom(json)) {
            OpenRaoException ex = assertThrows(OpenRaoException.class,
                () -> new JsonMetadata().deserialize(parser, context));
            assertEquals("Unknown computationStatusMap field in metadata: unknownMapField.", ex.getMessage());
        }
    }

    @Test
    void testDeserializeNonPreventiveInstantWithoutContingencyThrows() throws IOException {
        Crac crac = mock(Crac.class);
        Instant instant = mock(Instant.class);
        when(instant.getId()).thenReturn("curative");
        when(instant.isPreventive()).thenReturn(false);
        when(crac.getInstant("curative")).thenReturn(instant);

        DeserializationContext context = mock(DeserializationContext.class);
        when(context.getAttribute("crac")).thenReturn(crac);

        String json = "{\"computationStatusMap\":[{\"computationStatus\":\"failure\",\"instant\":\"curative\"}]}";
        try (JsonParser parser = parserFrom(json)) {
            OpenRaoException ex = assertThrows(OpenRaoException.class,
                () -> new JsonMetadata().deserialize(parser, context));
            assertEquals("No state for instant curative can be defined without a contingency.", ex.getMessage());
        }
    }

    @Test
    void testDeserializeStateNotFoundInCrac() throws IOException {
        Crac crac = mock(Crac.class);
        Instant instant = mock(Instant.class);
        when(instant.getId()).thenReturn("i2");
        when(instant.isPreventive()).thenReturn(false);
        Contingency contingency = mock(Contingency.class);
        when(contingency.getId()).thenReturn("c2");
        when(crac.getInstant("i2")).thenReturn(instant);
        when(crac.getContingency("c2")).thenReturn(contingency);
        when(crac.getState(contingency, instant)).thenReturn(null);

        DeserializationContext context = mock(DeserializationContext.class);
        when(context.getAttribute("crac")).thenReturn(crac);

        String json = "{\"computationStatusMap\":[{\"computationStatus\":\"failure\",\"instant\":\"i2\",\"contingency\":\"c2\"}]}";
        try (JsonParser parser = parserFrom(json)) {
            Metadata metadata = new JsonMetadata().deserialize(parser, context);
            assertEquals(TerminationReason.FINISHED, metadata.getTerminationReason());
            assertEquals(ComputationStatus.DEFAULT, metadata.getComputationStatus());
        }
    }

    @Test
    void testDeserializeIncompleteComputationStatusMapEntry() throws IOException {
        Crac crac = mock(Crac.class);
        DeserializationContext context = mock(DeserializationContext.class);
        when(context.getAttribute("crac")).thenReturn(crac);

        // Missing instant and missing computationStatus
        String json = "{\"computationStatusMap\":[{\"timestamp\":\"2026-08-18T10:00:00Z\"}]}";
        try (JsonParser parser = parserFrom(json)) {
            Metadata metadata = new JsonMetadata().deserialize(parser, context);
            assertEquals(TerminationReason.FINISHED, metadata.getTerminationReason());
            assertEquals(ComputationStatus.DEFAULT, metadata.getComputationStatus());
        }
    }

    @Test
    void testExtensionMetadataGetters() {
        JsonMetadata jsonMetadata = new JsonMetadata();
        assertEquals("metadata", jsonMetadata.getExtensionName());
        assertEquals("rao-result", jsonMetadata.getCategoryName());
        assertEquals(Metadata.class, jsonMetadata.getExtensionClass());
    }

    @Test
    void testRoundTrip() throws IOException {
        Crac crac = mock(Crac.class);
        Instant instant1 = mock(Instant.class);
        when(instant1.getId()).thenReturn("i1");
        when(instant1.isPreventive()).thenReturn(true);
        when(instant1.getOrder()).thenReturn(1);
        State state1 = mock(State.class);
        when(state1.getInstant()).thenReturn(instant1);
        when(state1.getContingency()).thenReturn(Optional.empty());
        when(state1.getTimestamp()).thenReturn(Optional.empty());

        Instant instant2 = mock(Instant.class);
        when(instant2.getId()).thenReturn("i2");
        when(instant2.isPreventive()).thenReturn(false);
        when(instant2.getOrder()).thenReturn(2);
        Contingency contingency2 = mock(Contingency.class);
        when(contingency2.getId()).thenReturn("c2");
        State state2 = mock(State.class);
        when(state2.getInstant()).thenReturn(instant2);
        when(state2.getContingency()).thenReturn(Optional.of(contingency2));
        when(state2.getTimestamp()).thenReturn(Optional.empty());

        when(state1.compareTo(Mockito.any())).thenAnswer(inv -> instant1.getOrder() - ((State) inv.getArgument(0)).getInstant().getOrder());
        when(state2.compareTo(Mockito.any())).thenAnswer(inv -> instant2.getOrder() - ((State) inv.getArgument(0)).getInstant().getOrder());

        when(crac.getStates()).thenReturn(Set.of(state1, state2));
        when(crac.getInstant("i1")).thenReturn(instant1);
        when(crac.getInstant("i2")).thenReturn(instant2);
        when(crac.getContingency("c2")).thenReturn(contingency2);
        when(crac.getState(contingency2, instant2)).thenReturn(state2);
        when(crac.getPreventiveState()).thenReturn(state1);

        Metadata originalMetadata = Metadata.builder()
            .withTerminationReason(TerminationReason.INTERRUPTED_WITH_RESULTS)
            .withExecutionDetails("Detailed explanation")
            .addComputationStatus(state1, ComputationStatus.DEFAULT)
            .addComputationStatus(state2, ComputationStatus.FAILURE)
            .build();

        SerializerProvider serializerProvider = mock(SerializerProvider.class);
        when(serializerProvider.getAttribute("crac")).thenReturn(crac);

        StringWriter writer = new StringWriter();
        JsonFactory factory = new JsonFactory();
        try (JsonGenerator jsonGenerator = factory.createGenerator(writer)) {
            new JsonMetadata().serialize(originalMetadata, jsonGenerator, serializerProvider);
        }

        DeserializationContext deserializationContext = mock(DeserializationContext.class);
        when(deserializationContext.getAttribute("crac")).thenReturn(crac);

        try (JsonParser parser = parserFrom(writer.toString())) {
            Metadata deserializedMetadata = new JsonMetadata().deserialize(parser, deserializationContext);
            assertEquals(originalMetadata.getTerminationReason(), deserializedMetadata.getTerminationReason());
            assertEquals(originalMetadata.getExecutionDetails(), deserializedMetadata.getExecutionDetails());
            assertEquals(originalMetadata.getComputationStatus(state1), deserializedMetadata.getComputationStatus(state1));
            assertEquals(originalMetadata.getComputationStatus(state2), deserializedMetadata.getComputationStatus(state2));
        }
    }
}
