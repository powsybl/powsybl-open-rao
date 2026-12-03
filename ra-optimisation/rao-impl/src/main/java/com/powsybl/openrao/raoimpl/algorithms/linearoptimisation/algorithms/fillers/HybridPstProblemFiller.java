/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.fillers;

import com.powsybl.openrao.data.crac.api.rangeaction.PstRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.VariationDirection;
import com.powsybl.openrao.raoapi.parameters.RangeActionsOptimizationParameters;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.linearproblem.LinearProblem;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.linearproblem.OpenRaoMPVariable;
import com.powsybl.openrao.raoimpl.commons.optimizationperimeters.OptimizationPerimeter;
import com.powsybl.openrao.raoimpl.result.api.FlowResult;
import com.powsybl.openrao.raoimpl.result.api.RangeActionActivationResult;
import com.powsybl.openrao.raoimpl.result.api.SensitivityResult;

import java.util.Collections;

import static com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.fillers.AbstractCoreProblemFiller.getRangeActionPenaltyCost;

public class HybridPstProblemFiller implements ProblemFiller {
    private final ContinuousRangeActionGroupFiller continuousGroupFiller;
    private final DiscretePstTapFiller discreteFiller;
    private final DiscretePstGroupFiller discretePstGroupFiller;
    private final OptimizationPerimeter optimizationPerimeter;
    private final RangeActionsOptimizationParameters rangeActionParameters;
    private final boolean costOptimization;

    private boolean discretePhaseFilled;
    private FlowResult flowResult;
    private SensitivityResult sensitivityResult;

    public HybridPstProblemFiller(OptimizationPerimeter optimizationPerimeter,
                                  RangeActionsOptimizationParameters rangeActionParameters,
                                  boolean costOptimization,
                                  ContinuousRangeActionGroupFiller continuousFiller,
                                  DiscretePstTapFiller discreteFiller,
                                  DiscretePstGroupFiller discretePstGroupFiller) {
        this.optimizationPerimeter = optimizationPerimeter;
        this.rangeActionParameters = rangeActionParameters;
        this.costOptimization = costOptimization;
        this.continuousGroupFiller = continuousFiller;
        this.discreteFiller = discreteFiller;
        this.discretePstGroupFiller = discretePstGroupFiller;
    }

    @Override
    public void fill(LinearProblem linearProblem, FlowResult flowResult, SensitivityResult sensitivityResult, RangeActionActivationResult rangeActionActivationResult) {
        this.flowResult = flowResult;
        this.sensitivityResult = sensitivityResult;
        if (discretePhaseFilled) {
            discreteFiller.fill(linearProblem, flowResult, sensitivityResult, rangeActionActivationResult);
            discretePstGroupFiller.fill(linearProblem, flowResult, sensitivityResult, rangeActionActivationResult);
        } else {
            continuousGroupFiller.fill(linearProblem, flowResult, sensitivityResult, rangeActionActivationResult);
            if (costOptimization) {
                fillObjectiveFunctionWithPstSetpointVariation(linearProblem);
            }
        }
    }

    private void fillObjectiveFunctionWithPstSetpointVariation(LinearProblem linearProblem) {
        optimizationPerimeter.getRangeActionsPerState().forEach((state, rangesActions) -> {
            for (RangeAction<?> ra : rangesActions) {
                if (ra instanceof PstRangeAction pstRangeAction) {
                    OpenRaoMPVariable upwardVariationVariable = linearProblem.getRangeActionVariationVariable(pstRangeAction, state, LinearProblem.VariationDirectionExtension.UPWARD);
                    OpenRaoMPVariable downwardVariationVariable = linearProblem.getRangeActionVariationVariable(pstRangeAction, state, LinearProblem.VariationDirectionExtension.DOWNWARD);
                    double coefficient = (Collections.max(pstRangeAction.getTapToAngleConversionMap().keySet()) - Collections.min(pstRangeAction.getTapToAngleConversionMap().keySet())) /
                        (Collections.max(pstRangeAction.getTapToAngleConversionMap().values()) - Collections.min(pstRangeAction.getTapToAngleConversionMap().values()));
                    double defaultVariationCost = getRangeActionPenaltyCost(pstRangeAction, rangeActionParameters);
                    linearProblem.getObjective().setCoefficient(upwardVariationVariable, pstRangeAction.getVariationCost(VariationDirection.UP).orElse(defaultVariationCost) * coefficient);
                    linearProblem.getObjective().setCoefficient(downwardVariationVariable, pstRangeAction.getVariationCost(VariationDirection.DOWN).orElse(defaultVariationCost) * coefficient);
                }
            }
        });
    }

    @Override
    public void updateBetweenMipIteration(LinearProblem linearProblem, RangeActionActivationResult rangeActionActivationResult) {
        // Remove continuous PST groups variable and constraint before the first discrete solve
        // Setpoint variables and constraint remain
        if (!discretePhaseFilled) {
            continuousGroupFiller.remove(linearProblem);
            if (costOptimization) {
                removePstSetpointVariableFromObjectiveFunction(linearProblem);
            }
            discreteFiller.fill(linearProblem, flowResult, sensitivityResult, rangeActionActivationResult);
            discretePstGroupFiller.fill(linearProblem, flowResult, sensitivityResult, rangeActionActivationResult);
            discretePhaseFilled = true;
        }
        discreteFiller.updateBetweenMipIteration(linearProblem, rangeActionActivationResult);
        discretePstGroupFiller.updateBetweenMipIteration(linearProblem, rangeActionActivationResult);
    }

    private void removePstSetpointVariableFromObjectiveFunction(LinearProblem linearProblem) {
        optimizationPerimeter.getRangeActionsPerState().forEach((state, rangesActions) -> {
            for (RangeAction<?> ra : rangesActions) {
                if (ra instanceof PstRangeAction pstRangeAction) {
                    OpenRaoMPVariable upwardVariationVariable = linearProblem.getRangeActionVariationVariable(pstRangeAction, state, LinearProblem.VariationDirectionExtension.UPWARD);
                    OpenRaoMPVariable downwardVariationVariable = linearProblem.getRangeActionVariationVariable(pstRangeAction, state, LinearProblem.VariationDirectionExtension.DOWNWARD);
                    linearProblem.getObjective().setCoefficient(upwardVariationVariable, 0.);
                    linearProblem.getObjective().setCoefficient(downwardVariationVariable, 0.);
                }
            }
        });
    }

}
