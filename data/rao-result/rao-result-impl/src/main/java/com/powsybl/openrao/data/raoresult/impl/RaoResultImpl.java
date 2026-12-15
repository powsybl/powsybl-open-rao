/*
 * Copyright (c) 2021, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.raoresult.impl;

import com.powsybl.commons.extensions.AbstractExtendable;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.commons.PhysicalParameter;
import com.powsybl.openrao.commons.TemporalData;
import com.powsybl.openrao.commons.TemporalDataImpl;
import com.powsybl.openrao.commons.logs.OpenRaoLoggerProvider;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.Instant;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.api.rangeaction.PstRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.StandardRangeAction;
import com.powsybl.openrao.data.raoresult.api.ComputationStatus;
import com.powsybl.openrao.data.raoresult.api.RaoResult;
import com.powsybl.openrao.data.raoresult.api.extension.Metadata;

import java.time.OffsetDateTime;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * @author Baptiste Seguinot {@literal <baptiste.seguinot at rte-france.com>}
 */
public final class RaoResultImpl extends AbstractExtendable<RaoResult> implements RaoResult {

    private static final NetworkActionResult DEFAULT_NETWORKACTION_RESULT = new NetworkActionResult();
    private static final RangeActionResult DEFAULT_RANGEACTION_RESULT = new RangeActionResult();
    private static final OffsetDateTime DEFAULT_TIMESTAMP = OffsetDateTime.MIN;

    private final TemporalData<Crac> cracs;

    private final Map<NetworkAction, NetworkActionResult> networkActionResults;
    private final Map<RangeAction<?>, RangeActionResult> rangeActionResults;
    private final EnumMap<PhysicalParameter, Boolean> securityStatuses;

    private RaoResultImpl(TemporalData<Crac> cracs,
                          Map<NetworkAction, NetworkActionResult> networkActionResults,
                          Map<RangeAction<?>, RangeActionResult> rangeActionResults,
                          EnumMap<PhysicalParameter, Boolean> securityStatuses) {
        this.cracs = cracs;
        this.networkActionResults = new HashMap<>();
        this.networkActionResults.putAll(networkActionResults);
        this.rangeActionResults = new HashMap<>();
        this.rangeActionResults.putAll(rangeActionResults);
        this.securityStatuses = new EnumMap<>(PhysicalParameter.class);
        this.securityStatuses.putAll(securityStatuses);
    }

    @Override
    public boolean wasActivatedBeforeState(State state, NetworkAction networkAction) {
        if (state.isPreventive() || state.getContingency().isEmpty()) {
            return false;
        }

        // if it is activated in the preventive state, return true
        if (networkActionResults.getOrDefault(networkAction, DEFAULT_NETWORKACTION_RESULT)
                .getStatesWithActivation().stream()
                .anyMatch(State::isPreventive)) {
            return true;
        }

        return networkActionResults.getOrDefault(networkAction, DEFAULT_NETWORKACTION_RESULT)
                .getStatesWithActivation().stream()
                .filter(st -> st.getContingency().isPresent())
                .filter(st -> st.getInstant().getOrder() < state.getInstant().getOrder())
                .anyMatch(st -> st.getContingency().get().getId().equals(state.getContingency().get().getId()));
    }

    @Override
    public boolean isActivatedDuringState(State state, NetworkAction networkAction) {
        return networkActionResults.getOrDefault(networkAction, DEFAULT_NETWORKACTION_RESULT).getStatesWithActivation().contains(state);
    }

    @Override
    public Set<NetworkAction> getActivatedNetworkActionsDuringState(State state) {
        return networkActionResults.entrySet().stream()
                .filter(e -> e.getValue().getStatesWithActivation().contains(state))
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
    }

    @Override
    public boolean isActivatedDuringState(State state, RangeAction<?> rangeAction) {
        return rangeActionResults.getOrDefault(rangeAction, DEFAULT_RANGEACTION_RESULT).isActivatedDuringState(state);
    }

    @Override
    public int getPreOptimizationTapOnState(State state, PstRangeAction pstRangeAction) {
        return pstRangeAction.convertAngleToTap(getPreOptimizationSetPointOnState(state, pstRangeAction));
    }

    @Override
    public int getOptimizedTapOnState(State state, PstRangeAction pstRangeAction) {
        return pstRangeAction.convertAngleToTap(getOptimizedSetPointOnState(state, pstRangeAction));
    }

    @Override
    public double getPreOptimizationSetPointOnState(State state, RangeAction<?> rangeAction) {
        if (state.isPreventive()) {
            if (rangeAction instanceof PstRangeAction pstRangeAction) {
                return pstRangeAction.convertTapToAngle(pstRangeAction.getInitialTap());
            } else if (rangeAction instanceof StandardRangeAction<?> standardRangeAction) {
                return standardRangeAction.getInitialSetpoint();
            } else {
                // should not happen
                throw new OpenRaoException("Unsupported range action type: " + rangeAction.getClass().getName());
            }
        } else {
            return getOptimizedSetPointOnState(stateBefore(state), rangeAction);
        }
    }

    @Override
    public double getOptimizedSetPointOnState(State state, RangeAction<?> rangeAction) {
        State stateBefore = state;
        // Search for any RA with same network element that has been activated before given state
        while (Objects.nonNull(stateBefore)) {
            final State finalStateBefore = stateBefore;
            Optional<Map.Entry<RangeAction<?>, RangeActionResult>> activatedRangeAction =
                    rangeActionResults.entrySet().stream().filter(entry ->
                    entry.getKey().getNetworkElementsIds().equals(rangeAction.getNetworkElementsIds())
                            && entry.getValue().isActivatedDuringState(finalStateBefore)).findAny();
            if (activatedRangeAction.isPresent()) {
                return activatedRangeAction.get().getValue().getOptimizedSetpointOnState(stateBefore);
            }
            stateBefore = stateBefore(stateBefore);
        }
        // If no activated RA was found, return initial setpoint
        return getPreOptimizationSetPointOnState(getCrac(state).getPreventiveState(), rangeAction);
    }

    @Override
    public Set<RangeAction<?>> getActivatedRangeActionsDuringState(State state) {
        if (state == null) {
            // a state which does not exist in the CRAC (the exporters ask for it): no range action, as for the network actions
            return Set.of();
        }
        Crac crac = getCrac(state);
        return rangeActionResults.entrySet().stream()
                .filter(e -> e.getValue().isActivatedDuringState(state))
                .map(e -> getRangeActionOfCrac(crac, e.getKey()))
                .collect(Collectors.toSet());
    }

    /**
     * The results of all the timestamps are indexed by range action, and the range actions of two timestamps which
     * have the same id, the same ranges... are equal: the key of the index is the range action of ONE of the
     * timestamps. The one of the CRAC of the requested state must be returned instead, because the data it holds may
     * depend on the timestamp (the initial set-point in particular).
     */
    private static RangeAction<?> getRangeActionOfCrac(Crac crac, RangeAction<?> rangeAction) {
        RangeAction<?> rangeActionOfCrac = crac.getRangeAction(rangeAction.getId());
        return rangeActionOfCrac != null ? rangeActionOfCrac : rangeAction;
    }

    @Override
    public Map<PstRangeAction, Integer> getOptimizedTapsOnState(State state) {
        return getCrac(state).getPstRangeActions().stream().collect(Collectors.toMap(Function.identity(), pst -> getOptimizedTapOnState(state, pst)));
    }

    @Override
    public Map<RangeAction<?>, Double> getOptimizedSetPointsOnState(State state) {
        return getCrac(state).getRangeActions().stream().collect(Collectors.toMap(Function.identity(), ra -> getOptimizedSetPointOnState(state, ra)));
    }

    @Override
    public boolean isSecure(PhysicalParameter... physicalParameters) {
        List<PhysicalParameter> parametersToAssess = List.of(physicalParameters);
        if (parametersToAssess.isEmpty()) {
            throw new OpenRaoException("At least one physical parameter must be provided");
        }

        Metadata metadata = getExtension(Metadata.class);
        if (metadata != null && metadata.getComputationStatus() == ComputationStatus.FAILURE) {
            OpenRaoLoggerProvider.BUSINESS_WARNS.warn("Impossible to assess security status because RAO failed");
            return false;
        }

        boolean isSecure = true;
        for (PhysicalParameter physicalParameter : parametersToAssess) {
            if (!securityStatuses.containsKey(physicalParameter)) {
                OpenRaoLoggerProvider.TECHNICAL_LOGS.info("Security status for {} was not assessed during RAO and will default to true", physicalParameter);
            } else {
                isSecure &= securityStatuses.get(physicalParameter);
            }
        }

        return isSecure;
    }

    private State stateBefore(State state) {
        if (state.getContingency().isPresent()) {
            return stateBefore(state.getContingency().orElseThrow().getId(), state.getInstant(), state.getTimestamp().orElse(DEFAULT_TIMESTAMP));
        } else {
            return null;
        }
    }

    private State stateBefore(String contingencyId, Instant instant, OffsetDateTime timestamp) {
        Crac crac = getCrac(timestamp);
        if (instant.isOutage()) {
            return crac.getPreventiveState();
        }
        State stateBefore = lookupState(contingencyId, crac.getInstantBefore(instant), timestamp);
        if (Objects.nonNull(stateBefore)) {
            return stateBefore;
        } else {
            return stateBefore(contingencyId, crac.getInstantBefore(instant), timestamp);
        }
    }

    private State lookupState(String contingencyId, Instant instant, OffsetDateTime timestamp) {
        return getCrac(timestamp).getStates(instant).stream()
                .filter(state -> state.getContingency().isPresent() && state.getContingency().get().getId().equals(contingencyId))
                .findAny()
                .orElse(null);
    }

    private Crac getCrac(OffsetDateTime timestamp) {
        return cracs.getData(timestamp).orElseThrow();
    }

    private Crac getCrac(State state) {
        return getCrac(state.getTimestamp().orElse(DEFAULT_TIMESTAMP));
    }

    public static RaoResultImplBuilder builder(TemporalData<Crac> cracs) {
        return new RaoResultImplBuilder(cracs);
    }

    public static RaoResultImplBuilder builder(Crac crac) {
        return new RaoResultImplBuilder(crac);
    }

    public static final class RaoResultImplBuilder {
        private final TemporalData<Crac> cracs;
        private final Map<NetworkAction, NetworkActionResult> networkActionResults = new HashMap<>();
        private final Map<RangeAction<?>, RangeActionResult> rangeActionResults = new HashMap<>();
        private final EnumMap<PhysicalParameter, Boolean> securityStatuses = new EnumMap<>(PhysicalParameter.class);

        private RaoResultImplBuilder(TemporalData<Crac> cracs) {
            this.cracs = cracs;
        }

        private RaoResultImplBuilder(Crac crac) {
            this.cracs = new TemporalDataImpl<>();
            this.cracs.put(crac.getTimestamp().orElse(DEFAULT_TIMESTAMP), crac);
        }

        public RaoResultImplBuilder withSecurityStatus(PhysicalParameter physicalParameter, boolean securityStatus) {
            securityStatuses.put(physicalParameter, securityStatus);
            return this;
        }

        public RaoResultImplBuilder addNetworkActionActivation(NetworkAction networkAction, State state) {
            networkActionResults.computeIfAbsent(networkAction, k -> new NetworkActionResult())
                    .addActivationForState(state);
            return this;
        }

        public RaoResultImplBuilder addRangeActionActivation(RangeAction<?> rangeAction, State state, double setPoint) {
            rangeActionResults.computeIfAbsent(rangeAction, k -> new RangeActionResult())
                .addActivationForState(state, setPoint);
            return this;
        }

        public RaoResultImplBuilder addPstRangeActionActivation(PstRangeAction pstRangeAction, State state, int tap) {
            rangeActionResults.computeIfAbsent(pstRangeAction, k -> new RangeActionResult())
                .addActivationForState(state, pstRangeAction.convertTapToAngle(tap));
            return this;
        }

        public RaoResultImpl build() {
            return new RaoResultImpl(cracs, networkActionResults, rangeActionResults, securityStatuses);
        }
    }
}
