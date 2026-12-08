/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.sensitivityanalysis;

import com.powsybl.action.Action;
import com.powsybl.action.PhaseTapChangerTapPositionAction;
import com.powsybl.action.TerminalsConnectionAction;
import com.powsybl.action.TerminalsConnectionActionBuilder;
import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.networkaction.ActionType;
import com.powsybl.openrao.data.crac.impl.utils.CommonCracCreation;
import com.powsybl.openrao.data.crac.impl.utils.NetworkImportsUtil;
import com.powsybl.sensitivity.SensitivityAnalysisParameters;
import com.powsybl.sensitivity.SensitivityAnalysisRunParameters;
import com.powsybl.sensitivity.SensitivityOperatorStrategiesCalculationMode;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static com.powsybl.iidm.network.TwoSides.ONE;
import static com.powsybl.iidm.network.TwoSides.TWO;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
class ActionPoolTest {

    private static Crac createCrac() {
        Crac crac = CommonCracCreation.createWithPreventivePstRange(Set.of(ONE, TWO));
        crac.newNetworkAction()
            .withId("open-fr1-fr2")
            .newTerminalsConnectionAction().withNetworkElement("FFR1AA1  FFR2AA1  1").withActionType(ActionType.OPEN).add()
            .newOnInstantUsageRule().withInstant("preventive").add()
            .add();
        crac.newNetworkAction()
            .withId("unknown-line")
            .newTerminalsConnectionAction().withNetworkElement("unknown").withActionType(ActionType.OPEN).add()
            .newOnInstantUsageRule().withInstant("preventive").add()
            .add();
        return crac;
    }

    @Test
    void testPoolOfTheRemedialActionsOfACrac() {
        Network network = NetworkImportsUtil.import12NodesNetwork();
        Crac crac = createCrac();

        ActionPool pool = ActionPool.of(crac.getNetworkActions(), crac.getRangeActions(), network);

        // one action per element operated, sorted by id; the action on an unknown element is not declared
        assertEquals(List.of("action-pool-pst-BBE2AA1  BBE3AA1  1", "action-pool-terminals-FFR1AA1  FFR2AA1  1-open"),
            pool.getActions().stream().map(Action::getId).toList());
        assertInstanceOf(PhaseTapChangerTapPositionAction.class, pool.getActions().get(0));
        assertInstanceOf(TerminalsConnectionAction.class, pool.getActions().get(1));
        // the same remedial actions give the same pool
        assertEquals(pool.getActions(), ActionPool.of(crac.getNetworkActions(), crac.getRangeActions(), network).getActions());
        // nothing is read but the structure of the network
        assertEquals(1, network.getVariantManager().getVariantIds().size());
    }

    @Test
    void testPoolWithoutRemedialAction() {
        Network network = NetworkImportsUtil.import12NodesNetwork();
        assertTrue(ActionPool.of(Set.of(), Set.of(), network).isEmpty());
        assertTrue(ActionPool.empty().isEmpty());
    }

    @Test
    void testDeclareInAnAnalysisWithoutOperatorStrategy() {
        Network network = NetworkImportsUtil.import12NodesNetwork();
        Crac crac = createCrac();
        ActionPool pool = ActionPool.of(crac.getNetworkActions(), crac.getRangeActions(), network);
        SensitivityAnalysisRunParameters runParameters = new SensitivityAnalysisRunParameters().setParameters(new SensitivityAnalysisParameters());

        pool.declareIn(runParameters);

        assertEquals(pool.getActions(), runParameters.getActions());
        // the actions are only read by the provider when operator strategies may be simulated
        assertEquals(SensitivityOperatorStrategiesCalculationMode.CONTINGENCIES_AND_OPERATOR_STRATEGIES,
            runParameters.getSensitivityAnalysisParameters().getOperatorStrategiesCalculationMode());
    }

    @Test
    void testDeclareInAnAnalysisWithActions() {
        Network network = NetworkImportsUtil.import12NodesNetwork();
        Crac crac = createCrac();
        ActionPool pool = ActionPool.of(crac.getNetworkActions(), crac.getRangeActions(), network);
        Action ownAction = new TerminalsConnectionActionBuilder().withId("own").withNetworkElementId("FFR1AA1  FFR2AA1  1").withOpen(true).build();
        SensitivityAnalysisParameters parameters = new SensitivityAnalysisParameters()
            .setOperatorStrategiesCalculationMode(SensitivityOperatorStrategiesCalculationMode.ONLY_OPERATOR_STRATEGIES);
        SensitivityAnalysisRunParameters runParameters = new SensitivityAnalysisRunParameters().setParameters(parameters).setActions(List.of(ownAction));

        pool.declareIn(runParameters);
        pool.declareIn(runParameters); // declared once

        assertEquals(List.of("own", "action-pool-pst-BBE2AA1  BBE3AA1  1", "action-pool-terminals-FFR1AA1  FFR2AA1  1-open"),
            runParameters.getActions().stream().map(Action::getId).toList());
        assertEquals(SensitivityOperatorStrategiesCalculationMode.ONLY_OPERATOR_STRATEGIES, parameters.getOperatorStrategiesCalculationMode());
    }

    @Test
    void testEmptyPoolChangesNothing() {
        SensitivityAnalysisRunParameters runParameters = new SensitivityAnalysisRunParameters().setParameters(new SensitivityAnalysisParameters());
        ActionPool.empty().declareIn(runParameters);
        assertTrue(runParameters.getActions().isEmpty());
        assertEquals(SensitivityOperatorStrategiesCalculationMode.NONE, runParameters.getSensitivityAnalysisParameters().getOperatorStrategiesCalculationMode());
    }
}
