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
import com.powsybl.openrao.data.crac.api.usagerule.OnConstraintAdder;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * @author Godelaine de Montmorillon {@literal <godelaine.demontmorillon at rte-france.com>}
 */
class OnConstraintArrayDeserializerTest {

    @Test
    void testDeserializeOlderOnConstraintUsageRulesThrowsAfterV2Point4() throws Exception {
        JsonParser jsonParser = new JsonFactory().createParser("{\"flowCnecId\": \"cnecId\"}");
        jsonParser.nextToken();
        jsonParser.nextToken();
        OnConstraintAdder<?, ?> adder = Mockito.mock(OnConstraintAdder.class);

        Method deserializeOlderOnConstraintUsageRules = OnConstraintArrayDeserializer.class
            .getDeclaredMethod("deserializeOlderOnConstraintUsageRules", JsonParser.class, String.class, String.class, OnConstraintAdder.class);
        deserializeOlderOnConstraintUsageRules.setAccessible(true);

        InvocationTargetException invocationTargetException = assertThrows(InvocationTargetException.class,
            () -> deserializeOlderOnConstraintUsageRules.invoke(null, jsonParser, "flowCnecId", "2.4", adder));
        assertEquals(OpenRaoException.class, invocationTargetException.getCause().getClass());
        assertEquals(
            "Unsupported field flowCnecId for OnConstraint usage rule in CRAC version >= 2.4",
            invocationTargetException.getCause().getMessage()
        );
    }
}
