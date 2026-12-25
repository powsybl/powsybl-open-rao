/*
 * Copyright (c) 2025, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms;

import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.rangeaction.CounterTradeRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.PstRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoRangeActionsOptimizationParameters;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.fillers.*;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.inputs.IteratingLinearOptimizerInput;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.parameters.IteratingLinearOptimizerParameters;
import com.powsybl.openrao.raoimpl.commons.optimizationperimeters.CurativeOptimizationPerimeter;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoRangeActionsOptimizationParameters.PstModel.APPROXIMATED_INTEGERS;
import static com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoRangeActionsOptimizationParameters.PstModel.HYBRID;
import static com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoRangeActionsOptimizationParameters.getPstModel;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
public final class ProblemFillerHelper {
    private ProblemFillerHelper() {
    }

    public static List<ProblemFiller> getProblemFillers(IteratingLinearOptimizerInput input, IteratingLinearOptimizerParameters parameters, OffsetDateTime timestamp) {
        SearchTreeRaoRangeActionsOptimizationParameters.PstModel pstModel = getPstModel(parameters.getRangeActionParametersExtension());

        List<ProblemFiller> problemFillers = new ArrayList<>();

        // Core problem filler
        if (parameters.getObjectiveFunction().costOptimization()) {
            // TODO : mutualize arguments using only SearchTreeRaoRangeActionsOptimizationParameters extension
            CostCoreProblemFiller costCoreProblemFiller = new CostCoreProblemFiller(
                input.optimizationPerimeter(),
                input.prePerimeterSetpoints(),
                parameters.getRangeActionParameters(),
                parameters.getRangeActionParametersExtension(),
                parameters.getFlowUnit(),
                parameters.getRaRangeShrinking(),
                pstModel,
                timestamp
            );
            problemFillers.add(costCoreProblemFiller);
        } else {
            MarginCoreProblemFiller marginCoreProblemFiller = new MarginCoreProblemFiller(
                input.optimizationPerimeter(),
                input.prePerimeterSetpoints(),
                parameters.getRangeActionParameters(),
                parameters.getRangeActionParametersExtension(),
                parameters.getFlowUnit(),
                parameters.getRaRangeShrinking(),
                pstModel,
                timestamp
            );
            problemFillers.add(marginCoreProblemFiller);
        }

        // max.min margin, or max.min relative margin
        if (parameters.getObjectiveFunction().relativePositiveMargins()) {
            MaxMinRelativeMarginFiller maxMinRelativeMarginFiller = new MaxMinRelativeMarginFiller(
                input.optimizationPerimeter().getOptimizedFlowCnecs(),
                input.preOptimizationFlowResult(),
                parameters.getFlowUnit(),
                parameters.getMinMarginParameters(),
                parameters.getMaxMinRelativeMarginParameters(),
                timestamp
            );
            problemFillers.add(maxMinRelativeMarginFiller);
        } else {
            MaxMinMarginFiller maxMinMarginFiller = new MaxMinMarginFiller(
                input.optimizationPerimeter().getOptimizedFlowCnecs(),
                parameters.getFlowUnit(),
                parameters.getObjectiveFunction().costOptimization(),
                parameters.getMinMarginParameters(),
                timestamp
            );
            problemFillers.add(maxMinMarginFiller);
        }

        // MNEC
        if (parameters.isRaoWithMnecLimitation()) {
            MnecFiller mnecFiller = new MnecFiller(
                input.initialFlowResult(),
                input.optimizationPerimeter().getMonitoredFlowCnecs(),
                parameters.getFlowUnit(),
                parameters.getMnecParametersExtension().getViolationCost(),
                parameters.getMnecParameters().getAcceptableMarginDecrease(),
                parameters.getMnecParametersExtension().getConstraintAdjustmentCoefficient(),
                timestamp
            );
            problemFillers.add(mnecFiller);
        }

        // loop-flow limitation
        if (parameters.isRaoWithLoopFlowLimitation()) {
            MaxLoopFlowFiller maxLoopFlowFiller = new MaxLoopFlowFiller(
                input.optimizationPerimeter().getLoopFlowCnecs(),
                input.initialFlowResult(),
                parameters.getLoopFlowParameters(),
                parameters.getLoopFlowParametersExtension(),
                timestamp,
                parameters.getFlowUnit()
            );
            problemFillers.add(maxLoopFlowFiller);
        }

        // unoptimized CNECs for TSOs without curative RA
        if (!Objects.isNull(parameters.getUnoptimizedCnecParameters())
            && !Objects.isNull(parameters.getUnoptimizedCnecParameters().getOperatorsNotToOptimize())
            && input.optimizationPerimeter() instanceof CurativeOptimizationPerimeter) {
            UnoptimizedCnecFiller unoptimizedCnecFiller = new UnoptimizedCnecFiller(
                input.optimizationPerimeter().getFlowCnecs(),
                input.prePerimeterFlowResult(),
                parameters.getUnoptimizedCnecParameters(),
                timestamp,
                parameters.getFlowUnit()
            );
            problemFillers.add(unoptimizedCnecFiller);
        }

        // MIP optimization vs. CONTINUOUS optimization
        if (APPROXIMATED_INTEGERS.equals(pstModel) || HYBRID.equals(pstModel)) {

            Map<State, Set<RangeAction<?>>> pstRangeActions = copyOnlyPstRangeActions(input.optimizationPerimeter().getRangeActionsPerState());
            Map<State, Set<PstRangeAction>> pstRangeActionsCasted = pstRangeActions.entrySet().stream()
                .collect(Collectors.toMap(
                    Map.Entry::getKey,
                    entry -> entry.getValue().stream()
                        .map(PstRangeAction.class::cast)
                        .collect(Collectors.toSet())
                ));
            Map<State, Set<RangeAction<?>>> otherRa = copyWithoutPstRangeActions(input.optimizationPerimeter().getRangeActionsPerState());
            DiscretePstTapFiller discretePstTapFiller = new DiscretePstTapFiller(
                input.optimizationPerimeter(),
                pstRangeActionsCasted,
                input.prePerimeterSetpoints(),
                parameters.getRangeActionParameters(),
                parameters.getObjectiveFunction().costOptimization(),
                parameters.getRaLimitationParameters() != null
                    && input.optimizationPerimeter().getRangeActionOptimizationStates().stream()
                    .anyMatch(state -> !parameters.getRaLimitationParameters().getMaxElementaryActionsPerTso(state).isEmpty())
            );

            DiscretePstGroupFiller discretePstGroupFiller = new DiscretePstGroupFiller(
                input.optimizationPerimeter().getMainOptimizationState(),
                pstRangeActionsCasted
            );

            if (HYBRID.equals(pstModel)) {
                HybridPstProblemFiller hybridPstProblemFiller = new HybridPstProblemFiller(
                    input.optimizationPerimeter(),
                    parameters.getRangeActionParameters(),
                    parameters.getObjectiveFunction().costOptimization(),
                    new ContinuousRangeActionGroupFiller(pstRangeActions),
                    discretePstTapFiller,
                    discretePstGroupFiller
                );
                problemFillers.add(hybridPstProblemFiller);
            } else {
                problemFillers.add(discretePstTapFiller);
                problemFillers.add(discretePstGroupFiller);
            }

            ContinuousRangeActionGroupFiller continuousRangeActionGroupFiller = new ContinuousRangeActionGroupFiller(otherRa);
            problemFillers.add(continuousRangeActionGroupFiller);
        } else if (SearchTreeRaoRangeActionsOptimizationParameters.PstModel.CONTINUOUS.equals(pstModel)) {
            ContinuousRangeActionGroupFiller continuousRangeActionGroupFiller = new ContinuousRangeActionGroupFiller(input.optimizationPerimeter().getRangeActionsPerState());
            problemFillers.add(continuousRangeActionGroupFiller);
        }

        // Counter-trade area balance filler
        Map<State, Set<CounterTradeRangeAction>> counterTradeRangeActionsPerState =
                input.optimizationPerimeter().getRangeActionsPerState().entrySet().stream()
                        .collect(Collectors.toMap(
                                Map.Entry::getKey,
                                entry -> entry.getValue().stream()
                                        .filter(CounterTradeRangeAction.class::isInstance)
                                        .map(CounterTradeRangeAction.class::cast)
                                        .collect(Collectors.toSet())))
                        .entrySet().stream()
                        .filter(entry -> !entry.getValue().isEmpty())
                        .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));

        if (!counterTradeRangeActionsPerState.isEmpty()) {

            CounterTradeAreaBalanceFiller counterTradeAreaBalanceFiller =
                    new CounterTradeAreaBalanceFiller(
                            input.optimizationPerimeter(),
                            counterTradeRangeActionsPerState,
                            input.counterTradeRuntimeData(),
                            parameters.getRangeActionParametersExtension(),
                            parameters.getFlowUnit(),
                            timestamp);
            problemFillers.add(counterTradeAreaBalanceFiller);
        }

        // RA limitation
        if (parameters.getRaLimitationParameters() != null
            && input.optimizationPerimeter().getRangeActionOptimizationStates().stream()
            .anyMatch(state -> parameters.getRaLimitationParameters().areRangeActionLimitedForState(state))) {
            RaUsageLimitsFiller raUsageLimitsFiller = new RaUsageLimitsFiller(
                input.optimizationPerimeter().getRangeActionsPerState(),
                input.prePerimeterSetpoints(),
                parameters.getRaLimitationParameters(),
                pstModel == APPROXIMATED_INTEGERS,
                parameters.getObjectiveFunction().costOptimization()
            );
            problemFillers.add(raUsageLimitsFiller);
        }
        return problemFillers;
    }

    private static Map<State, Set<RangeAction<?>>> copyWithoutPstRangeActions(Map<State, Set<RangeAction<?>>> inRangeActions) {
        Map<State, Set<RangeAction<?>>> outRangeActions = new HashMap<>();
        inRangeActions.forEach((state, rangeActions) -> {
            if (rangeActions.stream().anyMatch(ra -> !(ra instanceof PstRangeAction))) {
                outRangeActions.put(state, rangeActions.stream().filter(ra -> !(ra instanceof PstRangeAction)).collect(Collectors.toCollection(
                    () -> new TreeSet<>(Comparator.comparing(RangeAction::getId))
                )));
            }
        });
        return outRangeActions;
    }

    private static Map<State, Set<RangeAction<?>>> copyOnlyPstRangeActions(Map<State, Set<RangeAction<?>>> inRangeActions) {
        Map<State, Set<RangeAction<?>>> outRangeActions = new TreeMap<>(Comparator.comparing(State::getId));
        inRangeActions.forEach((state, rangeActions) -> {
            if (rangeActions.stream().anyMatch(PstRangeAction.class::isInstance)) {
                outRangeActions.put(state, rangeActions.stream().filter(PstRangeAction.class::isInstance).collect(Collectors.toCollection(
                    () -> new TreeSet<>(Comparator.comparing(RangeAction::getId))
                )));
            }
        });
        return outRangeActions;
    }
}
