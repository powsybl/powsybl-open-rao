/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.sensitivityanalysis;

import com.powsybl.action.Action;
import com.powsybl.action.GeneratorAction;
import com.powsybl.action.LoadAction;
import com.powsybl.action.PhaseTapChangerTapPositionAction;
import com.powsybl.action.SwitchAction;
import com.powsybl.action.TerminalsConnectionAction;
import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Remedial actions of the situation on which a sensitivity analysis is run which are NOT applied on the network: the
 * sensitivity provider simulates them, on the base case and after each contingency.
 *
 * @param actions        powsybl actions, in the order of their application
 * @param networkActions network actions, in the order of their application, applied after the powsybl actions
 * @param setpoints      set-points of the range actions, applied after the network actions
 * @param hvdcAcEmulationSetpoints signed active power set-point at which a HVDC line is operated once its AC emulation
 *                                 is deactivated, when it is not the one held by the network (see {@link HvdcLinesState})
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
public record SimulatedRemedialActions(List<Action> actions, List<NetworkAction> networkActions, Map<RangeAction<?>, Double> setpoints, Map<String, Double> hvdcAcEmulationSetpoints) {

    private static final SimulatedRemedialActions NONE = new SimulatedRemedialActions(List.of(), Map.of());

    public SimulatedRemedialActions {
        actions = List.copyOf(actions);
        networkActions = List.copyOf(networkActions);
        setpoints = Map.copyOf(setpoints);
        hvdcAcEmulationSetpoints = Map.copyOf(hvdcAcEmulationSetpoints);
    }

    public SimulatedRemedialActions(List<NetworkAction> networkActions, Map<RangeAction<?>, Double> setpoints, Map<String, Double> hvdcAcEmulationSetpoints) {
        this(List.of(), networkActions, setpoints, hvdcAcEmulationSetpoints);
    }

    public SimulatedRemedialActions(List<NetworkAction> networkActions, Map<RangeAction<?>, Double> setpoints) {
        this(networkActions, setpoints, Map.of());
    }

    public static SimulatedRemedialActions none() {
        return NONE;
    }

    public static SimulatedRemedialActions ofNetworkActions(Collection<NetworkAction> networkActions) {
        return networkActions.isEmpty() ? NONE : new SimulatedRemedialActions(List.copyOf(networkActions), Map.of());
    }

    /**
     * Remedial actions already described as powsybl actions, as sensitivity providers know them
     */
    public static SimulatedRemedialActions ofActions(List<Action> actions) {
        return actions.isEmpty() ? NONE : new SimulatedRemedialActions(actions, List.of(), Map.of(), Map.of());
    }

    public boolean isEmpty() {
        return actions.isEmpty() && networkActions.isEmpty() && setpoints.isEmpty();
    }

    /**
     * The remedial actions as powsybl actions, as sensitivity providers know them: at most one action per target, the
     * last one applied.
     *
     * @param network only its structure is read
     */
    public List<Action> toPowsyblActions(Network network) {
        List<Action> allActions = new ArrayList<>(actions);
        allActions.addAll(AppliedRemedialActions.toPowsyblActions(networkActions, network, hvdcAcEmulationSetpoints));
        // sorted for the analysis to be deterministic
        setpoints.entrySet().stream()
            .sorted(Map.Entry.comparingByKey((ra1, ra2) -> ra1.getId().compareTo(ra2.getId())))
            .forEach(e -> allActions.addAll(e.getKey().toActions(e.getValue(), network)));
        return keepLastActionPerTarget(allActions);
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
