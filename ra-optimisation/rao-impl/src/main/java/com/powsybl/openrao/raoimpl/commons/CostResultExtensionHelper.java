/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.commons;

import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.Instant;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.raoresult.api.extension.CostResult;
import com.powsybl.openrao.raoimpl.commons.objectivefunctionevaluator.MinMarginViolationEvaluator;
import com.powsybl.openrao.raoimpl.commons.objectivefunctionevaluator.SensitivityFailureOvercostEvaluator;
import com.powsybl.openrao.raoimpl.result.api.ObjectiveFunctionResult;
import com.powsybl.openrao.raoimpl.result.impl.PostPerimeterResult;

import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BinaryOperator;

/**
 * Utility class used to convert {@link ObjectiveFunctionResult}s to a
 * {@link CostResult} RAO Result extension.
 *
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 * @author Philippe Edwards {@literal <philippe.edwards at rte-france.com>}
 */
public final class CostResultExtensionHelper {
    private CostResultExtensionHelper() {
    }

    /**
     * Floors the final CASTOR failure costs at the initial cost stored in the same result.
     *
     * @param costResult final cost result selected by CASTOR
     * @param crac CRAC containing the instants to update
     * @return the original result if no update is needed, otherwise a copy with the retained cost
     */
    public static CostResult retainInitialSensitivityFailureCost(CostResult costResult, Crac crac) {
        String costName = SensitivityFailureOvercostEvaluator.getEvaluatorName();
        double initialCost = costResult.getVirtualCost(null, costName);
        if (Double.isNaN(initialCost) || initialCost <= 0) {
            return costResult;
        }
        CostResult.CostResultBuilder builder = null;
        for (Instant instant : crac.getSortedInstants()) {
            double cost = costResult.getVirtualCost(instant, costName);
            if (Double.isNaN(cost) || cost < initialCost) {
                if (builder == null) {
                    builder = CostResult.builder(costResult);
                }
                builder.copyCostsForInstant(costResult, instant);
                builder.addVirtualCostResult(instant, costName, initialCost);
            }
        }
        return builder == null ? costResult : builder.build();
    }

    public static CostResult convertToExtension(ObjectiveFunctionResult initialResult) {
        CostResult.CostResultBuilder costResultBuilder = CostResult.builder();
        addInitialCosts(initialResult, costResultBuilder);
        return costResultBuilder.build();
    }

    public static CostResult convertToExtension(ObjectiveFunctionResult initialResult,
                                                ObjectiveFunctionResult preventiveAndOutageOnlyResult,
                                                ObjectiveFunctionResult postPraResult,
                                                boolean costOptimization,
                                                Instant preventiveInstant) {
        CostResult.CostResultBuilder costResultBuilder = CostResult.builder();
        addInitialCosts(initialResult, costResultBuilder);
        addPreventiveCosts(preventiveAndOutageOnlyResult, postPraResult, costResultBuilder, preventiveInstant, costOptimization);
        return costResultBuilder.build();
    }

    public static CostResult convertToExtension(ObjectiveFunctionResult initialResult,
                                                ObjectiveFunctionResult preventiveAndOutageOnlyResult,
                                                ObjectiveFunctionResult postPraResult,
                                                Map<State, PostPerimeterResult> postContingencyResults,
                                                boolean costOptimization,
                                                Crac crac) {

        CostResult.CostResultBuilder costResultBuilder = CostResult.builder();
        addInitialCosts(initialResult, costResultBuilder);
        addPreventiveCosts(preventiveAndOutageOnlyResult, postPraResult, costResultBuilder, crac.getPreventiveInstant(), costOptimization);
        for (Instant instant : crac.getSortedInstants()) {
            if (instant.isAuto() || instant.isCurative()) {
                costResultBuilder.addFunctionalCostResult(
                    instant,
                    computeFunctionalCost(preventiveAndOutageOnlyResult, postContingencyResults, costOptimization, instant)
                );
                postPraResult.getVirtualCostNames().forEach(
                    virtualCostName -> costResultBuilder.addVirtualCostResult(
                        instant,
                        virtualCostName,
                        computeVirtualCost(virtualCostName, preventiveAndOutageOnlyResult, postContingencyResults, instant)
                    )
                );
            }
        }
        return costResultBuilder.build();
    }

    private static double computeFunctionalCost(ObjectiveFunctionResult preventiveAndOutageOnlyResult,
                                                Map<State, PostPerimeterResult> postContingencyResults,
                                                boolean costOptimization,
                                                Instant instant) {
        BinaryOperator<Double> operator = costOptimization ? Double::sum : Math::max;

        // initialize cost to preventive optimization cost
        AtomicReference<Double> totalCost = new AtomicReference<>(preventiveAndOutageOnlyResult.getFunctionalCost());

        // for states which come strictly before optimizedInstant, consider optimizationResult
        postContingencyResults.entrySet().stream()
            .filter(stateAndResult -> stateAndResult.getKey().getInstant().comesBefore(instant))
            .forEach(stateAndResult -> totalCost.set(operator.apply(totalCost.get(), stateAndResult.getValue().optimizationResult().getFunctionalCost())));

        // for states which have same instant as optimizedInstant, consider prePerimeterResultForAllFollowingStates
        postContingencyResults.entrySet().stream()
            .filter(stateAndResult -> stateAndResult.getKey().getInstant().equals(instant))
            .forEach(stateAndResult -> totalCost.set(operator.apply(totalCost.get(),
                //for costly use optim result; for max min margin use prePerimeter result
                costOptimization ?
                    stateAndResult.getValue().optimizationResult().getFunctionalCost() :
                    stateAndResult.getValue().prePerimeterResultForAllFollowingStates().getFunctionalCost()))
            );

        return totalCost.get();
    }

    private static double computeVirtualCost(String virtualCostName,
                                             ObjectiveFunctionResult preventiveAndOutageOnlyResult,
                                             Map<State, PostPerimeterResult> postContingencyResults,
                                             Instant instant) {
        BinaryOperator<Double> operator;
        if (MinMarginViolationEvaluator.getEvaluatorName().equals(virtualCostName)
            || SensitivityFailureOvercostEvaluator.getEvaluatorName().equals(virtualCostName)) {
            operator = Math::max;
        } else {
            operator = Double::sum;
        }

        // initialize cost to preventive optimization cost
        AtomicReference<Double> totalCost = new AtomicReference<>(preventiveAndOutageOnlyResult.getVirtualCost(virtualCostName));

        // for states which come strictly before optimizedInstant, consider optimizationResult
        postContingencyResults.entrySet().stream()
            .filter(stateAndResult -> stateAndResult.getKey().getInstant().comesBefore(instant))
            .forEach(stateAndResult -> totalCost.set(operator.apply(totalCost.get(), stateAndResult.getValue().optimizationResult().getVirtualCost(virtualCostName))));

        // for states which have same instant as optimizedInstant, consider prePerimeterResultForAllFollowingStates
        postContingencyResults.entrySet().stream()
            .filter(stateAndResult -> stateAndResult.getKey().getInstant().equals(instant))
            .forEach(stateAndResult -> totalCost.set(operator.apply(totalCost.get(), stateAndResult.getValue().prePerimeterResultForAllFollowingStates().getVirtualCost(virtualCostName))));

        return totalCost.get();
    }

    private static void addInitialCosts(ObjectiveFunctionResult objectiveFunctionResult, CostResult.CostResultBuilder costResultBuilder) {
        costResultBuilder.addFunctionalCostResult(null, objectiveFunctionResult.getFunctionalCost());
        objectiveFunctionResult.getVirtualCostNames().forEach(
            virtualCostName -> {
                double virtualCost = objectiveFunctionResult.getVirtualCost(virtualCostName);
                costResultBuilder.addVirtualCostResult(null, virtualCostName, Double.isNaN(virtualCost) ? 0 : virtualCost);
            }
        );
    }

    private static void addPreventiveCosts(ObjectiveFunctionResult preventiveAndOutageOnlyResult,
                                           ObjectiveFunctionResult postPraResult,
                                           CostResult.CostResultBuilder costResultBuilder,
                                           Instant preventiveInstant,
                                           boolean costOptimization) {
        // for costly optimization, we only care about the cost of preventive actions (for after PRA result)
        costResultBuilder.addFunctionalCostResult(preventiveInstant, (costOptimization ? preventiveAndOutageOnlyResult : postPraResult).getFunctionalCost());
        postPraResult.getVirtualCostNames().forEach(
            virtualCostName -> {
                double virtualCost = postPraResult.getVirtualCost(virtualCostName);
                costResultBuilder.addVirtualCostResult(preventiveInstant, virtualCostName, Double.isNaN(virtualCost) ? 0 : virtualCost);
            }
        );
    }
}
