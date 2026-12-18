/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.monitoring;

import com.powsybl.action.Action;
import com.powsybl.action.GeneratorAction;
import com.powsybl.action.LoadAction;
import com.powsybl.action.PhaseTapChangerTapPositionAction;
import com.powsybl.action.SwitchAction;
import com.powsybl.action.TerminalsConnectionAction;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Actions simulated by a computation provider in operator strategies, instead of being applied on the network, when
 * they are not all given by a virtual network (the rebalancing actions of the monitoring are added to them).
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
final class SimulatedActions {

    private SimulatedActions() {
    }

    /**
     * When several actions have the same target, only the last one is kept (at the place of the last one): this is
     * what applying them one after the other gives.
     */
    static List<Action> keepLastActionPerTarget(List<Action> actions) {
        Map<String, Action> actionsByTarget = new LinkedHashMap<>();
        for (Action action : actions) {
            String target = getTarget(action);
            actionsByTarget.remove(target);
            actionsByTarget.put(target, action);
        }
        return new ArrayList<>(actionsByTarget.values());
    }

    /**
     * What an action sets: two actions with the same target override each other.
     */
    private static String getTarget(Action action) {
        if (action instanceof PhaseTapChangerTapPositionAction pstAction) {
            return "PST:" + pstAction.getTransformerId() + ":" + pstAction.getSide().map(Enum::name).orElse("");
        }
        if (action instanceof GeneratorAction generatorAction) {
            return "GENERATOR:" + generatorAction.getGeneratorId();
        }
        if (action instanceof LoadAction loadAction) {
            return "LOAD:" + loadAction.getLoadId();
        }
        if (action instanceof SwitchAction switchAction) {
            return "SWITCH:" + switchAction.getSwitchId();
        }
        if (action instanceof TerminalsConnectionAction terminalsConnectionAction) {
            return "TERMINALS:" + terminalsConnectionAction.getElementId() + ":" + terminalsConnectionAction.getSide().map(Enum::name).orElse("");
        }
        return "ACTION:" + action.getId();
    }
}
