/*
 * Copyright (c) 2025, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.algorithms;

import com.powsybl.commons.report.ReportNode;
import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.CracFactory;
import com.powsybl.openrao.data.crac.api.Instant;
import com.powsybl.openrao.data.crac.api.InstantKind;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.raoresult.api.ComputationStatus;
import com.powsybl.openrao.data.raoresult.api.RaoResult;
import com.powsybl.openrao.data.raoresult.api.extension.CostResult;
import com.powsybl.openrao.data.raoresult.api.extension.CriticalCnecsResult;
import com.powsybl.openrao.data.raoresult.api.extension.Metadata;
import com.powsybl.openrao.raoapi.RaoInput;
import com.powsybl.openrao.raoapi.RaoStopCondition;
import com.powsybl.openrao.raoapi.json.JsonRaoParameters;
import com.powsybl.openrao.raoapi.parameters.RaoParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.FastRaoParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.OpenRaoSearchTreeParameters;
import com.powsybl.openrao.raoimpl.result.api.ObjectiveFunctionResult;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ExecutionException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

/**
 * @author Roxane Chen {@literal <roxane.chen at rte-france.com>}
 */
class FastRaoTest {

    @Test
    void testRetainInitialSensitivityFailureCost() {
        String failureCost = "sensitivity-failure-cost";
        Instant preventive = Mockito.mock(Instant.class);
        Instant auto = Mockito.mock(Instant.class);
        Instant curative = Mockito.mock(Instant.class);
        Instant missing = Mockito.mock(Instant.class);
        when(preventive.comesBefore(missing)).thenReturn(true);

        CostResult filtered = CostResult.builder()
            .addFunctionalCostResult(null, 100)
            .addVirtualCostResult(null, failureCost, 500)
            .addVirtualCostResult(null, "other", 1)
            .addFunctionalCostResult(preventive, 80)
            .addVirtualCostResult(preventive, failureCost, 10)
            .addVirtualCostResult(preventive, "other", 2)
            .addFunctionalCostResult(auto, 60)
            .addVirtualCostResult(auto, "other", 3)
            .addFunctionalCostResult(curative, 40)
            .addVirtualCostResult(curative, failureCost, 300)
            .addVirtualCostResult(curative, "other", 4)
            .build();
        ObjectiveFunctionResult fullInitial = Mockito.mock(ObjectiveFunctionResult.class);
        when(fullInitial.getVirtualCostNames()).thenReturn(Set.of(failureCost));
        when(fullInitial.getVirtualCost(failureCost)).thenReturn(200.0);
        Crac crac = Mockito.mock(Crac.class);
        when(crac.getSortedInstants()).thenReturn(List.of(preventive, auto, curative, missing));

        CostResult result = FastRao.retainInitialSensitivityFailureCost(filtered, fullInitial, crac);

        assertNotSame(filtered, result);
        assertEquals(200, result.getVirtualCost(null, failureCost));
        assertEquals(200, result.getVirtualCost(preventive, failureCost));
        assertEquals(200, result.getVirtualCost(auto, failureCost));
        assertEquals(300, result.getVirtualCost(curative, failureCost));
        assertEquals(100, result.getFunctionalCost(null));
        assertEquals(80, result.getFunctionalCost(preventive));
        assertEquals(60, result.getFunctionalCost(auto));
        assertEquals(40, result.getFunctionalCost(curative));
        assertEquals(1, result.getVirtualCost(null, "other"));
        assertEquals(2, result.getVirtualCost(preventive, "other"));
        assertEquals(3, result.getVirtualCost(auto, "other"));
        assertEquals(4, result.getVirtualCost(curative, "other"));
        assertEquals(Set.of(failureCost, "other"), result.getVirtualCostNames());

        assertEquals(500, filtered.getVirtualCost(null, failureCost));
        assertEquals(10, filtered.getVirtualCost(preventive, failureCost));
        assertTrue(Double.isNaN(filtered.getVirtualCost(auto, failureCost)));
        assertEquals(300, filtered.getVirtualCost(curative, failureCost));
        assertEquals(100, filtered.getFunctionalCost(null));
        assertEquals(80, filtered.getFunctionalCost(preventive));
        assertEquals(60, filtered.getFunctionalCost(auto));
        assertEquals(40, filtered.getFunctionalCost(curative));
        assertEquals(1, filtered.getVirtualCost(null, "other"));
        assertEquals(2, filtered.getVirtualCost(preventive, "other"));
        assertEquals(3, filtered.getVirtualCost(auto, "other"));
        assertEquals(4, filtered.getVirtualCost(curative, "other"));

        assertEquals(80, result.getFunctionalCost(missing));
        assertEquals(200, result.getVirtualCost(missing, failureCost));
        Mockito.verify(preventive, Mockito.atLeastOnce()).comesBefore(missing);
    }

    @Test
    void testRetainInitialSensitivityFailureCostWhenFilteredPenaltyIsMissing() {
        String failureCost = "sensitivity-failure-cost";
        Instant preventive = Mockito.mock(Instant.class);
        CostResult filtered = CostResult.builder()
            .addFunctionalCostResult(null, 100)
            .addVirtualCostResult(null, "other", 1)
            .addFunctionalCostResult(preventive, 80)
            .addVirtualCostResult(preventive, "other", 2)
            .build();
        ObjectiveFunctionResult fullInitial = Mockito.mock(ObjectiveFunctionResult.class);
        when(fullInitial.getVirtualCostNames()).thenReturn(Set.of(failureCost));
        when(fullInitial.getVirtualCost(failureCost)).thenReturn(200.0);
        Crac crac = Mockito.mock(Crac.class);
        when(crac.getSortedInstants()).thenReturn(List.of(preventive));

        CostResult result = FastRao.retainInitialSensitivityFailureCost(filtered, fullInitial, crac);

        assertEquals(200, result.getVirtualCost(null, failureCost));
        assertEquals(200, result.getVirtualCost(preventive, failureCost));
        assertEquals(100, result.getFunctionalCost(null));
        assertEquals(80, result.getFunctionalCost(preventive));
        assertEquals(1, result.getVirtualCost(null, "other"));
        assertEquals(2, result.getVirtualCost(preventive, "other"));
        assertEquals(Set.of(failureCost, "other"), result.getVirtualCostNames());
        assertEquals(Set.of("other"), filtered.getVirtualCostNames());
        assertTrue(Double.isNaN(filtered.getVirtualCost(null, failureCost)));
        assertTrue(Double.isNaN(filtered.getVirtualCost(preventive, failureCost)));
    }

    @Test
    void testRetainInitialSensitivityFailureCostWithDisabledOrMissingPenalty() {
        String failureCost = "sensitivity-failure-cost";
        Instant preventive = Mockito.mock(Instant.class);
        CostResult filtered = CostResult.builder()
            .addFunctionalCostResult(null, 100)
            .addVirtualCostResult(null, failureCost, 50)
            .addVirtualCostResult(null, "other", 1)
            .addFunctionalCostResult(preventive, 80)
            .addVirtualCostResult(preventive, failureCost, 10)
            .addVirtualCostResult(preventive, "other", 2)
            .build();
        Crac crac = Mockito.mock(Crac.class);

        for (double initialPenalty : new double[] {Double.NaN, 0, -10}) {
            ObjectiveFunctionResult fullInitial = Mockito.mock(ObjectiveFunctionResult.class);
            when(fullInitial.getVirtualCostNames()).thenReturn(Set.of(failureCost));
            when(fullInitial.getVirtualCost(failureCost)).thenReturn(initialPenalty);
            CostResult result = FastRao.retainInitialSensitivityFailureCost(filtered, fullInitial, crac);

            assertEquals(100, result.getFunctionalCost(null));
            assertEquals(80, result.getFunctionalCost(preventive));
            assertEquals(50, result.getVirtualCost(null, failureCost));
            assertEquals(10, result.getVirtualCost(preventive, failureCost));
            assertEquals(1, result.getVirtualCost(null, "other"));
            assertEquals(2, result.getVirtualCost(preventive, "other"));
            assertEquals(Set.of(failureCost, "other"), result.getVirtualCostNames());
        }

        ObjectiveFunctionResult missingPenalty = Mockito.mock(ObjectiveFunctionResult.class);
        when(missingPenalty.getVirtualCostNames()).thenReturn(Set.of());
        when(missingPenalty.getVirtualCost(failureCost)).thenReturn(Double.NaN);
        CostResult result = FastRao.retainInitialSensitivityFailureCost(filtered, missingPenalty, crac);
        assertEquals(100, result.getFunctionalCost(null));
        assertEquals(80, result.getFunctionalCost(preventive));
        assertEquals(50, result.getVirtualCost(null, failureCost));
        assertEquals(10, result.getVirtualCost(preventive, failureCost));
        assertEquals(1, result.getVirtualCost(null, "other"));
        assertEquals(2, result.getVirtualCost(preventive, "other"));
        assertEquals(Set.of(failureCost, "other"), result.getVirtualCostNames());
    }

    @Test
    void testRetainInitialSensitivityFailureCostDoesNotInventDisabledPenalty() {
        String failureCost = "sensitivity-failure-cost";
        Instant preventive = Mockito.mock(Instant.class);
        CostResult filtered = CostResult.builder()
            .addFunctionalCostResult(null, 100)
            .addVirtualCostResult(null, "other", 1)
            .addFunctionalCostResult(preventive, 80)
            .addVirtualCostResult(preventive, "other", 2)
            .build();
        Crac crac = Mockito.mock(Crac.class);

        for (double initialPenalty : new double[] {Double.NaN, 0, -10}) {
            ObjectiveFunctionResult fullInitial = Mockito.mock(ObjectiveFunctionResult.class);
            when(fullInitial.getVirtualCost(failureCost)).thenReturn(initialPenalty);
            CostResult result = FastRao.retainInitialSensitivityFailureCost(filtered, fullInitial, crac);

            assertEquals(Set.of("other"), result.getVirtualCostNames());
            assertTrue(Double.isNaN(result.getVirtualCost(null, failureCost)));
            assertTrue(Double.isNaN(result.getVirtualCost(preventive, failureCost)));
            assertEquals(100, result.getFunctionalCost(null));
            assertEquals(80, result.getFunctionalCost(preventive));
            assertEquals(1, result.getVirtualCost(null, "other"));
            assertEquals(2, result.getVirtualCost(preventive, "other"));
        }
    }

    @Test
    void testRetainInitialSensitivityFailureCostPreservesFallbacks() {
        Crac crac = CracFactory.findDefault().create("crac")
            .newInstant("preventive", InstantKind.PREVENTIVE)
            .newInstant("outage", InstantKind.OUTAGE)
            .newInstant("auto", InstantKind.AUTO)
            .newInstant("curative", InstantKind.CURATIVE);
        Instant preventive = crac.getInstant("preventive");
        Instant outage = crac.getInstant("outage");
        Instant auto = crac.getInstant("auto");
        Instant curative = crac.getInstant("curative");
        String failureCost = "sensitivity-failure-cost";
        CostResult filtered = CostResult.builder()
            .addFunctionalCostResult(null, 100)
            .addVirtualCostResult(null, "initial-only", 7)
            .addVirtualCostResult(null, "initial-nan", Double.NaN)
            .addFunctionalCostResult(outage, 80)
            .addVirtualCostResult(outage, "outage-only", 9)
            .addFunctionalCostResult(curative, 60)
            .addVirtualCostResult(curative, failureCost, 300)
            .build();
        ObjectiveFunctionResult fullInitial = Mockito.mock(ObjectiveFunctionResult.class);
        when(fullInitial.getVirtualCost(failureCost)).thenReturn(200.0);

        CostResult result = FastRao.retainInitialSensitivityFailureCost(filtered, fullInitial, crac);

        assertEquals(100, result.getFunctionalCost(preventive));
        assertEquals(7, result.getVirtualCost(preventive, "initial-only"));
        assertTrue(Double.isNaN(filtered.getVirtualCost(preventive)));
        assertTrue(Double.isNaN(result.getVirtualCost(preventive)));
        assertEquals(80, result.getFunctionalCost(auto));
        assertEquals(9, result.getVirtualCost(auto, "outage-only"));
        assertTrue(Double.isNaN(result.getVirtualCost(auto, "initial-only")));
        assertEquals(200, result.getVirtualCost(preventive, failureCost));
        assertEquals(200, result.getVirtualCost(auto, failureCost));
        assertEquals(300, result.getVirtualCost(curative, failureCost));
        assertEquals(209, result.getVirtualCost(auto));
        assertEquals(100, filtered.getFunctionalCost(preventive));
        assertTrue(Double.isNaN(filtered.getVirtualCost(auto, failureCost)));
    }

    @Test
    void testRunFilteredRaoOnPreventiveOnlyCase() throws IOException {
        // US 4.3.1 as a UT to test OneStateOnly
        Network network = Network.read("/network/TestCase12Nodes.uct", getClass().getResourceAsStream("/network/TestCase12Nodes.uct"));
        Crac crac = Crac.read("/crac/SL_ep4us3.json", getClass().getResourceAsStream("/crac/SL_ep4us3.json"), network);
        RaoInput individualRaoInput = RaoInput.build(network, crac).build();
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_posMargin_ampere.json"), ReportNode.NO_OP);
        FastRaoParameters fastRaoParameters = new FastRaoParameters();
        fastRaoParameters.setNumberOfCnecsToAdd(1);
        fastRaoParameters.setAddUnsecureCnecs(true);
        raoParameters.addExtension(FastRaoParameters.class, fastRaoParameters);
        RaoResult raoResult = FastRao.launchFastRaoOptimization(individualRaoInput, raoParameters, null, new HashSet<>(), ReportNode.NO_OP, RaoStopCondition.NO_OP);

        CostResult costResult = raoResult.getExtension(CostResult.class);
        assertNotNull(costResult);
        assertEquals(-143.83, costResult.getFunctionalCost(crac.getLastInstant()), 1e-1);
        assertEquals(5, raoResult.getExtension(CriticalCnecsResult.class).getCriticalCnecIds().size());
    }

    @Test
    void testRunFilteredRaoOnComplexCase() throws IOException {
        // US 13.4.3 as a UT but with objective function SECURE_FLOW, case with prev and cur RA
        Network network = Network.read("/network/TestCase16Nodes.uct", getClass().getResourceAsStream("/network/TestCase16Nodes.uct"));
        Crac crac = Crac.read("/crac/SL_ep13us4case3.json", getClass().getResourceAsStream("/crac/SL_ep13us4case3.json"), network);
        RaoInput individualRaoInput = RaoInput.build(network, crac).build();
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_secure_ampere.json"), ReportNode.NO_OP);
        FastRaoParameters fastRaoParameters = new FastRaoParameters();
        fastRaoParameters.setNumberOfCnecsToAdd(1);
        fastRaoParameters.setAddUnsecureCnecs(true);
        raoParameters.addExtension(FastRaoParameters.class, fastRaoParameters);
        RaoResult raoResult = FastRao.launchFastRaoOptimization(individualRaoInput, raoParameters, null, new HashSet<>(), ReportNode.NO_OP, RaoStopCondition.NO_OP);

        CostResult costResult = raoResult.getExtension(CostResult.class);
        assertNotNull(costResult);
        assertEquals(314.7, costResult.getFunctionalCost(crac.getLastInstant()), 1e-1);
        assertEquals(2, raoResult.getExtension(CriticalCnecsResult.class).getCriticalCnecIds().size());
    }

    @Test
    void testRunFilteredRao2() throws IOException {
        // Test with 2 preventive network actions activated
        Network network = Network.read("/network/3Nodes1LineOpen.uct", getClass().getResourceAsStream("/network/3Nodes1LineOpen.uct"));
        Crac crac = Crac.read("/crac/fast-rao-UT-2prev-network-action.json", getClass().getResourceAsStream("/crac/fast-rao-UT-2prev-network-action.json"), network);
        RaoInput individualRaoInput = RaoInput.build(network, crac).build();
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_secure.json"), ReportNode.NO_OP);
        FastRaoParameters fastRaoParameters = new FastRaoParameters();
        raoParameters.addExtension(FastRaoParameters.class, fastRaoParameters);
        RaoResult raoResult = FastRao.launchFastRaoOptimization(individualRaoInput, raoParameters, null, new HashSet<>(), ReportNode.NO_OP, RaoStopCondition.NO_OP);

        CostResult costResult = raoResult.getExtension(CostResult.class);
        assertNotNull(costResult);
        assertEquals(-101.15, costResult.getFunctionalCost(crac.getLastInstant()), 1e-1);
        // Activated network actions come from a set, whose iteration order is unspecified.
        List<List<String>> combinations = raoParameters.getExtension(OpenRaoSearchTreeParameters.class).getTopoOptimizationParameters().getPredefinedCombinations();
        assertEquals(List.of(List.of("Close FR1 FR2", "Close FR2 FR3")), combinations.stream().map(combination -> combination.stream().sorted().toList()).toList());

        Metadata metadata = raoResult.getExtension(Metadata.class);
        assertNotNull(metadata);
        assertEquals(ComputationStatus.DEFAULT, metadata.getComputationStatus());
        assertTrue(metadata.getExecutionDetails().isPresent());
        assertEquals("The RAO only went through first preventive", metadata.getExecutionDetails().get());
    }

    @Test
    void testCostlyObjectiveFunction() throws IOException {
        // Costly objective function (MIN_COST): the RAO minimizes the remedial actions costs instead of the minimal margin
        Network network = Network.read("2Nodes4ParallelLines.uct", getClass().getResourceAsStream("/network/2Nodes4ParallelLines.uct"));
        Crac crac = Crac.read("small-crac-costly-preventive-only.json", getClass().getResourceAsStream("/crac/small-crac-costly-preventive-only.json"), network);
        RaoInput individualRaoInput = RaoInput.build(network, crac).build();
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_dc_minObjective.json"), ReportNode.NO_OP);
        raoParameters.addExtension(FastRaoParameters.class, new FastRaoParameters());
        RaoResult raoResult = FastRao.launchFastRaoOptimization(individualRaoInput, raoParameters, null, new HashSet<>(), ReportNode.NO_OP, RaoStopCondition.NO_OP);

        // The RAO activates the least costly combination of network actions to secure the network
        assertEquals(Set.of(crac.getNetworkAction("closeBeFr4")), raoResult.getActivatedNetworkActionsDuringState(crac.getPreventiveState()));

        CostResult costResult = raoResult.getExtension(CostResult.class);
        assertNotNull(costResult);
        assertEquals(10.0, costResult.getFunctionalCost(crac.getPreventiveInstant()), 1e-1);

        Metadata metadata = raoResult.getExtension(Metadata.class);
        assertNotNull(metadata);
        assertEquals(ComputationStatus.DEFAULT, metadata.getComputationStatus());
        assertEquals("The RAO only went through first preventive", metadata.getExecutionDetails().orElse(null));
    }

    @Test
    void testInitialSensiFailed() throws IOException {
        // US 2.3.4
        Network network = Network.read("/network/US2-3-case4-networkDiverge.uct", getClass().getResourceAsStream("/network/US2-3-case4-networkDiverge.uct"));
        Crac crac = Crac.read("/crac/SL_ep2us3case4.json", getClass().getResourceAsStream("/crac/SL_ep2us3case4.json"), network);
        RaoInput individualRaoInput = RaoInput.build(network, crac).build();
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_posMargin_ampere.json"), ReportNode.NO_OP);
        FastRaoParameters fastRaoParameters = new FastRaoParameters();
        fastRaoParameters.setNumberOfCnecsToAdd(1);
        raoParameters.addExtension(FastRaoParameters.class, fastRaoParameters);
        RaoResult raoResult = FastRao.launchFastRaoOptimization(individualRaoInput, raoParameters, null, new HashSet<>(), ReportNode.NO_OP, RaoStopCondition.NO_OP);

        Metadata metadata = raoResult.getExtension(Metadata.class);
        assertNotNull(metadata);
        assertEquals(ComputationStatus.FAILURE, metadata.getComputationStatus());
        assertTrue(metadata.getExecutionDetails().isPresent());
        assertEquals("Initial sensitivity analysis failed", metadata.getExecutionDetails().get());
    }

    @Test
    void testError() {
        RaoInput individualRaoInput = Mockito.mock(RaoInput.class);
        RaoParameters raoParameters = Mockito.mock(RaoParameters.class);
        Mockito.when(raoParameters.hasExtension(FastRaoParameters.class)).thenReturn(true);

        Crac crac = Mockito.mock(Crac.class);
        Mockito.when(individualRaoInput.getCrac()).thenReturn(crac);
        Instant instant = Mockito.mock(Instant.class);
        State preventiveState = Mockito.mock(State.class);
        when(preventiveState.isPreventive()).thenReturn(true);
        when(crac.getPreventiveState()).thenReturn(preventiveState);
        Mockito.when(instant.getKind()).thenReturn(InstantKind.CURATIVE);
        Instant instant2 = Mockito.mock(Instant.class);
        Mockito.when(instant2.getKind()).thenReturn(InstantKind.CURATIVE);
        SortedSet<Instant> curativeInstants = new TreeSet<>();
        curativeInstants.add(instant);
        curativeInstants.add(instant2);
        Mockito.when(crac.getStates()).thenReturn(Set.of(preventiveState));
        Mockito.when(crac.getInstants(InstantKind.CURATIVE)).thenReturn(curativeInstants);
        RaoResult raoResult = FastRao.launchFastRaoOptimization(individualRaoInput, raoParameters, null, new HashSet<>(), ReportNode.NO_OP, RaoStopCondition.NO_OP);

        Metadata metadata = raoResult.getExtension(Metadata.class);
        assertNotNull(metadata);
        assertEquals(ComputationStatus.FAILURE, metadata.getComputationStatus());
        assertTrue(metadata.getExecutionDetails().isPresent());
        assertEquals("Fast Rao does not support multi-curative optimization", metadata.getExecutionDetails().get());
    }

    @Test
    void testErrorInitData() throws ExecutionException, InterruptedException {
        RaoInput raoInput = Mockito.mock(RaoInput.class);
        Crac crac = Mockito.mock(Crac.class);
        State preventiveState = Mockito.mock(State.class);
        when(preventiveState.isPreventive()).thenReturn(true);
        when(crac.getPreventiveState()).thenReturn(preventiveState);
        when(crac.getStates()).thenReturn(Set.of(preventiveState));
        Mockito.when(raoInput.getCrac()).thenReturn(crac);
        RaoParameters raoParameters = Mockito.mock(RaoParameters.class);
        when(raoParameters.getObjectiveFunctionParameters()).thenThrow(new OpenRaoException("This exception should be caught"));
        // Run RAO
        RaoResult raoResult = new FastRao().run(raoInput, raoParameters, null, ReportNode.NO_OP, RaoStopCondition.NO_OP).get();

        Metadata metadata = raoResult.getExtension(Metadata.class);
        assertNotNull(metadata);
        assertEquals(ComputationStatus.FAILURE, metadata.getComputationStatus());
    }
}
