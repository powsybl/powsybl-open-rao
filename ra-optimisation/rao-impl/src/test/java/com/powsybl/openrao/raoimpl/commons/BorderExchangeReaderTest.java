/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.commons;

import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.commons.OpenRaoException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * @author Enrico Bettiol {@literal <enrico.bettiol at artelys.com>}
 */
public class BorderExchangeReaderTest {
    @Test
    void exchangeIsTheFlowLeavingTheFirstAreaTowardsTheSecond() {
        Network network = CounterTradeTestNetworks.threeCountries();
        CounterTradeTestNetworks.setFlow(network, "L_BE_FR_1", 500.);
        CounterTradeTestNetworks.setFlow(network, "L_BE_FR_2", 500.);
        BorderExchangeReader reader = BorderExchangeReader.forNetwork(network);

        assertEquals(1000., reader.exchange("BE", "FR"), 1e-6);
        assertEquals(-1000., reader.exchange("FR", "BE"), 1e-6);
    }

    @Test
    void oneReaderHandlesSeveralBorders() {
        Network network = CounterTradeTestNetworks.threeCountries();
        CounterTradeTestNetworks.setFlow(network, "L_BE_FR_1", 500.);
        CounterTradeTestNetworks.setFlow(network, "L_BE_FR_2", 500.);
        CounterTradeTestNetworks.setFlow(network, "L_ES_FR_1", -100.);
        BorderExchangeReader reader = BorderExchangeReader.forNetwork(network);

        assertEquals(1000., reader.exchange("BE", "FR"), 1e-6);
        assertEquals(-100., reader.exchange("ES", "FR"), 1e-6);
    }

    @Test
    void unknownCountryCodeFails() {
        BorderExchangeReader reader = BorderExchangeReader.forNetwork(CounterTradeTestNetworks.threeCountries());
        assertThrows(OpenRaoException.class, () -> reader.exchange("XX", "FR"));
    }
}
