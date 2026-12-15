/*
 * Copyright (c) 2021, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.commons;

import com.powsybl.commons.report.ReportNode;
import com.powsybl.computation.ComputationManager;
import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.crac.api.Instant;
import com.powsybl.openrao.data.crac.api.cnec.FlowCnec;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.openrao.loopflowcomputation.LoopFlowComputation;
import com.powsybl.openrao.raoimpl.commons.adapter.BranchResultAdapter;
import com.powsybl.openrao.raoimpl.commons.adapter.BranchResultAdapterImpl;
import com.powsybl.openrao.raoimpl.result.api.FlowResult;
import com.powsybl.openrao.raoimpl.result.api.SensitivityResult;
import com.powsybl.openrao.raoimpl.result.impl.SensitivityResultImpl;
import com.powsybl.openrao.sensitivityanalysis.AppliedRemedialActions;
import com.powsybl.openrao.sensitivityanalysis.HvdcLinesState;
import com.powsybl.openrao.sensitivityanalysis.NetworkConnectivity;
import com.powsybl.openrao.sensitivityanalysis.SimulatedRemedialActions;
import com.powsybl.openrao.sensitivityanalysis.SystematicSensitivityInterface;
import com.powsybl.openrao.sensitivityanalysis.SystematicSensitivityResult;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * @author Joris Mancini {@literal <joris.mancini at rte-france.com>}
 */
public final class SensitivityComputer {
    private SystematicSensitivityInterface systematicSensitivityInterface;
    private BranchResultAdapter branchResultAdapter;
    private SystematicSensitivityResult result;

    private NetworkConnectivity networkConnectivity;

    // result of the next computation, when it has been computed with other ones (see computeOnStates)
    private SystematicSensitivityResult precomputedResult;

    private SensitivityComputer() {
        // Should not be used
    }

    /**
     * @param hvdcLinesState state of the HVDC lines in the situation on which the sensitivity analysis is run (it is
     *                       not read in the network)
     */
    public void compute(Network network, HvdcLinesState hvdcLinesState) {
        compute(network, hvdcLinesState, NetworkConnectivity.ofNetwork(network));
    }

    /**
     * @param hvdcLinesState      state of the HVDC lines in the situation on which the sensitivity analysis is run
     *                            (it is not read in the network)
     * @param networkConnectivity connection of the network elements in the situation on which the sensitivity
     *                            analysis is run (it is not read in the network)
     */
    public void compute(Network network, HvdcLinesState hvdcLinesState, NetworkConnectivity networkConnectivity) {
        compute(network, hvdcLinesState, networkConnectivity, SimulatedRemedialActions.none());
    }

    /**
     * Runs the sensitivity analysis on a virtual network: its remedial actions, which are not applied on its base
     * network, are simulated by the sensitivity provider.
     */
    public void compute(VirtualNetwork network) {
        compute(network.getBaseNetwork(), network.getHvdcLinesState(), network.getNetworkConnectivity(), network.getSimulatedRemedialActions());
    }

    /**
     * @param simulatedRemedialActions remedial actions of the situation which are not applied on the network: the
     *                                 sensitivity provider simulates them
     */
    public void compute(Network network, HvdcLinesState hvdcLinesState, NetworkConnectivity networkConnectivity, SimulatedRemedialActions simulatedRemedialActions) {
        this.networkConnectivity = networkConnectivity;
        if (precomputedResult != null) {
            result = precomputedResult;
            precomputedResult = null;
            return;
        }
        result = systematicSensitivityInterface.run(network, hvdcLinesState, networkConnectivity, simulatedRemedialActions);
    }

    /**
     * Runs one sensitivity analysis for several virtual networks with the same base network, which only differ by
     * the remedial actions the sensitivity provider simulates: much cheaper than one analysis per network when there
     * are few contingencies.
     *
     * @return the result of each network, to give to the computer of this network with {@link #setPrecomputedResult};
     * empty if the networks cannot be computed together
     */
    public Optional<List<SystematicSensitivityResult>> computeTogether(List<VirtualNetwork> networks) {
        if (networks.isEmpty()) {
            return Optional.empty();
        }
        return systematicSensitivityInterface.runOnSituations(networks.get(0).getBaseNetwork(), networks.stream()
            .map(network -> new SystematicSensitivityInterface.Situation(network.getHvdcLinesState(),
                network.getNetworkConnectivity(), network.getSimulatedRemedialActions()))
            .toList());
    }

    /**
     * The next computation does not run any sensitivity analysis: its result is the given one, which must have been
     * computed on the same state with {@link #computeOnStates}.
     */
    public void setPrecomputedResult(SystematicSensitivityResult precomputedResult) {
        this.precomputedResult = precomputedResult;
    }

    public FlowResult getBranchResult(Network network) {
        // the connectivity is the one of the situation on which the sensitivity analysis has been run
        return branchResultAdapter.getResult(result, network, networkConnectivity != null ? networkConnectivity : NetworkConnectivity.ofNetwork(network));
    }

    public SensitivityResult getSensitivityResult() {
        return new SensitivityResultImpl(result);
    }

    public static SensitivityComputerBuilder create(final ReportNode reportNode) {
        return new SensitivityComputerBuilder(reportNode);
    }

    public static final class SensitivityComputerBuilder {
        private final ReportNode reportNode;
        private ToolProvider toolProvider;
        private Set<FlowCnec> flowCnecs;
        private Set<RangeAction<?>> rangeActions;
        private FlowResult fixedPtdfs;
        private AbsolutePtdfSumsComputation absolutePtdfSumsComputation;
        private FlowResult fixedCommercialFlows;
        private LoopFlowComputation loopFlowComputation;
        private Set<FlowCnec> loopFlowCnecs;
        private AppliedRemedialActions appliedRemedialActions;
        private Instant outageInstant;
        private ComputationManager computationManager;

        public SensitivityComputerBuilder(final ReportNode reportNode) {
            this.reportNode = reportNode;
        }

        public SensitivityComputerBuilder withToolProvider(ToolProvider toolProvider) {
            this.toolProvider = toolProvider;
            return this;
        }

        public SensitivityComputerBuilder withCnecs(Set<FlowCnec> flowCnecs) {
            this.flowCnecs = flowCnecs;
            return this;
        }

        public SensitivityComputerBuilder withRangeActions(Set<RangeAction<?>> rangeActions) {
            this.rangeActions = rangeActions;
            return this;
        }

        public SensitivityComputerBuilder withPtdfsResults(FlowResult fixedPtdfs) {
            this.fixedPtdfs = fixedPtdfs;
            return this;
        }

        public SensitivityComputerBuilder withPtdfsResults(AbsolutePtdfSumsComputation absolutePtdfSumsComputation, Set<FlowCnec> cnecs) {
            this.absolutePtdfSumsComputation = absolutePtdfSumsComputation;
            this.flowCnecs = cnecs;
            return this;
        }

        public SensitivityComputerBuilder withCommercialFlowsResults(FlowResult fixedCommercialFlows) {
            this.fixedCommercialFlows = fixedCommercialFlows;
            return this;
        }

        public SensitivityComputerBuilder withCommercialFlowsResults(LoopFlowComputation loopFlowComputation, Set<FlowCnec> loopFlowCnecs) {
            this.loopFlowComputation = loopFlowComputation;
            this.loopFlowCnecs = loopFlowCnecs;
            return this;
        }

        public SensitivityComputerBuilder withAppliedRemedialActions(AppliedRemedialActions appliedRemedialActions) {
            this.appliedRemedialActions = appliedRemedialActions;
            return this;
        }

        public SensitivityComputerBuilder withOutageInstant(Instant outageInstant) {
            if (!outageInstant.isOutage()) {
                throw new OpenRaoException("The provided instant must be an outage");
            }
            this.outageInstant = outageInstant;
            return this;
        }

        public SensitivityComputerBuilder withComputationManager(ComputationManager computationManager) {
            this.computationManager = computationManager;
            return this;
        }

        public SensitivityComputer build() {
            Objects.requireNonNull(toolProvider);
            Objects.requireNonNull(flowCnecs);
            Objects.requireNonNull(rangeActions);
            Objects.requireNonNull(outageInstant);
            SensitivityComputer sensitivityComputer = new SensitivityComputer();
            boolean computePtdfs = absolutePtdfSumsComputation != null;
            boolean computeLoopFlows = loopFlowComputation != null;
            sensitivityComputer.systematicSensitivityInterface = toolProvider.getSystematicSensitivityInterface(
                    flowCnecs,
                    rangeActions,
                    computePtdfs,
                    computeLoopFlows,
                    appliedRemedialActions,
                    outageInstant,
                    reportNode,
                    computationManager);
            BranchResultAdapterImpl.BranchResultAdpaterBuilder builder = BranchResultAdapterImpl.create();
            if (loopFlowComputation != null) {
                builder.withCommercialFlowsResults(loopFlowComputation, loopFlowCnecs);
            } else if (fixedCommercialFlows != null) {
                builder.withCommercialFlowsResults(fixedCommercialFlows);
            }
            if (absolutePtdfSumsComputation != null) {
                builder.withPtdfsResults(absolutePtdfSumsComputation, flowCnecs);
            } else if (fixedPtdfs != null) {
                builder.withPtdfsResults(fixedPtdfs);
            }
            sensitivityComputer.branchResultAdapter = builder.build();
            return sensitivityComputer;
        }
    }

}
