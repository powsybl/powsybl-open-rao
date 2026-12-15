/*
 * Copyright (c) 2020, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.sensitivityanalysis;

import com.powsybl.computation.ComputationManager;
import com.powsybl.computation.local.LocalComputationManager;
import com.powsybl.glsk.commons.ZonalData;
import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.commons.Unit;
import com.powsybl.openrao.data.crac.api.Instant;
import com.powsybl.openrao.data.crac.api.cnec.FlowCnec;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.openrao.data.crac.api.virtualnetwork.VirtualNetwork;
import com.powsybl.sensitivity.SensitivityAnalysisParameters;
import com.powsybl.sensitivity.SensitivityVariableSet;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import static com.powsybl.openrao.commons.logs.OpenRaoLoggerProvider.BUSINESS_WARNS;
import static com.powsybl.openrao.commons.logs.OpenRaoLoggerProvider.TECHNICAL_LOGS;

/**
 * An interface with the engine that computes sensitivities and flows needed in the RAO.
 *
 * @author Viktor Terrier {@literal <viktor.terrier at rte-france.com>}
 * @author Philippe Edwards {@literal <philippe.edwards at rte-france.com>}
 * @author Baptiste Seguinot {@literal <baptiste.seguinot at rte-france.com>}
 */
public final class SystematicSensitivityInterface {
    /**
     * Name of sensitivity analysis provider
     */
    private String sensitivityProvider;

    /**
     * Sensitivity configurations, containing sensitivity analysis configuration
     */
    private SensitivityAnalysisParameters parameters;

    /**
     * The sensitivity provider to be used in the sensitivity analysis
     */
    private CnecSensitivityProvider cnecSensitivityProvider;

    /**
     * The remedialActions that are applied in the initial network or after some contingencies
     */
    private AppliedRemedialActions appliedRemedialActions;
    private Instant outageInstant;
    private ComputationManager computationManager;
    private ActionPool actionPool = ActionPool.empty();

    /**
     * Builder
     */
    public static final class SystematicSensitivityInterfaceBuilder {
        private String sensitivityProvider;
        private SensitivityAnalysisParameters defaultParameters;
        private final MultipleSensitivityProvider multipleSensitivityProvider = new MultipleSensitivityProvider();
        private AppliedRemedialActions appliedRemedialActions;
        private boolean providerInitialised = false;
        private Instant outageInstant;
        private ComputationManager computationManager;
        private ActionPool actionPool = ActionPool.empty();

        private SystematicSensitivityInterfaceBuilder() {

        }

        public SystematicSensitivityInterfaceBuilder withSensitivityProviderName(String sensitivityProvider) {
            this.sensitivityProvider = sensitivityProvider;
            return this;
        }

        public SystematicSensitivityInterfaceBuilder withParameters(SensitivityAnalysisParameters defaultParameters) {
            this.defaultParameters = defaultParameters;
            return this;
        }

        public SystematicSensitivityInterfaceBuilder withSensitivityProvider(CnecSensitivityProvider cnecSensitivityProvider) {
            if (Objects.isNull(cnecSensitivityProvider)) {
                throw new OpenRaoException("Null sensitivity provider.");
            }
            this.multipleSensitivityProvider.addProvider(cnecSensitivityProvider);
            providerInitialised = true;
            return this;
        }

        public SystematicSensitivityInterfaceBuilder withPtdfSensitivities(ZonalData<SensitivityVariableSet> glsk, Set<FlowCnec> cnecs, Set<Unit> units) {
            return this.withSensitivityProvider(new PtdfSensitivityProvider(glsk, cnecs, units));
        }

        public SystematicSensitivityInterfaceBuilder withRangeActionSensitivities(Set<RangeAction<?>> rangeActions, Set<FlowCnec> cnecs, Set<Unit> units) {
            return this.withSensitivityProvider(new RangeActionSensitivityProvider(rangeActions, cnecs, units));
        }

        public SystematicSensitivityInterfaceBuilder withLoadflow(Set<FlowCnec> cnecs, Set<Unit> units) {
            return this.withSensitivityProvider(new LoadflowProvider(cnecs, units));
        }

        public SystematicSensitivityInterfaceBuilder withAppliedRemedialActions(AppliedRemedialActions appliedRemedialActions) {
            this.appliedRemedialActions = appliedRemedialActions;
            return this;
        }

        public SystematicSensitivityInterfaceBuilder withOutageInstant(Instant outageInstant) {
            if (!outageInstant.isOutage()) {
                throw new OpenRaoException("Instant provided in the systematic sensitivity builder has to be an outage");
            }
            this.outageInstant = outageInstant;
            return this;
        }

        public SystematicSensitivityInterfaceBuilder withComputationManager(ComputationManager computationManager) {
            this.computationManager = computationManager;
            return this;
        }

        /**
         * Actions declared to every analysis, in addition to the ones it simulates
         */
        public SystematicSensitivityInterfaceBuilder withActionPool(ActionPool actionPool) {
            this.actionPool = Objects.requireNonNull(actionPool);
            return this;
        }

        public SystematicSensitivityInterface build() {
            if (Objects.isNull(sensitivityProvider)) {
                throw new OpenRaoException("Please provide a sensitivity provider implementation name when building a SystematicSensitivityInterface");
            }
            if (!providerInitialised) {
                throw new OpenRaoException("Sensitivity provider has not been initialized");
            }
            if (Objects.isNull(defaultParameters)) {
                defaultParameters = new SensitivityAnalysisParameters();
            }
            if (Objects.isNull(outageInstant)) {
                throw new OpenRaoException("Outage instant has not been defined in the systematic sensitivity interface");
            }
            if (Objects.isNull(computationManager)) {
                computationManager = LocalComputationManager.getDefault();
            }
            SystematicSensitivityInterface systematicSensitivityInterface = new SystematicSensitivityInterface();
            systematicSensitivityInterface.sensitivityProvider = sensitivityProvider;
            systematicSensitivityInterface.parameters = defaultParameters;
            systematicSensitivityInterface.cnecSensitivityProvider = multipleSensitivityProvider;
            systematicSensitivityInterface.appliedRemedialActions = appliedRemedialActions;
            systematicSensitivityInterface.outageInstant = outageInstant;
            systematicSensitivityInterface.computationManager = computationManager;
            systematicSensitivityInterface.actionPool = actionPool;
            return systematicSensitivityInterface;
        }
    }

    public static SystematicSensitivityInterfaceBuilder builder() {
        return new SystematicSensitivityInterfaceBuilder();
    }

    SystematicSensitivityInterface() {

    }

    /**
     * Run the systematic sensitivity analysis on the given network and crac, and associates the
     * SystematicSensitivityResult to the given network variant.
     */
    /**
     * Same as {@link #run(Network, HvdcLinesState)}, the state of the HVDC lines being read in the network.
     * It must only be used when the network is known to be in the situation on which the analysis is run.
     */
    public SystematicSensitivityResult run(Network network) {
        return run(network, HvdcLinesState.fromNetwork(network));
    }

    /**
     * @param hvdcLinesState state of the HVDC lines in the situation on which the analysis is run (it is not read in
     *                       the network)
     */
    public SystematicSensitivityResult run(Network network, HvdcLinesState hvdcLinesState) {
        return run(network, hvdcLinesState, NetworkConnectivity.ofNetwork(network));
    }

    /**
     * @param hvdcLinesState      state of the HVDC lines in the situation on which the analysis is run (it is not
     *                            read in the network)
     * @param networkConnectivity connection of the network elements in the situation on which the analysis is run (it
     *                            is not read in the network)
     */
    public SystematicSensitivityResult run(Network network, HvdcLinesState hvdcLinesState, NetworkConnectivity networkConnectivity) {
        return run(network, hvdcLinesState, networkConnectivity, SimulatedRemedialActions.none());
    }

    /**
     * @param baseCaseRemedialActions remedial actions of the situation on which the analysis is run which are NOT
     *                               applied on the network: the sensitivity provider simulates them. The state of
     *                               the HVDC lines and the connectivity must take them into account.
     */
    public SystematicSensitivityResult run(Network network, HvdcLinesState hvdcLinesState, NetworkConnectivity networkConnectivity,
                                           SimulatedRemedialActions baseCaseRemedialActions) {
        SystematicSensitivityResult result = runWithConfig(network, hvdcLinesState, networkConnectivity, baseCaseRemedialActions);
        if (!result.isSuccess()) {
            BUSINESS_WARNS.warn("Sensitivity analysis failed.");
        }
        return result;
    }

    /**
     * Runs the analysis on a virtual network: what differs from its base network is simulated by the sensitivity
     * provider, the base network is not modified.
     */
    public SystematicSensitivityResult run(VirtualNetwork network) {
        return run(network.getBaseNetwork(), HvdcLinesState.of(network), NetworkConnectivity.of(network), SimulatedRemedialActions.ofActions(network.toActions()));
    }

    /**
     * Same as {@link #runOnSituations}, for virtual networks which have the same base network
     */
    public Optional<List<SystematicSensitivityResult>> runOnNetworks(List<VirtualNetwork> networks) {
        if (networks.isEmpty()) {
            return Optional.empty();
        }
        return runOnSituations(networks.get(0).getBaseNetwork(), networks.stream()
            .map(network -> new Situation(HvdcLinesState.of(network), NetworkConnectivity.of(network), SimulatedRemedialActions.ofActions(network.toActions())))
            .toList());
    }

    /**
     * A situation on which the analysis is run: see {@link #run(Network, HvdcLinesState, NetworkConnectivity, SimulatedRemedialActions)}
     */
    public record Situation(HvdcLinesState hvdcLinesState, NetworkConnectivity networkConnectivity, SimulatedRemedialActions simulatedRemedialActions) {
    }

    /**
     * Runs one sensitivity analysis for several situations of the network, which only differ by the remedial actions the
     * sensitivity provider simulates: the provider prepares its model, the factors and the contingencies only once.
     *
     * @return the result of each situation, the one {@link #run(Network, HvdcLinesState, NetworkConnectivity, SimulatedRemedialActions)}
     * gives for it alone; empty if the situations cannot be run together (they have then to be run one by one)
     */
    public Optional<List<SystematicSensitivityResult>> runOnSituations(Network network, List<Situation> situations) {
        if (situations.size() < 2 || cnecSensitivityProvider.getFlowCnecs().isEmpty() || appliedRemedialActions != null && !appliedRemedialActions.isEmpty()) {
            return Optional.empty();
        }
        List<SystematicSensitivityAdapter.Situation> adapterSituations = situations.stream()
            .map(situation -> new SystematicSensitivityAdapter.Situation(situation.hvdcLinesState(), situation.networkConnectivity(), situation.simulatedRemedialActions()))
            .toList();
        return Optional.ofNullable(SystematicSensitivityAdapter.runSensitivityOnSituations(network, cnecSensitivityProvider, adapterSituations,
            parameters, sensitivityProvider, outageInstant, computationManager, actionPool));
    }

    /**
     * Run the systematic sensitivity analysis with given SensitivityComputationParameters, throw a
     * SensitivityComputationException is the computation fails.
     */
    private SystematicSensitivityResult runWithConfig(Network network, HvdcLinesState hvdcLinesState, NetworkConnectivity networkConnectivity,
                                                      SimulatedRemedialActions baseCaseRemedialActions) {
        if (cnecSensitivityProvider.getFlowCnecs().isEmpty()) {
            TECHNICAL_LOGS.error("Sensitivity analysis skipped: no FlowCNEC provided.");
            return new SystematicSensitivityResult();
        }
        SystematicSensitivityResult tempSystematicSensitivityAnalysisResult = SystematicSensitivityAdapter
                .runSensitivity(network, cnecSensitivityProvider, appliedRemedialActions, baseCaseRemedialActions, hvdcLinesState, networkConnectivity,
                    parameters, sensitivityProvider, outageInstant, computationManager, actionPool);

        if (!tempSystematicSensitivityAnalysisResult.isSuccess()) {
            TECHNICAL_LOGS.error("Sensitivity analysis failed: no output data available.");
        }
        return tempSystematicSensitivityAnalysisResult;
    }
}
