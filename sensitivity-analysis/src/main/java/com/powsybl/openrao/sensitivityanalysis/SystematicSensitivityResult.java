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
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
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

    private static SensitivityAnalysisResult.Status getStateStatusOrFallback(Map<SensitivityState, SensitivityAnalysisResult.Status> statusByState,
                                                                            SensitivityState sensiState) {
        SensitivityAnalysisResult.Status status = statusByState.get(sensiState);
        if (status == null && sensiState.operatorStrategyId() != null) {
            status = statusByState.get(SensitivityState.postContingency(sensiState.contingencyId()));
        }
        return status == null ? SensitivityAnalysisResult.Status.FAILURE : status;
    }

    public SystematicSensitivityResult completeData(SensitivityAnalysisResult results, Map<SensitivityState, Integer> instantOrderByState) {
        return completeData(results, instantOrderByState, UnaryOperator.identity(), factor -> true);
    }

    /**
     * Completes the data with a part of the results of an analysis which has been run for several situations at once.
     *
     * @param toResultState the state of the results which holds the values of a state of {@code instantOrderByState}
     * @param isFactorKept  the factors of the results which are the ones of the situation
     */
    SystematicSensitivityResult completeData(SensitivityAnalysisResult results, Map<SensitivityState, Integer> instantOrderByState,
                                             UnaryOperator<SensitivityState> toResultState, Predicate<SensitivityFactor> isFactorKept) {
        // if a failing perimeter was already run, then the status would be set to PARTIAL_FAILURE
        // This boolean will be reused to set the global status to PARITAL_FAILURE if required
        boolean anyContingencyFailure = this.status == SensitivityComputationStatus.PARTIAL_FAILURE;
        // status set to failure initially, and set to success if we find at least one non NaN value, or at least one contingencyStatus is SUCCESS
        this.status = SensitivityComputationStatus.FAILURE;
        if (results == null) {
            return this;
        }

        Map<SensitivityState, SensitivityAnalysisResult.Status> statusByState = results.getStateStatuses().stream()
                .collect(Collectors.toMap(SensitivityAnalysisResult.SensitivityStateStatus::getState,
                        SensitivityAnalysisResult.SensitivityStateStatus::getStatus, (first, second) -> first));

        for (var e : instantOrderByState.entrySet()) {
            SensitivityState sensiState = e.getKey();
            SensitivityState resultState = toResultState.apply(sensiState);
            Integer instantOrder = e.getValue();
            List<SensitivityValue> values = results.getValues(resultState).stream()
                .filter(sensitivityValue -> isFactorKept.test(results.getFactors().get(sensitivityValue.getFactorIndex())))
                .toList();
            if (sensiState.contingencyId() == null) {
                // the provider writes no status for the pre-contingency state
                values.forEach(sensitivityValue -> fillIndividualValue(
                        sensitivityValue,
                        nStateResult,
                        results.getFactors(),
                        SensitivityAnalysisResult.Status.SUCCESS
                ));
            } else {
                // the provider may write no status for an operator strategy state
                SensitivityAnalysisResult.Status stateStatus = getStateStatusOrFallback(statusByState, resultState);
                if (stateStatus == SensitivityAnalysisResult.Status.FAILURE) {
                    anyContingencyFailure = true;
                }
                StateResult stateResult = new StateResult();
                stateResult.status = stateStatus == SensitivityAnalysisResult.Status.FAILURE ?
                        SensitivityComputationStatus.FAILURE : SensitivityComputationStatus.SUCCESS;
                if (stateResult.status.equals(SensitivityComputationStatus.SUCCESS)) {
                    this.status = SensitivityComputationStatus.SUCCESS;
                }
                values.forEach(sensitivityValue ->
                        fillIndividualValue(sensitivityValue, stateResult, results.getFactors(), stateStatus)
                );
                postContingencyResults.computeIfAbsent(instantOrder, k -> new HashMap<>())
                        .put(sensiState.contingencyId(), stateResult);
            }
        }
        if (!results.getPreContingencyValues().isEmpty()) {
            nStateResult.status = this.status;
        }
        if (nStateResult.status != SensitivityComputationStatus.FAILURE && anyContingencyFailure && !nStateResult.isEmpty()) {
            this.status = SensitivityComputationStatus.PARTIAL_FAILURE;
        }
        return this;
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

    /**
     * The sensitivity provider orientates the sensitivities to the HVDC set-points with the converters mode of the
     * lines in the network: OpenRAO always considers them from side 1 to side 2.
     */
    public SystematicSensitivityResult postTreatHvdcs(Network network, Map<String, HvdcRangeAction> hvdcRangeActions) {
        Set<String> linesWithInvertedConverters = hvdcRangeActions.keySet().stream()
            .filter(hvdcLineId -> {
                HvdcLine hvdcLine = network.getHvdcLine(hvdcLineId);
                return hvdcLine != null && hvdcLine.getConvertersMode() == HvdcLine.ConvertersMode.SIDE_1_INVERTER_SIDE_2_RECTIFIER;
            })
            .collect(Collectors.toSet());
        if (!linesWithInvertedConverters.isEmpty()) {
            postTreatHvdcsOnState(linesWithInvertedConverters, nStateResult);
            postContingencyResults.values().forEach(stringStateResultMap ->
                stringStateResultMap.values().forEach(stateResult -> postTreatHvdcsOnState(linesWithInvertedConverters, stateResult))
            );
        }
        return this;
    }

    private void postTreatHvdcsOnState(Set<String> linesWithInvertedConverters, StateResult stateResult) {
        linesWithInvertedConverters.forEach(networkElementId -> {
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
        });
    }

    private Map<TwoSides, Double> invertMapValues(Map<TwoSides, Double> map) {
        Map<TwoSides, Double> invertedMap = new EnumMap<>(TwoSides.class);
        map.forEach((key, value) -> invertedMap.put(key, -value));
        return invertedMap;
    }

    private void fillIndividualValue(SensitivityValue value, StateResult stateResult, List<SensitivityFactor> factors, SensitivityAnalysisResult.Status status) {
        double reference = status.equals(SensitivityAnalysisResult.Status.FAILURE) ? Double.NaN : value.getFunctionReference();
        double sensitivity = status.equals(SensitivityAnalysisResult.Status.FAILURE) ? Double.NaN : value.getValue();
        SensitivityFactor factor = factors.get(value.getFactorIndex());

        if (!Double.isNaN(reference) && !Double.isNaN(sensitivity)) {
            this.status = SensitivityComputationStatus.SUCCESS;
        }
        if (Double.isNaN(reference) && status != SensitivityAnalysisResult.Status.FAILURE) {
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
