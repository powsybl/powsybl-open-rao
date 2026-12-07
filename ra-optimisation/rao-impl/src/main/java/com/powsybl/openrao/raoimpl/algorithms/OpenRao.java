/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with
 * this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.algorithms;

import com.google.auto.service.AutoService;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.InstantKind;
import com.powsybl.openrao.data.crac.api.RemedialAction;
import com.powsybl.openrao.data.crac.api.cnec.FlowCnec;
import com.powsybl.openrao.data.crac.api.usagerule.OnConstraint;
import com.powsybl.openrao.data.crac.api.usagerule.OnFlowConstraintInCountry;
import com.powsybl.openrao.data.raoresult.api.RaoResult;
import com.powsybl.openrao.data.raoresult.impl.RaoResultImpl;
import com.powsybl.openrao.raoapi.RaoInput;
import com.powsybl.openrao.raoapi.RaoInterruptedException;
import com.powsybl.openrao.raoapi.RaoProvider;
import com.powsybl.openrao.raoapi.RaoStopCondition;
import com.powsybl.openrao.raoapi.TimeCoupledRaoInput;
import com.powsybl.openrao.raoapi.parameters.RaoParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.FastRaoParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.OpenRaoSearchTreeParameters;
import com.powsybl.openrao.raoimpl.reports.OpenRaoReports;

import java.time.Instant;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * OpenRAO main RAO provider dealing with topological, linear, single-timestamped and time-coupled situations.
 *
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
@AutoService(RaoProvider.class)
public class OpenRao implements RaoProvider {
    @Override
    public String getName() {
        return "OpenRAO";
    }

    @Override
    public CompletableFuture<RaoResult> run(TimeCoupledRaoInput raoInput, RaoParameters parameters, ReportNode reportNode, RaoStopCondition raoStopCondition) {
        Supplier<RaoResult> defaultRaoResultSupplier = () -> RaoResultImpl.builder(raoInput.getRaoInputs().map(RaoInput::getCrac)).build();
        if (raoInput.getRaoInputs().map(RaoInput::getCrac).getDataPerTimestamp().values().stream().allMatch(crac -> isLinearOnly(crac, parameters))) {
            OpenRaoReports.reportLinearOnlySituationDetected(reportNode);
            return wrapEngineWithInterruptionCheck(defaultRaoResultSupplier, () -> new LinearRao().run(raoInput, parameters, reportNode, raoStopCondition));
        }
        OpenRaoReports.reportTimeCoupledSituationDetected(reportNode);
        try {
            return new Marmot().run(raoInput, parameters, reportNode, raoStopCondition);
        } catch (RaoInterruptedException interruptedException) {
            return CompletableFuture.completedFuture(
                interruptedException.getRaoResult().orElse(defaultRaoResultSupplier.get())
            );
        }
    }

    @Override
    public CompletableFuture<RaoResult> run(RaoInput raoInput, RaoParameters parameters, ReportNode reportNode, RaoStopCondition raoStopCondition) {
        return run(raoInput, parameters, null, reportNode, raoStopCondition);
    }

    /**
     * @deprecated since 7.6.0. Use {@link RaoStopCondition} instead.
     */
    @Deprecated(since = "7.6.0")
    @Override
    public CompletableFuture<RaoResult> run(RaoInput raoInput, RaoParameters parameters, Instant targetEndInstant, ReportNode reportNode) {
        return run(raoInput, parameters, targetEndInstant, reportNode, RaoStopCondition.NO_OP);
    }

    /**
     * @deprecated since 7.6.0. Use {@link RaoStopCondition} instead.
     */
    @Deprecated(since = "7.6.0")
    public CompletableFuture<RaoResult> run(RaoInput raoInput, RaoParameters parameters, Instant targetEndInstant, ReportNode reportNode, RaoStopCondition raoStopCondition) {
        Crac crac = raoInput.getCrac();
        FastRaoParameters fastRaoParameters = parameters.getExtension(FastRaoParameters.class);
        Supplier<RaoResult> defaultRaoResultSupplier = () -> RaoResultImpl.builder(crac).build();
        if (isLinearOnly(raoInput.getCrac(), parameters)) {
            OpenRaoReports.reportLinearOnlySituationDetected(reportNode);
            return wrapEngineWithInterruptionCheck(defaultRaoResultSupplier, () -> new LinearRao().run(raoInput, parameters, reportNode, raoStopCondition));
        }
        if (raoInput.getCrac().getInstants(InstantKind.CURATIVE).size() > 1) {
            OpenRaoReports.reportMultiCurativeSituationDetected(reportNode);
            return wrapEngineWithInterruptionCheck(defaultRaoResultSupplier, () -> new CastorFullOptimization(raoInput, parameters, targetEndInstant, reportNode, raoStopCondition).run());
        } else if (fastRaoParameters == null) {
            OpenRaoReports.reportCastorAlgorithmSelected(reportNode);
            return wrapEngineWithInterruptionCheck(defaultRaoResultSupplier, () -> new CastorFullOptimization(raoInput, parameters, targetEndInstant, reportNode, raoStopCondition).run());
        } else {
            OpenRaoReports.reportFastRaoAlgorithmSelected(reportNode);
            return wrapEngineWithInterruptionCheck(defaultRaoResultSupplier, () -> new FastRao().run(raoInput, parameters, targetEndInstant, reportNode, raoStopCondition));
        }
    }

    private static CompletableFuture<RaoResult> wrapEngineWithInterruptionCheck(Supplier<RaoResult> defaultRaoResultSupplier, Callable<CompletableFuture<RaoResult>> engine) {
        try {
            return engine.call();
        } catch (RaoInterruptedException interruptedException) {
            return CompletableFuture.completedFuture(interruptedException.getRaoResult().orElse(defaultRaoResultSupplier.get()));
        } catch (Exception e) {
            throw new OpenRaoException(e.getMessage(), e);
        }
    }

    /**
     * Determine whether a timestamp can be optimized using the linear RAO only. The criteria are:
     * <ol>
     *     <li>no topological actions (cannot be linearized)</li>
     *     <li>no HVDC range actions (cannot activate AC emulation which is a network action)</li>
     *     <li>no automatons (require an isolated perimeter)</li>
     *     <li>no unoptimized curative CNECs for TSOS without CRAs (identified bugged feature)</li>
     *     <li>no onFlowConstraint usage rules (may need RAs availability status refresh at each iteration + onFlowConstraint computed from initial and not after PRAs)</li>
     *     <li>no loop flow limitations (to implement properly)</li>
     * </ol>
     *
     * @param crac          the CRAC of the timestamp
     * @param raoParameters the global RAO parameters
     * @return {@code true} if the timestamp can be optimized using the linear RAO only, {@code false} otherwise
     * @hidden TODO: iteratively remove banned behaviors as features get implemented
     */
    private static boolean isLinearOnly(Crac crac, RaoParameters raoParameters) {
        return crac.getNetworkActions().isEmpty()
            && crac.getHvdcRangeActions().isEmpty()
            && hasNoAutomatons(crac)
            && !raoParameters.getNotOptimizedCnecsParameters().getDoNotOptimizeCurativeCnecsForTsosWithoutCras()
            && hasNoOnFlowConstraintUsageRules(crac)
            && hasNoLoopFlowLimitations(raoParameters);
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

    private static boolean hasNoLoopFlowLimitations(RaoParameters raoParameters) {
        return raoParameters.getLoopFlowParameters().isEmpty()
            && (raoParameters.getExtension(OpenRaoSearchTreeParameters.class) == null
            || raoParameters.getExtension(OpenRaoSearchTreeParameters.class).getLoopFlowParameters().isEmpty());
    }
}
