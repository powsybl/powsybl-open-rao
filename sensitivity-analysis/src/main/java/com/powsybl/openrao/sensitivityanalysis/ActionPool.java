/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.sensitivityanalysis;

import com.powsybl.action.Action;
import com.powsybl.action.PhaseTapChangerTapPositionAction;
import com.powsybl.action.PhaseTapChangerTapPositionActionBuilder;
import com.powsybl.action.SwitchAction;
import com.powsybl.action.SwitchActionBuilder;
import com.powsybl.action.TerminalsConnectionAction;
import com.powsybl.action.TerminalsConnectionActionBuilder;
import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.sensitivity.SensitivityAnalysisRunParameters;
import com.powsybl.sensitivity.SensitivityOperatorStrategiesCalculationMode;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Actions declared to <b>every</b> sensitivity analysis, whether its operator strategies use them or not: the
 * topological actions and the phase tap changer actions of all the remedial actions which may be simulated.
 * <p>
 * A sensitivity provider which keeps its internal model of the network from one analysis to the next one can only do
 * so if the elements the actions may operate are the same: with the pool, they do not depend on the remedial actions
 * simulated by each analysis.
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
public final class ActionPool {

    private static final String ID_PREFIX = "action-pool-";

    private static final ActionPool EMPTY = new ActionPool(List.of());

    // sorted by id: the same remedial actions always give the same pool
    private final List<Action> actions;

    private ActionPool(List<Action> actions) {
        this.actions = List.copyOf(actions);
    }

    public static ActionPool empty() {
        return EMPTY;
    }

    /**
     * @param network only its structure is read
     */
    public static ActionPool of(Collection<NetworkAction> networkActions, Collection<? extends RangeAction<?>> rangeActions, Network network) {
        List<Action> candidates = new ArrayList<>(AppliedRemedialActions.toPowsyblActions(networkActions, network));
        for (RangeAction<?> rangeAction : rangeActions) {
            try {
                candidates.addAll(rangeAction.toActions(rangeAction.getCurrentSetpoint(network), network));
            } catch (OpenRaoException | UnsupportedOperationException e) {
                // a range action which cannot be converted to actions is never simulated by the sensitivity provider
            }
        }
        // the actions of the pool are never used by an operator strategy: only what they operate matters, and their
        // ids must not be the ones of the actions which are used
        Map<String, Action> actionsById = new TreeMap<>();
        for (Action candidate : candidates) {
            if (OperatorStrategySupport.existsInNetwork(candidate, network)) {
                Action action = toPoolAction(candidate);
                if (action != null) {
                    actionsById.put(action.getId(), action);
                }
            }
        }
        return actionsById.isEmpty() ? EMPTY : new ActionPool(new ArrayList<>(actionsById.values()));
    }

    private static Action toPoolAction(Action action) {
        if (action instanceof SwitchAction switchAction) {
            return new SwitchActionBuilder()
                .withId(ID_PREFIX + "switch-" + switchAction.getSwitchId() + (switchAction.isOpen() ? "-open" : "-close"))
                .withSwitchId(switchAction.getSwitchId())
                .withOpen(switchAction.isOpen())
                .build();
        }
        if (action instanceof TerminalsConnectionAction terminalsAction) {
            TerminalsConnectionActionBuilder builder = new TerminalsConnectionActionBuilder()
                .withId(ID_PREFIX + "terminals-" + terminalsAction.getElementId() + terminalsAction.getSide().map(side -> "-" + side.name()).orElse("")
                    + (terminalsAction.isOpen() ? "-open" : "-close"))
                .withNetworkElementId(terminalsAction.getElementId())
                .withOpen(terminalsAction.isOpen());
            terminalsAction.getSide().ifPresent(builder::withSide);
            return builder.build();
        }
        if (action instanceof PhaseTapChangerTapPositionAction pstAction) {
            PhaseTapChangerTapPositionActionBuilder builder = new PhaseTapChangerTapPositionActionBuilder()
                .withId(ID_PREFIX + "pst-" + pstAction.getTransformerId() + pstAction.getSide().map(side -> "-" + side.name()).orElse(""))
                .withNetworkElementId(pstAction.getTransformerId())
                .withTapPosition(pstAction.getTapPosition())
                .withRelativeValue(pstAction.isRelativeValue());
            pstAction.getSide().ifPresent(builder::withSide);
            return builder.build();
        }
        // the other actions do not change the elements of the model of the network
        return null;
    }

    public boolean isEmpty() {
        return actions.isEmpty();
    }

    public List<Action> getActions() {
        return actions;
    }

    /**
     * Declares the actions of the pool to an analysis, in addition to its own actions. The parameters of the analysis
     * are modified: they must be its own.
     */
    void declareIn(SensitivityAnalysisRunParameters runParameters) {
        if (actions.isEmpty()) {
            return;
        }
        List<Action> declaredActions = new ArrayList<>(runParameters.getActions());
        Set<String> ids = new HashSet<>();
        declaredActions.forEach(action -> ids.add(action.getId()));
        actions.stream().filter(action -> ids.add(action.getId())).forEach(declaredActions::add);
        runParameters.setActions(declaredActions);
        if (runParameters.getSensitivityAnalysisParameters().getOperatorStrategiesCalculationMode() == SensitivityOperatorStrategiesCalculationMode.NONE) {
            // the actions are only read when operator strategies may be simulated: there is none, so the analysis
            // is the same
            runParameters.getSensitivityAnalysisParameters().setOperatorStrategiesCalculationMode(SensitivityOperatorStrategiesCalculationMode.CONTINGENCIES_AND_OPERATOR_STRATEGIES);
        }
    }
}
