/*
 * Copyright (c) 2024, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.commons.objectivefunction;

import com.powsybl.openrao.data.crac.api.cnec.FlowCnec;
import com.powsybl.openrao.raoimpl.commons.costevaluatorresult.CostEvaluatorResult;
import com.powsybl.openrao.raoimpl.result.api.ObjectiveFunctionResult;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
public class ObjectiveFunctionResultImpl implements ObjectiveFunctionResult {
    private final CostEvaluatorResult functionalCostResult;
    private final Map<String, CostEvaluatorResult> virtualCostResults;
    private final List<FlowCnec> flowCnecsByMargin;
    private Set<String> excludedContingencies;
    private Set<String> excludedCnecs;
    // the cost evaluator results do not change: the costs are computed once for given exclusions
    private Double functionalCost;
    private final Map<String, Double> virtualCosts = new HashMap<>();

    public ObjectiveFunctionResultImpl(CostEvaluatorResult functionalCostResult, Map<String, CostEvaluatorResult> virtualCostResults, List<FlowCnec> flowCnecsByMargin) {
        this.functionalCostResult = functionalCostResult;
        this.virtualCostResults = virtualCostResults;
        this.flowCnecsByMargin = flowCnecsByMargin;
        this.excludedContingencies = new HashSet<>();
        this.excludedCnecs = new HashSet<>();
    }

    @Override
    public double getFunctionalCost() {
        Double cost = functionalCost;
        if (cost == null) {
            cost = functionalCostResult.getCost(excludedContingencies, excludedCnecs);
            functionalCost = cost;
        }
        return cost;
    }

    @Override
    public List<FlowCnec> getMostLimitingElements(int number) {
        List<FlowCnec> filteredFlowCnecs = flowCnecsByMargin.stream()
            .filter(flowCnec -> flowCnec.getState().getContingency().isEmpty()
                || flowCnec.getState().getContingency().isPresent() && !excludedContingencies.contains(flowCnec.getState().getContingency().get().getId()))
            .toList();
        return filteredFlowCnecs.subList(0, Math.min(filteredFlowCnecs.size(), number));
    }

    @Override
    public double getVirtualCost() {
        return virtualCostResults.keySet().stream().mapToDouble(this::getVirtualCost).sum();
    }

    @Override
    public Set<String> getVirtualCostNames() {
        return virtualCostResults.keySet();
    }

    @Override
    public double getVirtualCost(String virtualCostName) {
        CostEvaluatorResult virtualCostResult = virtualCostResults.get(virtualCostName);
        if (virtualCostResult == null) {
            return Double.NaN;
        }
        synchronized (virtualCosts) {
            return virtualCosts.computeIfAbsent(virtualCostName, name -> virtualCostResult.getCost(excludedContingencies, excludedCnecs));
        }
    }

    @Override
    public List<FlowCnec> getCostlyElements(String virtualCostName, int number) {
        List<FlowCnec> costlyElements = virtualCostResults.get(virtualCostName).getCostlyElements(excludedContingencies, excludedCnecs);
        return costlyElements.subList(0, Math.min(costlyElements.size(), number));
    }

    @Override
    public void excludeContingencies(Set<String> contingenciesToExclude) {
        this.excludedContingencies = new HashSet<>(contingenciesToExclude);
        resetCosts();
    }

    @Override
    public void excludeCnecs(Set<String> cnecsToExclude) {
        this.excludedCnecs = new HashSet<>(cnecsToExclude);
        resetCosts();
    }

    private void resetCosts() {
        functionalCost = null;
        synchronized (virtualCosts) {
            virtualCosts.clear();
        }
    }
}
