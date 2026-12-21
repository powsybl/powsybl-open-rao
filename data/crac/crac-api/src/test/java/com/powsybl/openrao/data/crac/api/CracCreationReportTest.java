/*
 * Copyright (c) 2025, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package com.powsybl.openrao.data.crac.api;

import com.powsybl.contingency.Contingency;
import com.powsybl.openrao.data.crac.api.cnec.AngleCnec;
import com.powsybl.openrao.data.crac.api.cnec.FlowCnec;
import com.powsybl.openrao.data.crac.api.cnec.VoltageCnec;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.api.rangeaction.PstRangeAction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * @author Godelaine de Montmorillon {@literal <godelaine.demontmorillon at rte-france.com>}
 */
class CracCreationReportTest {

    private CracCreationReport cracCreationReport;

    @BeforeEach
    public void setUp() {
        cracCreationReport = new CracCreationReport();
    }

    @Test
    void testAddSuccessfulImportMessage() {
        Crac crac = Mockito.mock(Crac.class);
        Contingency contingency = Mockito.mock(Contingency.class);
        FlowCnec flowCnec = Mockito.mock(FlowCnec.class);
        AngleCnec angleCnec = Mockito.mock(AngleCnec.class);
        VoltageCnec voltageCnec = Mockito.mock(VoltageCnec.class);
        PstRangeAction pstRangeAction = Mockito.mock(PstRangeAction.class);
        NetworkAction networkAction = Mockito.mock(NetworkAction.class);

        Mockito.when(crac.getContingencies()).thenReturn(Set.of(contingency));
        Mockito.when(crac.getFlowCnecs()).thenReturn(Set.of(flowCnec));
        Mockito.when(crac.getAngleCnecs()).thenReturn(Set.of(angleCnec));
        Mockito.when(crac.getVoltageCnecs()).thenReturn(Set.of(voltageCnec));
        Mockito.when(crac.getRemedialActions()).thenReturn(Set.of(pstRangeAction, networkAction));
        Mockito.when(crac.getRangeActions()).thenReturn(Set.of(pstRangeAction));
        Mockito.when(crac.getNetworkActions()).thenReturn(Set.of(networkAction));

        cracCreationReport.addSuccessfulImportMessage(crac);

        assertEquals(1, cracCreationReport.getReport().size());
        assertEquals(
            "CRAC was successfully imported with 1 contingencies, 1 FlowCNECs, 1 AngleCNECs, 1 VoltageCNECs and 2 remedial actions (1 range actions and 1 network actions).",
            cracCreationReport.getReport().get(0)
        );
    }
}
