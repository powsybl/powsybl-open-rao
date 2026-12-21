/*
 * Copyright (c) 2025, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package com.powsybl.openrao.data.crac.io.json.deserializers;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.NetworkFactory;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.cnec.FlowCnecAdder;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * @author Godelaine de Montmorillon {@literal <godelaine.demontmorillon at rte-france.com>}
 */
class FlowCnecArrayDeserializerTest {

    @Test
    void testDeserializeThrowsWhenNetworkElementIsInvalid() throws Exception {
        JsonParser jsonParser = new JsonFactory().createParser(
            "[{\"networkElementId\": \"unknownNetworkElement\", \"thresholds\": []}]");
        jsonParser.nextToken();

        Crac crac = Mockito.mock(Crac.class);
        FlowCnecAdder flowCnecAdder = Mockito.mock(FlowCnecAdder.class);
        Mockito.when(crac.newFlowCnec()).thenReturn(flowCnecAdder);
        Network network = NetworkFactory.findDefault().createNetwork("network", "test");

        OpenRaoException exception = assertThrows(OpenRaoException.class,
            () -> FlowCnecArrayDeserializer.deserialize(jsonParser, null, "2.0", crac, network));
        assertEquals("Error occurred during FlowCNEC deserialization: branch unknownNetworkElement was not found in the Network", exception.getMessage());
    }
}
