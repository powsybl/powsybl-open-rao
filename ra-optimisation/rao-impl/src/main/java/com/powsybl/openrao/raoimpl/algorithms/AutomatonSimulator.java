/*
 * Copyright (c) 2022, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.algorithms;

import com.powsybl.action.HvdcAction;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.TwoSides;
import com.powsybl.openrao.commons.Unit;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.Identifiable;
import com.powsybl.openrao.data.crac.api.RemedialAction;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.cnec.FlowCnec;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.api.rangeaction.HvdcRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.PstRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.openrao.data.crac.api.usagerule.OnContingencyState;
import com.powsybl.openrao.data.crac.api.usagerule.OnInstant;
import com.powsybl.openrao.data.raoresult.api.ComputationStatus;
import com.powsybl.openrao.raoapi.parameters.RaoParameters;
import com.powsybl.openrao.raoimpl.commons.LogicalNetworkState;
import com.powsybl.openrao.raoimpl.commons.RaoUtil;
import com.powsybl.openrao.raoimpl.commons.ToolProvider;
import com.powsybl.openrao.raoimpl.commons.objectivefunction.ObjectiveFunction;
import com.powsybl.openrao.raoimpl.reports.AutomatonSimulatorReports;
import com.powsybl.openrao.raoimpl.reports.MostLimitingElementsReports;
import com.powsybl.openrao.raoimpl.reports.OptimizationSummaryReports;
import com.powsybl.openrao.raoimpl.result.api.*;
import com.powsybl.openrao.raoimpl.result.impl.*;
import org.apache.commons.lang3.tuple.Pair;
import java.util.*;
import java.util.stream.Collectors;
import static com.powsybl.openrao.commons.logs.OpenRaoLoggerProvider.TECHNICAL_LOGS;
import static com.powsybl.openrao.raoapi.parameters.extensions.LoadFlowAndSensitivityParameters.getLoadFlowProvider;
import static com.powsybl.openrao.raoapi.parameters.extensions.LoadFlowAndSensitivityParameters.getSensitivityWithLoadFlowParameters;
import static com.powsybl.openrao.raoimpl.commons.HvdcUtils.getHvdcRangeActionsOnHvdcLineInAcEmulation;
import static com.powsybl.openrao.raoimpl.commons.HvdcUtils.runLoadFlowAndUpdateHvdcActivePowerSetpoint;
import static com.powsybl.openrao.raoimpl.commons.RaoUtil.getFlowUnit;

/**
 * Automaton simulator
 * Simulates the behavior of topological and range automatons
 *
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 * @author Peter Mitri {@literal <peter.mitri at rte-france.com>}
 * @author Godelaine de Montmorillon {@literal <godelaine.demontmorillon at rte-france.com>}
 */
public final class AutomatonSimulator {
    public static final double SENSI_UNDER_ESTIMATOR_MIN = 0.5;
    private static final double DOUBLE_NON_NULL = 1e-12;
    private static final int MAX_NUMBER_OF_SENSI_IN_AUTO_SETPOINT_SHIFT = 10;
    private static final double SENSI_UNDER_ESTIMATOR_DECREMENT = 0.15;
    private static final int DEFAULT_SPEED = 0;

    private final Crac crac;
    private final RaoParameters raoParameters;
    private final Unit flowUnit;
    private final ToolProvider toolProvider;
    private final FlowResult initialFlowResult;
    private final PrePerimeterResult prePerimeterSensitivityOutput;
    // state of the network before the automatons, i.e. the one on which prePerimeterSensitivityOutput has been computed
    private final LogicalNetworkState preAutomatonsNetworkState;
    private final Set<String> operatorsNotSharingCras;
    private final int numberLoggedElementsDuringRao;
    private final ReportNode reportNode;

    public AutomatonSimulator(final Crac crac,
                              final RaoParameters raoParameters,
                              final ToolProvider toolProvider,
                              final FlowResult initialFlowResult,
                              final PrePerimeterResult prePerimeterSensitivityOutput,
                              final LogicalNetworkState preAutomatonsNetworkState,
                              final Set<String> operatorsNotSharingCras,
                              final int numberLoggedElementsDuringRao,
                              final ReportNode reportNode) {
        this.crac = crac;
        this.raoParameters = raoParameters;
        this.flowUnit = getFlowUnit(raoParameters);
        this.toolProvider = toolProvider;
        this.initialFlowResult = initialFlowResult;
        this.prePerimeterSensitivityOutput = prePerimeterSensitivityOutput;
        this.preAutomatonsNetworkState = preAutomatonsNetworkState;
        this.operatorsNotSharingCras = operatorsNotSharingCras;
        this.numberLoggedElementsDuringRao = numberLoggedElementsDuringRao;
        this.reportNode = reportNode;
    }

    public static Map<RangeAction<?>, Double> getRangeActionsAndTheirTapsAppliedOnState(OptimizationResult optimizationResult, State state) {
        Set<RangeAction<?>> setActivatedRangeActions = optimizationResult.getActivatedRangeActions(state);
        Map<RangeAction<?>, Double> allRangeActions = new HashMap<>();
        setActivatedRangeActions.stream()
            .filter(PstRangeAction.class::isInstance)
            .map(PstRangeAction.class::cast)
            .forEach(pstRangeAction -> allRangeActions.put(pstRangeAction, (double) optimizationResult.getOptimizedTap(pstRangeAction, state)));
        setActivatedRangeActions.stream()
            .filter(ra -> !(ra instanceof PstRangeAction))
            .forEach(rangeAction -> allRangeActions.put(rangeAction, optimizationResult.getOptimizedSetpoint(rangeAction, state)));
        return allRangeActions;
    }

    /**
     * This function checks that the group of aligned range actions :
     * - contains same type range actions (PST, HVDC, or other) : all-or-none principle
     * - contains range actions that are all available at AUTO instant.
     * Returns true if checks are valid.
     */
    static boolean checkAlignedRangeActions(List<RangeAction<?>> alignedRa, List<RangeAction<?>> rangeActionsOrderedBySpeed, ReportNode simulationReportNode) {
        if (alignedRa.size() == 1) {
            // nothing to check
            return true;
        }
        // Ignore aligned range actions with heterogeneous types
        if (alignedRa.stream().map(Object::getClass).distinct().count() > 1) {
            AutomatonSimulatorReports.reportHeterogenousRangeActionGroupTypes(simulationReportNode, alignedRa.getFirst().getGroupId().orElseThrow());
            return false;
        }
        // Ignore aligned range actions when one element of the group is not available at AUTO instant
        if (alignedRa.stream().anyMatch(aRa -> !rangeActionsOrderedBySpeed.contains(aRa))) {
            AutomatonSimulatorReports.reportRangeActionGroupNotAllAvailableAtAutoInstant(simulationReportNode, alignedRa.getFirst().getGroupId().orElseThrow());
            return false;
        }
        return true;
    }

    /**
     * Disables AC emulation on a given HVDC line by applying the corresponding deactivation action,
     * updates the topo simulation result by adding said network action
     */
    public static void disableAcEmulationAndSetHvdcActivePowerSetpoint(final Network network,
                                                                       final Crac crac,
                                                                       final AutomatonSimulator.TopoAutomatonSimulationResult topoSimulationResult,
                                                                       final String hvdcLineId,
                                                                       final double activePowerSetpoint,
                                                                       final ReportNode reportNode) {
        TECHNICAL_LOGS.debug("Disabling HvdcAngleDroopActivePowerControl on HVDC line {}", hvdcLineId, activePowerSetpoint);
        // get AC emulation deactivation network action that acts on hvdc line
        NetworkAction acEmulationDeactivationAction = getAcEmulationDeactivationNetworkActionOnHvdcLine(crac, hvdcLineId, reportNode);
        // the action is not applied on the network: the state of the network keeps track of it
        // add network action to topoSimulationResult !
        topoSimulationResult.addActivatedNetworkActions(Set.of(acEmulationDeactivationAction));
    }

    /**
     * Retrieves the AC emulation deactivation {@link NetworkAction} (An AC emulation network action is a network action with only AcEmulationDeactivationAction elementary action)
     * associated with a specific HVDC line
     * from the given {@link Crac} instance. The method works as follows:
     * <ul>
     *     <li>It filters the set of all network actions in the CRAC to find those whose associated network elements
     *     match exactly the provided HVDC line ID.</li>
     *     <li>It further restricts the selection to actions composed exclusively of {@link HvdcAction} elementary actions.</li>
     *     <li>There should only be one acEmulationDeactivationAction per HVDC line; if not, it logs a warning.</li>
     * </ul>d
     */
    private static NetworkAction getAcEmulationDeactivationNetworkActionOnHvdcLine(final Crac crac, final String hvdcLineId, final ReportNode reportNode) {
        Set<NetworkAction> acEmulationDeactivationActionsOnHvdcLine = crac.getNetworkActions().stream()
            .filter(ra -> ra.getNetworkElementsIds().equals(Set.of(hvdcLineId)))
            .filter(ra -> ra.getElementaryActions().stream()
                .allMatch(ea -> ea instanceof HvdcAction)).collect(Collectors.toSet());

        if (acEmulationDeactivationActionsOnHvdcLine.size() != 1) {
            AutomatonSimulatorReports.reportFoundMoreAcEmulationDeactivationActionThanExpected(reportNode, hvdcLineId, acEmulationDeactivationActionsOnHvdcLine.size());
        }

        return acEmulationDeactivationActionsOnHvdcLine.iterator().next();
    }

    private static void applyAllRangeActions(List<RangeAction<?>> alignedRangeActions, Network network, double optimalSetpoint, Map<RangeAction<?>, Double> activatedRangeActionsWithSetpoint) {
        for (RangeAction<?> rangeAction : alignedRangeActions) {
            // the set-point is not applied on the network: the state of the network keeps track of it
            activatedRangeActionsWithSetpoint.put(rangeAction, optimalSetpoint);
        }
    }

    /**
     * Computes the signum of a value evolution "newValue - oldValue"
     * If the evolution is smaller than 1e-6 in absolute value, it returns 0
     * If the double signum is smaller than 1e-6 in absolute value, it returns 0
     * Else, it returns 1 if evolution is positive, -1 if evolution is negative
     */
    private static int safeDiffSignum(double newValue, double oldValue) {
        if (Math.abs(newValue - oldValue) < 1e-6) {
            return 0;
        }
        double signum = Math.signum(newValue - oldValue);
        if (Math.abs(signum) < 1e-6) {
            return 0;
        }
        if (signum > 0) {
            return 1;
        }
        return -1;
    }

    /**
     * This function converts angleToBeRounded in the angle corresponding to the first tap
     * after angleToBeRounded in the direction opposite of initialAngle.
     */
    static Double roundUpAngleToTapWrtInitialSetpoint(PstRangeAction rangeAction, double angleToBeRounded, double initialAngle) {
        double direction = safeDiffSignum(angleToBeRounded, initialAngle);
        if (direction > 0) {
            Optional<Double> roundedAngle = rangeAction.getTapToAngleConversionMap().values().stream().filter(angle -> angle >= angleToBeRounded).min(Double::compareTo);
            if (roundedAngle.isPresent()) {
                return roundedAngle.get();
            }
        } else if (direction < 0) {
            Optional<Double> roundedAngle = rangeAction.getTapToAngleConversionMap().values().stream().filter(angle -> angle <= angleToBeRounded).max(Double::compareTo);
            if (roundedAngle.isPresent()) {
                return roundedAngle.get();
            }
        }
        // else, min or max was not found or angleToBeRounded = initialAngle. Return closest tap :
        return rangeAction.getTapToAngleConversionMap().get(rangeAction.convertAngleToTap(angleToBeRounded));
    }

    private static RemedialActionActivationResult buildRemedialActionActivationResult(TopoAutomatonSimulationResult topoSimulationResult,
                                                                                      RangeAutomatonSimulationResult rangeAutomatonSimulationResult,
                                                                                      State automatonState) {
        Set<NetworkAction> allAppliedNetworkActions = new HashSet<>(topoSimulationResult.getActivatedNetworkActions());
        return new RemedialActionActivationResultImpl(
            buildRangeActionActivationResult(rangeAutomatonSimulationResult, automatonState),
            new NetworkActionsResultImpl(Map.of(automatonState, allAppliedNetworkActions))
        );
    }

    private static RangeActionActivationResult buildRangeActionActivationResult(RangeAutomatonSimulationResult rangeAutomatonSimulationResult, State optimizedState) {
        RangeActionActivationResultImpl rangeActionActivationResult = new RangeActionActivationResultImpl(
            new RangeActionSetpointResultImpl(rangeAutomatonSimulationResult.rangeActionsWithInitialSetpoint()));
        rangeAutomatonSimulationResult.rangeActionsWithSetpoint().forEach((rangeAction, setPoint) ->
            rangeActionActivationResult.putResult(rangeAction, optimizedState, setPoint));
        return rangeActionActivationResult;
    }

    /**
     * This function simulates automatons at AUTO instant, by order of speed.
     * Automatons are gathered by speed and sorted from the fastest to the slowest.
     * Batches are then simulated speed-wise, applying topological automatons first, then range actions.
     * Returns an AutomatonPerimeterResult
     */
    AutomatonPerimeterResultImpl simulateAutomatonState(State automatonState, Set<State> curativeStates, Network network) {
        final ReportNode simulationReportNode = AutomatonSimulatorReports.reportOptimizingAutomatonState(reportNode, automatonState.getId());

        PrePerimeterSensitivityAnalysis preAutoPstOptimizationSensitivityAnalysis = getPreAutoPerimeterSensitivityAnalysis(automatonState, curativeStates);
        // Sensitivity analysis failed :
        if (prePerimeterSensitivityOutput.getSensitivityStatus(automatonState) == ComputationStatus.FAILURE) {
            return createFailedAutomatonPerimeterResult(
                prePerimeterSensitivityOutput,
                prePerimeterSensitivityOutput,
                Set.of(),
                Set.of(),
                Map.of(),
                automatonState,
                "before topological automatons simulation.",
                simulationReportNode
            );
        }

        AutomatonSimulatorReports.reportInitialSituation(simulationReportNode);
        MostLimitingElementsReports.reportTechnicalMostLimitingElements(
            simulationReportNode,
            prePerimeterSensitivityOutput,
            prePerimeterSensitivityOutput,
            Set.of(automatonState),
            raoParameters.getObjectiveFunctionParameters().getType(),
            this.flowUnit,
            numberLoggedElementsDuringRao
        );

        Map<RangeAction<?>, Double> initialSetPoints = new HashMap<>();
        // the set-points before automatons are the ones of the pre-perimeter result, they are not read in the network
        crac.getRangeActions(automatonState).forEach(rangeAction -> initialSetPoints.put(rangeAction, getCurrentSetpoint(rangeAction, Map.of())));

        TopoAutomatonSimulationResult topoSimulationResult = new TopoAutomatonSimulationResult(prePerimeterSensitivityOutput, Set.of());
        RangeAutomatonSimulationResult rangeAutomatonSimulationResult = new RangeAutomatonSimulationResult(prePerimeterSensitivityOutput, Set.of(), initialSetPoints, initialSetPoints);

        for (int speed : getAllSortedSpeeds(automatonState)) {
            AutomatonSimulatorReports.reportSimulatingAutomatonBatch(simulationReportNode, speed, automatonState.getId());
            // I) Simulate FORCED topological automatons
            topoSimulationResult = simulateTopologicalAutomatons(
                automatonState,
                network,
                preAutoPstOptimizationSensitivityAnalysis,
                speed,
                topoSimulationResult.getActivatedNetworkActions(),
                rangeAutomatonSimulationResult.perimeterResult(),
                rangeAutomatonSimulationResult.rangeActionsWithSetpoint(),
                simulationReportNode
            );

            // Sensitivity analysis failed :
            if (topoSimulationResult.getPerimeterResult().getSensitivityStatus(automatonState) == ComputationStatus.FAILURE) {
                return createFailedAutomatonPerimeterResult(
                    rangeAutomatonSimulationResult.perimeterResult(),
                    topoSimulationResult.getPerimeterResult(),
                    topoSimulationResult.getActivatedNetworkActions(),
                    rangeAutomatonSimulationResult.activatedRangeActions(),
                    rangeAutomatonSimulationResult.rangeActionsWithSetpoint(),
                    automatonState,
                    "after topological automatons simulation for speed %s.".formatted(speed),
                    simulationReportNode
                );
            }

            // II) Simulate range actions
            rangeAutomatonSimulationResult = simulateRangeAutomatons(
                automatonState,
                curativeStates,
                network,
                preAutoPstOptimizationSensitivityAnalysis,
                topoSimulationResult.getPerimeterResult(),
                speed,
                rangeAutomatonSimulationResult.activatedRangeActions(),
                initialSetPoints,
                rangeAutomatonSimulationResult.rangeActionsWithSetpoint(),
                topoSimulationResult,
                simulationReportNode
            );

            // Sensitivity analysis failed :
            if (rangeAutomatonSimulationResult.perimeterResult().getSensitivityStatus(automatonState) == ComputationStatus.FAILURE) {
                return createFailedAutomatonPerimeterResult(
                    topoSimulationResult.getPerimeterResult(),
                    rangeAutomatonSimulationResult.perimeterResult(),
                    topoSimulationResult.getActivatedNetworkActions(),
                    rangeAutomatonSimulationResult.activatedRangeActions(),
                    rangeAutomatonSimulationResult.rangeActionsWithSetpoint(),
                    automatonState,
                    "after range automatons simulation for speed %s.".formatted(speed),
                    simulationReportNode
                );
            }
        }

        // Build and return optimization result
        RemedialActionActivationResult remedialActionActivationResult = buildRemedialActionActivationResult(topoSimulationResult, rangeAutomatonSimulationResult, automatonState);
        PrePerimeterResult prePerimeterResultForOptimizedState = buildPrePerimeterResultForOptimizedState(
            rangeAutomatonSimulationResult,
            automatonState,
            remedialActionActivationResult,
            simulationReportNode
        );
        Map<RangeAction<?>, Double> rangeActionsWithSetpoint = rangeAutomatonSimulationResult.rangeActionsWithSetpoint();
        prePerimeterResultForOptimizedState.getRangeActionSetpointResult().getRangeActions()
            .forEach(ra -> rangeActionsWithSetpoint.putIfAbsent(ra, prePerimeterResultForOptimizedState.getSetpoint(ra)));
        AutomatonPerimeterResultImpl automatonPerimeterResultImpl = new AutomatonPerimeterResultImpl(
            topoSimulationResult.getPerimeterResult(),
            prePerimeterResultForOptimizedState,
            topoSimulationResult.getActivatedNetworkActions(),
            rangeAutomatonSimulationResult.activatedRangeActions(),
            rangeActionsWithSetpoint,
            automatonState);
        AutomatonSimulatorReports.reportAutomatonStateOptimized(simulationReportNode, automatonState.getId());
        OptimizationSummaryReports.reportOptimizationSummary(
            simulationReportNode,
            automatonState,
            automatonPerimeterResultImpl.getActivatedNetworkActions(),
            getRangeActionsAndTheirTapsAppliedOnState(automatonPerimeterResultImpl, automatonState),
            null,
            automatonPerimeterResultImpl
        );
        return automatonPerimeterResultImpl;
    }

    private List<Integer> getAllSortedSpeeds(State automatonState) {
        Set<Integer> automatonSpeeds = crac.getRangeActions(automatonState).stream().map(this::getSpeed).collect(Collectors.toSet());
        automatonSpeeds.addAll(crac.getNetworkActions(automatonState).stream().map(this::getSpeed).collect(Collectors.toSet()));
        return automatonSpeeds.stream().sorted().toList();
    }

    private int getSpeed(RemedialAction<?> remedialAction) {
        return remedialAction.getSpeed().orElse(DEFAULT_SPEED);
    }

    private PrePerimeterSensitivityAnalysis getPreAutoPerimeterSensitivityAnalysis(State automatonState, Set<State> curativeStates) {
        Set<FlowCnec> flowCnecsInSensi = crac.getFlowCnecs(automatonState);
        Set<RangeAction<?>> rangeActionsInSensi = new HashSet<>(crac.getRangeActions(automatonState));
        for (State curativeState : curativeStates) {
            flowCnecsInSensi.addAll(crac.getFlowCnecs(curativeState));
            rangeActionsInSensi.addAll(crac.getRangeActions(curativeState));
        }
        return new PrePerimeterSensitivityAnalysis(crac, flowCnecsInSensi, rangeActionsInSensi, raoParameters, toolProvider, false);
    }

    private AutomatonPerimeterResultImpl createFailedAutomatonPerimeterResult(PrePerimeterResult preAutomatonSensitivityAnalysisOutput,
                                                                              PrePerimeterResult postAutomatonSensitivityAnalysisOutput,
                                                                              Set<NetworkAction> activatedNetworkActions,
                                                                              Set<RangeAction<?>> activatedRangeActions,
                                                                              Map<RangeAction<?>, Double> rangeActionsWithSetPoint,
                                                                              State automatonState,
                                                                              String failDescription,
                                                                              ReportNode simulationReportNode) {
        AutomatonPerimeterResultImpl failedAutomatonPerimeterResultImpl = new AutomatonPerimeterResultImpl(
            preAutomatonSensitivityAnalysisOutput,
            postAutomatonSensitivityAnalysisOutput,
            activatedNetworkActions,
            activatedRangeActions,
            rangeActionsWithSetPoint,
            automatonState);
        AutomatonSimulatorReports.reportAutomatonSimulationFailedRangeActionSensitivityComputation(simulationReportNode, automatonState.getId(), failDescription);
        AutomatonSimulatorReports.reportFailedOptimizationSummary(
            simulationReportNode,
            automatonState,
            failedAutomatonPerimeterResultImpl.getActivatedNetworkActions(),
            getRangeActionsAndTheirTapsAppliedOnState(failedAutomatonPerimeterResultImpl, automatonState)
        );
        return failedAutomatonPerimeterResultImpl;
    }

    /**
     * This function simulates topological automatons.
     * Returns a pair of :
     * -- a PrePerimeterResult : a new sensitivity analysis is run after having applied the topological automatons,
     * -- and the set of applied network actions.
     */
    TopoAutomatonSimulationResult simulateTopologicalAutomatons(State automatonState,
                                                                Network network,
                                                                PrePerimeterSensitivityAnalysis preAutoPstOptimizationSensitivityAnalysis,
                                                                int speed, Set<NetworkAction> previouslyActivatedTopologicalAutomatons,
                                                                PrePerimeterResult preAutomatonsPerimeterResult,
                                                                Map<RangeAction<?>, Double> setPoints,
                                                                final ReportNode simulationReportNode) {
        // state of the network before this batch of topological automatons (it is not read in the network)
        LogicalNetworkState currentState = getCurrentState(previouslyActivatedTopologicalAutomatons, setPoints);
        // -- Apply network actions
        // -- First get forced network actions: except for AC emulation deactivation network actions, it will be deactivated when the range action is optimized.
        Set<FlowCnec> flowCnecs = crac.getFlowCnecs(automatonState);
        Set<NetworkAction> appliedNetworkActions = new HashSet<>();
        crac.getNetworkActions(automatonState).stream()
            .filter(ra -> !ra.getElementaryActions().stream().allMatch(action -> action instanceof HvdcAction))
            .filter(ra -> RaoUtil.canRemedialActionBeUsed(ra, automatonState, preAutomatonsPerimeterResult, flowCnecs, network, raoParameters))
            .filter(ra -> getSpeed(ra) == speed)
            .forEach(networkAction -> {
                if (hasImpact(networkAction, currentState, network)) {
                    appliedNetworkActions.add(networkAction);
                } else {
                    AutomatonSimulatorReports.reportAutomatonSkipped(simulationReportNode, networkAction.getId(), networkAction.getName());
                }
            });

        if (appliedNetworkActions.isEmpty()) {
            return new TopoAutomatonSimulationResult(preAutomatonsPerimeterResult, previouslyActivatedTopologicalAutomatons);
        }

        // -- Apply
        appliedNetworkActions.forEach(na -> {
            // the automaton is not applied on the network: the state of the network keeps track of it
            TECHNICAL_LOGS.debug("Activating automaton {} - {}.", na.getId(), na.getName());
        });

        Set<NetworkAction> allAppliedAutomatons = new HashSet<>(previouslyActivatedTopologicalAutomatons);
        allAppliedAutomatons.addAll(appliedNetworkActions);

        // -- Sensitivity analysis must be run to evaluate available auto range actions
        // -- If network actions have been applied, run sensitivity :
        PrePerimeterResult automatonRangeActionOptimizationSensitivityAnalysisOutput = preAutomatonsPerimeterResult;
        if (!appliedNetworkActions.isEmpty()) {
            AutomatonSimulatorReports.reportRunSensitivityAnalysisPostApplicationForStateAndSpeed(simulationReportNode, automatonState.getId(), speed);
            automatonRangeActionOptimizationSensitivityAnalysisOutput = preAutoPstOptimizationSensitivityAnalysis.runBasedOnInitialResults(
                network,
                initialFlowResult,
                operatorsNotSharingCras,
                null,
                getCurrentState(allAppliedAutomatons, setPoints),
                simulationReportNode
            );
            if (automatonRangeActionOptimizationSensitivityAnalysisOutput.getSensitivityStatus(automatonState) == ComputationStatus.FAILURE) {
                return new TopoAutomatonSimulationResult(automatonRangeActionOptimizationSensitivityAnalysisOutput, allAppliedAutomatons);
            }
            MostLimitingElementsReports.reportTechnicalMostLimitingElements(
                simulationReportNode,
                automatonRangeActionOptimizationSensitivityAnalysisOutput,
                automatonRangeActionOptimizationSensitivityAnalysisOutput,
                Set.of(automatonState),
                raoParameters.getObjectiveFunctionParameters().getType(),
                this.flowUnit,
                numberLoggedElementsDuringRao
            );
        }

        return new TopoAutomatonSimulationResult(automatonRangeActionOptimizationSensitivityAnalysisOutput, allAppliedAutomatons);
    }

    RangeAutomatonSimulationResult simulateRangeAutomatons(State automatonState,
                                                           Set<State> curativeStates,
                                                           Network network,
                                                           PrePerimeterSensitivityAnalysis preAutoPerimeterSensitivityAnalysis,
                                                           PrePerimeterResult postTopoResult,
                                                           int speed,
                                                           Set<RangeAction<?>> previouslyAppliedRangeAutomatons,
                                                           Map<RangeAction<?>, Double> initialSetPoints,
                                                           Map<RangeAction<?>, Double> setPoints,
                                                           TopoAutomatonSimulationResult topoSimulationResult,
                                                           ReportNode simulationReportNode) {
        PrePerimeterResult finalPostAutoResult = postTopoResult;
        // -- Create groups of aligned range actions
        List<List<RangeAction<?>>> rangeActionsOnAutomatonState = buildRangeActionsGroupsForSpeed(finalPostAutoResult, automatonState, network, speed, simulationReportNode);
        // -- Build AutomatonPerimeterResultImpl objects
        // -- rangeActionsWithSetpoint contains all available automaton range actions
        Map<RangeAction<?>, Double> rangeActionsWithSetpoint = new HashMap<>(setPoints);
        Set<RangeAction<?>> activatedRangeActions = new HashSet<>();

        if (rangeActionsOnAutomatonState.isEmpty()) {
            return new RangeAutomatonSimulationResult(finalPostAutoResult, previouslyAppliedRangeAutomatons, initialSetPoints, rangeActionsWithSetpoint);
        }

        Set<RangeAction<?>> allActivatedRangeAutomatons = new HashSet<>(previouslyAppliedRangeAutomatons);

        // -- Optimize range-action automatons
        for (List<RangeAction<?>> alignedRa : rangeActionsOnAutomatonState) {
            RangeAction<?> availableRa = alignedRa.getFirst();
            Set<FlowCnec> flowCnecs = gatherFlowCnecsForAutoRangeAction(availableRa, automatonState, network);
            // Shift
            RangeAutomatonSimulationResult postShiftResult = shiftRangeActionsUntilFlowCnecsSecure(
                alignedRa,
                flowCnecs,
                network,
                preAutoPerimeterSensitivityAnalysis,
                finalPostAutoResult,
                rangeActionsWithSetpoint,
                automatonState,
                topoSimulationResult,
                simulationReportNode);
            finalPostAutoResult = postShiftResult.perimeterResult();
            activatedRangeActions.addAll(postShiftResult.activatedRangeActions());
            allActivatedRangeAutomatons.addAll(postShiftResult.activatedRangeActions());
            rangeActionsWithSetpoint.putAll(postShiftResult.rangeActionsWithSetpoint());
            if (finalPostAutoResult.getSensitivityStatus(automatonState) == ComputationStatus.FAILURE) {
                return new RangeAutomatonSimulationResult(finalPostAutoResult, allActivatedRangeAutomatons, initialSetPoints, rangeActionsWithSetpoint);
            }
        }

        if (!activatedRangeActions.isEmpty()) {
            finalPostAutoResult = runPostRangeAutomatonsSensitivityComputation(automatonState, curativeStates, network, speed,
                topoSimulationResult.getActivatedNetworkActions(), rangeActionsWithSetpoint, simulationReportNode);
            if (finalPostAutoResult.getSensitivityStatus(automatonState) == ComputationStatus.FAILURE) {
                return new RangeAutomatonSimulationResult(finalPostAutoResult, allActivatedRangeAutomatons, initialSetPoints, rangeActionsWithSetpoint);
            }
            MostLimitingElementsReports.reportTechnicalMostLimitingElements(
                simulationReportNode,
                finalPostAutoResult,
                finalPostAutoResult,
                Set.of(automatonState),
                raoParameters.getObjectiveFunctionParameters().getType(),
                this.flowUnit,
                numberLoggedElementsDuringRao
            );
        }
        return new RangeAutomatonSimulationResult(finalPostAutoResult, allActivatedRangeAutomatons, initialSetPoints, rangeActionsWithSetpoint);
    }

    /**
     * This function gathers the flow cnecs to be considered while shifting range actions,
     * depending on the range action availableRa's usage rule.
     */
    Set<FlowCnec> gatherFlowCnecsForAutoRangeAction(RangeAction<?> availableRa,
                                                    State automatonState,
                                                    Network network) {
        if (availableRa.getUsageRules().stream().filter(usageRule -> usageRule instanceof OnInstant || usageRule instanceof OnContingencyState)
            .anyMatch(usageRule -> usageRule.isDefinedForState(automatonState))) {
            return crac.getFlowCnecs(automatonState);
        } else {
            return availableRa.getFlowCnecsConstrainingUsageRules(crac.getFlowCnecs(automatonState), network, automatonState);
        }
    }

    /**
     * This function sorts groups of aligned range actions by speed.
     */
    List<List<RangeAction<?>>> buildRangeActionsGroupsForSpeed(PrePerimeterResult rangeActionSensitivity, State automatonState, Network network, int speed, ReportNode simulationReportNode) {
        // 1) Get available range actions
        // -- First get forced range actions
        List<RangeAction<?>> availableRangeActions = crac.getRangeActions(automatonState).stream()
            .filter(ra -> RaoUtil.canRemedialActionBeUsed(ra, automatonState, rangeActionSensitivity, crac.getFlowCnecs(), network, raoParameters))
            .filter(ra -> getSpeed(ra) == speed)
            .toList();

        // 2) Gather aligned range actions : they will be simulated simultaneously in one shot
        // -- Create groups of aligned range actions
        List<List<RangeAction<?>>> rangeActionsOnAutomatonState = new ArrayList<>();
        for (RangeAction<?> availableRangeAction : availableRangeActions) {
            if (rangeActionsOnAutomatonState.stream().anyMatch(l -> l.contains(availableRangeAction))) {
                continue;
            }
            // Look for aligned range actions in all range actions : they have the same groupId and should both be available
            Optional<String> groupId = availableRangeAction.getGroupId();
            List<RangeAction<?>> alignedRa;
            if (groupId.isPresent()) {
                alignedRa = crac.getRangeActions().stream()
                    .filter(rangeAction -> groupId.get().equals(rangeAction.getGroupId().orElse(null)))
                    .sorted(Comparator.comparing(RangeAction::getId))
                    .toList();
            } else {
                alignedRa = List.of(availableRangeAction);
            }
            if (!checkAlignedRangeActions(alignedRa, availableRangeActions, simulationReportNode)) {
                continue;
            }
            rangeActionsOnAutomatonState.add(alignedRa);
        }
        return rangeActionsOnAutomatonState;
    }

    /**
     * This functions runs a sensitivity analysis when the remedial actions simulation process is over.
     * The sensitivity analysis is run on curative range actions, to be used at curative instant.
     * This function returns a prePerimeterResult that will be used to build an AutomatonPerimeterResult.
     */
    private PrePerimeterResult runPostRangeAutomatonsSensitivityComputation(State automatonState, Set<State> curativeStates, Network network, int speed,
                                                                            Set<NetworkAction> activatedNetworkActions, Map<RangeAction<?>, Double> setPoints, ReportNode simulationReportNode) {
        // -- Run sensitivity computation before running curative RAO later
        // -- Get curative range actions
        Set<RangeAction<?>> curativeRangeActions = new HashSet<>();
        // Get cnecs
        Set<FlowCnec> flowCnecs = crac.getFlowCnecs(automatonState);
        for (State curativeState : curativeStates) {
            curativeRangeActions.addAll(crac.getRangeActions(curativeState));
            flowCnecs.addAll(crac.getFlowCnecs(curativeState));
        }
        PrePerimeterSensitivityAnalysis prePerimeterSensitivityAnalysis = new PrePerimeterSensitivityAnalysis(
            crac,
            flowCnecs,
            curativeRangeActions,
            raoParameters,
            toolProvider,
            false);

        // Run computation
        AutomatonSimulatorReports.reportRunPostRangeSensitivityAnalysisForStateAndSpeed(simulationReportNode, automatonState.getId(), speed);
        return prePerimeterSensitivityAnalysis.runBasedOnInitialResults(network, initialFlowResult, operatorsNotSharingCras, null,
            getCurrentState(activatedNetworkActions, setPoints), simulationReportNode);
    }

    /**
     * This function disables HvdcAngleDroopActivePowerControl if alignedRA contains HVDC range actions with this control
     * enabled. It sets the active power set-point of the HVDCs to the one computed by the control prior to deactivation.
     * It finally runs a sensitivity analysis after this control has been disabled.
     * It returns the sensitivity analysis result and the HVDC active power set-points that have been set.
     */
    Pair<PrePerimeterResult, Map<HvdcRangeAction, Double>> disableHvdcAngleDroopActivePowerControl(final List<RangeAction<?>> alignedRa,
                                                                                                   final Network network,
                                                                                                   final PrePerimeterSensitivityAnalysis preAutoPerimeterSensitivityAnalysis,
                                                                                                   final PrePerimeterResult prePerimeterSensitivityOutput,
                                                                                                   final Map<RangeAction<?>, Double> setPoints,
                                                                                                   final State automatonState,
                                                                                                   final TopoAutomatonSimulationResult topoSimulationResult,
                                                                                                   final ReportNode simulationReportNode) {

        // Get HVDC range actions affected by AC emulation
        Set<HvdcRangeAction> hvdcRasWithControl =
            getHvdcRangeActionsOnHvdcLineInAcEmulation(alignedRa.stream().filter(HvdcRangeAction.class::isInstance).map(HvdcRangeAction.class::cast).collect(Collectors.toSet()),
                getCurrentState(topoSimulationResult.getActivatedNetworkActions(), setPoints));

        Map<HvdcRangeAction, Double> activePowerSetpoints = new HashMap<>();

        if (!hvdcRasWithControl.isEmpty()) {
            activePowerSetpoints = runLoadFlowAndUpdateHvdcActivePowerSetpoint(
                network,
                automatonState,
                getLoadFlowProvider(raoParameters),
                getSensitivityWithLoadFlowParameters(raoParameters).getLoadFlowParameters(),
                hvdcRasWithControl,
                getCurrentState(topoSimulationResult.getActivatedNetworkActions(), setPoints).getSimulatedRemedialActions(),
                simulationReportNode
            );
        }

        activePowerSetpoints.forEach((ra, activePowerSetpoint) -> {
            disableAcEmulationAndSetHvdcActivePowerSetpoint(network, crac, topoSimulationResult, ra.getNetworkElementId(), activePowerSetpoint, simulationReportNode);
        });

        if (activePowerSetpoints.isEmpty()) {
            // Nothing has changed
            return Pair.of(prePerimeterSensitivityOutput, new HashMap<>());
        }

        // Finally, run a sensitivity analysis to get sensitivity values in DC set-point mode if needed
        AutomatonSimulatorReports.reportRunSensitivityAnalysisAfterDisablingAngleDroopActivePowerControlOnHvdcRa(simulationReportNode);
        Map<RangeAction<?>, Double> setPointsWithHvdcs = new HashMap<>(setPoints);
        setPointsWithHvdcs.putAll(activePowerSetpoints);
        PrePerimeterResult result = preAutoPerimeterSensitivityAnalysis.runBasedOnInitialResults(
            network,
            initialFlowResult,
            operatorsNotSharingCras,
            null,
            getCurrentState(topoSimulationResult.getActivatedNetworkActions(), setPointsWithHvdcs),
            simulationReportNode
        );
        MostLimitingElementsReports.reportTechnicalMostLimitingElements(
            simulationReportNode,
            result,
            result,
            Set.of(automatonState),
            raoParameters.getObjectiveFunctionParameters().getType(),
            this.flowUnit,
            numberLoggedElementsDuringRao
        );

        return Pair.of(result, activePowerSetpoints);
    }

    /**
     * This function shifts alignedRangeAction setpoints until :
     * -- no cnecs with a negative margin remain
     * -- OR setpoints have been shifted as far as possible in one direction
     * -- OR the direction in which the shift is performed switches
     * -- OR too many iterations have been performed
     * After every setpoint shift, a new sensitivity analysis is performed.
     * This function returns a pair of a prePerimeterResult, and a map of activated range actions during the shift, with their
     * newly computed setpoints, both used to compute an AutomatonPerimeterResult.
     */
    RangeAutomatonSimulationResult shiftRangeActionsUntilFlowCnecsSecure(final List<RangeAction<?>> alignedRangeActions,
                                                                         final Set<FlowCnec> flowCnecs,
                                                                         final Network network,
                                                                         final PrePerimeterSensitivityAnalysis preAutoPerimeterSensitivityAnalysis,
                                                                         final PrePerimeterResult prePerimeterSensitivityOutput,
                                                                         final Map<RangeAction<?>, Double> setPoints,
                                                                         final State automatonState,
                                                                         final TopoAutomatonSimulationResult topoSimulationResult,
                                                                         final ReportNode simulationReportNode) {
        // set-points of the range actions, updated each time a range action is shifted: they are never read in the network
        Map<RangeAction<?>, Double> currentSetPoints = new HashMap<>(setPoints);

        Set<Pair<FlowCnec, TwoSides>> flowCnecsToBeExcluded = new HashSet<>();
        PrePerimeterResult automatonRangeActionOptimizationSensitivityAnalysisOutput = prePerimeterSensitivityOutput;
        Map<RangeAction<?>, Double> activatedRangeActionsWithInitialSetpoint = new HashMap<>();
        alignedRangeActions.forEach(rangeAction -> activatedRangeActionsWithInitialSetpoint.put(rangeAction, getCurrentSetpoint(rangeAction, currentSetPoints)));
        Map<RangeAction<?>, Double> activatedRangeActionsWithSetpoint = new HashMap<>();
        List<Pair<FlowCnec, TwoSides>> flowCnecsWithNegativeMargin = getCnecsWithNegativeMarginWithoutExcludedCnecs(
            flowCnecs, flowCnecsToBeExcluded, automatonRangeActionOptimizationSensitivityAnalysisOutput);

        if (alignedRangeActions.stream().allMatch(HvdcRangeAction.class::isInstance) && !flowCnecsWithNegativeMargin.isEmpty()) {
            // Disable HvdcAngleDroopActivePowerControl for HVDC lines, fetch their set-point, re-run sensitivity analysis and fetch new negative margins
            Pair<PrePerimeterResult, Map<HvdcRangeAction, Double>> result = disableHvdcAngleDroopActivePowerControl(
                alignedRangeActions,
                network,
                preAutoPerimeterSensitivityAnalysis,
                automatonRangeActionOptimizationSensitivityAnalysisOutput,
                currentSetPoints,
                automatonState,
                topoSimulationResult,
                simulationReportNode
            );
            automatonRangeActionOptimizationSensitivityAnalysisOutput = result.getLeft();
            activatedRangeActionsWithSetpoint.putAll(result.getRight());
            currentSetPoints.putAll(result.getRight());
            // If sensitivity analysis failed :
            if (automatonRangeActionOptimizationSensitivityAnalysisOutput.getSensitivityStatus(automatonState) == ComputationStatus.FAILURE) {
                return new RangeAutomatonSimulationResult(automatonRangeActionOptimizationSensitivityAnalysisOutput, Collections.emptySet(), Collections.emptyMap(), Collections.emptyMap());
            }
            flowCnecsWithNegativeMargin = getCnecsWithNegativeMarginWithoutExcludedCnecs(flowCnecs, flowCnecsToBeExcluded, automatonRangeActionOptimizationSensitivityAnalysisOutput);
        }

        // -- Define setpoint bounds
        // Aligned range actions have the same setpoint :
        double initialSetpoint = getCurrentSetpoint(alignedRangeActions.getFirst(), currentSetPoints);
        double minSetpoint = alignedRangeActions.stream().map(ra -> ra.getMinAdmissibleSetpoint(initialSetpoint)).max(Double::compareTo).orElseThrow();
        double maxSetpoint = alignedRangeActions.stream().map(ra -> ra.getMaxAdmissibleSetpoint(initialSetpoint)).min(Double::compareTo).orElseThrow();

        int iteration = 0; // security measure
        double direction = 0;
        FlowCnec previouslyShiftedCnec = null;
        double sensitivityUnderestimator = 1;
        while (!flowCnecsWithNegativeMargin.isEmpty()) {
            FlowCnec toBeShiftedCnec = flowCnecsWithNegativeMargin.getFirst().getLeft();

            sensitivityUnderestimator = updateSensitivityUnderestimator(toBeShiftedCnec, previouslyShiftedCnec, sensitivityUnderestimator);

            TwoSides side = flowCnecsWithNegativeMargin.getFirst().getRight();
            double sensitivityValue = computeTotalSensitivityValue(alignedRangeActions, sensitivityUnderestimator, automatonRangeActionOptimizationSensitivityAnalysisOutput, toBeShiftedCnec, side);

            // if sensitivity value is zero, CNEC cannot be secured. move on to the next CNEC with a negative margin
            if (Math.abs(sensitivityValue) < DOUBLE_NON_NULL) {
                flowCnecsToBeExcluded.add(Pair.of(toBeShiftedCnec, side));
                flowCnecsWithNegativeMargin = getCnecsWithNegativeMarginWithoutExcludedCnecs(flowCnecs, flowCnecsToBeExcluded, automatonRangeActionOptimizationSensitivityAnalysisOutput);
                continue;
            }

            // Aligned range actions have the same set-point :
            double currentSetpoint = getCurrentSetpoint(alignedRangeActions.getFirst(), currentSetPoints);
            double cnecFlow = automatonRangeActionOptimizationSensitivityAnalysisOutput.getFlow(toBeShiftedCnec, side, flowUnit);
            double cnecMargin = automatonRangeActionOptimizationSensitivityAnalysisOutput.getMargin(toBeShiftedCnec, side, flowUnit);
            double optimalSetpoint = computeOptimalSetpoint(currentSetpoint, cnecFlow, cnecMargin, sensitivityValue, alignedRangeActions.getFirst(), minSetpoint, maxSetpoint);

            // On first iteration, define direction
            if (iteration == 0) {
                direction = safeDiffSignum(optimalSetpoint, currentSetpoint);
            }
            // Compare direction with previous shift
            // If direction == 0, then the RA is at one of its bounds
            if (direction == 0 || direction != safeDiffSignum(optimalSetpoint, currentSetpoint) || iteration > MAX_NUMBER_OF_SENSI_IN_AUTO_SETPOINT_SHIFT) {
                return new RangeAutomatonSimulationResult(
                    automatonRangeActionOptimizationSensitivityAnalysisOutput,
                    activatedRangeActionsWithSetpoint.keySet(),
                    activatedRangeActionsWithInitialSetpoint,
                    activatedRangeActionsWithSetpoint
                );
            }

            TECHNICAL_LOGS.debug("Shifting set-point from {} to {} on range action(s) {} to secure CNEC {} on side {} (current margin: {} {}).",
                String.format(Locale.ENGLISH, "%.2f", currentSetpoint),
                String.format(Locale.ENGLISH, "%.2f", optimalSetpoint),
                String.join(", ", alignedRangeActions.stream().map(Identifiable::getId).toList()),
                toBeShiftedCnec.getId(),
                side,
                String.format(Locale.ENGLISH, "%.2f", cnecMargin),
                flowUnit.toString());

            applyAllRangeActions(alignedRangeActions, network, optimalSetpoint, activatedRangeActionsWithSetpoint);
            alignedRangeActions.forEach(rangeAction -> currentSetPoints.put(rangeAction, optimalSetpoint));

            automatonRangeActionOptimizationSensitivityAnalysisOutput = preAutoPerimeterSensitivityAnalysis.runBasedOnInitialResults(
                network,
                initialFlowResult,
                operatorsNotSharingCras,
                null,
                getCurrentState(topoSimulationResult.getActivatedNetworkActions(), currentSetPoints),
                simulationReportNode
            );
            // If sensitivity analysis fails, stop shifting and return all applied range actions
            if (automatonRangeActionOptimizationSensitivityAnalysisOutput.getSensitivityStatus(automatonState) == ComputationStatus.FAILURE) {
                return new RangeAutomatonSimulationResult(
                    automatonRangeActionOptimizationSensitivityAnalysisOutput,
                    activatedRangeActionsWithSetpoint.keySet(),
                    activatedRangeActionsWithInitialSetpoint,
                    activatedRangeActionsWithSetpoint
                );
            }
            MostLimitingElementsReports.reportTechnicalMostLimitingElements(
                simulationReportNode,
                automatonRangeActionOptimizationSensitivityAnalysisOutput,
                automatonRangeActionOptimizationSensitivityAnalysisOutput,
                Set.of(automatonState),
                raoParameters.getObjectiveFunctionParameters().getType(),
                this.flowUnit,
                numberLoggedElementsDuringRao
            );
            flowCnecsWithNegativeMargin = getCnecsWithNegativeMarginWithoutExcludedCnecs(flowCnecs, flowCnecsToBeExcluded, automatonRangeActionOptimizationSensitivityAnalysisOutput);
            iteration++;
            previouslyShiftedCnec = toBeShiftedCnec;
        }
        return new RangeAutomatonSimulationResult(
            automatonRangeActionOptimizationSensitivityAnalysisOutput,
            activatedRangeActionsWithSetpoint.keySet(),
            activatedRangeActionsWithInitialSetpoint,
            activatedRangeActionsWithSetpoint
        );
    }

    /**
     * Current state of the network, i.e. the state before the automaton simulation on which the network actions
     * activated and the set-points modified by the automatons are applied (it is not read in the network).
     */
    private LogicalNetworkState getCurrentState(Set<NetworkAction> activatedNetworkActions, Map<RangeAction<?>, Double> modifiedSetpoints) {
        return preAutomatonsNetworkState.withNetworkActions(activatedNetworkActions).withSetpoints(modifiedSetpoints);
    }

    private static boolean hasImpact(NetworkAction networkAction, LogicalNetworkState currentState, Network network) {
        // the network is only read when the state does not track the network elements, i.e. outside of Castor
        return currentState.tracksNetworkElements() ? currentState.hasImpact(networkAction) : networkAction.hasImpactOnNetwork(network);
    }

    private double getCurrentSetpoint(RangeAction<?> rangeAction, Map<RangeAction<?>, Double> modifiedSetpoints) {
        return RangeActionSetpointResultImpl.buildFromPreviousSetpoints(Set.of(rangeAction), preAutomatonsNetworkState.getSetpoints(), modifiedSetpoints).getSetpoint(rangeAction);
    }

    private double computeTotalSensitivityValue(List<RangeAction<?>> alignedRangeActions,
                                                double sensitivityUnderestimator,
                                                PrePerimeterResult automatonRangeActionOptimizationSensitivityAnalysisOutput,
                                                FlowCnec toBeShiftedCnec,
                                                TwoSides side) {
        double sensitivityValue = 0;
        // Under-estimate range action sensitivity if convergence to margin = 0 is slow (ie if multiple passes
        // through this loop have been needed to secure the same CNEC)
        for (RangeAction<?> rangeAction : alignedRangeActions) {
            sensitivityValue += sensitivityUnderestimator * automatonRangeActionOptimizationSensitivityAnalysisOutput.getSensitivityValue(toBeShiftedCnec, side, rangeAction, flowUnit);
        }
        return sensitivityValue;
    }

    private double updateSensitivityUnderestimator(FlowCnec toBeShiftedCnec, FlowCnec previouslyShiftedCnec, double previousUnderestimator) {
        if (toBeShiftedCnec.equals(previouslyShiftedCnec)) {
            return Math.max(SENSI_UNDER_ESTIMATOR_MIN, previousUnderestimator - SENSI_UNDER_ESTIMATOR_DECREMENT);
        } else {
            return 1;
        }
    }

    /**
     * This function builds a list of cnecs with negative margin, except cnecs in cnecsToBeExcluded.
     * Returns a sorted list of FlowCnecs-TwoSides pairs with negative margins.
     */
    List<Pair<FlowCnec, TwoSides>> getCnecsWithNegativeMarginWithoutExcludedCnecs(Set<FlowCnec> flowCnecs,
                                                                                  Set<Pair<FlowCnec, TwoSides>> cnecsToBeExcluded,
                                                                                  PrePerimeterResult prePerimeterSensitivityOutput) {
        Map<Pair<FlowCnec, TwoSides>, Double> cnecsAndMargins = new HashMap<>();
        flowCnecs.forEach(flowCnec -> flowCnec.getMonitoredSides().forEach(side -> {
            double margin = prePerimeterSensitivityOutput.getMargin(flowCnec, side, flowUnit);
            if (!cnecsToBeExcluded.contains(Pair.of(flowCnec, side)) && margin < 0) {
                cnecsAndMargins.put(Pair.of(flowCnec, side), margin);
            }
        }));
        return cnecsAndMargins.entrySet().stream()
            .sorted(Comparator.comparingDouble(Map.Entry::getValue))
            .map(Map.Entry::getKey)
            .toList();
    }

    /**
     * This function computes the optimal setpoint to bring cnecMargin over 0.
     * Returns optimal setpoint.
     */
    double computeOptimalSetpoint(double currentSetpoint,
                                  double cnecFlow,
                                  double cnecMargin,
                                  double sensitivityValue,
                                  RangeAction<?> rangeAction,
                                  double minSetpointInAlignedRa,
                                  double maxSetpointInAlignedRa) {
        double optimalSetpoint = currentSetpoint + Math.signum(cnecFlow) * Math.min(cnecMargin, 0) / sensitivityValue;
        // Compare setpoint to min and max
        if (optimalSetpoint > maxSetpointInAlignedRa) {
            optimalSetpoint = maxSetpointInAlignedRa;
        }
        if (optimalSetpoint < minSetpointInAlignedRa) {
            optimalSetpoint = minSetpointInAlignedRa;
        }

        if (rangeAction instanceof PstRangeAction pstRangeAction) {
            optimalSetpoint = roundUpAngleToTapWrtInitialSetpoint(pstRangeAction, optimalSetpoint, currentSetpoint);
        }
        return optimalSetpoint;
    }

    private PrePerimeterResult buildPrePerimeterResultForOptimizedState(RangeAutomatonSimulationResult rangeAutomatonSimulationResult,
                                                                        State optimizedState,
                                                                        RemedialActionActivationResult remedialActionActivationResult,
                                                                        final ReportNode reportNode) {
        // Gather variables necessary for PrePerimeterResult construction
        PrePerimeterResult postAutoResult = rangeAutomatonSimulationResult.perimeterResult();
        FlowResult flowResult = postAutoResult.getFlowResult();
        SensitivityResult sensitivityResult = postAutoResult.getSensitivityResult();
        RangeActionSetpointResult rangeActionSetpointResult = postAutoResult.getRangeActionSetpointResult();
        // Gather flowCnecs defined on optimizedState
        Set<FlowCnec> cnecsForOptimizedState = crac.getFlowCnecs(optimizedState);
        // Build ObjectiveFunctionResult based on cnecsForOptimizedState
        ObjectiveFunction objectiveFunction = ObjectiveFunction.build(
            cnecsForOptimizedState,
            toolProvider.getLoopFlowCnecs(cnecsForOptimizedState),
            initialFlowResult,
            prePerimeterSensitivityOutput,
            operatorsNotSharingCras,
            raoParameters,
            Set.of(optimizedState)
        );
        ObjectiveFunctionResult objectiveFunctionResult = objectiveFunction.evaluate(flowResult, remedialActionActivationResult, reportNode);
        return new PrePerimeterSensitivityResultImpl(flowResult, sensitivityResult, rangeActionSetpointResult, objectiveFunctionResult);

    }

    /**
     * Utility class to hold the results of topo actions simulation
     */
    public static class TopoAutomatonSimulationResult {
        private final PrePerimeterResult perimeterResult;
        private final Set<NetworkAction> activatedNetworkActions;

        public TopoAutomatonSimulationResult(PrePerimeterResult perimeterResult,
                                             Set<NetworkAction> activatedNetworkActions) {
            this.perimeterResult = perimeterResult;
            this.activatedNetworkActions = new HashSet<>(activatedNetworkActions);
        }

        public PrePerimeterResult getPerimeterResult() {
            return perimeterResult;
        }

        public Set<NetworkAction> getActivatedNetworkActions() {
            return activatedNetworkActions;
        }

        public void addActivatedNetworkActions(Set<NetworkAction> activatedNetworkActions) {
            this.activatedNetworkActions.addAll(activatedNetworkActions);
        }
    }

    /**
     * Utility class to hold the results of auto range actions simulation
     */
    record RangeAutomatonSimulationResult(PrePerimeterResult perimeterResult, Set<RangeAction<?>> activatedRangeActions,
                                          Map<RangeAction<?>, Double> rangeActionsWithInitialSetpoint,
                                          Map<RangeAction<?>, Double> rangeActionsWithSetpoint
    ) {
    }
}
