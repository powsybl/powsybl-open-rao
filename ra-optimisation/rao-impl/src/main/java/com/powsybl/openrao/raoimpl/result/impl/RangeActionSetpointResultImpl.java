/*
 * Copyright (c) 2022, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.result.impl;

import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.rangeaction.PstRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.openrao.raoimpl.result.api.RangeActionActivationResult;
import com.powsybl.openrao.raoimpl.result.api.RangeActionSetpointResult;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static java.lang.String.format;

/**
 * @author Baptiste Seguinot {@literal <joris.mancini at rte-france.com>}
 */
public class RangeActionSetpointResultImpl implements RangeActionSetpointResult {

    private final Map<RangeAction<?>, Double> setPoints;

    public RangeActionSetpointResultImpl(Map<RangeAction<?>, Double> setPoints) {
        this.setPoints = setPoints;
    }

    @Override
    public Set<RangeAction<?>> getRangeActions() {
        return setPoints.keySet();
    }

    @Override
    public double getSetpoint(RangeAction<?> rangeAction) {
        if (!setPoints.containsKey(rangeAction)) {
            throw new OpenRaoException(format("range action %s is not present in the result", rangeAction.getName()));
        }
        return setPoints.get(rangeAction);
    }

    @Override
    public int getTap(PstRangeAction pstRangeAction) {
        return pstRangeAction.convertAngleToTap(getSetpoint(pstRangeAction));
    }

    /**
     * Reads the set-points in the network. This must only be used on the initial network (i.e. before any remedial
     * action has been applied on it): afterwards, the set-points must be deduced from the optimization results with
     * {@link #buildFromPreviousSetpoints}, so that the RAO does not depend on the state of the network.
     */
    public static RangeActionSetpointResult buildWithSetpointsFromNetwork(Network network, Set<RangeAction<?>> rangeActions) {
        return new RangeActionSetpointResultImpl(rangeActions.stream()
            .collect(Collectors.toMap(Function.identity(), rangeAction -> rangeAction.getCurrentSetpoint(network))));
    }

    /**
     * Builds the set-points of {@code rangeActions} without reading the network: a set-point is looked for in
     * {@code newSetpoints} first, then in {@code previousSetpoints}. In both sources, a range action which is not
     * present is resolved through a range action acting on the same network elements (as they share the same
     * physical set-point).
     */
    public static RangeActionSetpointResult buildFromPreviousSetpoints(Set<RangeAction<?>> rangeActions,
                                                                       RangeActionSetpointResult previousSetpoints,
                                                                       Map<RangeAction<?>, Double> newSetpoints) {
        Map<String, Double> newSetpointsPerNetworkElements = new HashMap<>();
        newSetpoints.forEach((ra, setpoint) -> newSetpointsPerNetworkElements.put(concatenateNetworkElementsIds(ra), setpoint));
        Map<String, Double> previousSetpointsPerNetworkElements = new HashMap<>();
        previousSetpoints.getRangeActions().forEach(ra -> previousSetpointsPerNetworkElements.put(concatenateNetworkElementsIds(ra), previousSetpoints.getSetpoint(ra)));
        Set<RangeAction<?>> previousRangeActions = previousSetpoints.getRangeActions();

        Map<RangeAction<?>, Double> setPoints = new HashMap<>();
        for (RangeAction<?> rangeAction : rangeActions) {
            String networkElementsIds = concatenateNetworkElementsIds(rangeAction);
            Double setpoint = newSetpoints.get(rangeAction);
            if (setpoint == null) {
                setpoint = newSetpointsPerNetworkElements.get(networkElementsIds);
            }
            if (setpoint == null && previousRangeActions.contains(rangeAction)) {
                setpoint = previousSetpoints.getSetpoint(rangeAction);
            }
            if (setpoint == null) {
                setpoint = previousSetpointsPerNetworkElements.get(networkElementsIds);
            }
            if (setpoint == null) {
                throw new OpenRaoException(format("unable to find the current set-point of range action %s", rangeAction.getName()));
            }
            setPoints.put(rangeAction, setpoint);
        }
        return new RangeActionSetpointResultImpl(setPoints);
    }

    /**
     * Same as {@link #buildFromPreviousSetpoints(Set, RangeActionSetpointResult, Map)}, on all the range actions of
     * {@code previousSetpoints}
     */
    public static RangeActionSetpointResult buildFromPreviousSetpoints(RangeActionSetpointResult previousSetpoints,
                                                                       Map<RangeAction<?>, Double> newSetpoints) {
        return buildFromPreviousSetpoints(previousSetpoints.getRangeActions(), previousSetpoints, newSetpoints);
    }

    private static String concatenateNetworkElementsIds(RangeAction<?> rangeAction) {
        return rangeAction.getNetworkElementsIds().stream().sorted().collect(Collectors.joining("+"));
    }

    public static RangeActionSetpointResult buildFromActivationOfRangeActionAtState(RangeActionActivationResult raar, State state) {
        Map<RangeAction<?>, Double> setPoints = new HashMap<>();
        raar.getRangeActions().forEach(ra -> setPoints.put(ra, raar.getOptimizedSetpoint(ra, state)));
        return new RangeActionSetpointResultImpl(setPoints);
    }
}
