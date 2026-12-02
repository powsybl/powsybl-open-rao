/*
 * Copyright (c) 2022, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.sensitivityanalysis.rasensihandler;

import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.CracFactory;
import com.powsybl.openrao.data.crac.api.InstantKind;
import com.powsybl.openrao.data.crac.api.rangeaction.RedispatchingRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.VariationDirection;
import com.powsybl.openrao.data.crac.io.commons.iidm.IidmInjectionHelper;
import org.junit.jupiter.api.Test;

/**
 * @author Roxane Chen {@literal <roxane.chen at rte-france.com>}
 */
class RedispatchingRangeActionSensiHandlerTest {
    private static final String PREVENTIVE_INSTANT_ID = "preventive";

    @Test
    void checkConsistencyOKTest() {
        Network network = Network.read("TestCase16NodesWithUcteHvdc.uct", getClass().getResourceAsStream("/TestCase16NodesWithUcteHvdc.uct"));
        Crac crac = CracFactory.findDefault().create("test-crac")
            .newInstant(PREVENTIVE_INSTANT_ID, InstantKind.PREVENTIVE);
        RedispatchingRangeAction redispatchingRangeAction = crac.newRedispatchingRangeAction().withId("redispatching-action")
                .withNetworkElementAndKey(0.4, "BBE2AA12_generator")
                .withInitialPower("BBE2AA12_generator", IidmInjectionHelper.getInjectionSetpoint(network, "BBE2AA12_generator", 1.))
                .withNetworkElementAndKey(0.4, "BBE2AA12_load")
                .withInitialPower("BBE2AA12_load", IidmInjectionHelper.getInjectionSetpoint(network, "BBE2AA12_load", 1.))
                .withNetworkElementAndKey(-0.2, "FFR3AA12_generator")
                .withInitialPower("FFR3AA12_generator", IidmInjectionHelper.getInjectionSetpoint(network, "FFR3AA12_generator", 1.))
                .withNetworkElementAndKey(-0.3, "FFR3AA12_load")
                .withInitialPower("FFR3AA12_load", IidmInjectionHelper.getInjectionSetpoint(network, "FFR3AA12_load", 1.))
                .newRange().withMin(0).withMax(1000).add()
                .withVariationDirection(VariationDirection.UP)
                .newOnInstantUsageRule().withInstant(PREVENTIVE_INSTANT_ID).add()
                .add();

        InjectionRangeActionSensiHandler sensiHandler = new InjectionRangeActionSensiHandler(redispatchingRangeAction);

        sensiHandler.checkConsistency(network); // should not throw
    }
}
