/*
 * Copyright (c) 2023, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.impl;

import com.powsybl.iidm.network.*;
import com.powsybl.openrao.commons.GeneratorOrderingComputer;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.crac.api.ConnectedArea;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.InstantKind;
import com.powsybl.openrao.data.crac.api.range.RangeType;
import com.powsybl.openrao.data.crac.api.rangeaction.CounterTradeRangeAction;
import com.powsybl.openrao.data.crac.impl.utils.NetworkImportsUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Gabriel Plante {@literal <gabriel.plante_externe at rte-france.com>}
 */
class CounterTradeRangeActionImplTest {
    private static final String PREVENTIVE_INSTANT_ID = "preventive";

    private Network network;
    private Crac crac;

    @BeforeEach
    public void setUp() {
        network = NetworkImportsUtil.import12NodesNetwork();
        crac = new CracImplFactory().create("test-crac")
            .newInstant(PREVENTIVE_INSTANT_ID, InstantKind.PREVENTIVE);
    }

    // used to compute proportional weights
    static Map<String, Double> weightsForCountry(Network network, Country country) {
        List<Generator> generators = network.getGeneratorStream()
                .filter(g -> g.getTerminal().getVoltageLevel().getSubstation()
                        .flatMap(Substation::getCountry).filter(country::equals).isPresent())
                .sorted(Comparator.comparing(Generator::getId))
                .toList();
        double total = generators.stream().mapToDouble(Generator::getTargetP).sum();
        Map<String, Double> weights = new LinkedHashMap<>();
        generators.forEach(g -> weights.put(g.getId(), g.getTargetP() / total));
        return weights;
    }

    @Test
    void testGetNetworkElementsIds() {
        CounterTradeRangeAction counterTradeRangeAction = crac.newCounterTradeRangeAction()
                .withId("counterTradeRangeAction")
                .newRange().withMin(-1000).withMax(1000).add()
                .newOnInstantUsageRule().withInstant(PREVENTIVE_INSTANT_ID).add()
                .withAreaId("FR")
                .withInitialSetpoint(0d)
                .add();
        assertTrue(counterTradeRangeAction.getNetworkElementsIds().isEmpty());
    }

    @Test
    void applyTest() {
        CounterTradeRangeAction counterTradeRangeAction = crac.newCounterTradeRangeAction()
                .withId("counterTradeFr")
                .withAreaId("FR")
                .withInitialSetpoint(0d)
                .newRange().withMin(-1000).withMax(1000).add()
                .newOnInstantUsageRule().withInstant(PREVENTIVE_INSTANT_ID).add()
                .add();
        Map<String, Double> weights = weightsForCountry(network, Country.FR);
        counterTradeRangeAction.initCounterTrading(weights, GeneratorOrderingComputer.compute(weights, network, 1e-3, -1000, 1000));
        Set<String> frGenerators = counterTradeRangeAction.getGlsk().get("FR").keySet();
        double initialProduction = frGenerators.stream().mapToDouble(id -> network.getGenerator(id).getTargetP()).sum();

        counterTradeRangeAction.apply(network, 100.);
        double production = frGenerators.stream().mapToDouble(id -> network.getGenerator(id).getTargetP()).sum();
        assertEquals(initialProduction + 100., production, 1e-6);

        // re-applying on a network only moved by this action is allowed
        counterTradeRangeAction.apply(network, -50.);
        production = frGenerators.stream().mapToDouble(id -> network.getGenerator(id).getTargetP()).sum();
        assertEquals(initialProduction - 50., production, 1e-6);

        // the ordering is frozen at compute time: a later change of the network is refused
        Generator changed = network.getGenerator(counterTradeRangeAction.getGeneratorOrdering().initialTargetP().keySet().iterator().next());
        changed.setTargetP(changed.getTargetP() + 500.);
        OpenRaoException exception = assertThrows(OpenRaoException.class, () -> counterTradeRangeAction.apply(network, 100.));
        assertTrue(exception.getMessage().startsWith("Can't apply counter trade range action counterTradeFr: targetP of generator "));
        assertTrue(exception.getMessage().endsWith("expected by its generator ordering, the network changed since the ordering was computed"));
    }

    @Test
    void getMinMaxAdmissibleSetpointTest() {
        CounterTradeRangeAction counterTradeRangeAction = crac.newCounterTradeRangeAction()
                .withId("injectionRangeActionId")
                .newRange().withMin(-1000).withMax(1000).add()
                .newRange().withMin(-1300).withMax(400).add()
                .withAreaId("FR")
                .withInitialSetpoint(0d)
                .newOnInstantUsageRule().withInstant(PREVENTIVE_INSTANT_ID).add()
                .add();

        assertEquals(-1000, counterTradeRangeAction.getMinAdmissibleSetpoint(0.0), 1e-3);
        assertEquals(400, counterTradeRangeAction.getMaxAdmissibleSetpoint(0.0), 1e-3);
    }

    @Test
    void getMinMaxAdmissibleSetpointRelativeToInitialNetworkTest() {
        // the initial set-point is the initial net position of the area, relative ranges are resolved against it
        CounterTradeRangeAction counterTradeRangeAction = crac.newCounterTradeRangeAction()
                .withId("counterTradeRangeActionId")
                .newRange().withRangeType(RangeType.RELATIVE_TO_INITIAL_NETWORK).withMin(-50).withMax(50).add()
                .withAreaId("FR")
                .withInitialSetpoint(100d)
                .newOnInstantUsageRule().withInstant(PREVENTIVE_INSTANT_ID).add()
                .add();

        assertEquals(50, counterTradeRangeAction.getMinAdmissibleSetpoint(0.0), 1e-3);
        assertEquals(150, counterTradeRangeAction.getMaxAdmissibleSetpoint(0.0), 1e-3);
    }

    @Test
    void getCurrentSetpointIsZeroOnInitialNetwork() {
        CounterTradeRangeAction counterTradeRangeAction = crac.newCounterTradeRangeAction()
                .withId("counterTradeRangeActionId")
                .newRange().withRangeType(RangeType.ABSOLUTE).withMin(-50).withMax(50).add()
                .withAreaId("FR")
                .withInitialSetpoint(100d)
                .newOnInstantUsageRule().withInstant(PREVENTIVE_INSTANT_ID).add()
                .add();
        Map<String, Double> weights = weightsForCountry(network, Country.FR);
        counterTradeRangeAction.initCounterTrading(weights, GeneratorOrderingComputer.compute(weights, network, 1e-3, -1000, 1000));
        assertEquals(0, counterTradeRangeAction.getCurrentSetpoint(network), 1e-6);
    }

    @Test
    void getCurrentSetpointFailsWithoutOrdering() {
        CounterTradeRangeAction counterTradeRangeAction = crac.newCounterTradeRangeAction()
                .withId("counterTradeRangeActionId")
                .newRange().withRangeType(RangeType.ABSOLUTE).withMin(-50).withMax(50).add()
                .withAreaId("FR")
                .withInitialSetpoint(100d)
                .newOnInstantUsageRule().withInstant(PREVENTIVE_INSTANT_ID).add()
                .add();
        OpenRaoException setpointException = assertThrows(OpenRaoException.class, () -> counterTradeRangeAction.getCurrentSetpoint(network));
        assertEquals("Generator ordering of counterTradeRangeActionId has not been computed", setpointException.getMessage());
        OpenRaoException applyException = assertThrows(OpenRaoException.class, () -> counterTradeRangeAction.apply(network, 10.));
        assertEquals("Can't apply a counter trade range action on area FR because no ordering has been provided", applyException.getMessage());
    }

    @Test
    void currentSetpointDependsOnlyOnTheWorkingVariant() {
        CounterTradeRangeAction counterTradeRangeAction = crac.newCounterTradeRangeAction()
                .withId("counterTradeRangeActionId")
                .newRange().withRangeType(RangeType.ABSOLUTE).withMin(-50).withMax(50).add()
                .withAreaId("FR")
                .withInitialSetpoint(100d)
                .newOnInstantUsageRule().withInstant(PREVENTIVE_INSTANT_ID).add()
                .add();
        Map<String, Double> weights = weightsForCountry(network, Country.FR);
        counterTradeRangeAction.initCounterTrading(weights, GeneratorOrderingComputer.compute(weights, network, 1e-3, -1000, 1000));

        VariantManager variantManager = network.getVariantManager();
        String initialVariant = variantManager.getWorkingVariantId();
        variantManager.cloneVariant(initialVariant, "ctV1");
        variantManager.cloneVariant(initialVariant, "ctV2");
        try {
            variantManager.setWorkingVariant("ctV1");
            counterTradeRangeAction.apply(network, 100);
            variantManager.setWorkingVariant("ctV2");
            counterTradeRangeAction.apply(network, -30);

            variantManager.setWorkingVariant("ctV1");
            assertEquals(100, counterTradeRangeAction.getCurrentSetpoint(network), 1e-6);
            variantManager.setWorkingVariant("ctV2");
            assertEquals(-30, counterTradeRangeAction.getCurrentSetpoint(network), 1e-6);
            variantManager.setWorkingVariant(initialVariant);
            assertEquals(0, counterTradeRangeAction.getCurrentSetpoint(network), 1e-6);
        } finally {
            variantManager.setWorkingVariant(initialVariant);
            variantManager.removeVariant("ctV1");
            variantManager.removeVariant("ctV2");
        }
    }

    @Test
    void testEquals() {
        List<ConnectedArea> connectedAreasEs = List.of(new ConnectedAreaImpl("ES", List.of(new StandardRangeImpl(-1000.0, 1000.0, RangeType.ABSOLUTE))));
        List<ConnectedArea> connectedAreasNl = List.of(new ConnectedAreaImpl("NL", List.of(new StandardRangeImpl(-1000.0, 1000.0, RangeType.ABSOLUTE))));
        CounterTradeRangeActionImpl ctFrEs1 = new CounterTradeRangeActionImpl(
            "CT",
            "CT",
            "FR",
            null,
            Set.of(),
            List.of(new StandardRangeImpl(-1000.0, 1000.0, RangeType.ABSOLUTE)),
            0.0,
            null,
            null,
            null,
            "FR",
            connectedAreasEs);
        CounterTradeRangeActionImpl ctFrEs2 = new CounterTradeRangeActionImpl(
            "CT",
            "CT",
            "FR",
            null,
            Set.of(),
            List.of(new StandardRangeImpl(-1000.0, 1000.0, RangeType.ABSOLUTE)),
            0.0,
            null,
            null,
            null,
            "FR",
            connectedAreasEs);
        CounterTradeRangeActionImpl ctFrEs3 = new CounterTradeRangeActionImpl(
            "CT",
            "CT",
            "FR",
            null,
            Set.of(),
            List.of(new StandardRangeImpl(-2000.0, 2000.0, RangeType.ABSOLUTE)),
            0.0,
            null,
            null,
            null,
            "FR",
            connectedAreasEs);
        CounterTradeRangeActionImpl ctPtEs = new CounterTradeRangeActionImpl(
            "CT",
            "CT",
            "PT",
            null,
            Set.of(),
            List.of(new StandardRangeImpl(-1000.0, 1000.0, RangeType.ABSOLUTE)),
            0.0,
            null,
            null,
            null,
            "PT",
            connectedAreasEs);
        CounterTradeRangeActionImpl ctFrNl = new CounterTradeRangeActionImpl(
            "CT",
            "CT",
            "FR",
            null,
            Set.of(),
            List.of(new StandardRangeImpl(-1000.0, 1000.0, RangeType.ABSOLUTE)),
            0.0,
            null,
            null,
            null,
            "FR",
            connectedAreasNl);

        assertEquals(ctFrEs1, ctFrEs1);
        assertEquals(ctFrEs1, ctFrEs2);
        assertNotEquals(ctFrEs1, ctFrEs3);
        assertNotEquals(ctFrEs1, ctPtEs);
        assertNotEquals(ctFrEs1, ctFrNl);
    }

    @Test
    void reapplyingSetpointDoesNotAccumulateTest() {
        CounterTradeRangeAction counterTradeRangeAction = crac.newCounterTradeRangeAction()
                .withId("counterTradeFr")
                .withAreaId("FR")
                .newRange().withMin(-1000).withMax(1000).add()
                .newOnInstantUsageRule().withInstant(PREVENTIVE_INSTANT_ID).add()
                .add();
        Map<String, Double> weights = weightsForCountry(network, Country.FR);
        counterTradeRangeAction.initCounterTrading(weights, GeneratorOrderingComputer.compute(weights, network, 1e-3, -1000, 1000));
        Set<String> frGenerators = counterTradeRangeAction.getGlsk().get("FR").keySet();

        Map<String, Double> initialTargetP = new HashMap<>();
        for (String id : frGenerators) {
            initialTargetP.put(id, network.getGenerator(id).getTargetP());
        }

        counterTradeRangeAction.apply(network, 100.);
        Map<String, Double> targetPAfterFirstApply = new HashMap<>();
        for (String id : frGenerators) {
            targetPAfterFirstApply.put(id, network.getGenerator(id).getTargetP());
        }
        assertNotEquals(initialTargetP, targetPAfterFirstApply);

        counterTradeRangeAction.apply(network, 100.);
        for (String id : frGenerators) {
            assertEquals(targetPAfterFirstApply.get(id), network.getGenerator(id).getTargetP(), 1e-6);
        }

        counterTradeRangeAction.apply(network, 0.);
        for (String id : frGenerators) {
            assertEquals(initialTargetP.get(id), network.getGenerator(id).getTargetP(), 1e-6);
        }
    }
}
