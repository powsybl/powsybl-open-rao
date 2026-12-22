/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.commons;

import com.powsybl.iidm.network.*;
import com.powsybl.openrao.data.crac.api.ConnectedArea;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.rangeaction.CounterTradeRangeAction;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * @author Enrico Bettiol {@literal <enrico.bettiol at artelys.com>}
 */
public final class CounterTradeTestNetworks {
    private CounterTradeTestNetworks() { }

    /** BE-FR with two lines, ES-FR with one. Terminal 1 of each line is on the first country of its id. */
    static Network threeCountries() {
        Network network = Network.create("counterTrade", "test");
        addCountry(network, "BE", Country.BE);
        addCountry(network, "FR", Country.FR);
        addCountry(network, "ES", Country.ES);
        addLine(network, "L_BE_FR_1", "BE", "FR");
        addLine(network, "L_BE_FR_2", "BE", "FR");
        addLine(network, "L_ES_FR_1", "ES", "FR");
        return network;
    }

    /** Sets the flow of a line: positive = power from terminal 1 to terminal 2. */
    static void setFlow(Network network, String lineId, double pFirstSide) {
        Line line = network.getLine(lineId);
        line.getTerminal1().setP(pFirstSide);
        line.getTerminal2().setP(-pFirstSide);
    }

    static CounterTradeRangeAction ctAction(String id, String areaId, String... connectedAreaIds) {
        CounterTradeRangeAction action = Mockito.mock(CounterTradeRangeAction.class);
        List<ConnectedArea> connectedAreas = new ArrayList<>();
        for (String connectedId : connectedAreaIds) {
            ConnectedArea connected = Mockito.mock(ConnectedArea.class);
            Mockito.when(connected.getAreaId()).thenReturn(connectedId);
            connectedAreas.add(connected);
        }
        Mockito.when(action.getId()).thenReturn(id);
        Mockito.when(action.getAreaId()).thenReturn(areaId);
        Mockito.when(action.getConnectedAreas()).thenReturn(connectedAreas);
        return action;
    }

    static Crac crac(CounterTradeRangeAction... actions) {
        Crac crac = Mockito.mock(Crac.class);
        Mockito.when(crac.getCounterTradeRangeActions()).thenReturn(Set.of(actions));
        return crac;
    }

    private static void addCountry(Network network, String id, Country country) {
        Substation substation = network.newSubstation().setId("S_" + id).setCountry(country).add();
        VoltageLevel voltageLevel = substation.newVoltageLevel().setId("VL_" + id).setNominalV(400.)
                .setTopologyKind(TopologyKind.BUS_BREAKER).add();
        voltageLevel.getBusBreakerView().newBus().setId("B_" + id).add();
    }

    private static void addLine(Network network, String id, String from, String to) {
        network.newLine().setId(id)
                .setVoltageLevel1("VL_" + from).setBus1("B_" + from).setConnectableBus1("B_" + from)
                .setVoltageLevel2("VL_" + to).setBus2("B_" + to).setConnectableBus2("B_" + to)
                .setR(0.).setX(10.).setG1(0.).setB1(0.).setG2(0.).setB2(0.).add();
    }
}
