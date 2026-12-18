/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.raoresult.io.json.deserializers;

import com.fasterxml.jackson.core.JsonParser;
import com.powsybl.contingency.Contingency;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.Instant;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.api.rangeaction.PstRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.StandardRangeAction;
import com.powsybl.openrao.data.crac.impl.utils.ExhaustiveCracCreation;
import com.powsybl.openrao.data.raoresult.impl.RaoResultImpl;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static com.powsybl.openrao.data.raoresult.io.json.deserializers.TestUtils.parserFrom;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
class RemedialActionActivationsDeserializerTest {

    @Test
    void deserializeSuccess() throws Exception {
        String json = "[{\"instant\":\"curative\",\"contingency\":\"co1\",\"activatedRemedialActions\":[" +
            "{\"id\":\"na1\"}," +
            "{\"id\":\"pst1\",\"tap\":2}," +
            "{\"id\":\"sra1\",\"setPoint\":100.0}" +
            "]}]";
        Crac crac = mock(Crac.class);
        Instant curativeInstant = mock(Instant.class);
        Contingency contingency = mock(Contingency.class);
        State curativeState = mock(State.class);
        when(crac.getInstant("curative")).thenReturn(curativeInstant);
        when(crac.getContingency("co1")).thenReturn(contingency);
        when(crac.getState(contingency, curativeInstant)).thenReturn(curativeState);

        NetworkAction networkAction = mock(NetworkAction.class);
        PstRangeAction pstRangeAction = mock(PstRangeAction.class);
        StandardRangeAction<?> standardRangeAction = mock(StandardRangeAction.class);

        doReturn(networkAction).when(crac).getRemedialAction("na1");
        doReturn(pstRangeAction).when(crac).getRemedialAction("pst1");
        doReturn(standardRangeAction).when(crac).getRemedialAction("sra1");
        when(pstRangeAction.convertTapToAngle(2)).thenReturn(1.5);

        RaoResultImpl.RaoResultImplBuilder raoResultBuilder = spy(RaoResultImpl.builder(crac));

        try (JsonParser parser = parserFrom(json)) {
            assertDoesNotThrow(() -> RemedialActionActivationsDeserializer.deserialize(parser, raoResultBuilder, crac));
        }

        verify(raoResultBuilder).addNetworkActionActivation(networkAction, curativeState);
        verify(raoResultBuilder).addPstRangeActionActivation(pstRangeAction, curativeState, 2);
        verify(raoResultBuilder).addRangeActionActivation(standardRangeAction, curativeState, 100.0);
    }

    @Test
    void deserializeThrowsWhenUnknownInstant() {
        String json = "[{\"instant\":\"unknownInstant\",\"activatedRemedialActions\":[]}]";
        Crac crac = ExhaustiveCracCreation.create();
        RaoResultImpl.RaoResultImplBuilder raoResultBuilder = RaoResultImpl.builder(crac);

        try (JsonParser parser = parserFrom(json)) {
            OpenRaoException ex = assertThrows(OpenRaoException.class,
                () -> RemedialActionActivationsDeserializer.deserialize(parser, raoResultBuilder, crac));
            assertEquals("Instant 'unknownInstant' has not been defined", ex.getMessage());
        } catch (IOException e) {
            throw new AssertionError("Failed to parse JSON content");
        }
    }

    @Test
    void deserializeThrowsWhenUnknownPstTap() {
        String json = "[{\"activatedRemedialActions\":[{\"id\":\"pstRange1Id\",\"tap\":99}]}]";
        Crac crac = ExhaustiveCracCreation.create();
        RaoResultImpl.RaoResultImplBuilder raoResultBuilder = RaoResultImpl.builder(crac);

        try (JsonParser parser = parserFrom(json)) {
            OpenRaoException ex = assertThrows(OpenRaoException.class,
                () -> RemedialActionActivationsDeserializer.deserialize(parser, raoResultBuilder, crac));
            assertEquals("Pst of Range Action pstRange1Id does not have a tap 99", ex.getMessage());
        } catch (IOException e) {
            throw new AssertionError("Failed to parse JSON content");
        }
    }
}
