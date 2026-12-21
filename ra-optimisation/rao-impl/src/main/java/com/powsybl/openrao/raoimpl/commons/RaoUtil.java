/*
 * Copyright (c) 2020, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.commons;

import com.powsybl.action.GeneratorAction;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.computation.ComputationManager;
import com.powsybl.contingency.Contingency;
import com.powsybl.glsk.commons.ZonalData;
import com.powsybl.iidm.network.*;
import com.powsybl.iidm.network.extensions.HvdcAngleDroopActivePowerControl;
import com.powsybl.loadflow.LoadFlow;
import com.powsybl.loadflow.LoadFlowParameters;
import com.powsybl.openrao.commons.CounterTradeGeneratorOrdering;
import com.powsybl.openrao.commons.GeneratorOrderingComputer;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.commons.Unit;
import com.powsybl.openrao.commons.logs.OpenRaoLoggerProvider;
import com.powsybl.openrao.data.crac.api.ConnectedArea;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.Instant;
import com.powsybl.openrao.data.crac.api.InstantKind;
import com.powsybl.openrao.data.crac.api.RaUsageLimits;
import com.powsybl.openrao.data.crac.api.RemedialAction;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.cnec.Cnec;
import com.powsybl.openrao.data.crac.api.cnec.FlowCnec;
import com.powsybl.openrao.data.crac.api.rangeaction.CounterTradeRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.openrao.data.crac.api.usagerule.OnConstraint;
import com.powsybl.openrao.data.crac.api.usagerule.OnContingencyState;
import com.powsybl.openrao.data.crac.api.usagerule.OnFlowConstraintInCountry;
import com.powsybl.openrao.data.crac.api.usagerule.OnInstant;
import com.powsybl.openrao.data.crac.api.usagerule.UsageRule;
import com.powsybl.openrao.data.raoresult.api.ComputationStatus;
import com.powsybl.openrao.data.raoresult.api.RaoResult;
import com.powsybl.openrao.data.raoresult.api.TerminationReason;
import com.powsybl.openrao.data.raoresult.api.extension.Metadata;
import com.powsybl.openrao.data.raoresult.impl.RaoResultImpl;
import com.powsybl.openrao.data.refprog.referenceprogram.ReferenceProgramBuilder;
import com.powsybl.openrao.raoapi.RaoInput;
import com.powsybl.openrao.raoapi.RaoInterruptedException;
import com.powsybl.openrao.raoapi.parameters.NotOptimizedCnecsParameters;
import com.powsybl.openrao.raoapi.parameters.RaoParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.OpenRaoSearchTreeParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoRangeActionsOptimizationParameters.PstModel;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.inputs.BorderKey;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.inputs.CounterTradeRuntimeData;
import com.powsybl.openrao.raoimpl.commons.optimizationperimeters.OptimizationPerimeter;
import com.powsybl.openrao.raoimpl.reports.CommonReports;
import com.powsybl.openrao.raoimpl.result.api.FlowResult;
import com.powsybl.openrao.raoimpl.result.api.OptimizationResult;
import com.powsybl.openrao.raoimpl.result.impl.PostPerimeterResult;
import com.powsybl.sensitivity.SensitivityVariableSet;
import org.apache.commons.lang3.tuple.Pair;

import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

import static com.powsybl.openrao.raoapi.parameters.extensions.LoadFlowAndSensitivityParameters.getLoadFlowProvider;
import static com.powsybl.openrao.raoapi.parameters.extensions.LoadFlowAndSensitivityParameters.getSensitivityWithLoadFlowParameters;
import static com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoRangeActionsOptimizationParameters.getPstModel;
import static com.powsybl.openrao.raoimpl.commons.CounterTradingUtils.*;
import static com.powsybl.openrao.raoimpl.commons.HvdcUtils.addNetworkActionAssociatedWithHvdcRangeAction;
import static com.powsybl.openrao.raoimpl.commons.HvdcUtils.updateHvdcRangeActionInitialSetpoint;
import static java.lang.String.format;

/**
 * @author Joris Mancini {@literal <joris.mancini at rte-france.com>}
 */
public final class RaoUtil {
    private static final double WEIGHT_TOLERANCE = 1e-10;

    private RaoUtil() {
    }

    public static void initData(final RaoInput raoInput, final RaoParameters raoParameters, final ReportNode reportNode) {
        checkParameters(raoParameters, raoInput, reportNode);
        checkCnecsThresholdsUnit(raoParameters, raoInput, reportNode);
        initNetwork(raoInput.getNetwork(), raoInput.getNetworkVariantId());
        updateHvdcRangeActionInitialSetpoint(raoInput.getCrac(), raoInput.getNetwork(), raoParameters, reportNode);
        addNetworkActionAssociatedWithHvdcRangeAction(raoInput.getCrac(), raoInput.getNetwork());
        checkCurativeRaUsageLimit(raoInput.getCrac());
        initCounterTrading(raoInput, reportNode);
    }

    public static void initCounterTrading(RaoInput raoInput, ReportNode reportNode) {
        checkCounterTradingPreconditions(raoInput);
        reportCounterTradingMissingCounterparts(raoInput.getCrac(), reportNode);
        Network network = raoInput.getNetwork();
        for (CounterTradeRangeAction ra : raoInput.getCrac().getCounterTradeRangeActions()) {
            initCounterTradeRangeAction(ra, network, raoInput, reportNode);
        }
        checkCounterTradingInjectionOverlap(raoInput.getCrac());
    }

    /**
     * This method computes the initial border exchanges on the borders of each CT RA.
     */
    static Map<BorderKey, Double> computeInitialBorderExchanges(Crac crac, Network network, ReportNode reportNode) {
        BorderExchangeReader reader = BorderExchangeReader.forNetwork(network);
        Map<BorderKey, Double> exchanges = new LinkedHashMap<>();
        crac.getCounterTradeRangeActions().stream()
                .sorted(Comparator.comparing(CounterTradeRangeAction::getId))
                .forEach(ra -> ra.getConnectedAreas().forEach(connected -> {
                    BorderKey border = BorderKey.of(ra.getAreaId(), connected.getAreaId());
                    exchanges.computeIfAbsent(border, key -> {
                        double exchange = reader.exchange(key.first(), key.second());
                        if (Double.isNaN(exchange)) {
                            CommonReports.reportCounterTradeNoInitialExchange(reportNode, ra.getId(), key.first(), key.second());
                        }
                        return exchange;
                    });
                }));
        return exchanges;
    }

    public static CounterTradeRuntimeData computeCounterTradeRuntimeData(Crac crac, Network network,
                                                                         LoadFlowParameters loadFlowParameters,
                                                                         String loadFlowProvider,
                                                                         ReportNode reportNode) {
        if (crac.getCounterTradeRangeActions().isEmpty()) {
            return CounterTradeRuntimeData.empty();
        }
        if (hasInitialFlows(network)) {
            return new CounterTradeRuntimeData(computeInitialBorderExchanges(crac, network, reportNode));
        }
        VariantManager variantManager = network.getVariantManager();
        String workingVariant = variantManager.getWorkingVariantId();
        String temporaryVariant = "counterTradeInitialFlows";
        variantManager.cloneVariant(workingVariant, temporaryVariant);
        variantManager.setWorkingVariant(temporaryVariant);
        try {
            LoadFlow.Runner runner = loadFlowProvider == null ? LoadFlow.find() : LoadFlow.find(loadFlowProvider);
            if (runner.run(network, loadFlowParameters).isFailed()) {
                OpenRaoLoggerProvider.TECHNICAL_LOGS.warn(
                        "Counter-trade: the load flow computing the initial border exchanges did not converge, the direction of the exchanges is not preserved");
                return CounterTradeRuntimeData.empty();
            }
            return new CounterTradeRuntimeData(computeInitialBorderExchanges(crac, network, reportNode));
        } finally {
            variantManager.setWorkingVariant(workingVariant);
            variantManager.removeVariant(temporaryVariant);
        }
    }

    static boolean hasInitialFlows(Network network) {
        return network.getBranchStream()
                .filter(b -> b.getTerminal1().isConnected() && b.getTerminal2().isConnected())
                .filter(b -> !Objects.equals(country(b.getTerminal1()), country(b.getTerminal2())))
                .noneMatch(b -> Double.isNaN(b.getTerminal1().getP()));
    }

    private static Country country(Terminal terminal) {
        return terminal.getVoltageLevel().getSubstation().flatMap(Substation::getCountry).orElse(null);
    }

    /**
     * This method initializes both the GLSKs and the ordering for the counter trade remedial action
     * Depending on the glsk provider provided in input.
     * TODO: the provider should be updated with the one for the counterTrade getCounterTradeGlskProvider, when scalables are available
     */
    static void initCounterTradeRangeAction(CounterTradeRangeAction ra, Network network, RaoInput raoInput, ReportNode reportNode) {
        Map<String, Double> weights;
        SensitivityVariableSet glsk = raoInput.getGlskProvider() == null ? null : raoInput.getGlskProvider().getData(ra.getAreaId());
        if (glsk == null) {
            CommonReports.reportCounterTradeDefaultGlsk(reportNode, ra.getId(), ra.getAreaId());
            weights = computeProportionalShares(ra.getAreaId(), network);
        } else {
            Map<String, Double> fileWeights = new LinkedHashMap<>();
            glsk.getVariablesById().forEach((id, variable) -> fileWeights.put(id, variable.getWeight()));
            weights = fileWeights;
        }
        CounterTradeGeneratorOrdering counterTradeGeneratorOrdering = GeneratorOrderingComputer.compute(
                weights,
                network,
                WEIGHT_TOLERANCE,
                ra.getMinAdmissibleSetpoint(0),
                ra.getMaxAdmissibleSetpoint(0)
        );
        ra.initCounterTrading(weights, counterTradeGeneratorOrdering);
    }

    /**
     * Generates a mapping of TSOs to their respective limit values for a given limit type, with values organized chronologically by instants.
     * ex. {"BE": [1, 2, 3], "FR": [2, null, 3]}
     */
    public static Map<String, List<Integer>> dataPerTsoForLimit(Crac crac, String limitType, List<Instant> sortedCurativeInstants) {

        // Collect for each TSO a list of limit values sorted by instant
        Map<String, List<Integer>> dataPerTso = new HashMap<>();
        for (Instant instant : sortedCurativeInstants) {
            RaUsageLimits raUsageLimits = crac.getRaUsageLimits(instant);
            if (raUsageLimits != null) {
                getRaUsageLimitByLimitName(limitType, raUsageLimits).forEach((tso, limit) ->
                    dataPerTso.computeIfAbsent(tso, k -> new ArrayList<>()).add(limit)
                );
            }

            for (Map.Entry<String, List<Integer>> entry : dataPerTso.entrySet()) {
                if (raUsageLimits == null || !getRaUsageLimitByLimitName(limitType, raUsageLimits).containsKey(entry.getKey())) {
                    entry.getValue().add(null);
                }
            }
        }

        return dataPerTso;
    }

    private static Map<String, Integer> getRaUsageLimitByLimitName(String limitType, RaUsageLimits raUsageLimits) {
        switch (limitType) {
            case "maxRaPerTso":
                return raUsageLimits.getMaxRaPerTso();
            case "maxPstPerTso":
                return raUsageLimits.getMaxPstPerTso();
            case "maxTopoPerTso":
                return raUsageLimits.getMaxTopoPerTso();
            case "maxElementaryActionsPerTso":
                return raUsageLimits.getMaxElementaryActionsPerTso();
            case "maxRa":
                return Collections.singletonMap(null, raUsageLimits.getMaxRa());
            default:
                return new HashMap<>();
        }
    }

    /**
     * Check that remedial action usage limits are coherent.
     * We do not allow null values for an instant if a limit was defined for a previous and following instant
     * We do not allow a decrease in the limit value between two instants
     * ex. if curative2 has no max-ra limit for TSO "FR" but curative1 and curative3 have a limit -> throw an error
     */
    public static void checkCurativeRaUsageLimit(Crac crac) {
        List<String> raUsageLimitToCheck = List.of("maxRaPerTso", "maxTopoPerTso", "maxPstPerTso", "maxElementaryActionsPerTso", "maxRa");
        List<Instant> sortedCurativeInstants = crac.getInstants(InstantKind.CURATIVE).stream().toList();

        for (String limitType : raUsageLimitToCheck) {
            Map<String, List<Integer>> dataPerTso = dataPerTsoForLimit(crac, limitType, sortedCurativeInstants);

            for (String tso : dataPerTso.keySet()) {
                List<Integer> values = dataPerTso.get(tso);
                String tsoMessage = tso == null ? "" : String.format(" and TSO %s", tso);

                Integer previousValue = null;
                int previousIndex = -1;

                for (int i = 0; i < values.size(); i++) {
                    Integer value = values.get(i);

                    if (value == null) {
                        // A null after a non-null value is only invalid if another non-null follows it.
                        if (previousValue != null) {
                            for (int j = i + 1; j < values.size(); j++) {
                                if (values.get(j) != null) {
                                    throw new OpenRaoException(String.format(
                                        "Incoherence found for limit '%s'%s: null value found between non-null values for instant %s.",
                                        limitType,
                                        tsoMessage,
                                        sortedCurativeInstants.get(i).getId()
                                    ));
                                }
                            }
                        }
                        continue;
                    }

                    if (previousValue != null && value < previousValue) {
                        throw new OpenRaoException(String.format(
                            "Incoherence found for limit '%s'%s: the value decreased between instant %s (limit=%d) and instant %s (limit=%d).",
                            limitType,
                            tsoMessage,
                            sortedCurativeInstants.get(previousIndex).getId(),
                            previousValue,
                            sortedCurativeInstants.get(i).getId(),
                            value
                        ));
                    }

                    previousValue = value;
                    previousIndex = i;
                }
            }
        }
    }

    public static void initNetwork(Network network, String networkVariantId) {
        network.getVariantManager().setWorkingVariant(networkVariantId);
    }

    public static void checkParameters(final RaoParameters raoParameters,
                                       final RaoInput raoInput,
                                       final ReportNode reportNode) {
        checkObjectiveFunctionParameters(raoParameters, raoInput);
        checkLoopFlowParameters(raoParameters, raoInput, reportNode);
        checkHvdcAcEmulationParameters(raoParameters, raoInput, reportNode);

        if (!PstModel.APPROXIMATED_INTEGERS.equals(getPstModel(raoParameters))
            && raoInput.getCrac().getRaUsageLimitsPerInstant().values().stream().anyMatch(raUsageLimits -> !raUsageLimits.getMaxElementaryActionsPerTso().isEmpty())) {
            CommonReports.reportPstsMustBeApproximatedAsIntegers(reportNode);
            throw new OpenRaoException("The PSTs must be approximated as integers to use the limitations of elementary actions as a constraint in the RAO.");
        }
    }

    public static void checkHvdcAcEmulationParameters(final RaoParameters raoParameters,
                                                      final RaoInput raoInput,
                                                      final ReportNode reportNode) {
        boolean isAnyHvdcInAcEmulation = raoInput.getNetwork().getHvdcLineStream()
            .anyMatch(hvdcLine -> {
                HvdcAngleDroopActivePowerControl extension = hvdcLine.getExtension(HvdcAngleDroopActivePowerControl.class);
                return extension != null && extension.isEnabled();
            });

        if (!getSensitivityWithLoadFlowParameters(raoParameters).getLoadFlowParameters().isHvdcAcEmulation() && isAnyHvdcInAcEmulation) {
            CommonReports.reportHvdcAcEmulationDisabledButNetworkContainsAcHvdcLines(reportNode);
            throw new OpenRaoException("hvdcAcEmulation is not enabled but some HVDC lines are in AC emulation mode which will not be coherent.");
        }
    }

    private static void checkLoopFlowParameters(final RaoParameters raoParameters,
                                                final RaoInput raoInput,
                                                final ReportNode reportNode) {
        if ((raoParameters.getLoopFlowParameters().isPresent()
            || raoParameters.getObjectiveFunctionParameters().getType().relativePositiveMargins())
            && (Objects.isNull(raoInput.getReferenceProgram()))) {
            CommonReports.reportNoReferenceProgramProvided(reportNode);
            raoInput.setReferenceProgram(ReferenceProgramBuilder.buildReferenceProgram(
                raoInput.getNetwork(),
                getLoadFlowProvider(raoParameters),
                getSensitivityWithLoadFlowParameters(raoParameters).getLoadFlowParameters())
            );
        }

        if (raoParameters.getLoopFlowParameters().isPresent() && (Objects.isNull(raoInput.getReferenceProgram()) || Objects.isNull(raoInput.getGlskProvider()))) {
            CommonReports.reportLoopflowComputationLacksReferenceProgramOrGlskProvider(reportNode, raoInput.getCrac().getId());
            throw new OpenRaoException(format(
                "Loopflow computation cannot be performed on CRAC %s because it lacks a ReferenceProgram or a GlskProvider",
                raoInput.getCrac().getId()));
        }
    }

    private static void checkObjectiveFunctionParameters(RaoParameters raoParameters, RaoInput raoInput) {

        if (raoParameters.getObjectiveFunctionParameters().getType().relativePositiveMargins()) {
            if (raoInput.getGlskProvider() == null) {
                throw new OpenRaoException(format("Objective function %s requires glsks", raoParameters.getObjectiveFunctionParameters().getType()));
            }
            if (raoParameters.getRelativeMarginsParameters().map(relativeMarginsParameters -> relativeMarginsParameters.getPtdfBoundaries().isEmpty()).orElse(true)) {
                throw new OpenRaoException(format("Objective function %s requires a config with a non empty boundary set", raoParameters.getObjectiveFunctionParameters().getType()));
            }
        }

        if (raoParameters.getObjectiveFunctionParameters().getType().costOptimization() &&
            (!raoParameters.hasExtension(OpenRaoSearchTreeParameters.class)
                || raoParameters.hasExtension(OpenRaoSearchTreeParameters.class) && raoParameters.getExtension(OpenRaoSearchTreeParameters.class).getMinMarginsParameters().isEmpty())) {
            throw new OpenRaoException(format("Objective function type %s requires a config with costly min margin parameters",
                raoParameters.getObjectiveFunctionParameters().getType()));
        }
    }

    private static void checkCounterTradingPreconditions(RaoInput raoInput) {
        raoInput.getCrac().getCounterTradeRangeActions().stream()
            .filter(action -> action.getAreaId() == null)
            .findFirst()
            .ifPresent(action -> {
                throw new OpenRaoException(format(
                    "Counter trading action %s does not define an area.", action.getId()));
            });
        raoInput.getCrac().getCounterTradeRangeActions().stream()
            .collect(Collectors.groupingBy(CounterTradeRangeAction::getAreaId, Collectors.counting()))
            .entrySet().stream()
            .filter(entry -> entry.getValue() > 1)
            .findFirst()
            .ifPresent(entry -> {
                throw new OpenRaoException(format(
                    "Several counter trading actions target area %s: only one counter trading action per area is supported", entry.getKey()));
            });
        raoInput.getCrac().getCounterTradeRangeActions().forEach(action ->
                action.getUsageRules().stream()
                        .map(UsageRule::getInstant)
                        .filter(instant -> !instant.isPreventive())
                        .findFirst()
                        .ifPresent(instant -> {
                            throw new OpenRaoException(format(
                                    "Counter trading action %s is available at instant %s: only preventive counter trading actions are supported",
                                    action.getId(), instant.getId()));
                        }));
    }

    private static void reportCounterTradingMissingCounterparts(Crac crac, ReportNode reportNode) {
        Set<String> counterTradeAreas = crac.getCounterTradeRangeActions().stream()
            .map(CounterTradeRangeAction::getAreaId)
            .collect(Collectors.toSet());
        for (CounterTradeRangeAction ra : crac.getCounterTradeRangeActions()) {
            boolean hasCounterpart = false;
            for (ConnectedArea connectedArea : ra.getConnectedAreas()) {
                if (counterTradeAreas.contains(connectedArea.getAreaId())) {
                    hasCounterpart = true;
                } else {
                    CommonReports.reportCounterTradeNoCounterpart(reportNode, ra.getId(), ra.getAreaId(), connectedArea.getAreaId());
                }
            }
            if (!hasCounterpart) {
                CommonReports.reportCounterTradeNoConnectedArea(reportNode, ra.getAreaId());
            }
        }
    }

    // a generator redispatched by an injection range action must not belong to a counter-trading GLSK: composing the two
    // is not supported yet, since the injection changes the proportions the GLSK was computed from
    private static void checkCounterTradingInjectionOverlap(Crac crac) {
        Set<String> counterTradedGeneratorIds = crac.getCounterTradeRangeActions().stream()
            .flatMap(ra -> ra.getGlsk().getOrDefault(ra.getAreaId(), Map.of()).keySet().stream())
            .collect(Collectors.toSet());
        crac.getInjectionRangeActions().forEach(injectionRangeAction ->
            injectionRangeAction.getInjectionDistributionKeysIds().keySet().stream()
                .filter(counterTradedGeneratorIds::contains)
                .findFirst()
                .ifPresent(generatorId -> {
                    throw new OpenRaoException(format(
                        "Generator %s is both subject to injection range action %s and to the GLSK of a counter-trading action: this combination is not supported",
                        generatorId, injectionRangeAction.getId()));
                }));
        // network actions are applied before range actions: a generator setpoint would break the frozen generator ordering
        crac.getNetworkActions().forEach(networkAction ->
            networkAction.getElementaryActions().stream()
                .filter(GeneratorAction.class::isInstance)
                .map(action -> ((GeneratorAction) action).getGeneratorId())
                .filter(counterTradedGeneratorIds::contains)
                .findFirst()
                .ifPresent(generatorId -> {
                    throw new OpenRaoException(format(
                        "Generator %s is both subject to network action %s and to the GLSK of a counter-trading action: this combination is not supported",
                        generatorId, networkAction.getId()));
                }));
    }

    public static void checkCnecsThresholdsUnit(final RaoParameters raoParameters,
                                                final RaoInput raoInput,
                                                final ReportNode reportNode) {
        Crac crac = raoInput.getCrac();
        if (!getSensitivityWithLoadFlowParameters(raoParameters).getLoadFlowParameters().isDc()) {
            crac.getFlowCnecs().forEach(flowCnec -> {
                if (flowCnec.getRawLowerBound(TwoSides.ONE, Unit.MEGAWATT).isPresent() ||
                    flowCnec.getRawUpperBound(TwoSides.ONE, Unit.MEGAWATT).isPresent() ||
                    flowCnec.getRawLowerBound(TwoSides.TWO, Unit.MEGAWATT).isPresent() ||
                    flowCnec.getRawUpperBound(TwoSides.TWO, Unit.MEGAWATT).isPresent()
                ) {
                    CommonReports.reportThresholdForFlowCnecDefinedInMwButLoadflowComputationIsInAc(reportNode, flowCnec.getId());
                }
            });
        }
    }

    /**
     * Returns true if any flowCnec has a negative margin.
     * We need to know the unit of the objective function, because a negative margin in A can be positive in MW
     * given different approximations, and vice versa
     */
    public static boolean isAnyMarginNegative(FlowResult flowResult, Set<FlowCnec> flowCnecs, Unit marginUnit) {
        return flowCnecs.stream().anyMatch(flowCnec -> flowResult.getMargin(flowCnec, marginUnit) <= 0);
    }

    /**
     * Evaluates if a remedial action is available.
     * 1) The remedial action has no usage rule: it will not be available.
     * 2) It gathers all the remedial action usage rules and filters out the OnFlowConstraint(InCountry) with no negative margins on their associated cnecs.
     * If there are remaining usage rules, the remedial action is available.
     */
    public static boolean canRemedialActionBeUsed(RemedialAction<?> remedialAction, State state, FlowResult flowResult, Set<FlowCnec> flowCnecs, Network network, RaoParameters raoParameters) {
        return remedialAction.getUsageRules().stream().anyMatch(ur -> isUsageRuleActivated(ur, remedialAction, state, flowResult, flowCnecs, network, getFlowUnit(raoParameters)));
    }

    private static boolean isUsageRuleActivated(UsageRule usageRule, RemedialAction<?> remedialAction, State state, FlowResult flowResult, Set<FlowCnec> flowCnecs, Network network, Unit unit) {
        if (usageRule instanceof OnInstant onInstant) {
            return onInstant.getInstant().equals(state.getInstant());
        } else if (usageRule instanceof OnContingencyState onContingencyState) {
            return onContingencyState.getState().equals(state);
        } else if (usageRule instanceof OnFlowConstraintInCountry onFlowConstraintInCountry) {
            if (onFlowConstraintInCountry.getContingency().isPresent() && !onFlowConstraintInCountry.getContingency().equals(state.getContingency())) {
                return false;
            }
            return isAnyMarginNegative(flowResult, remedialAction.getFlowCnecsConstrainingForOneUsageRule(onFlowConstraintInCountry, flowCnecs, network), unit)
                && onFlowConstraintInCountry.getInstant().equals(state.getInstant());
        } else if (usageRule instanceof OnConstraint<?> onConstraint && onConstraint.getCnec() instanceof FlowCnec flowCnec) {
            if (!onConstraint.getInstant().isPreventive() && !flowCnec.getState().getContingency().equals(state.getContingency())) {
                return false;
            }
            return isAnyMarginNegative(flowResult, remedialAction.getFlowCnecsConstrainingForOneUsageRule(onConstraint, flowCnecs, network), unit)
                && onConstraint.getInstant().equals(state.getInstant());
        } else {
            return false;
        }
    }

    /**
     * Returns the range action from optimizationContext that is available on the latest state
     * strictly before the given state, and that acts on the same network element as rangeAction.
     * ex. in 2P multi-curative, if a PST is available in curative2 and curative3, for state-curative3, the function will return Pair.of(state-curative2, PST)
     */
    public static Pair<RangeAction<?>, State> getLastAvailableRangeActionOnSameNetworkElement(OptimizationPerimeter optimizationContext, RangeAction<?> rangeAction, State state) {

        if (state.isPreventive() || state.equals(optimizationContext.getMainOptimizationState())) {
            // no previous instant
            return null;
        } else if (state.getInstant().isCurative()) {

            // look if a previous instant (preventive or previous curative instant) range action acts on the same network elements
            Optional<State> previousUsageStateOptional = optimizationContext.getRangeActionsPerState()
                .keySet().stream()
                .filter(state1 -> state1.getInstant().comesBefore(state.getInstant()))
                .filter(state1 -> state1.getContingency().equals(state.getContingency()) || state1.getContingency().isEmpty())
                .sorted(
                    Comparator.comparing(
                        (State e) ->
                            e.getInstant().getOrder()
                    ).reversed()
                )
                .findFirst();

            if (previousUsageStateOptional.isPresent()) {
                Optional<RangeAction<?>> correspondingRa = optimizationContext.getRangeActionsPerState().get(previousUsageStateOptional.get()).stream()
                        .filter(ra -> ra.getId().equals(rangeAction.getId()) || sameLever(ra, rangeAction))
                        .findAny();

                if (correspondingRa.isPresent()) {
                    return Pair.of(correspondingRa.get(), previousUsageStateOptional.get());
                }
            }

            return null;
        } else {
            throw new OpenRaoException("Linear optimization does not handle range actions which are neither PREVENTIVE nor CURATIVE.");
        }
    }

    // CT actions have no network element: two of them act on the same lever when they share the same area.
    public static boolean sameLever(RangeAction<?> ra1, RangeAction<?> ra2) {
        if (ra1 instanceof CounterTradeRangeAction ct1 && ra2 instanceof CounterTradeRangeAction ct2) {
            return Objects.equals(ct1.getAreaId(), ct2.getAreaId());
        }
        return ra1.getNetworkElementsIds().equals(ra2.getNetworkElementsIds());
    }

    public static double getLargestCnecThreshold(Set<FlowCnec> flowCnecs, Unit unit) {
        return flowCnecs.stream().filter(Cnec::isOptimized)
            .map(flowCnec ->
                flowCnec.getMonitoredSides().stream().map(side ->
                    Math.max(Math.abs(flowCnec.getUpperBound(side, unit).orElse(0.)), Math.abs(flowCnec.getLowerBound(side, unit).orElse(0.)))).max(Double::compare).orElse(0.))
            .max(Double::compare)
            .orElse(0.);
    }

    public static void applyRemedialActions(Network network, OptimizationResult optResult, State state) {
        optResult.getActivatedNetworkActions().forEach(networkAction -> networkAction.apply(network));
        optResult.getActivatedRangeActions(state).forEach(rangeAction -> rangeAction.apply(network, optResult.getOptimizedSetpoint(rangeAction, state)));
    }

    public static void applyContingency(Network network, State state) {
        if (state.getContingency().isPresent()) {
            Contingency contingency = state.getContingency().orElseThrow();
            if (!contingency.isValid(network)) {
                throw new OpenRaoException("Unable to apply contingency " + contingency.getId());
            }
            contingency.toModification().apply(network, (ComputationManager) null);
        }
    }

    public static int getNumberOfConnectedComponent(Network network) {
        return Math.toIntExact(StreamSupport.stream(network.getBusBreakerView().getBuses().spliterator(), false)
            .map(Bus::getConnectedComponent)
            .distinct()
            .count());
    }

    // TODO: find a better place for this function
    public static Unit getFlowUnit(final RaoParameters raoParameters) {
        return getSensitivityWithLoadFlowParameters(raoParameters).getLoadFlowParameters().isDc() ? Unit.MEGAWATT : Unit.AMPERE;
    }

    public static void fillWithActivatedRemedialActions(RaoResultImpl.RaoResultImplBuilder raoResultBuilder,
                                                        OptimizationResult preventiveOptimizationResult,
                                                        State preventiveState) {
        fillForState(raoResultBuilder, preventiveOptimizationResult, preventiveState);
    }

    public static void fillWithActivatedRemedialActions(RaoResultImpl.RaoResultImplBuilder raoResultBuilder,
                                                        OptimizationResult preventiveOptimizationResult,
                                                        State preventiveState,
                                                        Map<State, PostPerimeterResult> postContingencyResults) {
        fillForState(raoResultBuilder, preventiveOptimizationResult, preventiveState);
        postContingencyResults.forEach((state, postPerimeterResult) -> fillForState(raoResultBuilder, postPerimeterResult.optimizationResult(), state));
    }

    public static void fillForState(RaoResultImpl.RaoResultImplBuilder raoResultBuilder, OptimizationResult optimizationResult, State state) {
        optimizationResult.getActivatedNetworkActions().forEach(
            ra -> raoResultBuilder.addNetworkActionActivation(ra, state)
        );
        optimizationResult.getActivatedRangeActions(state).forEach(
            ra -> raoResultBuilder.addRangeActionActivation(ra, state, optimizationResult.getOptimizedSetpoint(ra, state))
        );
    }

    public static boolean computeSecurityStatus(Crac crac,
                                                FlowResult postPrasFlowResult,
                                                Map<State, PostPerimeterResult> postContingencyResults,
                                                Unit flowUnit,
                                                Set<String> operatorsNotSharingCras) {
        Set<FlowCnec> preventiveAndOutageCnecs = new HashSet<>(crac.getFlowCnecs(crac.getPreventiveState()));
        crac.getStates(crac.getOutageInstant()).forEach(state -> preventiveAndOutageCnecs.addAll(crac.getFlowCnecs(state)));

        if (!computeSecurityStatus(preventiveAndOutageCnecs, postPrasFlowResult, flowUnit, operatorsNotSharingCras)) {
            return false;
        }

        for (State state : postContingencyResults.keySet()) {
            PostPerimeterResult postPerimeterResult = postContingencyResults.get(state);
            if (postPerimeterResult.optimizationResult().getComputationStatus(state) != ComputationStatus.FAILURE) {
                if (!computeSecurityStatus(
                    crac.getFlowCnecs(state),
                    postPerimeterResult.prePerimeterResultForAllFollowingStates(),
                    flowUnit,
                    operatorsNotSharingCras)
                ) {
                    return false;
                }
            }
        }

        return true;
    }

    public static boolean computeSecurityStatus(Set<FlowCnec> flowCnecs, FlowResult flowResult, Unit flowUnit, Set<String> operatorsNotSharingCras) {
        return flowCnecs.stream()
            .filter(FlowCnec::isOptimized) // ignore MNECs
            .filter(flowCnec -> !cnecBelongsToTsoNotSharingCras(flowCnec, operatorsNotSharingCras)
                || !flowCnec.getState().getInstant().isCurative())
            .allMatch(flowCnec -> flowResult.getMargin(flowCnec, flowUnit) >= 0);
    }

    private static boolean cnecBelongsToTsoNotSharingCras(FlowCnec flowCnec, Set<String> operatorsNotSharingCras) {
        return operatorsNotSharingCras != null
            && flowCnec.getOperator() != null
            && operatorsNotSharingCras.contains(flowCnec.getOperator());
    }

    public static Set<String> getOperatorsNotSharingCras(Crac crac, RaoParameters raoParameters) {
        NotOptimizedCnecsParameters notOptimizedCnecsParameters = raoParameters.getNotOptimizedCnecsParameters();
        return notOptimizedCnecsParameters.getDoNotOptimizeCurativeCnecsForTsosWithoutCras()
            ? crac.findOperatorsNotSharingCras()
            : Collections.emptySet();
    }

    public static RaoInterruptedException handleRaoInterruptedException(final RaoResult intermediateRaoResult,
                                                                        final TerminationReason terminationReason,
                                                                        final String earlyStoppingStep) {
        if (intermediateRaoResult.getExtension(Metadata.class) != null) {
            intermediateRaoResult.removeExtension(Metadata.class);
        }
        Metadata metadata = Metadata.builder()
            .withTerminationReason(terminationReason)
            .withExecutionDetails(earlyStoppingStep)
            .build();
        intermediateRaoResult.addExtension(Metadata.class, metadata);
        return new RaoInterruptedException(intermediateRaoResult);
    }
}
