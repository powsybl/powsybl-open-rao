package com.powsybl.openrao.raoimpl.commons;

import com.powsybl.iidm.network.Country;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.Substation;
import com.powsybl.openrao.commons.OpenRaoException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class CounterTradeUtilsTest {
    private Network network;

    @BeforeEach
    void setUp() {
        network = Network.read("TestCase16NodesWith2Hvdc.xiidm",
                getClass().getResourceAsStream("/network/TestCase16NodesWith2Hvdc.xiidm"));
    }

    @Test
    void sharesSumToOneAndBelongToTheCountry() {
        Map<String, Double> shares = CounterTradingUtils.computeProportionalShares("BE", network);
        assertEquals(1.0, shares.values().stream().mapToDouble(Double::doubleValue).sum(), 1e-9);
        shares.keySet().forEach(id -> assertEquals(Country.BE,
                network.getGenerator(id).getTerminal().getVoltageLevel().getSubstation()
                        .flatMap(Substation::getCountry).orElseThrow()));
    }

    @Test
    void disconnectedGeneratorIsExcluded() {
        String id = CounterTradingUtils.computeProportionalShares("BE", network).keySet().iterator().next();
        network.getGenerator(id).getTerminal().disconnect();
        assertFalse(CounterTradingUtils.computeProportionalShares("BE", network).containsKey(id));
    }

    @Test
    void invalidCountryCodeFails() {
        assertThrows(OpenRaoException.class, () -> CounterTradingUtils.computeProportionalShares("XX", network));
    }
}
