/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.algorithms;

import com.powsybl.commons.report.ReportNode;
import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.commons.SinglePointTemporalData;
import com.powsybl.openrao.commons.TemporalData;
import com.powsybl.openrao.commons.TemporalDataImpl;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.Instant;
import com.powsybl.openrao.data.crac.api.InstantKind;
import com.powsybl.openrao.data.crac.api.RaUsageLimits;
import com.powsybl.openrao.data.crac.api.RemedialAction;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.cnec.FlowCnec;
import com.powsybl.openrao.data.crac.api.usagerule.OnConstraint;
import com.powsybl.openrao.data.crac.api.usagerule.OnFlowConstraintInCountry;
import com.powsybl.openrao.data.raoresult.api.ComputationStatus;
import com.powsybl.openrao.data.raoresult.api.RaoResult;
import com.powsybl.openrao.data.timecoupledconstraints.TimeCoupledConstraints;
import com.powsybl.openrao.raoapi.RaoInput;
import com.powsybl.openrao.raoapi.RaoInterruptionKind;
import com.powsybl.openrao.raoapi.RaoStopCondition;
import com.powsybl.openrao.raoapi.TimeCoupledRaoInput;
import com.powsybl.openrao.raoapi.parameters.RaoParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.OpenRaoSearchTreeParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoCostlyMinMarginParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoRangeActionsOptimizationParameters;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.LinearRaoUtils;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.inputs.IteratingLinearOptimizerInput;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.parameters.IteratingLinearOptimizerParameters;
import com.powsybl.openrao.raoimpl.commons.ToolProvider;
import com.powsybl.openrao.raoimpl.commons.objectivefunction.ObjectiveFunction;
import com.powsybl.openrao.raoimpl.commons.optimizationperimeters.OptimizationPerimeter;
import com.powsybl.openrao.raoimpl.commons.parameters.RangeActionLimitationParameters;
import com.powsybl.openrao.raoimpl.commons.parameters.UnoptimizedCnecParameters;
import com.powsybl.openrao.raoimpl.reports.LinearRaoReports;
import com.powsybl.openrao.raoimpl.result.api.LinearProblemStatus;
import com.powsybl.openrao.raoimpl.result.api.PrePerimeterResult;
import com.powsybl.openrao.raoimpl.result.impl.GlobalFlowResult;
import com.powsybl.openrao.raoimpl.result.impl.GlobalLinearOptimizationResult;
import com.powsybl.openrao.raoimpl.result.impl.RangeActionActivationResultImpl;
import com.powsybl.openrao.raoimpl.result.impl.RaoResultGenerator;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoRangeActionsOptimizationParameters.RaRangeShrinking.ENABLED;
import static com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoRangeActionsOptimizationParameters.RaRangeShrinking.ENABLED_IN_FIRST_PRAO_AND_CRAO;
import static com.powsybl.openrao.raoimpl.commons.RaoUtil.getFlowUnit;

/**
 * RAO Provider that optimizes only linear remedial actions:
 * <ul>
 *     <li>PSTs</li>
 *     <li>HVDC range actions that do not rely on AC emulation initially</li>
 *     <li>Redispatching</li>
 *     <li>Counter-Trading</li>
 * </ul>
 *
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 * @apiNote Counter-trade remedial actions are not yet implemented in RAO
 */
public class LinearRao {

    private static final String LINEAR_OPTIMIZATION_VARIANT = "LinearOptimization";

    CompletableFuture<RaoResult> run(TimeCoupledRaoInput raoInput, RaoParameters raoParameters, ReportNode reportNode, RaoStopCondition raoStopCondition) {
        RaoInterrupter raoInterrupter = new RaoInterrupter(() -> raoStopCondition.getInterruptionKind() == RaoInterruptionKind.AS_SOON_AS_POSSIBLE);

        TemporalData<Network> networks = raoInput.getRaoInputs().map(RaoInput::getNetwork);
        MultiNetworkVariantManager variantManager = new MultiNetworkVariantManager(networks, LINEAR_OPTIMIZATION_VARIANT);

        raoInput.getRaoInputs().getDataPerTimestamp().forEach((timestamp, r) -> LinearRaoUtils.initData(r, raoParameters, reportNode));
        TemporalData<Crac> cracs = raoInput.getRaoInputs().map(RaoInput::getCrac);
        // TODO: int parallelism = Math.min(MultithreadingParameters.getAvailableCPUs(raoParameters), timestamps.size());

        // run initial sensitivity analysis
        TemporalData<ToolProvider> toolProviders = raoInput.getRaoInputs().map(r -> ToolProvider.buildFromRaoInputAndParameters(r, raoParameters));
        // TODO: speed up initial sensi with multi-threading
        TemporalData<PrePerimeterResult> initialFlowResults = TemporalData.map(
            networks, cracs, toolProviders,
            (network, crac, toolProvider) -> LinearRaoUtils.runInitialSensitivityAnalysis(network, crac, toolProvider, raoParameters, reportNode, raoInterrupter)
        );

        // exit if any sensitivity analysis failed
        GlobalFlowResult initialGlobalFlowResult = new GlobalFlowResult(initialFlowResults);
        if (initialGlobalFlowResult.getComputationStatus() == ComputationStatus.FAILURE) {
            return CompletableFuture.completedFuture(LinearRaoUtils.generateFailedRaoResult(cracs, initialGlobalFlowResult));
        }

        // create optimization perimeters
        TemporalData<OptimizationPerimeter> optimizationPerimeters = TemporalData.map(
            raoInput.getRaoInputs(), initialFlowResults,
            (inidividualRaoInput, initialFlowResult) -> LinearRaoUtils.getOptimizationPerimeter(
                inidividualRaoInput.getPerimeter(),
                inidividualRaoInput.getCrac(),
                inidividualRaoInput.getNetwork(),
                initialFlowResult,
                raoParameters,
                reportNode
            )
        );

        // create global objective function
        ObjectiveFunction globalObjectiveFunction = ObjectiveFunction.build(
            optimizationPerimeters.flatMap(OptimizationPerimeter::getFlowCnecs),
            optimizationPerimeters.flatMap(OptimizationPerimeter::getLoopFlowCnecs),
            initialGlobalFlowResult,
            initialGlobalFlowResult, // always building from preventive so prePerimeter = initial -> TODO
            cracs.flatMap(Crac::findOperatorsNotSharingCras),
            raoParameters,
            optimizationPerimeters.flatMap(OptimizationPerimeter::getRangeActionOptimizationStates)
        );

        // generate initial result
        GlobalLinearOptimizationResult initialOptimizationResult = new GlobalLinearOptimizationResult(
            initialFlowResults.map(PrePerimeterResult::getFlowResult),
            initialFlowResults.map(PrePerimeterResult::getSensitivityResult),
            initialFlowResults.map(RangeActionActivationResultImpl::new),
            new TemporalDataImpl<>(),
            globalObjectiveFunction,
            LinearProblemStatus.OPTIMAL,
            reportNode
        );

        // create linear optimizer inputs
        TemporalData<IteratingLinearOptimizerInput> optimizerInputsPerTimestamp = TemporalData.map(
            raoInput.getRaoInputs(), initialFlowResults, optimizationPerimeters, toolProviders,
            (input, initialFlowResult, optimizationPerimeter, toolProvider) ->
                LinearRaoUtils.buildOptimizerInput(input, optimizationPerimeter, initialFlowResult, toolProvider, globalObjectiveFunction)
        );
        TimeCoupledIteratingLinearOptimizerInput optimizerInputs = new TimeCoupledIteratingLinearOptimizerInput(
            optimizerInputsPerTimestamp, globalObjectiveFunction, raoInput.getTimeCoupledConstraints(), false
        );
        IteratingLinearOptimizerParameters linearOptimizerParameters = buildOptimizerParameters(raoParameters, optimizationPerimeters, cracs, reportNode);

        // run optimizer
        GlobalLinearOptimizationResult optimizationResult = TimeCoupledIteratingLinearOptimizer.optimize(optimizerInputs, linearOptimizerParameters, reportNode, raoInterrupter);

        // handle infeasible situations
        if (optimizationResult.getStatus() == LinearProblemStatus.INFEASIBLE) {
            LinearRaoReports.reportInfeasibleLinearRao(reportNode);
            LinearRaoReports.reportUnoptimizedLinearRaoResults(initialOptimizationResult, 10, raoParameters, reportNode);
            RaoResult raoResult = LinearRaoUtils.mergeLinearOptimizationResults(
                cracs,
                initialFlowResults,
                initialOptimizationResult,
                optimizationResult,
                raoParameters,
                reportNode
            );
            variantManager.reset();
            return CompletableFuture.completedFuture(raoResult);
        }

        LinearRaoReports.reportRangeActionsVariations(reportNode, optimizationResult, optimizationPerimeters.flatMap(OptimizationPerimeter::getMonitoredStates));
        LinearRaoReports.reportInitialLinearRaoResults(initialOptimizationResult, 10, raoParameters, reportNode);
        LinearRaoReports.reportFinalLinearRaoResults(optimizationResult, 10, raoParameters, reportNode);

        RaoResult raoResult = LinearRaoUtils.mergeLinearOptimizationResults(cracs, initialFlowResults, initialOptimizationResult, optimizationResult, raoParameters, reportNode);
        variantManager.reset();
        return CompletableFuture.completedFuture(raoResult);
    }

    CompletableFuture<RaoResult> run(RaoInput raoInput, RaoParameters parameters, ReportNode reportNode, RaoStopCondition raoStopCondition) {
        RaoInterrupter raoInterrupter = new RaoInterrupter(() -> raoStopCondition.getInterruptionKind() == RaoInterruptionKind.AS_SOON_AS_POSSIBLE);
        if (raoInput.getCrac().getFlowCnecs().isEmpty()) {
            Crac crac = raoInput.getCrac();
            PrePerimeterResult initialResult = new PrePerimeterSensitivityAnalysis(
                crac, crac.getFlowCnecs(), crac.getRangeActions(), parameters, ToolProvider.buildFromRaoInputAndParameters(raoInput, parameters), true, raoInterrupter
            ).runInitialSensitivityAnalysis(raoInput.getNetwork(), reportNode);
            return CompletableFuture.completedFuture(RaoResultGenerator.empty(crac, LinearRaoUtils.EXECUTION_DETAILS, initialResult, parameters));
        }
        TemporalData<RaoInput> raoInputs = raoInput.getCrac().getTimestamp().isPresent()
            ? new SinglePointTemporalData<>(raoInput, raoInput.getCrac().getTimestamp().get())
            : new SinglePointTemporalData<>(raoInput);
        TimeCoupledRaoInput timeCoupledRaoInput = new TimeCoupledRaoInput(raoInputs, new TimeCoupledConstraints());
        return run(timeCoupledRaoInput, parameters, reportNode, raoStopCondition);
    }

    private static IteratingLinearOptimizerParameters buildOptimizerParameters(RaoParameters raoParameters,
                                                                               TemporalData<OptimizationPerimeter> optimizationPerimeters,
                                                                               TemporalData<Crac> cracs,
                                                                               ReportNode reportNode) {
        OpenRaoSearchTreeParameters openRaoSearchTreeParameters = raoParameters.hasExtension(OpenRaoSearchTreeParameters.class)
            ? raoParameters.getExtension(OpenRaoSearchTreeParameters.class)
            : new OpenRaoSearchTreeParameters(reportNode);
        IteratingLinearOptimizerParameters.LinearOptimizerParametersBuilder parameters = IteratingLinearOptimizerParameters.create()
            .withObjectiveFunction(raoParameters.getObjectiveFunctionParameters().getType())
            .withFlowUnit(getFlowUnit(raoParameters))
            .withRangeActionParameters(raoParameters.getRangeActionsOptimizationParameters())
            .withRangeActionParametersExtension(openRaoSearchTreeParameters.getRangeActionsOptimizationParameters())
            .withMaxNumberOfIterations(openRaoSearchTreeParameters.getRangeActionsOptimizationParameters().getMaxMipIterations())
            .withRaRangeShrinking(ENABLED.equals(openRaoSearchTreeParameters.getRangeActionsOptimizationParameters().getRaRangeShrinking())
                || ENABLED_IN_FIRST_PRAO_AND_CRAO.equals(openRaoSearchTreeParameters.getRangeActionsOptimizationParameters().getRaRangeShrinking()))
            .withSolverParameters(openRaoSearchTreeParameters.getRangeActionsOptimizationParameters().getLinearOptimizationSolver())
            .withRaLimitationParameters(getRaLimitationParameters(optimizationPerimeters, cracs))
            .withUnoptimizedCnecParameters(UnoptimizedCnecParameters.build(raoParameters.getNotOptimizedCnecsParameters(), cracs.flatMap(Crac::findOperatorsNotSharingCras)))
            .withMinMarginParameters(openRaoSearchTreeParameters.getMinMarginsParameters().orElse(new SearchTreeRaoCostlyMinMarginParameters()));
        raoParameters.getMnecParameters().ifPresent(parameters::withMnecParameters);
        openRaoSearchTreeParameters.getMnecParameters().ifPresent(parameters::withMnecParametersExtension);
        raoParameters.getLoopFlowParameters().ifPresent(parameters::withLoopFlowParameters);
        openRaoSearchTreeParameters.getLoopFlowParameters().ifPresent(parameters::withLoopFlowParametersExtension);
        openRaoSearchTreeParameters.getRelativeMarginsParameters().ifPresent(parameters::withMaxMinRelativeMarginParameters);
        return parameters.build();
    }

    private static RangeActionLimitationParameters getRaLimitationParameters(TemporalData<OptimizationPerimeter> optimizationPerimeters, TemporalData<Crac> cracs) {
        RangeActionLimitationParameters limitationParameters = new RangeActionLimitationParameters();
        List<OffsetDateTime> timestamps = cracs.getTimestamps();

        for (OffsetDateTime timestamp : timestamps) {
            Crac crac = cracs.getData(timestamp).orElseThrow();
            Map<Instant, RaUsageLimits> usageLimits = crac.getRaUsageLimitsPerInstant();
            OptimizationPerimeter optimizationPerimeter = optimizationPerimeters.getData(timestamp).orElseThrow();
            for (State state : optimizationPerimeter.getRangeActionOptimizationStates()) {
                if (usageLimits.containsKey(state.getInstant())) {
                    RaUsageLimits raUsageLimits = usageLimits.get(state.getInstant());
                    Integer maxRa = raUsageLimits.getMaxRa();
                    Map<String, Integer> maxPstPerTso = new HashMap<>(raUsageLimits.getMaxPstPerTso());
                    Map<String, Integer> maxRaPerTso = new HashMap<>(raUsageLimits.getMaxRaPerTso());
                    Map<String, Integer> maxElementaryActionsPerTso = new HashMap<>(raUsageLimits.getMaxElementaryActionsPerTso());

                    limitationParameters.setMaxRangeAction(state, maxRa);
                    limitationParameters.setMaxPstPerTso(state, maxPstPerTso);
                    limitationParameters.setMaxRangeActionPerTso(state, maxRaPerTso);
                    limitationParameters.setMaxElementaryActionsPerTso(state, maxElementaryActionsPerTso);
                }
            }
        }

        return limitationParameters;
    }

    /**
     * Determine whether a timestamp can be optimized using the linear RAO only. The criteria are:
     * <ol>
     *     <li>no topological actions (cannot be linearized)</li>
     *     <li>no AC emulation HVDC range actions (cannot activate AC emulation which is a network action)</li>
     *     <li>no automatons (require an isolated perimeter)</li>
     *     <li>no unoptimized curative CNECs for TSOS without CRAs (identified bugged feature)</li>
     *     <li>no onFlowConstraint usage rules (may need RAs availability status refresh at each iteration + onFlowConstraint computed from initial and not after PRAs)</li>
     * </ol>
     *
     * @param raoInput      the {@link RaoInput} of the timestamp
     * @param raoParameters the global RAO parameters
     * @return {@code true} if the timestamp can be optimized using the linear RAO only, {@code false} otherwise
     * @hidden TODO: iteratively remove banned behaviors as features get implemented
     */
    public static boolean supportsCase(RaoInput raoInput, RaoParameters raoParameters) {
        return !SearchTreeRaoRangeActionsOptimizationParameters.getSeparatePreventiveAndCurativeOptimizations(raoParameters)
            && raoInput.getCrac().getNetworkActions().isEmpty()
            && hasNoAcEmulationHvdcRangeActions(raoInput.getCrac(), raoInput.getNetwork())
            && hasNoAutomatons(raoInput.getCrac())
            && !raoParameters.getNotOptimizedCnecsParameters().getDoNotOptimizeCurativeCnecsForTsosWithoutCras()
            && hasNoOnFlowConstraintUsageRules(raoInput.getCrac());
    }

    private static boolean hasNoAcEmulationHvdcRangeActions(Crac crac, Network network) {
        return crac.getHvdcRangeActions().stream().noneMatch(hvdcRangeAction -> hvdcRangeAction.isAngleDroopActivePowerControlEnabled(network));
    }

    private static boolean hasNoAutomatons(Crac crac) {
        if (crac.hasAutoInstant()) {
            return crac.getStates(crac.getInstant(InstantKind.AUTO)).stream()
                .allMatch(autoState -> crac.getRangeActions(autoState).isEmpty());
        }
        return true;
    }

    private static boolean hasNoOnFlowConstraintUsageRules(Crac crac) {
        return crac.getRemedialActions().stream()
            .map(RemedialAction::getUsageRules)
            .allMatch(usageRules -> usageRules.stream().filter(
                    usageRule -> usageRule instanceof OnFlowConstraintInCountry
                        || usageRule instanceof OnConstraint<?> onConstraint
                        && onConstraint.getCnec() instanceof FlowCnec
                ).toList().isEmpty()
            );
    }
}
