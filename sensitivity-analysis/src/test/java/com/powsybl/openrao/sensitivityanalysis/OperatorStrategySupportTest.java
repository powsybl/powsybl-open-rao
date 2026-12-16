/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.sensitivityanalysis;

import com.powsybl.action.Action;
import com.powsybl.action.AreaInterchangeTargetAction;
import com.powsybl.action.GeneratorActionBuilder;
import com.powsybl.action.HvdcActionBuilder;
import com.powsybl.action.LoadActionBuilder;
import com.powsybl.action.PhaseTapChangerTapPositionAction;
import com.powsybl.action.RatioTapChangerTapPositionAction;
import com.powsybl.action.ShuntCompensatorPositionActionBuilder;
import com.powsybl.action.StaticVarCompensatorActionBuilder;
import com.powsybl.action.SwitchAction;
import com.powsybl.action.TerminalsConnectionAction;
import com.powsybl.iidm.network.Network;
import com.powsybl.loadflow.LoadFlowParameters;
import com.powsybl.openrao.data.crac.impl.utils.NetworkImportsUtil;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
class OperatorStrategySupportTest {

    @Test
    void testExistsInNetwork() {
        Network network = NetworkImportsUtil.import16NodesNetworkWithHvdc();
        String pst = "BBE2AA11 BBE3AA11 1";
        String line = "BBE1AA11 BBE2AA11 1";
        String generator = "BBE1AA11_generator";
        String load = "BBE1AA11_load";
        String hvdc = "BBE2AA11 FFR3AA11 1";

        assertTrue(OperatorStrategySupport.existsInNetwork(new TerminalsConnectionAction("a", line, true), network));
        assertTrue(OperatorStrategySupport.existsInNetwork(new PhaseTapChangerTapPositionAction("a", pst, false, 1), network));
        assertTrue(OperatorStrategySupport.existsInNetwork(
            new GeneratorActionBuilder().withId("a").withGeneratorId(generator).withActivePowerRelativeValue(false).withActivePowerValue(1.).build(), network));
        assertTrue(OperatorStrategySupport.existsInNetwork(new LoadActionBuilder().withId("a").withLoadId(load).withRelativeValue(false).withActivePowerValue(1.).build(), network));
        assertTrue(OperatorStrategySupport.existsInNetwork(new HvdcActionBuilder().withId("a").withHvdcId(hvdc).withActivePowerSetpoint(1.).build(), network));

        for (Action unknown : List.of(
            new TerminalsConnectionAction("a", "unknown", true),
            new SwitchAction("a", "unknown", true),
            new PhaseTapChangerTapPositionAction("a", "unknown", false, 1),
            new RatioTapChangerTapPositionAction("a", "unknown", false, 1),
            new GeneratorActionBuilder().withId("a").withGeneratorId("unknown").withActivePowerRelativeValue(false).withActivePowerValue(1.).build(),
            new LoadActionBuilder().withId("a").withLoadId("unknown").withRelativeValue(false).withActivePowerValue(1.).build(),
            new HvdcActionBuilder().withId("a").withHvdcId("unknown").withActivePowerSetpoint(1.).build(),
            new ShuntCompensatorPositionActionBuilder().withId("a").withShuntCompensatorId("unknown").withSectionCount(1).build(),
            new AreaInterchangeTargetAction("a", "unknown", 1.),
            new StaticVarCompensatorActionBuilder().withId("a").withStaticVarCompensatorId("unknown").withVoltageSetpoint(400.).build())) {
            assertFalse(OperatorStrategySupport.existsInNetwork(unknown, network), unknown.getId());
        }
        // the kind of action must be supported by the provider, and its element must exist
        LoadFlowParameters parameters = new LoadFlowParameters();
        assertFalse(OperatorStrategySupport.canSimulate(new TerminalsConnectionAction("a", "unknown", true), network, MockSensiSupport.PROVIDER, parameters));
        assertTrue(OperatorStrategySupport.canSimulate(new TerminalsConnectionAction("a", line, true), network, MockSensiSupport.PROVIDER, parameters));
        assertFalse(OperatorStrategySupport.canSimulate(new LoadActionBuilder().withId("a").withLoadId(load).withRelativeValue(false).withActivePowerValue(1.).build(),
            network, MockSensiSupport.PROVIDER, parameters));
        // a provider without support simulates nothing
        assertFalse(OperatorStrategySupport.canSimulate(new TerminalsConnectionAction("a", line, true), network, "UnknownProvider", parameters));

        // tap changer actions need the matching tap changer
        assertFalse(OperatorStrategySupport.existsInNetwork(new RatioTapChangerTapPositionAction("a", pst, false, 1), network));
        network.getTwoWindingsTransformer(pst).newRatioTapChanger()
            .setTapPosition(0)
            .beginStep().setRho(1.).setR(0.).setX(0.).setG(0.).setB(0.).endStep()
            .beginStep().setRho(1.1).setR(0.).setX(0.).setG(0.).setB(0.).endStep()
            .add();
        assertTrue(OperatorStrategySupport.existsInNetwork(new RatioTapChangerTapPositionAction("a", pst, false, 1), network));
        network.getTwoWindingsTransformer(pst).getPhaseTapChanger().remove();
        assertFalse(OperatorStrategySupport.existsInNetwork(new PhaseTapChangerTapPositionAction("a", pst, false, 1), network));
    }
}
