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
import com.powsybl.openrao.data.crac.impl.utils.NetworkImportsUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RedispatchingRangeActionImplTest {
    private static final String PREVENTIVE_INSTANT_ID = "preventive";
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
            .newInstant(PREVENTIVE_INSTANT_ID, InstantKind.PREVENTIVE);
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
    void rejectsInvalidKeysAndMissingInitialPowers() {
        assertThrows(OpenRaoException.class, () -> crac.newRedispatchingRangeAction().withNetworkElementAndKey(0d, GENERATOR_ID));
        assertThrows(OpenRaoException.class, () -> crac.newRedispatchingRangeAction().withNetworkElementAndKey(Double.NaN, GENERATOR_ID));

        OpenRaoException e = assertThrows(OpenRaoException.class, () -> addRedispatchingAction(
            crac.newRedispatchingRangeAction().withNetworkElementAndKey(1d, GENERATOR_ID)
        ));
        assertEquals("RedispatchingRangeAction must define one initial power for each injection distribution key", e.getMessage());
    }

    @Test
    void rejectIfTwoRedispatchingActionOnSameGenerator() {
        addRedispatchingAction(
            crac.newRedispatchingRangeAction()
                .withNetworkElementAndKey(0.25, GENERATOR_ID)
                .withInitialPower(GENERATOR_ID, 100d)
        );

        OpenRaoException e = assertThrows(OpenRaoException.class, () -> crac.newRedispatchingRangeAction()
            .withId("redispatching-action-duplicate")
            .newRange().withMin(-500d).withMax(500d).add()
            .newOnInstantUsageRule().withInstant(PREVENTIVE_INSTANT_ID).add()
            .withNetworkElementAndKey(0.25, GENERATOR_ID)
            .withInitialPower(GENERATOR_ID, 100d)
            .add()
        );

        assertEquals("Two different redispatching range actions in the CRAC can not be defined on the same network element", e.getMessage());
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
            .newRange().withMin(-500d).withMax(500d).add()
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
            .newRange().withMin(-500d).withMax(500d).add()
            .newOnInstantUsageRule().withInstant(PREVENTIVE_INSTANT_ID).add()
            .add();
    }
}
