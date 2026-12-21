/*
 * Copyright (c) 2025, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package com.powsybl.openrao.data.crac.io.json.deserializers;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.powsybl.openrao.commons.OpenRaoException;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * @author Godelaine de Montmorillon {@literal <godelaine.demontmorillon at rte-france.com>}
 */
class CounterTradeRangeActionArrayDeserializerTest {

    @Test
    void testCheckFieldRemovedInV2Point12ThrowsAfterV2Point12() throws Exception {
        JsonParser jsonParser = new JsonFactory().createParser("{\"exportingArea\": \"FR\"}");
        jsonParser.nextToken();
        jsonParser.nextToken();

        Method checkFieldRemovedInV2Point12 = CounterTradeRangeActionArrayDeserializer.class
            .getDeclaredMethod("checkFieldRemovedInV2Point12", JsonParser.class, String.class);
        checkFieldRemovedInV2Point12.setAccessible(true);

        InvocationTargetException invocationTargetException = assertThrows(InvocationTargetException.class,
            () -> checkFieldRemovedInV2Point12.invoke(null, jsonParser, "2.12"));
        assertEquals(OpenRaoException.class, invocationTargetException.getCause().getClass());
        assertEquals(
            "exportingArea field is no longer used since CRAC version 2.12, it is replaced by area and connectedAreas",
            invocationTargetException.getCause().getMessage()
        );
    }
}
