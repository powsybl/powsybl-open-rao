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
import com.powsybl.openrao.data.crac.api.rangeaction.PstRangeActionAdder;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import static com.powsybl.openrao.data.crac.io.json.JsonSerializationConstants.ON_FLOW_CONSTRAINT_USAGE_RULES;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * @author Godelaine de Montmorillon {@literal <godelaine.demontmorillon at rte-france.com>}
 */
class PstRangeActionArrayDeserializerTest {

    @Test
    void testDeserializeOlderOnConstraintUsageRulesThrowsAfterV2Point4() throws Exception {
        JsonParser jsonParser = new JsonFactory().createParser("{\"onFlowConstraintUsageRules\": []}");
        jsonParser.nextToken();
        jsonParser.nextToken();
        PstRangeActionAdder pstRangeActionAdder = Mockito.mock(PstRangeActionAdder.class);

        Method deserializeOlderOnConstraintUsageRules = PstRangeActionArrayDeserializer.class
            .getDeclaredMethod("deserializeOlderOnConstraintUsageRules", JsonParser.class, String.class, String.class, PstRangeActionAdder.class);
        deserializeOlderOnConstraintUsageRules.setAccessible(true);

        InvocationTargetException invocationTargetException = assertThrows(InvocationTargetException.class,
            () -> deserializeOlderOnConstraintUsageRules.invoke(null, jsonParser, ON_FLOW_CONSTRAINT_USAGE_RULES, "2.4", pstRangeActionAdder));
        assertEquals(OpenRaoException.class, invocationTargetException.getCause().getClass());
        assertEquals(
            "Unsupported field " + ON_FLOW_CONSTRAINT_USAGE_RULES + " in CRAC version >= 2.4",
            invocationTargetException.getCause().getMessage()
        );
    }
}
