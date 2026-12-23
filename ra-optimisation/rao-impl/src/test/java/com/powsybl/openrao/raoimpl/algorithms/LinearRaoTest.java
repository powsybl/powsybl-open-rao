/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.algorithms;

import com.powsybl.commons.report.ReportNode;
import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.commons.TemporalData;
import com.powsybl.openrao.commons.TemporalDataImpl;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.Instant;
import com.powsybl.openrao.data.crac.api.InstantKind;
import com.powsybl.openrao.data.crac.api.RemedialAction;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.cnec.AngleCnec;
import com.powsybl.openrao.data.crac.api.cnec.FlowCnec;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.api.rangeaction.HvdcRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.openrao.data.crac.api.usagerule.OnConstraint;
import com.powsybl.openrao.data.crac.api.usagerule.OnFlowConstraintInCountry;
import com.powsybl.openrao.data.crac.api.usagerule.OnInstant;
import com.powsybl.openrao.data.raoresult.api.RaoResult;
import com.powsybl.openrao.data.raoresult.api.extension.CostResult;
import com.powsybl.openrao.data.timecoupledconstraints.GeneratorConstraints;
import com.powsybl.openrao.data.timecoupledconstraints.TimeCoupledConstraints;
import com.powsybl.openrao.raoapi.RaoInput;
import com.powsybl.openrao.raoapi.RaoStopCondition;
import com.powsybl.openrao.raoapi.TimeCoupledRaoInput;
import com.powsybl.openrao.raoapi.json.JsonRaoParameters;
import com.powsybl.openrao.raoapi.parameters.RaoParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.OpenRaoSearchTreeParameters;
import com.powsybl.openrao.raoimpl.result.extension.TimeCoupledCostResult;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * End-to-end tests of {@link LinearRao}. They duplicate the CASTOR and MARMOT end-to-end tests that rely on CRACs
 * without network actions and check that the {@link RaoResult} is the same as the one of the original algorithm.
 *
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
class LinearRaoTest {

    // ----- Tests coming from CastorFullOptimizationTest -----

    private static RaoInput buildRaoInput(String networkFile, String cracFile) throws IOException {
        Network network = Network.read(networkFile, LinearRaoTest.class.getResourceAsStream("/network/" + networkFile));
        Crac crac = Crac.read(cracFile, LinearRaoTest.class.getResourceAsStream("/crac/" + cracFile), network);
        return RaoInput.build(network, crac).build();
    }

    private static RaoParameters readParameters(String parametersFile) {
        return JsonRaoParameters.read(LinearRaoTest.class.getResourceAsStream("/parameters/" + parametersFile), ReportNode.NO_OP);
    }

    @Test
    void testRaoWithEmptyCrac() throws IOException {
        RaoInput raoInput = buildRaoInput("4Nodes.uct", "empty-crac.json");
        RaoParameters raoParameters = readParameters("RaoParameters_2P_v2.json");

        RaoResult raoResult = new LinearRao().run(raoInput, raoParameters, ReportNode.NO_OP, RaoStopCondition.NO_OP).join();

        assertNotNull(raoResult);
        // When no cnec is present, a default value of -1e9 is returned
        assertEquals(-1e9, raoResult.getCost(null));
    }

    @Test
    void curativeStopCriterionReachedSkipsPerimeterBuilding() throws IOException {
        RaoInput raoInput = buildRaoInput("small-network-2P.uct", "small-crac-purely-virtual-curative.json");
        Crac crac = raoInput.getCrac();
        RaoParameters raoParameters = readParameters("RaoParameters_secure.json");
        raoParameters.getObjectiveFunctionParameters().setEnforceCurativeSecurity(true);

        RaoResult raoResult = new LinearRao().run(raoInput, raoParameters, ReportNode.NO_OP, RaoStopCondition.NO_OP).join();

        // differs from CastorFullOptimization because the PST is also optimized in curative
        assertEquals(-13, raoResult.getOptimizedTapOnState(crac.getState("N-1 NL1-NL3", crac.getLastInstant()), crac.getPstRangeAction("CRA_PST_BE")));
    }

    // ----- Tests coming from MarmotTest -----

    private static Network readNetwork(String networkFile) throws IOException {
        return Network.read(networkFile, LinearRaoTest.class.getResourceAsStream("/network/" + networkFile));
    }

    private static Crac readCrac(String cracFile, Network network) throws IOException {
        return Crac.read(cracFile, LinearRaoTest.class.getResourceAsStream("/crac/" + cracFile), network);
    }

    @Test
    void testTwoTimestampsAndGradientOnGeneratorWithNoAssociatedRemedialAction() throws IOException {
        Crac crac1 = readCrac("crac-20250213.json", readNetwork("2Nodes2ParallelLinesPST_1000MW.uct"));
        Crac crac2 = readCrac("crac-20250214.json", readNetwork("2Nodes2ParallelLinesPST_1000MW.uct"));
        RaoParameters raoParameters = readParameters("RaoParameters_dc_minObjective_discretePst.json");
        // networks are read from the CRACs' own networks, so rebuild the inputs from fresh networks
        OffsetDateTime timestamp1 = OffsetDateTime.of(2025, 2, 13, 11, 35, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp2 = OffsetDateTime.of(2025, 2, 14, 11, 35, 0, 0, ZoneOffset.UTC);
        TemporalData<RaoInput> raoInputs = new TemporalDataImpl<>(Map.of(
            timestamp1, RaoInput.build(readNetwork("2Nodes2ParallelLinesPST_1000MW.uct"), crac1).build(),
            timestamp2, RaoInput.build(readNetwork("2Nodes2ParallelLinesPST_1000MW.uct"), crac2).build()
        ));
        TimeCoupledConstraints timeCoupledConstraints = new TimeCoupledConstraints();
        timeCoupledConstraints.addGeneratorConstraints(
            GeneratorConstraints.create()
                .withGeneratorId("FFR1AA1 _generator")
                .withLeadTime(0.0).withLagTime(0.0)
                .withUpwardPowerGradient(1000.0).withDownwardPowerGradient(-1000.0)
                .build()
        );

        RaoResult raoResult = new LinearRao().run(new TimeCoupledRaoInput(raoInputs, timeCoupledConstraints), raoParameters, ReportNode.NO_OP, RaoStopCondition.NO_OP).join();

        assertEquals(-5, raoResult.getOptimizedTapOnState(crac1.getPreventiveState(), crac1.getPstRangeAction("pstBeFr2")));
        assertEquals(-5, raoResult.getOptimizedTapOnState(crac2.getPreventiveState(), crac2.getPstRangeAction("pstBeFr2")));
        assertEquals(110., raoResult.getExtension(CostResult.class).getCost(crac1.getLastInstant()));
        assertEquals(55., raoResult.getExtension(TimeCoupledCostResult.class).getCost(crac1.getLastInstant(), timestamp1));
        assertEquals(55., raoResult.getExtension(TimeCoupledCostResult.class).getCost(crac2.getLastInstant(), timestamp2));
    }

    private record RedispatchingCase(Crac crac1, Crac crac2, Crac crac3, TimeCoupledRaoInput input) {
    }

    private static final OffsetDateTime TIMESTAMP_1 = OffsetDateTime.of(2025, 2, 14, 10, 40, 0, 0, ZoneOffset.UTC);
    private static final OffsetDateTime TIMESTAMP_2 = OffsetDateTime.of(2025, 2, 14, 11, 40, 0, 0, ZoneOffset.UTC);
    private static final OffsetDateTime TIMESTAMP_3 = OffsetDateTime.of(2025, 2, 14, 12, 40, 0, 0, ZoneOffset.UTC);

    private static RedispatchingCase buildRedispatchingCase(TimeCoupledConstraints timeCoupledConstraints) throws IOException {
        Network network1 = readNetwork("3Nodes.uct");
        Network network2 = readNetwork("3Nodes.uct");
        Network network3 = readNetwork("3Nodes.uct");
        Crac crac1 = readCrac("crac-redispatching-202502141040.json", network1);
        Crac crac2 = readCrac("crac-redispatching-202502141140.json", network2);
        Crac crac3 = readCrac("crac-redispatching-202502141240.json", network3);
        TemporalData<RaoInput> raoInputs = new TemporalDataImpl<>(Map.of(
            TIMESTAMP_1, RaoInput.build(network1, crac1).build(),
            TIMESTAMP_2, RaoInput.build(network2, crac2).build(),
            TIMESTAMP_3, RaoInput.build(network3, crac3).build()
        ));
        return new RedispatchingCase(crac1, crac2, crac3, new TimeCoupledRaoInput(raoInputs, timeCoupledConstraints));
    }

    private static TimeCoupledConstraints generatorConstraints(String generatorId, double upwardGradient, double downwardGradient) {
        TimeCoupledConstraints timeCoupledConstraints = new TimeCoupledConstraints();
        timeCoupledConstraints.addGeneratorConstraints(
            GeneratorConstraints.create()
                .withGeneratorId(generatorId)
                .withLeadTime(0.0).withLagTime(0.0)
                .withUpwardPowerGradient(upwardGradient).withDownwardPowerGradient(downwardGradient)
                .build()
        );
        return timeCoupledConstraints;
    }

    private static void assertRedispatching(RedispatchingCase testCase, RaoResult raoResult, double[] setPoints, double globalCost, double[] costs) {
        Crac[] cracs = {testCase.crac1(), testCase.crac2(), testCase.crac3()};
        OffsetDateTime[] timestamps = {TIMESTAMP_1, TIMESTAMP_2, TIMESTAMP_3};
        for (int i = 0; i < 3; i++) {
            assertEquals(setPoints[i], raoResult.getOptimizedSetPointOnState(cracs[i].getPreventiveState(), cracs[i].getRangeAction("redispatchingAction")));
        }
        assertEquals(globalCost, raoResult.getExtension(CostResult.class).getCost(testCase.crac1().getLastInstant()));
        for (int i = 0; i < 3; i++) {
            assertEquals(costs[i], raoResult.getExtension(TimeCoupledCostResult.class).getCost(cracs[i].getLastInstant(), timestamps[i]));
        }
    }

    @Test
    void testWithRedispatchingAndNoGradientOnImplicatedGenerators() throws IOException {
        RaoParameters raoParameters = readParameters("RaoParameters_minCost_megawatt_dc.json");
        RedispatchingCase testCase = buildRedispatchingCase(generatorConstraints("FFR1AA1 _generator", 250.0, -250.0));

        RaoResult raoResult = new LinearRao().run(testCase.input(), raoParameters, ReportNode.NO_OP, RaoStopCondition.NO_OP).join();

        assertRedispatching(testCase, raoResult, new double[]{-0.0, 530.0, 530.0}, 53020., new double[]{0., 26510., 26510.});
        // initial set points
        for (Crac crac : new Crac[]{testCase.crac1(), testCase.crac2(), testCase.crac3()}) {
            assertEquals(-0.0, raoResult.getPreOptimizationSetPointOnState(crac.getPreventiveState(), crac.getRangeAction("redispatchingAction")));
        }
    }

    @Test
    void testWithRedispatchingAndNoGradients() throws IOException {
        RaoParameters raoParameters = readParameters("RaoParameters_minCost_megawatt_dc.json");
        RedispatchingCase testCase = buildRedispatchingCase(new TimeCoupledConstraints());

        RaoResult raoResult = new LinearRao().run(testCase.input(), raoParameters, ReportNode.NO_OP, RaoStopCondition.NO_OP).join();

        assertRedispatching(testCase, raoResult, new double[]{-0.0, 530.0, 530.0}, 53020., new double[]{0., 26510., 26510.});
    }

    @Test
    void testWithRedispatchingAndGradientOnImplicatedGenerators() throws IOException {
        RaoParameters raoParameters = readParameters("RaoParameters_minCost_megawatt_dc.json");
        RedispatchingCase testCase = buildRedispatchingCase(generatorConstraints("FFR3AA1 _generator", 200.0, 0.0));

        // 330 MW are activated in the first timestamp: it is the minimum necessary to be able to activate 530 MW in
        // the second one due to the maximum gradient of 200 MW/h
        RaoResult raoResult = new LinearRao().run(testCase.input(), raoParameters, ReportNode.NO_OP, RaoStopCondition.NO_OP).join();

        assertRedispatching(testCase, raoResult, new double[]{330.0, 530.0, 530.0}, 69530., new double[]{16510., 26510., 26510.});
    }

    // ----- Tests for supportsCase -----

    private static RaoParameters createSupportedRaoParameters() {
        RaoParameters raoParameters = new RaoParameters(ReportNode.NO_OP);
        OpenRaoSearchTreeParameters openRaoSearchTreeParameters = new OpenRaoSearchTreeParameters(ReportNode.NO_OP);
        openRaoSearchTreeParameters.getRangeActionsOptimizationParameters().setSeparatePreventiveAndCurativeOptimizations(false);
        raoParameters.addExtension(OpenRaoSearchTreeParameters.class, openRaoSearchTreeParameters);
        raoParameters.getNotOptimizedCnecsParameters().setDoNotOptimizeCurativeCnecsForTsosWithoutCras(false);
        return raoParameters;
    }

    private static Crac createSupportedCrac() {
        Crac crac = mock(Crac.class);
        when(crac.getNetworkActions()).thenReturn(Set.of());
        when(crac.getHvdcRangeActions()).thenReturn(Set.of());
        when(crac.hasAutoInstant()).thenReturn(false);
        when(crac.getRemedialActions()).thenReturn(Set.of());
        return crac;
    }

    private static RaoInput createRaoInput(Crac crac, Network network) {
        RaoInput raoInput = mock(RaoInput.class);
        when(raoInput.getCrac()).thenReturn(crac);
        when(raoInput.getNetwork()).thenReturn(network);
        return raoInput;
    }

    @Test
    void testSupportsCaseWhenAllConditionsSatisfied() {
        Crac crac = createSupportedCrac();
        Network network = mock(Network.class);
        RaoInput raoInput = createRaoInput(crac, network);
        RaoParameters raoParameters = createSupportedRaoParameters();

        assertTrue(LinearRao.supportsCase(raoInput, raoParameters));
    }

    @Test
    void testSupportsCaseSeparatePreventiveAndCurativeOptimizations() {
        Crac crac = createSupportedCrac();
        Network network = mock(Network.class);
        RaoInput raoInput = createRaoInput(crac, network);

        // default RaoParameters has separatePreventiveAndCurativeOptimizations = true
        RaoParameters defaultParameters = new RaoParameters(ReportNode.NO_OP);
        assertFalse(LinearRao.supportsCase(raoInput, defaultParameters));

        // explicitly set to true
        RaoParameters raoParameters = createSupportedRaoParameters();
        raoParameters.getExtension(OpenRaoSearchTreeParameters.class)
            .getRangeActionsOptimizationParameters().setSeparatePreventiveAndCurativeOptimizations(true);
        assertFalse(LinearRao.supportsCase(raoInput, raoParameters));

        // explicitly set to false
        raoParameters.getExtension(OpenRaoSearchTreeParameters.class)
            .getRangeActionsOptimizationParameters().setSeparatePreventiveAndCurativeOptimizations(false);
        assertTrue(LinearRao.supportsCase(raoInput, raoParameters));
    }

    @Test
    void testSupportsCaseNetworkActions() {
        Crac crac = createSupportedCrac();
        Network network = mock(Network.class);
        RaoInput raoInput = createRaoInput(crac, network);
        RaoParameters raoParameters = createSupportedRaoParameters();

        when(crac.getNetworkActions()).thenReturn(Set.of(mock(NetworkAction.class)));
        assertFalse(LinearRao.supportsCase(raoInput, raoParameters));

        when(crac.getNetworkActions()).thenReturn(Set.of());
        assertTrue(LinearRao.supportsCase(raoInput, raoParameters));
    }

    @Test
    void testSupportsCaseAcEmulationHvdcRangeActions() {
        Crac crac = createSupportedCrac();
        Network network = mock(Network.class);
        RaoInput raoInput = createRaoInput(crac, network);
        RaoParameters raoParameters = createSupportedRaoParameters();

        HvdcRangeAction hvdcRangeActionWithAngleDroop = mock(HvdcRangeAction.class);
        when(hvdcRangeActionWithAngleDroop.isAngleDroopActivePowerControlEnabled(network)).thenReturn(true);

        HvdcRangeAction hvdcRangeActionWithoutAngleDroop = mock(HvdcRangeAction.class);
        when(hvdcRangeActionWithoutAngleDroop.isAngleDroopActivePowerControlEnabled(network)).thenReturn(false);

        // HVDC requiring AC emulation (angle droop disabled) is not supported
        when(crac.getHvdcRangeActions()).thenReturn(Set.of(hvdcRangeActionWithAngleDroop));
        assertFalse(LinearRao.supportsCase(raoInput, raoParameters));

        // HVDC without angle droop enabled is supported
        when(crac.getHvdcRangeActions()).thenReturn(Set.of(hvdcRangeActionWithoutAngleDroop));
        assertTrue(LinearRao.supportsCase(raoInput, raoParameters));

        // Both HVDCs present -> false
        when(crac.getHvdcRangeActions()).thenReturn(Set.of(hvdcRangeActionWithAngleDroop, hvdcRangeActionWithoutAngleDroop));
        assertFalse(LinearRao.supportsCase(raoInput, raoParameters));
    }

    @Test
    void testSupportsCaseAutomatons() {
        Crac crac = createSupportedCrac();
        Network network = mock(Network.class);
        RaoInput raoInput = createRaoInput(crac, network);
        RaoParameters raoParameters = createSupportedRaoParameters();

        Instant autoInstant = mock(Instant.class);
        State autoState1 = mock(State.class);
        State autoState2 = mock(State.class);

        when(crac.hasAutoInstant()).thenReturn(true);
        when(crac.getInstant(InstantKind.AUTO)).thenReturn(autoInstant);
        when(crac.getStates(autoInstant)).thenReturn(Set.of(autoState1, autoState2));

        // Auto instant with no range actions in any auto state -> supported
        when(crac.getRangeActions(autoState1)).thenReturn(Set.of());
        when(crac.getRangeActions(autoState2)).thenReturn(Set.of());
        assertTrue(LinearRao.supportsCase(raoInput, raoParameters));

        // Auto instant with range actions in at least one auto state -> not supported
        RangeAction<?> rangeAction = mock(RangeAction.class);
        when(crac.getRangeActions(autoState1)).thenReturn(Set.of(rangeAction));
        assertFalse(LinearRao.supportsCase(raoInput, raoParameters));
    }

    @Test
    void testSupportsCaseDoNotOptimizeCurativeCnecsForTsosWithoutCras() {
        Crac crac = createSupportedCrac();
        Network network = mock(Network.class);
        RaoInput raoInput = createRaoInput(crac, network);
        RaoParameters raoParameters = createSupportedRaoParameters();

        raoParameters.getNotOptimizedCnecsParameters().setDoNotOptimizeCurativeCnecsForTsosWithoutCras(true);
        assertFalse(LinearRao.supportsCase(raoInput, raoParameters));

        raoParameters.getNotOptimizedCnecsParameters().setDoNotOptimizeCurativeCnecsForTsosWithoutCras(false);
        assertTrue(LinearRao.supportsCase(raoInput, raoParameters));
    }

    @Test
    void testSupportsCaseOnFlowConstraintUsageRules() {
        Crac crac = createSupportedCrac();
        Network network = mock(Network.class);
        RaoInput raoInput = createRaoInput(crac, network);
        RaoParameters raoParameters = createSupportedRaoParameters();

        // 1. Remedial action with OnFlowConstraintInCountry
        RemedialAction<?> raWithOnFlowConstraintInCountry = mock(RemedialAction.class);
        OnFlowConstraintInCountry onFlowConstraintInCountry = mock(OnFlowConstraintInCountry.class);
        when(raWithOnFlowConstraintInCountry.getUsageRules()).thenReturn(Set.of(onFlowConstraintInCountry));

        when(crac.getRemedialActions()).thenReturn(Set.of(raWithOnFlowConstraintInCountry));
        assertFalse(LinearRao.supportsCase(raoInput, raoParameters));

        // 2. Remedial action with OnConstraint on FlowCnec
        RemedialAction<?> raWithOnFlowConstraint = mock(RemedialAction.class);
        @SuppressWarnings("unchecked")
        OnConstraint<FlowCnec> onFlowConstraint = mock(OnConstraint.class);
        when(onFlowConstraint.getCnec()).thenReturn(mock(FlowCnec.class));
        when(raWithOnFlowConstraint.getUsageRules()).thenReturn(Set.of(onFlowConstraint));

        when(crac.getRemedialActions()).thenReturn(Set.of(raWithOnFlowConstraint));
        assertFalse(LinearRao.supportsCase(raoInput, raoParameters));

        // 3. Remedial action with OnConstraint on non-FlowCnec (e.g., AngleCnec)
        RemedialAction<?> raWithOnAngleConstraint = mock(RemedialAction.class);
        @SuppressWarnings("unchecked")
        OnConstraint<AngleCnec> onAngleConstraint = mock(OnConstraint.class);
        when(onAngleConstraint.getCnec()).thenReturn(mock(AngleCnec.class));
        when(raWithOnAngleConstraint.getUsageRules()).thenReturn(Set.of(onAngleConstraint));

        when(crac.getRemedialActions()).thenReturn(Set.of(raWithOnAngleConstraint));
        assertTrue(LinearRao.supportsCase(raoInput, raoParameters));

        // 4. Remedial action with OnInstant
        RemedialAction<?> raWithOnInstant = mock(RemedialAction.class);
        OnInstant onInstant = mock(OnInstant.class);
        when(raWithOnInstant.getUsageRules()).thenReturn(Set.of(onInstant));

        when(crac.getRemedialActions()).thenReturn(Set.of(raWithOnInstant));
        assertTrue(LinearRao.supportsCase(raoInput, raoParameters));
    }
}
