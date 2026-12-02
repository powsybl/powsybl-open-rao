/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package com.powsybl.openrao.raoimpl.commons;

import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.api.rangeaction.HvdcRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.openrao.raoimpl.result.api.OptimizationResult;
import com.powsybl.openrao.raoimpl.result.api.RangeActionSetpointResult;
import com.powsybl.openrao.raoimpl.result.impl.RangeActionSetpointResultImpl;
import com.powsybl.openrao.sensitivityanalysis.HvdcLinesState;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * State of the network as the RAO knows it, without reading it in the network: the state of the initial network
 * (read once) on top of which the remedial actions applied since then are tracked.
 * <p>
 * It makes the RAO independent of whether the remedial actions are actually applied on the network object or not.
 * This object is immutable: applying remedial actions returns a new state.
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
public final class LogicalNetworkState {

    // state of the HVDC lines in the initial network (AC emulation and converters mode)
    private final HvdcLinesState initialHvdcLinesState;
    // set-points of the range actions
    private final RangeActionSetpointResult setpoints;
    // network actions applied since the initial network, in the order of their application
    private final List<NetworkAction> appliedNetworkActions;

    private LogicalNetworkState(HvdcLinesState initialHvdcLinesState, RangeActionSetpointResult setpoints, List<NetworkAction> appliedNetworkActions) {
        this.initialHvdcLinesState = initialHvdcLinesState;
        this.setpoints = setpoints;
        this.appliedNetworkActions = appliedNetworkActions;
    }

    /**
     * Reads the state in the network. This must only be used on a network whose state is known, i.e. the initial
     * network of the RAO: afterwards, the state must be deduced from this one with the {@code with...} methods.
     *
     * @param setpoints set-points of the range actions in this network
     */
    public static LogicalNetworkState fromNetwork(Network network, RangeActionSetpointResult setpoints) {
        return new LogicalNetworkState(HvdcLinesState.fromNetwork(network), setpoints, List.of());
    }

    /**
     * Builds a state from an explicit description of the network, without reading any network.
     *
     * @param hvdcLinesState state of the HVDC lines
     * @param setpoints      set-points of the range actions
     */
    public static LogicalNetworkState of(HvdcLinesState hvdcLinesState, RangeActionSetpointResult setpoints) {
        return new LogicalNetworkState(hvdcLinesState, setpoints, List.of());
    }

    /**
     * State once the network actions are applied
     */
    public LogicalNetworkState withNetworkActions(Collection<NetworkAction> networkActions) {
        if (networkActions.isEmpty()) {
            return this;
        }
        List<NetworkAction> newAppliedNetworkActions = new ArrayList<>(appliedNetworkActions);
        newAppliedNetworkActions.addAll(networkActions);
        return new LogicalNetworkState(initialHvdcLinesState, setpoints, newAppliedNetworkActions);
    }

    /**
     * State once the set-points are applied. A range action which is not in {@code newSetpoints} keeps its set-point,
     * unless it acts on the same network elements as a range action of {@code newSetpoints}.
     */
    public LogicalNetworkState withSetpoints(Map<RangeAction<?>, Double> newSetpoints) {
        if (newSetpoints.isEmpty()) {
            return this;
        }
        return new LogicalNetworkState(initialHvdcLinesState, RangeActionSetpointResultImpl.buildFromPreviousSetpoints(setpoints, newSetpoints), appliedNetworkActions);
    }

    /**
     * State once the remedial actions of an optimization result are applied on a given state: the activated network
     * actions and the optimized set-points on this state.
     */
    public LogicalNetworkState withOptimizationResult(OptimizationResult optimizationResult, State state) {
        return withNetworkActions(optimizationResult.getActivatedNetworkActions()).withSetpoints(optimizationResult.getOptimizedSetpointsOnState(state));
    }

    /**
     * Set-points of all the range actions
     */
    public RangeActionSetpointResult getSetpoints() {
        return setpoints;
    }

    /**
     * Set-points of the given range actions
     */
    public RangeActionSetpointResult getSetpoints(Set<RangeAction<?>> rangeActions) {
        return RangeActionSetpointResultImpl.buildFromPreviousSetpoints(rangeActions, setpoints, Map.of());
    }

    public double getSetpoint(RangeAction<?> rangeAction) {
        return getSetpoints(Set.of(rangeAction)).getSetpoint(rangeAction);
    }

    public List<NetworkAction> getAppliedNetworkActions() {
        return appliedNetworkActions;
    }

    /**
     * Whether the HVDC line of the range action is operated in AC emulation (in which case its set-point cannot be
     * optimized)
     */
    public boolean isInAcEmulation(HvdcRangeAction hvdcRangeAction) {
        return getHvdcLinesInAcEmulation().contains(hvdcRangeAction.getNetworkElementId());
    }

    private Set<String> getHvdcLinesInAcEmulation() {
        return initialHvdcLinesState.withNetworkActions(appliedNetworkActions).linesInAcEmulation();
    }

    /**
     * State of the HVDC lines, to be given to the sensitivity analyses.
     * <p>
     * The converters mode of a line targeted by a HVDC range action is deduced from the sign of its set-point: a
     * negative set-point (including -0.0, which is the set-point read on a line with inverted converters and a null
     * active power) means that the converters are inverted. The mode of the other lines is the initial one.
     */
    public HvdcLinesState getHvdcLinesState() {
        Set<String> linesWithInvertedConverters = new HashSet<>(initialHvdcLinesState.linesWithInvertedConverters());
        for (RangeAction<?> rangeAction : setpoints.getRangeActions()) {
            if (rangeAction instanceof HvdcRangeAction hvdcRangeAction) {
                if (Double.compare(setpoints.getSetpoint(rangeAction), 0.0) < 0) {
                    linesWithInvertedConverters.add(hvdcRangeAction.getNetworkElementId());
                } else {
                    linesWithInvertedConverters.remove(hvdcRangeAction.getNetworkElementId());
                }
            }
        }
        return new HvdcLinesState(getHvdcLinesInAcEmulation(), linesWithInvertedConverters);
    }
}
