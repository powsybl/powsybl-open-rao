/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.sensitivityanalysis;

import com.powsybl.action.Action;
import com.powsybl.action.AreaInterchangeTargetAction;
import com.powsybl.action.GeneratorAction;
import com.powsybl.action.HvdcAction;
import com.powsybl.action.LoadAction;
import com.powsybl.action.PhaseTapChangerTapPositionAction;
import com.powsybl.action.RatioTapChangerTapPositionAction;
import com.powsybl.action.ShuntCompensatorPositionAction;
import com.powsybl.action.SwitchAction;
import com.powsybl.action.TerminalsConnectionAction;
import com.powsybl.iidm.network.BoundaryLine;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.ThreeWindingsTransformer;
import com.powsybl.iidm.network.TwoWindingsTransformer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The actions are simulated by the computation provider in operator strategies, instead of being applied on the
 * network: any provider which implements the operator strategies of the sensitivity analysis API fits. Only what does
 * not depend on the provider is checked here.
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
public final class SimulatedActions {

    private SimulatedActions() {
    }

    /**
     * False e.g. for a connection action on a boundary line which is not a half of a tie line: it is not a branch.
     */
    public static boolean existsInNetwork(Action action, Network network) {
        if (action instanceof TerminalsConnectionAction terminalsConnectionAction) {
            // a paired boundary line is a half of a tie line: the sensitivity provider operates the tie line
            BoundaryLine boundaryLine = network.getBoundaryLine(terminalsConnectionAction.getElementId());
            return network.getBranch(terminalsConnectionAction.getElementId()) != null || network.getThreeWindingsTransformer(terminalsConnectionAction.getElementId()) != null
                || boundaryLine != null && boundaryLine.isPaired();
        }
        if (action instanceof SwitchAction switchAction) {
            return network.getSwitch(switchAction.getSwitchId()) != null;
        }
        if (action instanceof PhaseTapChangerTapPositionAction pstAction) {
            return hasPhaseTapChanger(pstAction, network);
        }
        if (action instanceof RatioTapChangerTapPositionAction rtcAction) {
            return hasRatioTapChanger(rtcAction, network);
        }
        if (action instanceof GeneratorAction generatorAction) {
            return network.getGenerator(generatorAction.getGeneratorId()) != null;
        }
        if (action instanceof LoadAction loadAction) {
            return network.getLoad(loadAction.getLoadId()) != null;
        }
        if (action instanceof HvdcAction hvdcAction) {
            return network.getHvdcLine(hvdcAction.getHvdcId()) != null;
        }
        if (action instanceof ShuntCompensatorPositionAction shuntAction) {
            return network.getShuntCompensator(shuntAction.getShuntCompensatorId()) != null;
        }
        if (action instanceof AreaInterchangeTargetAction areaAction) {
            return network.getArea(areaAction.getAreaId()) != null;
        }
        return false;
    }

    private static boolean hasPhaseTapChanger(PhaseTapChangerTapPositionAction pstAction, Network network) {
        TwoWindingsTransformer twoWindingsTransformer = network.getTwoWindingsTransformer(pstAction.getTransformerId());
        if (twoWindingsTransformer != null) {
            return twoWindingsTransformer.hasPhaseTapChanger();
        }
        ThreeWindingsTransformer threeWindingsTransformer = network.getThreeWindingsTransformer(pstAction.getTransformerId());
        if (threeWindingsTransformer == null) {
            return false;
        }
        return pstAction.getSide()
            .map(side -> threeWindingsTransformer.getLeg(side).hasPhaseTapChanger())
            .orElseGet(() -> threeWindingsTransformer.getLegStream().anyMatch(ThreeWindingsTransformer.Leg::hasPhaseTapChanger));
    }

    private static boolean hasRatioTapChanger(RatioTapChangerTapPositionAction rtcAction, Network network) {
        TwoWindingsTransformer twoWindingsTransformer = network.getTwoWindingsTransformer(rtcAction.getTransformerId());
        if (twoWindingsTransformer != null) {
            return twoWindingsTransformer.hasRatioTapChanger();
        }
        ThreeWindingsTransformer threeWindingsTransformer = network.getThreeWindingsTransformer(rtcAction.getTransformerId());
        if (threeWindingsTransformer == null) {
            return false;
        }
        return rtcAction.getSide()
            .map(side -> threeWindingsTransformer.getLeg(side).hasRatioTapChanger())
            .orElseGet(() -> threeWindingsTransformer.getLegStream().anyMatch(ThreeWindingsTransformer.Leg::hasRatioTapChanger));
    }

    /**
     * When several actions have the same target, only the last one is kept (at the place of the last one): this is
     * what applying them one after the other gives.
     */
    public static List<Action> keepLastActionPerTarget(List<Action> actions) {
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
    static String getTarget(Action action) {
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
