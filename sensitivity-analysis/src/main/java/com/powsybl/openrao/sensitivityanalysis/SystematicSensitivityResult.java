/*
 * Copyright (c) 2019, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.sensitivityanalysis;

import com.powsybl.contingency.Contingency;
import com.powsybl.iidm.network.HvdcLine;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.TwoSides;
import com.powsybl.loadflow.LoadFlowResult;
import com.powsybl.openrao.data.crac.api.Instant;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.cnec.Cnec;
import com.powsybl.openrao.data.crac.api.cnec.FlowCnec;
import com.powsybl.openrao.data.crac.api.rangeaction.HvdcRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.openrao.sensitivityanalysis.rasensihandler.RangeActionSensiHandler;
import com.powsybl.sensitivity.SensitivityAnalysisResult;
import com.powsybl.sensitivity.SensitivityFactor;
import com.powsybl.sensitivity.SensitivityFunctionType;
import com.powsybl.sensitivity.SensitivityState;
import com.powsybl.sensitivity.SensitivityStateStatus;
import com.powsybl.sensitivity.SensitivityValue;
import com.powsybl.sensitivity.SensitivityVariableSet;

import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * @author Pengbo Wang {@literal <pengbo.wang at rte-international.com>}
 */
public class SystematicSensitivityResult {

    private static final class StateResult {
        private SensitivityComputationStatus status = SensitivityComputationStatus.SUCCESS;
        private final Map<String, Map<TwoSides, Double>> referenceFlows = new HashMap<>();
        private final Map<String, Map<TwoSides, Double>> referenceIntensities = new HashMap<>();
        private final Map<String, Map<String, Map<TwoSides, Double>>> flowSensitivities = new HashMap<>();
        private final Map<String, Map<String, Map<TwoSides, Double>>> intensitySensitivities = new HashMap<>();

        private SensitivityComputationStatus getSensitivityComputationStatus() {
            return status;
        }

        private Map<String, Map<TwoSides, Double>> getReferenceFlows() {
            return referenceFlows;
        }

        private Map<String, Map<TwoSides, Double>> getReferenceIntensities() {
            return referenceIntensities;
        }

        private Map<String, Map<String, Map<TwoSides, Double>>> getFlowSensitivities() {
            return flowSensitivities;
        }

        private Map<String, Map<String, Map<TwoSides, Double>>> getIntensitySensitivities() {
            return intensitySensitivities;
        }

        private boolean isEmpty() {
            return referenceFlows.isEmpty() && referenceIntensities.isEmpty() && flowSensitivities.isEmpty() && intensitySensitivities.isEmpty();
        }
    }

    public enum SensitivityComputationStatus {
        SUCCESS,
        PARTIAL_FAILURE,
        FAILURE
    }

    private SensitivityComputationStatus status;
    private final StateResult nStateResult = new StateResult();
    private final Map<Integer, Map<String, StateResult>> postContingencyResults = new HashMap<>();

    private final Map<Cnec<?>, StateResult> memoizedStateResultPerCnec = new ConcurrentHashMap<>();

    public SystematicSensitivityResult() {
        this.status = SensitivityComputationStatus.SUCCESS;
    }

    public SystematicSensitivityResult(SensitivityComputationStatus status) {
        this.status = status;
    }

    public SystematicSensitivityResult completeData(SensitivityAnalysisResult results, Integer instantOrder) {
        Map<SensitivityState, Integer> instantOrderByState = new HashMap<>();
        instantOrderByState.put(SensitivityState.PRE_CONTINGENCY, instantOrder);
        for (String contingencyId : results.getContingencyIds()) {
            instantOrderByState.put(SensitivityState.postContingency(contingencyId), instantOrder);
        }
        return completeData(results, instantOrderByState);
    }

    public SystematicSensitivityResult completeData(SensitivityAnalysisResult results, Map<SensitivityState, Integer> instantOrderByState) {
        // Preserve previously recorded failures even if no base-case data was available at the time.
        boolean anyContingencyFailure = this.status == SensitivityComputationStatus.PARTIAL_FAILURE
            || postContingencyResults.values().stream().flatMap(states -> states.values().stream())
            .anyMatch(state -> state.status == SensitivityComputationStatus.FAILURE);
        // status set to failure initially, and set to success if we find at least one non NaN value, or at least one contingencyStatus is SUCCESS
        this.status = SensitivityComputationStatus.FAILURE;
        if (results == null || !results.isComputationComplete()) {
            return this;
        }

        Map<SensitivityState, SensitivityStateStatus> statusByState = results.getStateStatuses().stream()
            .collect(Collectors.toMap(SensitivityStateStatus::getState,
                                      Function.identity(), (first, second) -> first));

        boolean baseCaseFailure = results.getStateStatuses().stream()
            .filter(stateStatus -> stateStatus.getState().contingencyId() == null)
            .anyMatch(stateStatus -> isFailure(statusByState, stateStatus.getState()));

        for (var e : instantOrderByState.entrySet()) {
            SensitivityState sensiState = e.getKey();
            Integer instantOrder = e.getValue();
            if (sensiState.contingencyId() == null) {
                // the provider writes no status for the pre-contingency state
                results.getValues(sensiState).forEach(sensitivityValue -> fillIndividualValue(
                        sensitivityValue,
                        nStateResult,
                        results.getFactors(),
                        baseCaseFailure
                ));
            } else {
                // the provider may write no status for an operator strategy state
                boolean failure = isFailure(statusByState, sensiState);
                if (failure) {
                    anyContingencyFailure = true;
                }
                StateResult stateResult = new StateResult();
                stateResult.status = failure ?
                        SensitivityComputationStatus.FAILURE : SensitivityComputationStatus.SUCCESS;
                if (stateResult.status.equals(SensitivityComputationStatus.SUCCESS)) {
                    this.status = SensitivityComputationStatus.SUCCESS;
                }
                results.getValues(sensiState).forEach(sensitivityValue ->
                        fillIndividualValue(sensitivityValue, stateResult, results.getFactors(), failure)
                );
                postContingencyResults.computeIfAbsent(instantOrder, k -> new HashMap<>())
                        .put(sensiState.contingencyId(), stateResult);
            }
        }
        if (baseCaseFailure) {
            nStateResult.status = SensitivityComputationStatus.FAILURE;
            this.status = SensitivityComputationStatus.FAILURE;
        } else if (!results.getPreContingencyValues().isEmpty()) {
            nStateResult.status = this.status;
        }
        if (nStateResult.status != SensitivityComputationStatus.FAILURE && anyContingencyFailure && !nStateResult.isEmpty()) {
            this.status = SensitivityComputationStatus.PARTIAL_FAILURE;
        }
        return this;
    }

    void recordFailedPostContingencyStates(Map<SensitivityState, Integer> instantOrderPerState) {
        for (Map.Entry<SensitivityState, Integer> entry : instantOrderPerState.entrySet()) {
            recordFailedContingency(entry.getKey().contingencyId(), entry.getValue());
        }
    }

    void recordFailedContingency(String contingencyId, int instantOrder) {
        StateResult failedState = new StateResult();
        failedState.status = SensitivityComputationStatus.FAILURE;
        postContingencyResults.computeIfAbsent(instantOrder, ignored -> new HashMap<>()).put(contingencyId, failedState);
        status = nStateResult.status != SensitivityComputationStatus.FAILURE && !nStateResult.isEmpty()
            ? SensitivityComputationStatus.PARTIAL_FAILURE : SensitivityComputationStatus.FAILURE;
    }

    private static boolean isFailure(Map<SensitivityState, SensitivityStateStatus> statusByState,
                                     SensitivityState sensiState) {
        SensitivityStateStatus stateStatus = statusByState.get(sensiState);
        if (stateStatus == null && sensiState.operatorStrategyId() != null) {
            stateStatus = statusByState.get(SensitivityState.postContingency(sensiState.contingencyId()));
        }
        if (stateStatus == null) {
            return true;
        }

        List<SensitivityStateStatus.ComponentStatus> components = stateStatus.getComponentsLoadFlowStatusList();
        // A contingency with only NO_CALCULATION statuses is treated as having no impact. Sensitivity provider can
        // return NO_CALCULATION with valid values when a remedial action has already opened the contingency line.
        if (stateStatus.getState().contingencyId() != null && !components.isEmpty()
            && components.stream().allMatch(component -> component.status() == LoadFlowResult.ComponentResult.Status.NO_CALCULATION)) {
            return false;
        }
        // Empty lists succeed by default. A mixed status, a divergence, or NO_CALCULATION in the base case fails.
        return components.stream().anyMatch(component -> component.status() != LoadFlowResult.ComponentResult.Status.CONVERGED);
    }

    public SystematicSensitivityResult postTreatIntensities() {
        postTreatIntensitiesOnState(nStateResult);
        postContingencyResults.values().forEach(map -> map.values().forEach(this::postTreatIntensitiesOnState));
        return this;
    }

    /**
     * Sensitivity providers return absolute values for intensities
     * In case flows are negative, we shall replace this value by its opposite
     */
    private void postTreatIntensitiesOnState(StateResult stateResult) {
        stateResult.getReferenceFlows()
            .forEach((neId, sideAndFlow) -> {
                if (stateResult.getReferenceIntensities().containsKey(neId)) {
                    sideAndFlow.forEach((side, flow) -> {
                        if (flow < 0) {
                            stateResult.getReferenceIntensities().get(neId).put(side, -stateResult.getReferenceIntensities().get(neId).get(side));
                        }
                    });
                }
                if (stateResult.getIntensitySensitivities().containsKey(neId)) {
                    sideAndFlow.forEach((side, flow) -> {
                        if (flow < 0) {
                            Map<String, Map<TwoSides, Double>> sensitivities = stateResult.getIntensitySensitivities().get(neId);
                            sensitivities.forEach((actionId, sideToSensi) -> sensitivities.get(actionId).put(side, -sideToSensi.get(side)));
                        }
                    });
                }
            });
    }

    public SystematicSensitivityResult postTreatHvdcs(Network network, Map<String, HvdcRangeAction> hvdcRangeActions) {
        postTreatHvdcsOnState(network, hvdcRangeActions, nStateResult);
        postContingencyResults.values().forEach(stringStateResultMap ->
            stringStateResultMap.values().forEach(stateResult -> postTreatHvdcsOnState(network, hvdcRangeActions, stateResult))
        );
        return this;
    }

    private void postTreatHvdcsOnState(Network network, Map<String, HvdcRangeAction> hvdcRangeActions, StateResult stateResult) {
        hvdcRangeActions.forEach((networkElementId, hvdcRangeAction) -> {
            HvdcLine hvdcLine = network.getHvdcLine(networkElementId);
            if (hvdcLine.getConvertersMode() == HvdcLine.ConvertersMode.SIDE_1_INVERTER_SIDE_2_RECTIFIER) {
                stateResult.getFlowSensitivities().forEach((cnecId, cnecFlowSensis) -> {
                    if (cnecFlowSensis.containsKey(networkElementId)) {
                        cnecFlowSensis.put(networkElementId, invertMapValues(cnecFlowSensis.get(networkElementId)));
                    }
                });
                stateResult.getIntensitySensitivities().forEach((cnecId, cnecIntensitySensis) -> {
                    if (cnecIntensitySensis.containsKey(networkElementId)) {
                        cnecIntensitySensis.put(networkElementId, invertMapValues(cnecIntensitySensis.get(networkElementId)));
                    }
                });
            }
        });
    }

    private Map<TwoSides, Double> invertMapValues(Map<TwoSides, Double> map) {
        Map<TwoSides, Double> invertedMap = new EnumMap<>(TwoSides.class);
        map.forEach((key, value) -> invertedMap.put(key, -value));
        return invertedMap;
    }

    private void fillIndividualValue(SensitivityValue value, StateResult stateResult, List<SensitivityFactor> factors, boolean failure) {
        double reference = failure ? Double.NaN : value.getFunctionReference();
        double sensitivity = failure ? Double.NaN : value.getValue();
        SensitivityFactor factor = factors.get(value.getFactorIndex());

        if (!Double.isNaN(reference) && !Double.isNaN(sensitivity)) {
            this.status = SensitivityComputationStatus.SUCCESS;
        }
        if (Double.isNaN(reference) && !failure) {
            reference = 0;
            sensitivity = 0;
        }

        TwoSides side = null;
        double activePowerCoefficient = 0;
        if (factor.getFunctionType().equals(SensitivityFunctionType.BRANCH_ACTIVE_POWER_1) || factor.getFunctionType().equals(SensitivityFunctionType.BRANCH_CURRENT_1)) {
            side = TwoSides.ONE;
            activePowerCoefficient = 1;
        } else if (factor.getFunctionType().equals(SensitivityFunctionType.BRANCH_ACTIVE_POWER_2) || factor.getFunctionType().equals(SensitivityFunctionType.BRANCH_CURRENT_2)) {
            side = TwoSides.TWO;
            activePowerCoefficient = -1; // OpenRAO always considers flows as seen from Side 1. Sensitivity providers invert side flows.
        }

        if (factor.getFunctionType().equals(SensitivityFunctionType.BRANCH_ACTIVE_POWER_1) || factor.getFunctionType().equals(SensitivityFunctionType.BRANCH_ACTIVE_POWER_2)) {
            stateResult.getReferenceFlows()
                .computeIfAbsent(factor.getFunctionId(), k -> new EnumMap<>(TwoSides.class))
                .putIfAbsent(side, reference * activePowerCoefficient);
            stateResult.getFlowSensitivities()
                .computeIfAbsent(factor.getFunctionId(), k -> new HashMap<>())
                .computeIfAbsent(factor.getVariableId(), k -> new EnumMap<>(TwoSides.class))
                .putIfAbsent(side, sensitivity * activePowerCoefficient);
        } else if (factor.getFunctionType().equals(SensitivityFunctionType.BRANCH_CURRENT_1) || factor.getFunctionType().equals(SensitivityFunctionType.BRANCH_CURRENT_2)) {
            stateResult.getReferenceIntensities()
                .computeIfAbsent(factor.getFunctionId(), k -> new EnumMap<>(TwoSides.class))
                .putIfAbsent(side, reference);
            stateResult.getIntensitySensitivities()
                .computeIfAbsent(factor.getFunctionId(), k -> new HashMap<>())
                .computeIfAbsent(factor.getVariableId(), k -> new EnumMap<>(TwoSides.class))
                .putIfAbsent(side, sensitivity);
        }
    }

    public boolean isSuccess() {
        return status != SensitivityComputationStatus.FAILURE;
    }

    public SensitivityComputationStatus getStatus() {
        return status;
    }

    public SensitivityComputationStatus getStatus(State state) {
        if (status == SensitivityComputationStatus.FAILURE) {
            return status;
        }
        Optional<Contingency> optionalContingency = state.getContingency();
        if (optionalContingency.isPresent()) {
            List<Integer> possibleInstants = postContingencyResults.keySet().stream()
                .filter(instantOrder -> instantOrder <= state.getInstant().getOrder())
                .sorted(Comparator.reverseOrder())
                .toList();
            for (Integer instantOrder : possibleInstants) {
                // Use latest sensi computed on state
                if (postContingencyResults.get(instantOrder).containsKey(optionalContingency.get().getId())) {
                    return postContingencyResults.get(instantOrder).get(optionalContingency.get().getId()).getSensitivityComputationStatus();
                }
            }
            return SensitivityComputationStatus.FAILURE;
        } else {
            return nStateResult.getSensitivityComputationStatus();
        }
    }

    public void setStatus(SensitivityComputationStatus status) {
        this.status = status;
    }

    public Set<String> getContingencies() {
        return postContingencyResults.values().stream().flatMap(contingencyResult -> contingencyResult.keySet().stream()).collect(Collectors.toSet());
    }

    public double getReferenceFlow(FlowCnec cnec, TwoSides side) {
        StateResult stateResult = getCnecStateResult(cnec);
        if (stateResult == null ||
            !stateResult.getReferenceFlows().containsKey(cnec.getNetworkElementId()) ||
            !stateResult.getReferenceFlows().get(cnec.getNetworkElementId()).containsKey(side)) {
            return 0.0;
        }
        return stateResult.getReferenceFlows().get(cnec.getNetworkElementId()).get(side);
    }

    public double getReferenceFlow(FlowCnec cnec, TwoSides side, Instant instant) {
        StateResult stateResult = getCnecStateResult(cnec, instant);
        if (stateResult == null ||
            !stateResult.getReferenceFlows().containsKey(cnec.getNetworkElementId()) ||
            !stateResult.getReferenceFlows().get(cnec.getNetworkElementId()).containsKey(side)) {
            return 0.0;
        }
        return stateResult.getReferenceFlows().get(cnec.getNetworkElementId()).get(side);
    }

    public double getReferenceIntensity(FlowCnec cnec, TwoSides side) {
        StateResult stateResult = getCnecStateResult(cnec);
        if (stateResult == null ||
            !stateResult.getReferenceIntensities().containsKey(cnec.getNetworkElementId()) ||
            !stateResult.getReferenceIntensities().get(cnec.getNetworkElementId()).containsKey(side)) {
            return 0.0;
        }
        return stateResult.getReferenceIntensities().get(cnec.getNetworkElementId()).get(side);
    }

    public double getReferenceIntensity(FlowCnec cnec, TwoSides side, Instant instant) {
        StateResult stateResult = getCnecStateResult(cnec, instant);
        if (stateResult == null ||
            !stateResult.getReferenceIntensities().containsKey(cnec.getNetworkElementId()) ||
            !stateResult.getReferenceIntensities().get(cnec.getNetworkElementId()).containsKey(side)) {
            return 0.0;
        }
        return stateResult.getReferenceIntensities().get(cnec.getNetworkElementId()).get(side);
    }

    public double getSensitivityOnFlow(RangeAction<?> rangeAction, FlowCnec cnec, TwoSides side) {
        return RangeActionSensiHandler.get(rangeAction).getSensitivityOnFlow(cnec, side, this);
    }

    public double getSensitivityOnIntensity(RangeAction<?> rangeAction, FlowCnec cnec, TwoSides side) {
        return RangeActionSensiHandler.get(rangeAction).getSensitivityOnIntensity(cnec, side, this);
    }

    public double getSensitivityOnIntensity(String variableId, FlowCnec cnec, TwoSides side) {
        StateResult stateResult = getCnecStateResult(cnec);
        if (stateResult == null ||
            !stateResult.getIntensitySensitivities().containsKey(cnec.getNetworkElementId()) ||
            !stateResult.getIntensitySensitivities().get(cnec.getNetworkElementId()).containsKey(variableId) ||
            !stateResult.getIntensitySensitivities().get(cnec.getNetworkElementId()).get(variableId).containsKey(side)) {
            return 0.0;
        }
        return stateResult.getIntensitySensitivities().get(cnec.getNetworkElementId()).get(variableId).get(side);
    }

    public double getSensitivityOnIntensity(SensitivityVariableSet glsk, FlowCnec cnec, TwoSides side) {
        return getSensitivityOnIntensity(glsk.getId(), cnec, side);
    }

    public double getSensitivityOnFlow(SensitivityVariableSet glsk, FlowCnec cnec, TwoSides side) {
        return getSensitivityOnFlow(glsk.getId(), cnec, side);
    }

    public double getSensitivityOnFlow(String variableId, FlowCnec cnec, TwoSides side) {
        StateResult stateResult = getCnecStateResult(cnec);
        if (stateResult == null ||
            !stateResult.getFlowSensitivities().containsKey(cnec.getNetworkElementId()) ||
            !stateResult.getFlowSensitivities().get(cnec.getNetworkElementId()).containsKey(variableId) ||
            !stateResult.getFlowSensitivities().get(cnec.getNetworkElementId()).get(variableId).containsKey(side)) {
            return 0.0;
        }
        return stateResult.getFlowSensitivities().get(cnec.getNetworkElementId()).get(variableId).get(side);
    }

    public double getSensitivityOnFlow(String variableId, FlowCnec cnec, TwoSides side, Instant instant) {
        StateResult stateResult = getCnecStateResult(cnec, instant);
        if (stateResult == null ||
            !stateResult.getFlowSensitivities().containsKey(cnec.getNetworkElementId()) ||
            !stateResult.getFlowSensitivities().get(cnec.getNetworkElementId()).containsKey(variableId) ||
            !stateResult.getFlowSensitivities().get(cnec.getNetworkElementId()).get(variableId).containsKey(side)) {
            return 0.0;
        }
        return stateResult.getFlowSensitivities().get(cnec.getNetworkElementId()).get(variableId).get(side);
    }

    private StateResult getCnecStateResult(Cnec<?> cnec) {
        if (memoizedStateResultPerCnec.containsKey(cnec)) {
            return memoizedStateResultPerCnec.get(cnec);
        }
        Optional<Contingency> optionalContingency = cnec.getState().getContingency();
        if (optionalContingency.isPresent()) {
            List<Integer> possibleInstants = postContingencyResults.keySet().stream()
                .filter(instantOrder -> instantOrder <= cnec.getState().getInstant().getOrder())
                .sorted(Comparator.reverseOrder())
                .toList();
            for (Integer instantOrder : possibleInstants) {
                // Use latest sensi computed on the cnec's contingency amidst the last instants before cnec state.
                String contingencyId = optionalContingency.get().getId();
                if (postContingencyResults.get(instantOrder).containsKey(contingencyId)) {
                    memoizedStateResultPerCnec.put(cnec, postContingencyResults.get(instantOrder).get(contingencyId));
                    return memoizedStateResultPerCnec.get(cnec);
                }
            }
            return null;
        } else {
            return nStateResult;
        }
    }

    private StateResult getCnecStateResult(Cnec<?> cnec, Instant instant) {
        Optional<Contingency> optionalContingency = cnec.getState().getContingency();
        if (optionalContingency.isPresent()) {
            String contingencyId = optionalContingency.get().getId();
            int maxAdmissibleInstantOrder = instant == null ? 1 : Math.max(1, instant.getOrder()); // when dealing with post-contingency CNECs, a null instant refers to the outage instant
            List<Integer> possibleInstants = postContingencyResults.keySet().stream()
                .filter(instantOrder -> instantOrder <= cnec.getState().getInstant().getOrder() && instantOrder <= maxAdmissibleInstantOrder)
                .sorted(Comparator.reverseOrder())
                .filter(instantOrder -> postContingencyResults.get(instantOrder).containsKey(contingencyId))
                .toList();
            return possibleInstants.isEmpty() ? null : postContingencyResults.get(possibleInstants.get(0)).get(contingencyId);
        } else {
            return nStateResult; // when dealing with preventive CNECs, a null instant refers to the initial instant
        }
    }
}
