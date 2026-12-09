/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.commons;

import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.TwoSides;
import com.powsybl.openrao.commons.Unit;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.cnec.FlowCnec;
import com.powsybl.openrao.data.crac.api.networkaction.ActionType;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.impl.utils.CommonCracCreation;
import com.powsybl.openrao.data.crac.impl.utils.NetworkImportsUtil;
import com.powsybl.openrao.sensitivityanalysis.HvdcLinesState;
import com.powsybl.openrao.sensitivityanalysis.NetworkConnectivity;
import com.powsybl.openrao.sensitivityanalysis.SimulatedRemedialActions;
import com.powsybl.openrao.sensitivityanalysis.SystematicSensitivityInterface;
import com.powsybl.openrao.sensitivityanalysis.SystematicSensitivityResult;
import com.powsybl.sensitivity.SensitivityAnalysisParameters;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * One sensitivity analysis for several situations gives, for each situation, the result of an analysis of this situation
 * alone.
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
class SensitivityOnSituationsTest {

    private static final double TOLERANCE = 1e-6;

    private static SystematicSensitivityInterface createInterface(Crac crac) {
        SensitivityAnalysisParameters parameters = new SensitivityAnalysisParameters();
        parameters.getLoadFlowParameters().setDc(true);
        return SystematicSensitivityInterface.builder()
            .withSensitivityProviderName("OpenLoadFlow")
            .withParameters(parameters)
            .withRangeActionSensitivities(crac.getRangeActions(), crac.getFlowCnecs(), Set.of(Unit.MEGAWATT))
            .withOutageInstant(crac.getOutageInstant())
            .build();
    }

    @Test
    void testSituationsRunTogetherGiveTheSameResultsAsRunOneByOne() {
        Network network = NetworkImportsUtil.import12NodesNetwork();
        Crac crac = CommonCracCreation.createWithPreventivePstRange(Set.of(TwoSides.ONE, TwoSides.TWO));
        List<NetworkAction> networkActions = new ArrayList<>();
        for (String lineId : List.of("BBE1AA1  BBE2AA1  1", "FFR1AA1  FFR2AA1  1", "DDE1AA1  DDE2AA1  1")) {
            networkActions.add(crac.newNetworkAction()
                .withId("open " + lineId)
                .newTerminalsConnectionAction().withActionType(ActionType.OPEN).withNetworkElement(lineId).add()
                .add());
        }
        List<SystematicSensitivityInterface.Situation> situations = new ArrayList<>();
        // one action each, then two actions together
        networkActions.forEach(networkAction -> situations.add(new SystematicSensitivityInterface.Situation(HvdcLinesState.fromNetwork(network),
            NetworkConnectivity.ofNetwork(network), SimulatedRemedialActions.ofNetworkActions(List.of(networkAction)))));
        situations.add(new SystematicSensitivityInterface.Situation(HvdcLinesState.fromNetwork(network),
            NetworkConnectivity.ofNetwork(network), SimulatedRemedialActions.ofNetworkActions(List.of(networkActions.get(0), networkActions.get(2)))));

        Optional<List<SystematicSensitivityResult>> results = createInterface(crac).runOnSituations(network, situations);
        assertTrue(results.isPresent());
        assertEquals(situations.size(), results.get().size());

        boolean situationsDiffer = false;
        int comparedFlows = 0;
        for (int i = 0; i < situations.size(); i++) {
            SystematicSensitivityInterface.Situation situation = situations.get(i);
            SystematicSensitivityResult expectedResult = createInterface(crac)
                .run(network, situation.hvdcLinesState(), situation.networkConnectivity(), situation.simulatedRemedialActions());
            SystematicSensitivityResult result = results.get().get(i);
            assertEquals(expectedResult.getStatus(), result.getStatus());
            assertTrue(result.isSuccess());
            for (FlowCnec flowCnec : crac.getFlowCnecs()) {
                for (TwoSides side : flowCnec.getMonitoredSides()) {
                    String message = "situation " + i + ", " + flowCnec.getId() + ", " + side;
                    assertEquals(expectedResult.getReferenceFlow(flowCnec, side), result.getReferenceFlow(flowCnec, side), TOLERANCE, message);
                    assertEquals(expectedResult.getSensitivityOnFlow(crac.getRangeAction("pst"), flowCnec, side),
                        result.getSensitivityOnFlow(crac.getRangeAction("pst"), flowCnec, side), TOLERANCE, message);
                    comparedFlows++;
                    situationsDiffer |= Math.abs(result.getReferenceFlow(flowCnec, side) - results.get().get(0).getReferenceFlow(flowCnec, side)) > 1;
                }
            }
        }
        assertTrue(comparedFlows > 20);
        // the situations do not have the same flows: each one has got its own results
        assertTrue(situationsDiffer);
    }

    @Test
    void testOneSituationIsNotRunWithOthers() {
        Network network = NetworkImportsUtil.import12NodesNetwork();
        Crac crac = CommonCracCreation.createWithPreventivePstRange(Set.of(TwoSides.ONE, TwoSides.TWO));
        NetworkAction networkAction = crac.newNetworkAction()
            .withId("open")
            .newTerminalsConnectionAction().withActionType(ActionType.OPEN).withNetworkElement("BBE1AA1  BBE2AA1  1").add()
            .add();
        List<SystematicSensitivityInterface.Situation> situations = List.of(new SystematicSensitivityInterface.Situation(HvdcLinesState.fromNetwork(network),
            NetworkConnectivity.ofNetwork(network), SimulatedRemedialActions.ofNetworkActions(List.of(networkAction))));
        assertTrue(createInterface(crac).runOnSituations(network, situations).isEmpty());
    }
}
