/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package com.powsybl.openrao.raoimpl.commons;

import com.powsybl.action.Action;
import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.raoimpl.result.impl.RangeActionSetpointResultImpl;
import org.mockito.AdditionalAnswers;
import org.mockito.Mockito;

import java.util.Map;

import static org.mockito.ArgumentMatchers.any;

/**
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
public final class LogicalNetworkStateTestUtils {

    private LogicalNetworkStateTestUtils() {
    }

    /**
     * State of the network for the tests whose network or network actions are mocks, which the state cannot
     * interpret: every network action can be applied and has an impact, and none changes the topology. The rest is
     * the state of the network.
     */
    public static LogicalNetworkState stateForMockedNetworkActions(Network network) {
        LogicalNetworkState realState = LogicalNetworkState.fromNetwork(network, new RangeActionSetpointResultImpl(Map.of()));
        LogicalNetworkState state = Mockito.mock(LogicalNetworkState.class, AdditionalAnswers.delegatesTo(realState));
        Mockito.doReturn(state).when(state).withNetworkActions(any());
        Mockito.doReturn(true).when(state).canBeApplied(any());
        Mockito.doReturn(true).when(state).hasImpact(any(NetworkAction.class));
        Mockito.doReturn(true).when(state).hasImpact(any(Action.class));
        Mockito.doReturn(1).when(state).getConnectedComponentCount(any());
        Mockito.doReturn(1).when(state).getMainConnectedComponentSize();
        return state;
    }
}
