/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.fillers;

import com.powsybl.iidm.network.TwoSides;
import com.powsybl.openrao.commons.*;
import com.powsybl.openrao.data.crac.api.ConnectedArea;
import com.powsybl.openrao.data.crac.api.Identifiable;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.cnec.FlowCnec;
import com.powsybl.openrao.data.crac.api.rangeaction.CounterTradeRangeAction;
import com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoRangeActionsOptimizationParameters;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.linearproblem.LinearProblem;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.linearproblem.OpenRaoMPConstraint;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.linearproblem.OpenRaoMPVariable;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.inputs.BorderKey;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.inputs.CounterTradeRuntimeData;
import com.powsybl.openrao.raoimpl.commons.optimizationperimeters.OptimizationPerimeter;
import com.powsybl.openrao.raoimpl.result.api.FlowResult;
import com.powsybl.openrao.raoimpl.result.api.RangeActionActivationResult;
import com.powsybl.openrao.raoimpl.result.api.SensitivityResult;

import java.time.OffsetDateTime;
import java.util.*;

import static com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoRangeActionsOptimizationParameters.getCounterTradeRaSensitivityThreshold;

/**
 * @author Enrico Bettiol {@literal <enrico.bettiol at artelys.com>}
 */
public class CounterTradeAreaBalanceFiller implements ProblemFiller {

    protected final OptimizationPerimeter optimizationContext;
    protected final Set<FlowCnec> flowCnecs;
    private final Map<State, List<CounterTradeRangeAction>> counterTradeActions;
    private final CounterTradeRuntimeData counterTradeRuntimeData;
    protected final SearchTreeRaoRangeActionsOptimizationParameters rangeActionParametersExtension;
    protected final Unit unit;
    private final OffsetDateTime timestamp;

    private record Bounds(double lb, double ub) { }

    public CounterTradeAreaBalanceFiller(OptimizationPerimeter optimizationContext,
                                         Map<State, Set<CounterTradeRangeAction>> counterTradeActions,
                                         CounterTradeRuntimeData counterTradeRuntimeData,
                                         SearchTreeRaoRangeActionsOptimizationParameters rangeActionParametersExtension,
                                         Unit unit,
                                         OffsetDateTime timestamp) {
        this.optimizationContext = optimizationContext;
        this.flowCnecs = new TreeSet<>(Comparator.comparing(Identifiable::getId));
        this.flowCnecs.addAll(optimizationContext.getFlowCnecs());
        this.counterTradeRuntimeData = counterTradeRuntimeData;
        this.rangeActionParametersExtension = rangeActionParametersExtension;
        this.unit = unit;
        this.timestamp = timestamp;
        Map<State, List<CounterTradeRangeAction>> sorted = new LinkedHashMap<>();
        counterTradeActions.entrySet().stream()
                .sorted(Comparator.comparingInt(e -> e.getKey().getInstant().getOrder()))
                .forEach(e -> sorted.put(e.getKey(),
                        e.getValue().stream().sorted(Comparator.comparing(CounterTradeRangeAction::getId)).toList()));
        this.counterTradeActions = Collections.unmodifiableMap(sorted);
    }

    @Override
    public void fill(LinearProblem linearProblem, FlowResult flowResult,
                     SensitivityResult sensitivityResult, RangeActionActivationResult rangeActionActivationResult) {

        Set<FlowCnec> validFlowCnecs = FillersUtil.getFlowCnecsComputationStatusOk(flowCnecs, sensitivityResult);
        counterTradeActions.forEach((state, counterTradeRangeActions) -> {

            Map<String, CounterTradeRangeAction> counterTradeActionsByArea = new HashMap<>();
            for (CounterTradeRangeAction ra : counterTradeRangeActions) {
                if (counterTradeActionsByArea.put(ra.getAreaId(), ra) != null) {
                    throw new OpenRaoException("Several counter-trade range actions on area " + ra.getAreaId() + " in state " + state.getId());
                }
            }
            checkConnectedAreasAreSymmetrical(counterTradeActionsByArea);

            Set<String> alreadyCreatedBorders = new HashSet<>();

            for (CounterTradeRangeAction ra : counterTradeRangeActions) {
                // add the border balance constraints between CT on each area and its borders
                fillBorderBalance(linearProblem, ra, state, counterTradeActionsByArea, alreadyCreatedBorders);
                // add the generation dispatch
                fillGeneratorDispatch(linearProblem, ra, state);
            }
        });
        fillFlowImpact(linearProblem, sensitivityResult, rangeActionActivationResult, validFlowCnecs);
    }

    private void fillBorderBalance(LinearProblem linearProblem, CounterTradeRangeAction ra, State state,
                                   Map<String, CounterTradeRangeAction> counterTradeActionsByArea,
                                   Set<String> alreadyCreatedBorders) {
        String area = ra.getAreaId();
        OpenRaoMPVariable counterTradeSetpoint = linearProblem.getRangeActionSetpointVariable(ra, state);
        OpenRaoMPConstraint balance = linearProblem.addCounterTradeAreaBalanceConstraint(ra, state);
        balance.setCoefficient(counterTradeSetpoint, -1.0);

        for (ConnectedArea connected : ra.getConnectedAreas()) {
            String neighbour = connected.getAreaId();
            CounterTradeRangeAction neighbourRa = counterTradeActionsByArea.get(neighbour);
            if (neighbourRa == null) {
                continue; // no CT on the other side: border fixed to 0, no variable
            }
            OpenRaoMPVariable borderVar = getOrCreateBorderVariable(linearProblem, ra, neighbourRa, state, alreadyCreatedBorders);
            balance.setCoefficient(borderVar, borderSign(area, neighbour));
        }
    }

    // positive and negative parts, variables and constraints
    private void fillGeneratorDispatch(LinearProblem linearProblem, CounterTradeRangeAction ra, State state) {
        CounterTradeGeneratorOrdering ordering = ra.getGeneratorOrdering();
        OpenRaoMPVariable counterTradeSetpoint = linearProblem.getRangeActionSetpointVariable(ra, state);
        String areaId = ra.getAreaId();
        OpenRaoMPVariable isUpward = linearProblem.addCounterTradeDirectionBinary(areaId, state);

        // counterTradeSetpoint - sum(upwardDispatch) + sum(downwardDispatch) = 0
        OpenRaoMPConstraint decomposition = linearProblem.addCounterTradeSetpointDecompositionConstraint(areaId, state);
        decomposition.setCoefficient(counterTradeSetpoint, 1.0);

        addDirectionalDispatch(linearProblem, areaId, state, ordering.upwardOrder(), ordering.upwardLastStage(), ordering.maxUpwardMagnitude(),
                LinearProblem.VariationDirectionExtension.UPWARD, decomposition, isUpward);
        addDirectionalDispatch(linearProblem, areaId, state, ordering.downwardOrder(), ordering.downwardLastStage(), ordering.maxDownwardMagnitude(),
                LinearProblem.VariationDirectionExtension.DOWNWARD, decomposition, isUpward);
    }

    private void addDirectionalDispatch(LinearProblem linearProblem, String areaId, State state,
                                        List<GlskGeneratorAllocation> order, int lastStage, double maxMagnitude,
                                        LinearProblem.VariationDirectionExtension direction,
                                        OpenRaoMPConstraint decomposition, OpenRaoMPVariable isUpward) {

        if (order.isEmpty()) {
            // no generator available in the area for this direction: the CT action is pinned to 0 by the decomposition constraint
            return;
        }

        boolean up = direction == LinearProblem.VariationDirectionExtension.UPWARD;
        double reachableCapacity = 0.0; // big-M: total capacity of the stages that can be reached
        for (int stage = 0; stage <= lastStage; stage++) {
            reachableCapacity += order.get(stage).layerCapacity();
        }
        reachableCapacity = Math.min(reachableCapacity, maxMagnitude);
        // UP:   sum(stageDispatch) <= reachableCapacity * isUpward
        // DOWN: sum(stageDispatch) <= reachableCapacity * (1 - isUpward)
        OpenRaoMPConstraint exclusivity = linearProblem.addCounterTradeExclusivityConstraint(
                up ? 0.0 : reachableCapacity, areaId, state, direction);
        exclusivity.setCoefficient(isUpward, up ? -reachableCapacity : reachableCapacity);

        OpenRaoMPVariable previousStageSaturated = null;

        for (int stage = 0; stage <= lastStage; stage++) {
            GlskGeneratorAllocation allocation = order.get(stage);
            String generatorId = allocation.generatorId();
            double stageCapacity = Math.min(allocation.layerCapacity(), maxMagnitude);

            OpenRaoMPVariable stageDispatch = linearProblem.addCounterTradeGeneratorDispatchVariable(
                    stageCapacity, generatorId, areaId, state, direction);

            exclusivity.setCoefficient(stageDispatch, 1.0);
            decomposition.setCoefficient(stageDispatch, up ? -1.0 : 1.0);

            // stageDispatch <= stageCapacity * previousStageSaturated
            if (previousStageSaturated != null) {
                OpenRaoMPConstraint orderCtr = linearProblem.addCounterTradeGeneratorOrderConstraint(generatorId, areaId, state, direction);
                orderCtr.setCoefficient(stageDispatch, 1.0);
                orderCtr.setCoefficient(previousStageSaturated, -stageCapacity);
            }
            if (stage < lastStage) {
                OpenRaoMPVariable stageSaturated = linearProblem.addCounterTradeGeneratorSaturationBinary(generatorId, areaId, state, direction);
                // stageDispatch >= stageCapacity * stageSaturated
                OpenRaoMPConstraint link = linearProblem.addCounterTradeGeneratorSaturationLinkConstraint(generatorId, areaId, state, direction);
                link.setCoefficient(stageDispatch, 1.0);
                link.setCoefficient(stageSaturated, -stageCapacity);
                // stageSaturated <= previousStageSaturated
                if (previousStageSaturated != null) {
                    OpenRaoMPConstraint monotonic = linearProblem.addCounterTradeSaturationOrderConstraint(generatorId, areaId, state, direction);
                    monotonic.setCoefficient(stageSaturated, 1.0);
                    monotonic.setCoefficient(previousStageSaturated, -1.0);
                }
                previousStageSaturated = stageSaturated;
            }

        }
    }

    private void fillFlowImpact(LinearProblem linearProblem, SensitivityResult sensitivityResult,
                                RangeActionActivationResult activationResult, Set<FlowCnec> validFlowCnecs) {
        validFlowCnecs.forEach(cnec -> cnec.getMonitoredSides().forEach(side -> {
            OpenRaoMPConstraint flowConstraint = linearProblem.getFlowConstraint(cnec, side, Optional.ofNullable(timestamp));
            List<State> statesBeforeCnec = FillersUtil.getPreviousStates(cnec.getState(), optimizationContext).stream()
                    .sorted((firstState, secondState) -> Integer.compare(secondState.getInstant().getOrder(), firstState.getInstant().getOrder())).toList();
            Set<String> alreadyConsideredAreas = new HashSet<>();
            for (State state : statesBeforeCnec) {
                for (CounterTradeRangeAction ra : counterTradeActions.getOrDefault(state, List.of())) {
                    if (alreadyConsideredAreas.add(ra.getAreaId())) {
                        CounterTradeGeneratorOrdering ordering = ra.getGeneratorOrdering();
                        double currentSetpoint = activationResult.getOptimizedSetpoint(ra, state);
                        addDirectionImpact(linearProblem, sensitivityResult, ra, state, cnec, side, flowConstraint,
                                ordering.upwardOrder(), ordering.upwardLastStage(), LinearProblem.VariationDirectionExtension.UPWARD,
                                1.0, Math.max(currentSetpoint, 0.0));
                        addDirectionImpact(linearProblem, sensitivityResult, ra, state, cnec, side, flowConstraint,
                                ordering.downwardOrder(), ordering.downwardLastStage(), LinearProblem.VariationDirectionExtension.DOWNWARD,
                                -1.0, Math.max(-currentSetpoint, 0.0));
                    }
                }
            }
        }));
    }

    private void addDirectionImpact(LinearProblem linearProblem, SensitivityResult sensitivityResult,
                                    CounterTradeRangeAction ra, State state, FlowCnec cnec, TwoSides side,
                                    OpenRaoMPConstraint flowConstraint, List<GlskGeneratorAllocation> order, int lastStage,
                                    LinearProblem.VariationDirectionExtension direction,
                                    double directionSign, double currentMagnitude) {

        if (order.isEmpty()) {
            // no generator available in the area for this direction: no dispatch variable exists to carry a flow impact
            return;
        }

        String tailId = "counterTrade_" + ra.getId() + "_tail_" + direction.name();
        double tailWeight = 0.0;
        for (int tailStage = lastStage; tailStage < order.size(); tailStage++) {
            tailWeight += order.get(tailStage).weight();
        }
        double tailSensitivity = tailWeight * sensitivityResult.getSensitivityValue(cnec, side, tailId, unit);

        double[] stageSensitivities = GeneratorOrderingComputer.layerSensitivities(order, lastStage,
                generatorId -> sensitivityResult.getSensitivityValue(cnec, side, generatorId, unit),
                tailSensitivity);
        Map<String, Double> currentDispatchByGenerator = GeneratorOrderingComputer.layerAllocation(order, currentMagnitude);

        double sensitivityThreshold = getCounterTradeRaSensitivityThreshold(rangeActionParametersExtension);
        for (int stage = 0; stage <= lastStage; stage++) {
            double sensitivity = directionSign * stageSensitivities[stage];
            if (Math.abs(sensitivity) < sensitivityThreshold) {
                continue;
            }
            String generatorId = order.get(stage).generatorId();
            OpenRaoMPVariable stageDispatch = linearProblem.getCounterTradeGeneratorDispatchVariable(
                    generatorId, ra.getAreaId(), state, direction);
            double currentDispatch = currentDispatchByGenerator.get(generatorId);

            flowConstraint.setLb(flowConstraint.lb() - sensitivity * currentDispatch);
            flowConstraint.setUb(flowConstraint.ub() - sensitivity * currentDispatch);
            flowConstraint.setCoefficient(stageDispatch, -sensitivity);
        }
    }

    private OpenRaoMPVariable getOrCreateBorderVariable(LinearProblem linearProblem, CounterTradeRangeAction ra,
                                                        CounterTradeRangeAction neighbourRa, State state,
                                                        Set<String> alreadyCreatedBorders) {
        String areaId = ra.getAreaId();
        String neighbourId = neighbourRa.getAreaId();
        if (!alreadyCreatedBorders.add(borderKey(areaId, neighbourId))) {
            return linearProblem.getCounterTradeBorderExchangeVariable(areaId, neighbourId, state);
        }
        boolean areaFirst = areaId.compareTo(neighbourId) < 0;
        CounterTradeGeneratorOrdering first = (areaFirst ? ra : neighbourRa).getGeneratorOrdering();
        CounterTradeGeneratorOrdering second = (areaFirst ? neighbourRa : ra).getGeneratorOrdering();
        double upper = Math.min(first.maxUpwardMagnitude(), second.maxDownwardMagnitude());
        double lower = -Math.min(first.maxDownwardMagnitude(), second.maxUpwardMagnitude());

        // the exchange must keep the direction it has in the initial state and reduce the initial exchange.
        Bounds reduction = exchangeReductionBounds(
                counterTradeRuntimeData.initialExchange(BorderKey.of(areaId, neighbourId)).orElse(Double.NaN));
        return linearProblem.addCounterTradeBorderExchangeVariable(
                Math.max(lower, reduction.lb()), Math.min(upper, reduction.ub()), areaId, neighbourId, state);
    }

    private static Bounds exchangeReductionBounds(double initialExchange) {
        if (Double.isNaN(initialExchange)) {
            return new Bounds(Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY);
        }
        return new Bounds(Math.min(0, -initialExchange), Math.max(0, -initialExchange));
    }

    private static String borderKey(String areaId, String neighbourId) {
        return areaId.compareTo(neighbourId) < 0 ? areaId + "_" + neighbourId : neighbourId + "_" + areaId;
    }

    private static double borderSign(String areaId, String neighbourId) {
        return areaId.compareTo(neighbourId) < 0 ? 1.0 : -1.0;
    }

    private void checkConnectedAreasAreSymmetrical(Map<String, CounterTradeRangeAction> counterTradeActions) {
        counterTradeActions.forEach((area, ra) -> {
            for (ConnectedArea connected : ra.getConnectedAreas()) {
                CounterTradeRangeAction other = counterTradeActions.get(connected.getAreaId());
                if (other != null && other.getConnectedAreas().stream().noneMatch(otherConnected -> otherConnected.getAreaId().equals(area))) {
                    throw new OpenRaoException(String.format(
                            "Area %s lists %s as connected area, but %s does not list %s", area, connected.getAreaId(), connected.getAreaId(), area));
                }
            }
        });
    }

    Map<State, List<CounterTradeRangeAction>> getCounterTradeActions() {
        return counterTradeActions;
    }

    @Override
    public void updateBetweenMipIteration(LinearProblem linearProblem, RangeActionActivationResult rangeActionActivationResult) {
        // no-op: balance constraint coefficients are fixed, independent of range-action activation
    }
}
