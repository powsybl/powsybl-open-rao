/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.impl;

import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.InstantKind;
import com.powsybl.openrao.data.crac.api.rangeaction.RedispatchingRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RedispatchingRangeActionAdder;
import com.powsybl.openrao.data.crac.api.rangeaction.VariationDirection;
import com.powsybl.openrao.data.crac.impl.utils.NetworkImportsUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RedispatchingRangeActionImplTest {
    private static final String PREVENTIVE_INSTANT_ID = "preventive";
    private static final String OUTAGE_INSTANT_ID = "outage";
    private static final String CURATIVE_INSTANT_ID = "curative";
    private static final String GENERATOR_ID = "FFR2AA1 _generator";
    private static final String LOAD_ID = "BBE3AA1 _load";

    private Network network;
    private Crac crac;

    @BeforeEach
    void setUp() {
        network = NetworkImportsUtil.import12NodesNetwork();
        network.getGenerator(GENERATOR_ID).setTargetP(100d);
        network.getLoad(LOAD_ID).setP0(200d);
        crac = new CracImplFactory().create("test-crac")
            .newInstant(PREVENTIVE_INSTANT_ID, InstantKind.PREVENTIVE)
            .newInstant(OUTAGE_INSTANT_ID, InstantKind.OUTAGE)
            .newInstant(CURATIVE_INSTANT_ID, InstantKind.CURATIVE);
    }

    @Test
    void appliesDeltaToIndependentInitialPowersAndIsRepeatable() {
        RedispatchingRangeAction action = addRedispatchingAction(
            crac.newRedispatchingRangeAction()
                .withNetworkElementAndKey(0.25, GENERATOR_ID)
                .withInitialPower(GENERATOR_ID, 100d)
                .withNetworkElementAndKey(0.75, LOAD_ID)
                .withInitialPower(LOAD_ID, -200d)
        );

        assertEquals(Map.of(GENERATOR_ID, 100d, LOAD_ID, -200d), action.getInitialPowers());
        assertEquals(0d, action.getInitialSetpoint());

        action.apply(network, 40d);
        assertEquals(100d + 0.25 * 40d, network.getGenerator(GENERATOR_ID).getTargetP(), 1e-6);
        assertEquals(-1 * (-200d + 0.75 * 40d), network.getLoad(LOAD_ID).getP0(), 1e-6);
        assertEquals(40d, action.getCurrentSetpoint(network), 1e-6);

        // Applying it twice give the same result
        action.apply(network, 40d);
        assertEquals(110d, network.getGenerator(GENERATOR_ID).getTargetP(), 1e-6);
        assertEquals(170d, network.getLoad(LOAD_ID).getP0(), 1e-6);

        network.getGenerator(GENERATOR_ID).setTargetP(107.5d);
        network.getLoad(LOAD_ID).setP0(177.5d);
        assertEquals(30d, action.getCurrentSetpoint(network), 1e-6);
    }

    @Test
    void currentDeltaMustBeSharedAcrossInjections() {
        RedispatchingRangeAction action = addRedispatchingAction(
            crac.newRedispatchingRangeAction()
                .withNetworkElementAndKey(0.25, GENERATOR_ID)
                .withInitialPower(GENERATOR_ID, 100d)
                .withNetworkElementAndKey(0.75, LOAD_ID)
                .withInitialPower(LOAD_ID, -200d)
        );
        action.apply(network, 20d);
        network.getLoad(LOAD_ID).setP0(170d);

        OpenRaoException e = assertThrows(OpenRaoException.class, () -> action.getCurrentSetpoint(network));
        assertEquals("Cannot evaluate reference setpoint of RedispatchingRangeAction, as the injections are not distributed according to their key", e.getMessage());
    }

    @Test
    void currentDeltaRespectVariationDirection() {
        RedispatchingRangeAction actionUp = crac.newRedispatchingRangeAction().withId("redispatching-action-up")
                .newRange().withMin(0d).withMax(500d).add()
                .newOnInstantUsageRule().withInstant(PREVENTIVE_INSTANT_ID).add()
                .withVariationDirection(VariationDirection.UP)
                .withNetworkElementAndKey(1., GENERATOR_ID)
                .withInitialPower(GENERATOR_ID, 100d)
                .add();

        assertEquals(Map.of(GENERATOR_ID, 100d), actionUp.getInitialPowers());
        assertEquals(0d, actionUp.getInitialSetpoint());

        actionUp.apply(network, 40d);
        assertEquals(100d + 40d, network.getGenerator(GENERATOR_ID).getTargetP(), 1e-6);
        assertEquals(40d, actionUp.getCurrentSetpoint(network), 1e-6);

        RedispatchingRangeAction actionDown = crac.newRedispatchingRangeAction().withId("redispatching-action-down")
            .newRange().withMin(-500d).withMax(0d).add()
            .newOnInstantUsageRule().withInstant(PREVENTIVE_INSTANT_ID).add()
            .withVariationDirection(VariationDirection.DOWN)
            .withNetworkElementAndKey(1., GENERATOR_ID)
            .withInitialPower(GENERATOR_ID, 100d)
            .add();

        network.getGenerator(GENERATOR_ID).setTargetP(20d);
        assertEquals(0., actionUp.getCurrentSetpoint(network), 1e-6);
        assertEquals(-80d, actionDown.getCurrentSetpoint(network), 1e-6);
    }

    @Test
    void rejectsInvalidKeysAndMissingInitialPowers() {
        assertThrows(OpenRaoException.class, () -> crac.newRedispatchingRangeAction().withNetworkElementAndKey(0d, GENERATOR_ID));
        assertThrows(OpenRaoException.class, () -> crac.newRedispatchingRangeAction().withNetworkElementAndKey(Double.NaN, GENERATOR_ID));

        OpenRaoException e = assertThrows(OpenRaoException.class, () -> addRedispatchingAction(
            crac.newRedispatchingRangeAction().withNetworkElementAndKey(1d, GENERATOR_ID)
        ));
        assertEquals("RedispatchingRangeAction must define one initial power for each injection distribution key", e.getMessage());
    }

    @Test
    void rejectSameNetworkElementButDifferentKey() {
        OpenRaoException e = assertThrows(OpenRaoException.class, () -> addRedispatchingAction(
            crac.newRedispatchingRangeAction()
                .withNetworkElementAndKey(0.25, GENERATOR_ID)
                .withNetworkElementAndKey(0.25, GENERATOR_ID)
                .withNetworkElementAndKey(0.3, GENERATOR_ID)
                .withInitialPower(GENERATOR_ID, 100d)
        ));
        assertEquals("Cannot define distribution key on the same network element FFR2AA1 _generator twice with two different keys: 0,300000 and 0,250000", e.getMessage());
    }

    @Test
    void rejectIfTwoRedispatchingActionOnSameGenerator() {
        addRedispatchingAction(
            crac.newRedispatchingRangeAction()
                .withNetworkElementAndKey(0.25, GENERATOR_ID)
                .withInitialPower(GENERATOR_ID, 100d)
        );

        // Same state but different variation direction -> OK
        crac.newRedispatchingRangeAction()
            .withId("redispatching-action-duplicate-1")
            .newRange().withMin(-500d).withMax(0d).add()
            .newOnInstantUsageRule().withInstant(PREVENTIVE_INSTANT_ID).add()
            .withNetworkElementAndKey(0.25, GENERATOR_ID)
            .withInitialPower(GENERATOR_ID, 100d)
            .withVariationDirection(VariationDirection.DOWN)
            .add();

        // Different state and same variation direction -> KO
        OpenRaoException e = assertThrows(OpenRaoException.class, () -> crac.newRedispatchingRangeAction()
            .withId("redispatching-action-duplicate-2")
            .newRange().withMin(-500d).withMax(500d).add()
            .newOnInstantUsageRule().withInstant(CURATIVE_INSTANT_ID).add()
            .withNetworkElementAndKey(0.25, GENERATOR_ID)
            .withInitialPower(GENERATOR_ID, 100d)
            .withVariationDirection(VariationDirection.UP)
            .add());
        assertEquals("Two different redispatching range actions in the CRAC can not be defined on the same network " +
            "element available on two different states or on the same state with same variation direction", e.getMessage());

        // Different instant and different variation direction -> KO

        // Same state and same variation direction -> KO
        e = assertThrows(OpenRaoException.class, () -> crac.newRedispatchingRangeAction()
            .withId("redispatching-action-duplicate-3")
            .newRange().withMin(0d).withMax(500d).add()
            .newOnInstantUsageRule().withInstant(PREVENTIVE_INSTANT_ID).add()
            .withNetworkElementAndKey(0.25, GENERATOR_ID)
            .withInitialPower(GENERATOR_ID, 100d)
            .withVariationDirection(VariationDirection.UP)
            .add()
        );

        assertEquals("Two different redispatching range actions in the CRAC can not be defined on the same network element" +
            " available on two different states or on the same state with same variation direction", e.getMessage());
    }

    @Test
    void rejectTwoActionWithSameId() {
        addRedispatchingAction(
            crac.newRedispatchingRangeAction()
                .withNetworkElementAndKey(0.25, GENERATOR_ID)
                .withInitialPower(GENERATOR_ID, 100d)
        );

        OpenRaoException e = assertThrows(OpenRaoException.class, () -> crac.newRedispatchingRangeAction()
            .withId("redispatching-action")
            .newRange().withMin(0d).withMax(500d).add()
            .newOnInstantUsageRule().withInstant(PREVENTIVE_INSTANT_ID).add()
            .withNetworkElementAndKey(0.25, LOAD_ID)
            .withInitialPower(LOAD_ID, 100d)
            .add()
        );

        assertEquals("A remedial action with id redispatching-action already exists", e.getMessage());
    }

    @Test
    void rejectsUnsupportedDispatchMethodAndEmptyInjectionSet() {
        OpenRaoException e = assertThrows(OpenRaoException.class, () -> addRedispatchingAction(crac.newRedispatchingRangeAction()));
        assertEquals("Cannot add RedispatchingRangeAction without a injection distribution key. Please use withNetworkElementAndKey()", e.getMessage());
    }

    @Test
    void rejectNonZeroInitialSetpoint() {
        OpenRaoException e = assertThrows(OpenRaoException.class, () -> addRedispatchingAction(crac.newRedispatchingRangeAction().withInitialSetpoint(100d)));
        assertEquals("RedispatchingRangeAction initial setpoint must be zero", e.getMessage());
    }

    @Test
    void removeRedispatchingActionFromCracLifecycle() {
        RedispatchingRangeAction action = addRedispatchingAction(
            crac.newRedispatchingRangeAction()
                .withNetworkElementAndKey(1d, GENERATOR_ID)
                .withInitialPower(GENERATOR_ID, 100d)
        );
        assertTrue(crac.getRangeActions().contains(action));
        assertEquals(action, crac.getRedispatchingRangeAction(action.getId()));

        crac.removeRedispatchingRangeAction(action.getId());

        assertTrue(crac.getRedispatchingRangeActions().isEmpty());
        assertTrue(crac.getRangeActions().isEmpty());
    }

    private RedispatchingRangeAction addRedispatchingAction(RedispatchingRangeActionAdder adder) {
        return adder.withId("redispatching-action")
            .newRange().withMin(0.).withMax(500d).add()
            .newOnInstantUsageRule().withInstant(PREVENTIVE_INSTANT_ID).add()
            .withVariationDirection(VariationDirection.UP)
            .add();
    }
}
