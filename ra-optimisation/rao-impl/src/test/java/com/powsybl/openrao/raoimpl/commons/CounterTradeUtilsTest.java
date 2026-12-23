package com.powsybl.openrao.raoimpl.commons;

import com.powsybl.iidm.modification.scalable.Scalable;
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

    @Test
    void proportionalScalableIsConvertedToWeights() {
        Scalable scalable = Scalable.proportional(30, Scalable.onGenerator("G1"), 70, Scalable.onGenerator("G2"));
        Map<String, Double> weights = CounterTradingUtils.toProportionalWeights("FR", scalable);
        assertEquals(2, weights.size());
        assertEquals(0.3, weights.get("G1"), 1e-9);
        assertEquals(0.7, weights.get("G2"), 1e-9);
    }

    @Test
    void nestedPercentagesAreMultiplied() {
        Scalable nested = Scalable.proportional(25, Scalable.onGenerator("G1"), 75, Scalable.onGenerator("G2"));
        Scalable scalable = Scalable.proportional(40, nested, 60, Scalable.onGenerator("G3"));
        Map<String, Double> weights = CounterTradingUtils.toProportionalWeights("FR", scalable);
        assertEquals(3, weights.size());
        assertEquals(0.1, weights.get("G1"), 1e-9);
        assertEquals(0.3, weights.get("G2"), 1e-9);
        assertEquals(0.6, weights.get("G3"), 1e-9);
    }

    @Test
    void duplicatedGeneratorSharesAreSummed() {
        Scalable nested1 = Scalable.proportional(25, Scalable.onGenerator("G1"), 75, Scalable.onGenerator("G2"));
        Scalable nested2 = Scalable.proportional(50, Scalable.onGenerator("G1"), 50, Scalable.onGenerator("G3"));
        Scalable scalable = Scalable.proportional(40, nested1, 60, nested2);
        Map<String, Double> weights = CounterTradingUtils.toProportionalWeights("FR", scalable);
        assertEquals(3, weights.size());
        assertEquals(0.4, weights.get("G1"), 1e-9);
        assertEquals(0.3, weights.get("G2"), 1e-9);
        assertEquals(0.3, weights.get("G3"), 1e-9);
    }

    @Test
    void loadInProportionalScalableIsRejected() {
        Scalable scalable = Scalable.proportional(50, Scalable.onGenerator("G1"), 50, Scalable.onLoad("L1"));
        assertUnsupportedScalable(scalable, "LoadScalable");
    }

    @Test
    void upDownInProportionalScalableIsRejected() {
        Scalable upDown = Scalable.upDown(Scalable.onGenerator("G1"), Scalable.onGenerator("G2"));
        assertUnsupportedScalable(Scalable.proportional(100, upDown), "UpDownScalable");
    }

    @Test
    void scalableCreatedFromIdOnlyIsRejected() {
        assertUnsupportedScalable(Scalable.proportional(100, Scalable.scalable("G1")), "ScalableAdapter");
    }

    @Test
    void nonProportionalRootScalableIsRejected() {
        assertUnsupportedScalable(Scalable.onGenerator("G1"), "GeneratorScalable");
    }

    private static void assertUnsupportedScalable(Scalable scalable, String expectedType) {
        OpenRaoException exception = assertThrows(OpenRaoException.class, () -> CounterTradingUtils.toProportionalWeights("FR", scalable));
        assertEquals("Counter-trade GLSK of area FR: scalable type " + expectedType + " is not supported in a proportional GLSK", exception.getMessage());
    }
}
