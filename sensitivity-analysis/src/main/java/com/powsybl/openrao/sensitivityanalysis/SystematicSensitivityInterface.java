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
            return systematicSensitivityInterface;
        }
    }

    public static SystematicSensitivityInterfaceBuilder builder() {
        return new SystematicSensitivityInterfaceBuilder();
    }

    SystematicSensitivityInterface() {

    }

    /**
     * Runs the analysis on the network as it is
     */
    public SystematicSensitivityResult run(Network network) {
        return run(VirtualNetwork.of(network));
    }

    /**
     * Runs the analysis on a virtual network: what differs from its base network is simulated by the sensitivity
     * provider, the base network is not modified.
     */
    public SystematicSensitivityResult run(VirtualNetwork network) {
        if (cnecSensitivityProvider.getFlowCnecs().isEmpty()) {
            TECHNICAL_LOGS.error("Sensitivity analysis skipped: no FlowCNEC provided.");
            return new SystematicSensitivityResult();
        }
        SystematicSensitivityResult result = SystematicSensitivityAdapter.runSensitivity(network, cnecSensitivityProvider, appliedRemedialActions,
            parameters, sensitivityProvider, outageInstant, computationManager);
        if (!result.isSuccess()) {
            TECHNICAL_LOGS.error("Sensitivity analysis failed: no output data available.");
            BUSINESS_WARNS.warn("Sensitivity analysis failed.");
        }
        return result;
    }

    /**
     * Runs one sensitivity analysis for several virtual networks with the same base network, which only differ by the
     * remedial actions the sensitivity provider simulates: the provider prepares its model, the factors and the
     * contingencies only once.
     *
     * @return the result of each network, the one {@link #run(VirtualNetwork)} gives for it alone; empty if the
     * networks cannot be run together (they have then to be run one by one)
     */
    public Optional<List<SystematicSensitivityResult>> runOnNetworks(List<VirtualNetwork> networks) {
        if (networks.size() < 2 || cnecSensitivityProvider.getFlowCnecs().isEmpty() || appliedRemedialActions != null && !appliedRemedialActions.isEmpty()) {
            return Optional.empty();
        }
        return Optional.ofNullable(SystematicSensitivityAdapter.runSensitivityOnNetworks(networks, cnecSensitivityProvider,
            parameters, sensitivityProvider, outageInstant, computationManager));
    }
}
