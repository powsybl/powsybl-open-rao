/*
 * Copyright (c) 2022, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.fillers;

import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.rangeaction.PstRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.linearproblem.LinearProblem;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.linearproblem.OpenRaoMPConstraint;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.linearproblem.OpenRaoMPVariable;
import com.powsybl.openrao.raoimpl.commons.parameters.RangeActionLimitationParameters;
import com.powsybl.openrao.raoimpl.result.api.FlowResult;
import com.powsybl.openrao.raoimpl.result.api.RangeActionActivationResult;
import com.powsybl.openrao.raoimpl.result.api.RangeActionSetpointResult;
import com.powsybl.openrao.raoimpl.result.api.SensitivityResult;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Handles constraints for maximum number od RAs to activate (max-ra), maximum number of TSOs that can activate RAs (max-tso),
 * maximum number of RAs per TSO (max-ra-per-tso), maximum number of PSTs per TSO (max-pst-per-tso) and
 * maximum number of elementary actions per TSO (max-elementary-actions-per-tso).
 * Beware: this introduces binary variables to define if an RA is used.
 *
 * @author Peter Mitri {@literal <peter.mitri at rte-france.com>}
 */
public class RaUsageLimitsFiller implements ProblemFiller {

    private final Map<State, Set<RangeAction<?>>> rangeActions;
    private final RangeActionSetpointResult prePerimeterRangeActionSetpoints;
    private final RangeActionLimitationParameters rangeActionLimitationParameters;
    private final boolean arePstSetpointsApproximated;
    private static final double RANGE_ACTION_SETPOINT_EPSILON = 1e-4;
    private final boolean costOptimization;
    // The PST tap variables only exist from the first MIP iteration (the first solve is continuous): the constraints
    // which need them are built at that time
    private boolean maxElementaryActionsConstraintsBuilt = false;

    public RaUsageLimitsFiller(Map<State, Set<RangeAction<?>>> rangeActions,
                               RangeActionSetpointResult prePerimeterRangeActionSetpoints,
                               RangeActionLimitationParameters rangeActionLimitationParameters,
                               boolean arePstSetpointsApproximated,
                               boolean costOptimization) {
        this.rangeActions = rangeActions;
        this.prePerimeterRangeActionSetpoints = prePerimeterRangeActionSetpoints;
        this.rangeActionLimitationParameters = rangeActionLimitationParameters;
        this.arePstSetpointsApproximated = arePstSetpointsApproximated;
        this.costOptimization = costOptimization;
    }

    @Override
    public void fill(LinearProblem linearProblem, FlowResult flowResult, SensitivityResult sensitivityResult, RangeActionActivationResult rangeActionActivationResult) {
        maxElementaryActionsConstraintsBuilt = false;

        List<Map.Entry<State, Set<RangeAction<?>>>> sortedEntries = rangeActions.entrySet().stream()
            .sorted(Comparator.comparingInt(entry -> entry.getKey().getInstant().getOrder()))
            .collect(Collectors.toList());

        for (Map.Entry<State, Set<RangeAction<?>>> entry : sortedEntries) {
            State state = entry.getKey();
            Set<RangeAction<?>> rangeActionSet = entry.getValue();
            if (!rangeActionLimitationParameters.areRangeActionLimitedForState(state)) {
                continue;
            }
            // if cost optimization, variation variables are already defined
            rangeActionSet.forEach(ra -> buildIsVariationVariableAndConstraints(linearProblem, ra, state));

            if (rangeActionLimitationParameters.getMaxRangeActions(state) != null) {
                addMaxRaConstraint(linearProblem, state);
            }
            if (!rangeActionLimitationParameters.getMaxRangeActionPerTso(state).isEmpty()) {
                addMaxRaPerTsoConstraint(linearProblem, state);
            }
            if (!rangeActionLimitationParameters.getMaxPstPerTso(state).isEmpty()) {
                addMaxPstPerTsoConstraint(linearProblem, state);
            }
            // the max elementary actions constraints need the PST tap variables: see updateBetweenMipIteration
        }
    }

    private void buildMaxElementaryActionsConstraints(LinearProblem linearProblem) {
        rangeActions.keySet().stream()
            .sorted(Comparator.comparingInt(state -> state.getInstant().getOrder()))
            .filter(rangeActionLimitationParameters::areRangeActionLimitedForState)
            .filter(state -> !rangeActionLimitationParameters.getMaxElementaryActionsPerTso(state).isEmpty())
            .forEach(state -> addMaxElementaryActionsPerTsoConstraint(linearProblem, state));
        maxElementaryActionsConstraintsBuilt = true;
    }

    /**
     * if state is preventive, just consider the preventive state
     *
     * if state is curative, to be able to handle 2P in multi-curative we need to consider the given state
     * as well as all the previous curative states sharing the same contingency present in this.rangeActions.
     * (note. if we are not in 2P this.rangeActions only contain the rangeActions available for a given state)
     *
     * @param state the reference state used to filter curative states by
     *              contingency and temporal order
     * @return a map of states mapped to their available range actions
     */
    Map<State, Set<RangeAction<?>>> getAllRangeActionOfStateToConsider(State state) {

        if (state.getInstant().isCurative()) {
            return rangeActions.entrySet().stream()
                .filter(entry -> entry.getKey().getInstant().isCurative())
                .filter(entry -> !entry.getKey().getInstant().comesAfter(state.getInstant())) // comes before or same instant
                .filter(entry -> entry.getKey().getContingency().equals(state.getContingency()))
                .collect(Collectors.toMap(
                    Map.Entry::getKey,
                    Map.Entry::getValue
                ));

        } else if (state.getInstant().isPreventive()) {
            return rangeActions.entrySet().stream()
                .filter(entry -> entry.getKey().getInstant().isPreventive())
                .collect(Collectors.toMap(
                    Map.Entry::getKey,
                    Map.Entry::getValue
                ));
        } else {
            throw new OpenRaoException("State " + state + " is neither preventive nor curative.");
        }

    }

    @Override
    public void updateBetweenMipIteration(LinearProblem linearProblem, RangeActionActivationResult rangeActionActivationResult) {
        if (!maxElementaryActionsConstraintsBuilt) {
            buildMaxElementaryActionsConstraints(linearProblem);
        }
        rangeActions.forEach((state, rangeActionSet) -> {
            Map<String, Integer> maxElementaryActionsPerTso = rangeActionLimitationParameters.getMaxElementaryActionsPerTso(state);
            Map<String, Set<PstRangeAction>> pstRangeActionsPerTso = new HashMap<>();
            rangeActionSet.stream()
                .filter(PstRangeAction.class::isInstance)
                .filter(rangeAction -> maxElementaryActionsPerTso.containsKey(rangeAction.getOperator()))
                .map(PstRangeAction.class::cast)
                .forEach(pstRangeAction -> pstRangeActionsPerTso.computeIfAbsent(pstRangeAction.getOperator(), tso -> new HashSet<>()).add(pstRangeAction));
        });
    }

    private double getAverageAbsoluteTapToAngleConversionFactor(PstRangeAction pstRangeAction) {
        int minTap = pstRangeAction.getTapToAngleConversionMap().keySet().stream().min(Integer::compareTo).orElseThrow();
        int maxTap = pstRangeAction.getTapToAngleConversionMap().keySet().stream().max(Integer::compareTo).orElseThrow();
        double minAngle = pstRangeAction.getTapToAngleConversionMap().values().stream().min(Double::compareTo).orElseThrow();
        double maxAngle = pstRangeAction.getTapToAngleConversionMap().values().stream().max(Double::compareTo).orElseThrow();
        return Math.abs((maxAngle - minAngle) / (maxTap - minTap));
    }

    /**
     * Get relaxation term to add to correct the initial setpoint, to ensure problem feasibility depending on the approximations.
     * If PSTs are modelled with approximate integers, make sure that the initial setpoint is feasible (it should be at
     * a distance smaller than 0.3 * getAverageAbsoluteTapToAngleConversionFactor from a feasible setpoint in the MIP)
     */
    private double getInitialSetpointRelaxation(RangeAction<?> rangeAction) {
        if (rangeAction instanceof PstRangeAction pstRangeAction && arePstSetpointsApproximated) {
            // The BestTapFinder is accurate at 35% of the setpoint difference between 2 taps. Using 30% here to be safe.
            return 0.3 * getAverageAbsoluteTapToAngleConversionFactor(pstRangeAction);
        } else {
            return RANGE_ACTION_SETPOINT_EPSILON;
        }
    }

    private void buildIsVariationVariableAndConstraints(LinearProblem linearProblem, RangeAction<?> rangeAction, State state) {
        if (!costOptimization) {
            OpenRaoMPVariable isVariationVariable = linearProblem.addRangeActionVariationBinary(rangeAction, state);

            OpenRaoMPVariable upwardVariationVariable = linearProblem.getRangeActionVariationVariable(rangeAction, state, LinearProblem.VariationDirectionExtension.UPWARD);
            OpenRaoMPVariable downwardVariationVariable = linearProblem.getRangeActionVariationVariable(rangeAction, state, LinearProblem.VariationDirectionExtension.DOWNWARD);

            double initialSetpointRelaxation = getInitialSetpointRelaxation(rangeAction);

            // range action absolute variation <= isVariationVariable * (max setpoint - min setpoint) + initialSetpointRelaxation
            // RANGE_ACTION_SETPOINT_EPSILON is used to mitigate rounding issues, ensuring that the maximum setpoint is feasible
            // initialSetpointRelaxation is used to ensure that the initial setpoint is feasible
            OpenRaoMPConstraint constraint = linearProblem.addIsVariationConstraint(-linearProblem.infinity(), initialSetpointRelaxation, rangeAction, state);
            constraint.setCoefficient(upwardVariationVariable, 1);
            constraint.setCoefficient(downwardVariationVariable, 1);
            double initialSetpoint = prePerimeterRangeActionSetpoints.getSetpoint(rangeAction);
            constraint.setCoefficient(
                isVariationVariable,
                -(rangeAction.getMaxAdmissibleSetpoint(initialSetpoint) + RANGE_ACTION_SETPOINT_EPSILON - rangeAction.getMinAdmissibleSetpoint(initialSetpoint))
            );
        }
    }

    /**
     * Add constraint to limit the number of remedial action that can be activated
     *
     * @param linearProblem
     * @param state
     */
    private void addMaxRaConstraint(LinearProblem linearProblem, State state) {

        Integer maxRa = rangeActionLimitationParameters.getMaxRangeActions(state);
        Map<State, Set<RangeAction<?>>> stateAndRangeActionsToConsider = getAllRangeActionOfStateToConsider(state);

        int numberOfRas = stateAndRangeActionsToConsider.values().stream().mapToInt(Set::size).sum();

        if (maxRa == null || maxRa >= numberOfRas) {
            return;
        }

        OpenRaoMPConstraint maxRaConstraint = linearProblem.addMaxRaConstraint(0, maxRa, state);

        // if the state is curative, we want to be able to handle the cumulative effect of the max ra usage limit in 2P
        stateAndRangeActionsToConsider.forEach((state1, raSet) -> {
            if (rangeActionLimitationParameters.getMaxRangeActions(state1) != null) {
                raSet.forEach(ra -> {
                    OpenRaoMPVariable isVariationVariable = linearProblem.getRangeActionVariationBinary(ra, state1);
                    maxRaConstraint.setCoefficient(isVariationVariable, 1);
                });
            }
            }
        );
    }

    private void addMaxRaPerTsoConstraint(LinearProblem linearProblem, State state) {
        Map<String, Integer> maxRaPerTso = rangeActionLimitationParameters.getMaxRangeActionPerTso(state);
        Map<State, Set<RangeAction<?>>> stateAndRangeActionsToConsider = getAllRangeActionOfStateToConsider(state);

        if (maxRaPerTso.isEmpty()) {
            return;
        }

        maxRaPerTso.forEach((tso, maxRaForTso) -> {
            OpenRaoMPConstraint maxRaPerTsoConstraint = linearProblem.addMaxRaPerTsoConstraint(0, maxRaForTso, tso, state);
            stateAndRangeActionsToConsider
                .forEach((state1, raSet) -> {
                    if (rangeActionLimitationParameters.getMaxRangeActionPerTso(state1).containsKey(tso)) {
                        raSet.stream().filter(ra -> tso.equals(ra.getOperator()))
                            .forEach(ra -> maxRaPerTsoConstraint.setCoefficient(linearProblem.getRangeActionVariationBinary(ra, state1), 1));
                    }
                });
        });
    }

    /**
     * Add constraint to limit the number of PSTs per TSO in a state
     *
     * @param linearProblem
     * @param state
     */
    private void addMaxPstPerTsoConstraint(LinearProblem linearProblem, State state) {
        Map<String, Integer> maxPstPerTso = rangeActionLimitationParameters.getMaxPstPerTso(state);
        Map<State, Set<RangeAction<?>>> stateAndRangeActionsToConsider = getAllRangeActionOfStateToConsider(state);

        if (maxPstPerTso == null) {
            return;
        }
        maxPstPerTso.forEach((tso, maxPstForTso) -> {
            OpenRaoMPConstraint maxPstPerTsoConstraint = linearProblem.addMaxPstPerTsoConstraint(0, maxPstForTso, tso, state);
            stateAndRangeActionsToConsider.forEach((state1, raSet) -> {
                if (rangeActionLimitationParameters.getMaxPstPerTso(state1).containsKey(tso)) {
                    raSet.stream().filter(ra -> ra instanceof PstRangeAction && tso.equals(ra.getOperator()))
                        .forEach(ra -> maxPstPerTsoConstraint.setCoefficient(linearProblem.getRangeActionVariationBinary(ra, state1), 1));
                }
            });
        });
    }

    /**
     * Add constraints and variables to limit the number of taps (elementary actions) that can be moved
     * Note: that if pst1 does 0 (initial) -> 2 (curative1) -> 0 (curative 2): the number of elementary action used in curative 2 is considered to be 4.
     *
     * @param linearProblem
     * @param state
     */
    private void addMaxElementaryActionsPerTsoConstraint(LinearProblem linearProblem, State state) {
        Map<String, Integer> maxElementaryActionsPerTso = rangeActionLimitationParameters.getMaxElementaryActionsPerTso(state);
        Map<State, Set<RangeAction<?>>> stateAndRangeActionsToConsider = getAllRangeActionOfStateToConsider(state);

        if (maxElementaryActionsPerTso == null) {
            return;
        }

        for (Map.Entry<String, Integer> maxElementaryActionsForTso : maxElementaryActionsPerTso.entrySet()) {
            String tso = maxElementaryActionsForTso.getKey();
            int maxElementaryActions = maxElementaryActionsForTso.getValue();
            Map<State, Set<PstRangeAction>> pstRangeActionPerStateFromOperator =
                stateAndRangeActionsToConsider.entrySet().stream()
                    .flatMap(entry -> entry.getValue().stream()
                        .filter(PstRangeAction.class::isInstance)
                        .map(PstRangeAction.class::cast)
                        .filter(rangeAction -> tso.equals(rangeAction.getOperator()))
                        .map(pstRangeAction -> Map.entry(entry.getKey(), pstRangeAction)))
                    .collect(Collectors.groupingBy(
                        Map.Entry::getKey,
                        Collectors.mapping(Map.Entry::getValue, Collectors.toSet())
                    ));

            if (!pstRangeActionPerStateFromOperator.values().stream().allMatch(Set::isEmpty)) {
                OpenRaoMPConstraint maxElementaryActionsConstraint = linearProblem.addTsoMaxElementaryActionsConstraint(0, maxElementaryActions, tso, state);
                pstRangeActionPerStateFromOperator.forEach((state1, pstSet) ->
                    pstSet.forEach(pstRangeAction -> {
                        // The total variation of a PST at a previous instant is considered if:
                        // - the previous instant was under a max-elementary-action-constraint
                        // - said PST is considered during the studied instant
                        // (we need the total variation at all previous instants of the same kind to properly define the max elementary action constraint)
                        if (stateAndRangeActionsToConsider.get(state).contains(pstRangeAction) || rangeActionLimitationParameters.getMaxElementaryActionsPerTso(state1).containsKey(tso)) {
                            OpenRaoMPVariable totalPstRangeActionTapUpwardVariationVariable = linearProblem.getTotalPstRangeActionTapVariationVariable(
                                pstRangeAction,
                                state1,
                                LinearProblem.VariationDirectionExtension.UPWARD
                            );
                            OpenRaoMPVariable totalPstRangeActionTapDownwardVariationVariable = linearProblem.getTotalPstRangeActionTapVariationVariable(
                                pstRangeAction,
                                state1,
                                LinearProblem.VariationDirectionExtension.DOWNWARD
                            );
                            maxElementaryActionsConstraint.setCoefficient(totalPstRangeActionTapUpwardVariationVariable, 1);
                            maxElementaryActionsConstraint.setCoefficient(totalPstRangeActionTapDownwardVariationVariable, 1);
                        }
                    })
                );
            }
        }
    }
}
