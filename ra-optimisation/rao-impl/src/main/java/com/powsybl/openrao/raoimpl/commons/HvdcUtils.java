/*
 * Copyright (c) 2025, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.commons;

import com.powsybl.action.Action;
import com.powsybl.action.HvdcAction;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.contingency.Contingency;
import com.powsybl.contingency.ContingencyContext;
import com.powsybl.contingency.strategy.OperatorStrategy;
import com.powsybl.contingency.strategy.condition.TrueCondition;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.extensions.HvdcAngleDroopActivePowerControl;
import com.powsybl.loadflow.LoadFlow;
import com.powsybl.loadflow.LoadFlowParameters;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.commons.RandomizedString;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkActionAdder;
import com.powsybl.openrao.data.crac.api.rangeaction.HvdcRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.openrao.data.crac.api.usagerule.OnConstraint;
import com.powsybl.openrao.data.crac.api.usagerule.OnContingencyState;
import com.powsybl.openrao.data.crac.api.usagerule.OnFlowConstraintInCountry;
import com.powsybl.openrao.data.crac.api.usagerule.OnFlowConstraintInCountryAdder;
import com.powsybl.openrao.data.crac.api.usagerule.OnInstant;
import com.powsybl.openrao.data.crac.api.usagerule.UsageRule;
import com.powsybl.openrao.data.crac.io.commons.iidm.IidmHvdcHelper;
import com.powsybl.openrao.raoapi.parameters.RaoParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.LoadFlowAndSensitivityParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.OpenRaoSearchTreeParameters;
import com.powsybl.openrao.raoimpl.reports.CastorReports;
import com.powsybl.openrao.sensitivityanalysis.SimulatedRemedialActions;
import com.powsybl.security.SecurityAnalysis;
import com.powsybl.security.SecurityAnalysisParameters;
import com.powsybl.security.SecurityAnalysisResult;
import com.powsybl.security.SecurityAnalysisRunParameters;
import com.powsybl.security.monitor.StateMonitor;
import com.powsybl.security.results.HvdcResult;
import com.powsybl.security.results.NetworkResult;
import com.powsybl.security.results.OperatorStrategyResult;
import com.powsybl.security.results.PostContingencyResult;
import com.powsybl.security.results.PreContingencyResult;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static com.powsybl.openrao.commons.logs.OpenRaoLoggerProvider.TECHNICAL_LOGS;
import static com.powsybl.openrao.raoimpl.commons.RaoUtil.applyContingency;

/**
 * @author Roxane Chen {@literal <roxane.chen at rte-france.com>}
 */
public final class HvdcUtils {

    // load-flow provider whose security analysis can monitor the active power of HVDC lines
    private static final String HVDC_MONITORING_SECURITY_ANALYSIS_PROVIDER = "OpenLoadFlow";

    private HvdcUtils() {
    }

    /**
     * Add to the CRAC a network action that deactivate AC emulation for each HVDC line in AC emulation mode
     * that has at least one HVDC range action associated
     */
    public static void addNetworkActionAssociatedWithHvdcRangeAction(Crac crac, Network network) {
        // for each HVDC range action
        for (HvdcRangeAction hvdcRangeAction : crac.getHvdcRangeActions()) { // get associated HVDC line id
            String hvdcLineId = hvdcRangeAction.getNetworkElementId();

            // Check if an AC emulation deactivation network action has already been created
            Set<NetworkAction> acEmulationDeactivationActionOnHvdcLine = crac.getNetworkActions().stream()
                .filter(ra -> isAcEmulationDeactivationAction(ra))
                .filter(ra -> ra.getElementaryActions().stream().allMatch(action -> ((HvdcAction) action).getHvdcId().equals(hvdcLineId)))
                .collect(Collectors.toSet());

            // if AC emulation is activated on HVDC line
            if (hvdcRangeAction.isAngleDroopActivePowerControlEnabled(network)) {

                String networkActionId = String.format("%s_%s", "acEmulationDeactivation", hvdcLineId);
                if (acEmulationDeactivationActionOnHvdcLine.isEmpty()) {
                    // If the network action doesn't exist yet
                    // create a network action hvdcLineId_acEmulationDeactivation
                    // with one elementary action (an acEmulationDeactivationAction that uses under the hood powsybl's hvdcAction)
                    // and the same usage rule as the HVDC range action
                    NetworkActionAdder acEmulationDeactivationActionAdder = crac.newNetworkAction()
                        .withId(networkActionId)
                        .withOperator(hvdcRangeAction.getOperator())
                        .newAcEmulationDeactivationAction()
                        .withNetworkElement(hvdcLineId)
                        .add();
                    addAllUsageRules(hvdcRangeAction, acEmulationDeactivationActionAdder);
                    acEmulationDeactivationActionAdder.add();
                } else {
                    // If the network action already exists, just update the usage rules by adding hvdcRangeAction's ones.
                    NetworkAction acEmulationDeactivationAction = acEmulationDeactivationActionOnHvdcLine.iterator().next();
                    hvdcRangeAction.getUsageRules().forEach(acEmulationDeactivationAction::addUsageRule);
                }
            }
        }
    }

    /***
     * Add all the usage rules of the range action to the network action
     *
     * @param hvdcRangeAction the range action for which the usage rules are added to the network action
     * @param acEmulationDeactivationActionAdder the network action adder that will be used to add the usage rules
     */
    static void addAllUsageRules(HvdcRangeAction hvdcRangeAction, NetworkActionAdder acEmulationDeactivationActionAdder) {
        for (UsageRule usageRule : hvdcRangeAction.getUsageRules()) {
            if (usageRule instanceof OnInstant) {
                acEmulationDeactivationActionAdder.newOnInstantUsageRule()
                    .withInstant(usageRule.getInstant().getId())
                    .add();
            } else if (usageRule instanceof OnConstraint<?> onConstraint) {
                acEmulationDeactivationActionAdder.newOnConstraintUsageRule()
                    .withInstant(onConstraint.getInstant().getId())
                    .withCnec(onConstraint.getCnec().getId())
                    .add();
            } else if (usageRule instanceof OnContingencyState onContingencyState) {
                acEmulationDeactivationActionAdder.newOnContingencyStateUsageRule()
                    .withContingency(onContingencyState.getContingency().getId())
                    .withInstant(onContingencyState.getInstant().getId())
                    .add();
            } else if (usageRule instanceof OnFlowConstraintInCountry onFlowConstraintInCountry) {
                OnFlowConstraintInCountryAdder<NetworkActionAdder> usageRuleAdder = acEmulationDeactivationActionAdder.newOnFlowConstraintInCountryUsageRule()
                    .withCountry(onFlowConstraintInCountry.getCountry())
                    .withInstant(onFlowConstraintInCountry.getInstant().getId());
                onFlowConstraintInCountry.getContingency().ifPresent(contingency -> usageRuleAdder.withContingency(contingency.getId()));
                usageRuleAdder.add();
            }
        }
    }

    /**
     * Run a load flow to update the initial set-points of the HVDC range actions assiociated to HVDC line in AC emulation mode
     */
    static void updateHvdcRangeActionInitialSetpoint(final Crac crac,
                                                     final Network network,
                                                     final RaoParameters raoParameters,
                                                     final ReportNode reportNode) {
        // Run load flow to update flow on all the lines of the network
        LoadFlowAndSensitivityParameters loadFlowAndSensitivityParameters = new LoadFlowAndSensitivityParameters(reportNode);
        if (raoParameters.hasExtension(OpenRaoSearchTreeParameters.class)) {
            loadFlowAndSensitivityParameters = raoParameters.getExtension(OpenRaoSearchTreeParameters.class).getLoadFlowAndSensitivityParameters();
        }

        Set<HvdcRangeAction> hvdcRasOnHvdcLinesInAcEmulation = getHvdcRangeActionsOnHvdcLineInAcEmulation(crac.getHvdcRangeActions(), network);
        Map<HvdcRangeAction, Double> activePowerSetpoints = new HashMap<>();
        if (!hvdcRasOnHvdcLinesInAcEmulation.isEmpty()) {

            TECHNICAL_LOGS.debug(
                "Update HVDC range actions initial set-points with load flow computation."
            );

            activePowerSetpoints = runLoadFlowAndUpdateHvdcActivePowerSetpoint(
                network,
                crac.getPreventiveState(),
                loadFlowAndSensitivityParameters.getLoadFlowProvider(),
                loadFlowAndSensitivityParameters.getSensitivityWithLoadFlowParameters().getLoadFlowParameters(),
                hvdcRasOnHvdcLinesInAcEmulation,
                reportNode
            );
        }

        activePowerSetpoints.forEach(HvdcRangeAction::setInitialSetpoint);
    }

    /**
     * Get all the HVDC range actions in the input hvdcRangeActions set defined on a HVDC line in AC emulation in the network
     *
     * @param hvdcRangeActions set of HVDC range actions to filter
     * @param network
     * @return
     */
    public static Set<HvdcRangeAction> getHvdcRangeActionsOnHvdcLineInAcEmulation(Set<HvdcRangeAction> hvdcRangeActions, Network network) {
        return hvdcRangeActions.stream()
            .filter(hvdcRangeAction -> hvdcRangeAction.isAngleDroopActivePowerControlEnabled(network))
            .collect(Collectors.toSet());
    }

    /**
     * Filter out from rangeActions set all the HVDC range actions that are associated with HVDC Line AC Emulation
     *
     * @param rangeActions set of range actions to filter
     * @param networkState state of the network (the AC emulation is not read in the network)
     */
    public static Set<RangeAction<?>> filterOutHvdcRangeActionsOnHvdcLineInAcEmulation(Set<RangeAction<?>> rangeActions, LogicalNetworkState networkState) {
        return rangeActions.stream().filter(ra -> {
            if (ra instanceof HvdcRangeAction hvdcRangeAction) {
                return !networkState.isInAcEmulation(hvdcRangeAction);
            }
            return true;
        }).collect(Collectors.toSet());
    }

    /**
     * Same as {@link #getHvdcRangeActionsOnHvdcLineInAcEmulation(Set, Network)}, the AC emulation being given by the
     * state of the network instead of being read in the network
     */
    public static Set<HvdcRangeAction> getHvdcRangeActionsOnHvdcLineInAcEmulation(Set<HvdcRangeAction> hvdcRangeActions, LogicalNetworkState networkState) {
        return hvdcRangeActions.stream()
            .filter(networkState::isInAcEmulation)
            .collect(Collectors.toSet());
    }

    /**
     * Run load flow and update the active power setpoints of the HVDC line in AC emulation mode
     *
     * @param network
     * @param optimizationState used to get contingency to apply
     * @param loadFlowProvider
     * @param loadFlowParameters
     * @param hvdcRangeActionsWithHvdcLineInAcEmulation
     * @return A map of HVDC Range Action to their updated computed active power setpoints
     */
    public static Map<HvdcRangeAction, Double> runLoadFlowAndUpdateHvdcActivePowerSetpoint(
        final Network network,
        final State optimizationState,
        final String loadFlowProvider,
        final LoadFlowParameters loadFlowParameters,
        final Set<HvdcRangeAction> hvdcRangeActionsWithHvdcLineInAcEmulation,
        final ReportNode reportNode
    ) {
        Map<HvdcRangeAction, Double> activePowerSetpoints = runLoadFlowAndUpdateHvdcActivePowerSetpoint(network, optimizationState, loadFlowProvider, loadFlowParameters,
            hvdcRangeActionsWithHvdcLineInAcEmulation, SimulatedRemedialActions.none(), reportNode);
        // Initialization of the network given to the RAO (TEMPORARY: the only modification of the input network left):
        // the set-point of the lines is the one a deactivation of their AC emulation starts from.
        activePowerSetpoints.forEach((hvdcRa, activePowerSetpoint) ->
            IidmHvdcHelper.setActivePowerSetpointOnHvdcLine(IidmHvdcHelper.getHvdcLine(network, hvdcRa.getNetworkElementId()), activePowerSetpoint));
        return activePowerSetpoints;
    }

    /**
     * @param simulatedRemedialActions remedial actions of the situation which are not applied on the network: the
     *                                 computation simulates them. The network is not modified: the set-points are
     *                                 only returned.
     */
    public static Map<HvdcRangeAction, Double> runLoadFlowAndUpdateHvdcActivePowerSetpoint(
        final Network network,
        final State optimizationState,
        final String loadFlowProvider,
        final LoadFlowParameters loadFlowParameters,
        final Set<HvdcRangeAction> hvdcRangeActionsWithHvdcLineInAcEmulation,
        final SimulatedRemedialActions simulatedRemedialActions,
        final ReportNode reportNode
    ) {

        Map<HvdcRangeAction, Double> activePowerSetpoints = new HashMap<>();

        TECHNICAL_LOGS.debug(
            "Running load-flow computation to access HvdcAngleDroopActivePowerControl set-point values."
        );

        Map<String, Double> controls = computeHvdcAngleDroopActivePowerControlValues(
                network,
                optimizationState,
                loadFlowProvider,
                loadFlowParameters,
                simulatedRemedialActions
        );

        // Set active power set-points
        for (HvdcRangeAction hvdcRa : hvdcRangeActionsWithHvdcLineInAcEmulation) {
            String hvdcLineId = hvdcRa.getNetworkElementId();
            double activePowerSetpoint = controls.get(hvdcLineId);

            // Valid only if not NaN and within admissible range
            boolean isValid = !Double.isNaN(activePowerSetpoint) // NaN if HVDC line is disconnected
                && activePowerSetpoint >= hvdcRa.getMinAdmissibleSetpoint(activePowerSetpoint)
                && activePowerSetpoint <= hvdcRa.getMaxAdmissibleSetpoint(activePowerSetpoint);

            if (isValid) {
                TECHNICAL_LOGS.debug(String.format("HVDC line %s active power setpoint is set to abs(%.1f)", hvdcLineId, activePowerSetpoint));

                // the set-point is not written in the network: the caller keeps track of it
                activePowerSetpoints.put(hvdcRa, activePowerSetpoint);
            } else {
                CastorReports.reportHvdcLineSetpointNotUpdated(
                    reportNode,
                    hvdcLineId,
                    activePowerSetpoint,
                    hvdcRa.getMinAdmissibleSetpoint(activePowerSetpoint),
                    hvdcRa.getMaxAdmissibleSetpoint(activePowerSetpoint));
            }
        }

        return activePowerSetpoints;
    }

    /**
     * Computes the active power setpoints for HVDC lines with {@code HvdcAngleDroopActivePowerControl}, as a load-flow
     * calculation would give them once the contingency of the state is applied.
     * <p>
     * With a load-flow provider which is also a security analysis provider able to monitor HVDC lines (OpenLoadFlow),
     * the network is neither modified nor cloned: the contingency is simulated by a security analysis and the active
     * power of the HVDC lines is read in its results. Otherwise a temporary variant is created, on which the
     * contingency is applied and a load flow is run.
     *
     * @return A map of HVDC line IDs to their computed active power setpoints (NaN if it could not be computed)
     * @throws OpenRaoException If a required contingency is invalid or cannot be applied
     */
    public static Map<String, Double> computeHvdcAngleDroopActivePowerControlValues(Network network, State state, String loadFlowProvider, LoadFlowParameters loadFlowParameters) {
        return computeHvdcAngleDroopActivePowerControlValues(network, state, loadFlowProvider, loadFlowParameters, SimulatedRemedialActions.none());
    }

    /**
     * @param simulatedRemedialActions remedial actions of the situation which are not applied on the network: the
     *                                 security analysis simulates them
     */
    public static Map<String, Double> computeHvdcAngleDroopActivePowerControlValues(Network network, State state, String loadFlowProvider, LoadFlowParameters loadFlowParameters,
                                                                                    SimulatedRemedialActions simulatedRemedialActions) {
        if (HVDC_MONITORING_SECURITY_ANALYSIS_PROVIDER.equals(loadFlowProvider)) {
            return computeHvdcAngleDroopActivePowerControlValuesWithSecurityAnalysis(network, state, loadFlowProvider, loadFlowParameters, simulatedRemedialActions);
        }
        if (!simulatedRemedialActions.isEmpty()) {
            throw new OpenRaoException("Remedial actions can only be simulated with " + HVDC_MONITORING_SECURITY_ANALYSIS_PROVIDER);
        }
        return computeHvdcAngleDroopActivePowerControlValuesOnTemporaryVariant(network, state, loadFlowProvider, loadFlowParameters);
    }

    private static Map<String, Double> computeHvdcAngleDroopActivePowerControlValuesWithSecurityAnalysis(Network network, State state, String provider,
                                                                                                         LoadFlowParameters loadFlowParameters,
                                                                                                         SimulatedRemedialActions simulatedRemedialActions) {
        Optional<Contingency> contingency = state.getContingency();
        if (contingency.isPresent() && !contingency.get().isValid(network)) {
            throw new OpenRaoException("Unable to apply contingency " + contingency.get().getId());
        }
        Set<String> hvdcLineIds = network.getHvdcLineStream()
            .filter(hvdcLine -> hvdcLine.getExtension(HvdcAngleDroopActivePowerControl.class) != null)
            .map(com.powsybl.iidm.network.Identifiable::getId)
            .collect(Collectors.toCollection(LinkedHashSet::new));

        SecurityAnalysisRunParameters runParameters = new SecurityAnalysisRunParameters()
            .setSecurityAnalysisParameters(new SecurityAnalysisParameters().setLoadFlowParameters(loadFlowParameters))
            .setMonitors(List.of(new StateMonitor(ContingencyContext.all(), Set.of(), Set.of(), Set.of(), hvdcLineIds)));
        // the remedial actions which are not applied on the network are simulated in an operator strategy
        List<Action> actions = simulatedRemedialActions.toPowsyblActions(network);
        String operatorStrategyId = "simulated-remedial-actions";
        if (!actions.isEmpty()) {
            ContingencyContext context = contingency.map(c -> ContingencyContext.specificContingency(c.getId())).orElseGet(ContingencyContext::none);
            runParameters
                .setActions(actions)
                .setOperatorStrategies(List.of(new OperatorStrategy(operatorStrategyId, context, new TrueCondition(), actions.stream().map(Action::getId).distinct().toList())));
        }
        SecurityAnalysisResult result = SecurityAnalysis.find(provider)
            .run(network, contingency.map(List::of).orElseGet(List::of), runParameters)
            .getResult();

        // results of the situation of the state: after its contingency if any, the base case otherwise
        Optional<NetworkResult> networkResult = !actions.isEmpty()
            ? result.getOperatorStrategyResults().stream()
                .filter(operatorStrategyResult -> operatorStrategyResult.getOperatorStrategy().getId().equals(operatorStrategyId))
                .map(OperatorStrategyResult::getNetworkResult)
                .filter(Objects::nonNull)
                .findFirst()
            : contingency.isPresent()
            ? result.getPostContingencyResults().stream()
                .filter(postContingencyResult -> postContingencyResult.getContingency().getId().equals(contingency.get().getId()))
                .map(PostContingencyResult::getNetworkResult)
                .findFirst()
            : Optional.ofNullable(result.getPreContingencyResult()).map(PreContingencyResult::getNetworkResult);

        Map<String, Double> controls = new HashMap<>();
        for (String hvdcLineId : hvdcLineIds) {
            // no result if the computation failed, or if the HVDC line is disconnected or not in AC emulation
            HvdcResult hvdcResult = networkResult.map(nr -> nr.getHvdcResult(hvdcLineId)).orElse(null);
            controls.put(hvdcLineId, hvdcResult != null ? hvdcResult.getP1() : Double.NaN);
        }
        return controls;
    }

    private static Map<String, Double> computeHvdcAngleDroopActivePowerControlValuesOnTemporaryVariant(Network network, State state, String loadFlowProvider,
                                                                                                       LoadFlowParameters loadFlowParameters) {
        // Create a temporary variant to apply contingency and compute load-flow on
        String initialVariantId = network.getVariantManager().getWorkingVariantId();
        String tmpVariant = RandomizedString.getRandomizedString("HVDC_LF", network.getVariantManager().getVariantIds(), 10);
        network.getVariantManager().cloneVariant(initialVariantId, tmpVariant);
        network.getVariantManager().setWorkingVariant(tmpVariant);

        // Apply contingency and compute load-flow
        applyContingency(network, state);
        LoadFlow.find(loadFlowProvider).run(network, loadFlowParameters);

        // Compute HvdcAngleDroopActivePowerControl values of HVDC lines
        Map<String, Double> controls = network.getHvdcLineStream()
            .filter(hvdcLine -> hvdcLine.getExtension(HvdcAngleDroopActivePowerControl.class) != null)
            .collect(Collectors.toMap(com.powsybl.iidm.network.Identifiable::getId, IidmHvdcHelper::computeHvdcAngleDroopActivePowerControlSetPoint));

        // Reset working variant
        network.getVariantManager().setWorkingVariant(initialVariantId);
        network.getVariantManager().removeVariant(tmpVariant);

        return controls;
    }

    public static Map<State, Set<HvdcRangeAction>> getHvdcRangeActionsPerStateAssociatedWithHvdcLine(
        Map<State, Set<RangeAction<?>>> rangeActionsPerState,
        String hvdcLineId
    ) {
        return rangeActionsPerState.entrySet().stream()
            .collect(Collectors.toMap(
                Map.Entry::getKey,
                entry -> entry.getValue().stream()
                    .filter(HvdcRangeAction.class::isInstance)
                    .map(HvdcRangeAction.class::cast)
                    .filter(hvdcRangeAction -> hvdcRangeAction.getNetworkElementId().equals(hvdcLineId))
                    .collect(Collectors.toSet())
            ));
    }

    public static boolean isAcEmulationDeactivationAction(NetworkAction networkAction) {
        return networkAction.getElementaryActions().stream().allMatch(HvdcAction.class::isInstance)
            && networkAction.getElementaryActions().stream().allMatch(action -> ((HvdcAction) action).isAcEmulationEnabled().isPresent())
            && networkAction.getElementaryActions().stream().allMatch(action -> !((HvdcAction) action).isAcEmulationEnabled().get());
    }
}
