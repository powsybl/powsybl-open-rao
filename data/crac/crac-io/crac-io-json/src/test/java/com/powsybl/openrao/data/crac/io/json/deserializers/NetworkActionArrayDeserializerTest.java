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
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkActionAdder;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * @author Godelaine de Montmorillon {@literal <godelaine.demontmorillon at rte-france.com>}
 */
class NetworkActionArrayDeserializerTest {

    @Test
    void testDanglingLineActionsRenamedAfterV2Point9() throws Exception {
        JsonParser jsonParser = new JsonFactory().createParser("[{\"danglingLineActions\": []}]");
        jsonParser.nextToken();
        Crac crac = Mockito.mock(Crac.class);
        NetworkActionAdder networkActionAdder = Mockito.mock(NetworkActionAdder.class);
        Mockito.when(crac.newNetworkAction()).thenReturn(networkActionAdder);
        Network network = Mockito.mock(Network.class);

        OpenRaoException exception = assertThrows(OpenRaoException.class,
            () -> NetworkActionArrayDeserializer.deserialize(jsonParser, "2.10", crac, network));
        assertEquals("danglingLineActions were renamed to boundaryLineActions from version 2.10.", exception.getMessage());
    }
}
