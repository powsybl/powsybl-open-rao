/*
 * Copyright (c) 2022, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.algorithms;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.contingency.Contingency;
import com.powsybl.contingency.ContingencyElementType;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.TwoSides;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.commons.Unit;
import com.powsybl.openrao.commons.logs.RaoBusinessLogs;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.CracFactory;
import com.powsybl.openrao.data.crac.api.InstantKind;
import com.powsybl.openrao.data.crac.api.cnec.FlowCnec;
import com.powsybl.openrao.data.crac.api.networkaction.ActionType;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.raoresult.api.ComputationStatus;
import com.powsybl.openrao.data.raoresult.api.OptimizationStepsExecuted;
import com.powsybl.openrao.data.raoresult.api.RaoResult;
import com.powsybl.openrao.data.raoresult.api.extension.CostResult;
import com.powsybl.openrao.data.raoresult.api.extension.FlowResult;
import com.powsybl.openrao.data.raoresult.api.extension.Metadata;
import com.powsybl.openrao.raoapi.RaoInput;
import com.powsybl.openrao.raoapi.RaoStopCondition;
import com.powsybl.openrao.raoapi.json.JsonRaoParameters;
import com.powsybl.openrao.raoapi.parameters.ObjectiveFunctionParameters;
import com.powsybl.openrao.raoapi.parameters.RaoParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.LoadFlowAndSensitivityParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.OpenRaoSearchTreeParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoPreSolveParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoPreSolveParameters.SolutionUsage;
import com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoTopoOptimizationParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.SecondPreventiveRaoParameters;
import com.powsybl.openrao.raoimpl.commons.ToolProvider;
import com.powsybl.openrao.raoimpl.reports.ReportsTestUtils;
import com.powsybl.openrao.sensitivityanalysis.SystematicSensitivityInterface;
import com.powsybl.openrao.sensitivityanalysis.SystematicSensitivityResult;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.slf4j.LoggerFactory;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.when;

/**
 * @author Peter Mitri {@literal <peter.mitri at rte-france.com>}
 * @author Maxence Fleury {@literal <maxence.fleury at artelys.com>}
 */
class CastorFullOptimizationTest {
    private static final double DOUBLE_TOLERANCE = 1e-5;

    private Crac crac;
    private Network network;
    private RaoInput raoInput;

    public void setup(String networkFile, String cracFile) throws IOException {
        network = Network.read(networkFile, getClass().getResourceAsStream("/network/" + networkFile));
        crac = Crac.read(cracFile, getClass().getResourceAsStream("/crac/" + cracFile), network);
        raoInput = RaoInput.build(network, crac).build();
    }

    @Test
    void smallRaoWithDivergingInitialSensi() throws IOException {
        // Small RAO with diverging initial sensi
        // Cannot optimize range actions in unit tests (needs OR-Tools installed)
        setup("small-network-2P.uct", "small-crac-2P.json");
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_oneIteration_v2.json"), ReportNode.NO_OP);

        // Run RAO
        RaoResult raoResult = new CastorFullOptimization(raoInput, raoParameters, null, ReportNode.NO_OP, RaoStopCondition.NO_OP).run().join();

        Metadata metadata = raoResult.getExtension(Metadata.class);
        assertNotNull(metadata);
        assertEquals(ComputationStatus.FAILURE, metadata.getComputationStatus());
    }

    @Test
    void smallRaoWithout2P() throws IOException {
        // Small RAO without second preventive optimization and only topological actions
        // Cannot optimize range actions in unit tests (needs OR-Tools installed)
        setup("small-network-2P.uct", "small-crac-2P.json");
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_2P_v2.json"), ReportNode.NO_OP);

        // Run RAO
        RaoResult raoResult = new CastorFullOptimization(raoInput, raoParameters, null, ReportNode.NO_OP, RaoStopCondition.NO_OP).run().join();

        CostResult costResult = raoResult.getExtension(CostResult.class);
        assertNotNull(costResult);

        assertEquals(371.88, costResult.getFunctionalCost(null), 1.);
        assertEquals(493.56, costResult.getFunctionalCost(crac.getPreventiveInstant()), 1.);
        assertEquals(256.78, costResult.getFunctionalCost(crac.getLastInstant()), 1.);

        assertEquals(Set.of(crac.getNetworkAction("close_de3_de4"), crac.getNetworkAction("close_fr1_fr5")), raoResult.getActivatedNetworkActionsDuringState(crac.getPreventiveState()));
        assertEquals(Set.of(crac.getNetworkAction("open_fr1_fr3")), raoResult.getActivatedNetworkActionsDuringState(crac.getState(crac.getContingency("co1_fr2_fr3_1"), crac.getLastInstant())));
        checkExecutionDetails(raoResult, OptimizationStepsExecuted.FIRST_PREVENTIVE_ONLY);
    }

    @Test
    void smallRaoWith2P() throws IOException {
        // Same RAO as before but activating 2P => results should be better
        setup("small-network-2P.uct", "small-crac-2P.json");
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_2P_v2.json"), ReportNode.NO_OP);
        OpenRaoSearchTreeParameters searchTreeParameters = raoParameters.getExtension(OpenRaoSearchTreeParameters.class);

        // Activate 2P
        searchTreeParameters.getSecondPreventiveRaoParameters().setExecutionCondition(SecondPreventiveRaoParameters.ExecutionCondition.POSSIBLE_CURATIVE_IMPROVEMENT);

        // Run RAO
        RaoResult raoResult = new CastorFullOptimization(raoInput, raoParameters, null, ReportNode.NO_OP, RaoStopCondition.NO_OP).run().join();

        CostResult costResult = raoResult.getExtension(CostResult.class);
        assertNotNull(costResult);
        assertEquals(371.88, costResult.getFunctionalCost(null), 1.);
        assertEquals(694.30, costResult.getFunctionalCost(crac.getPreventiveInstant()), 1.);
        assertEquals(-555.91, costResult.getFunctionalCost(crac.getLastInstant()), 1.);

        assertEquals(Set.of(crac.getNetworkAction("open_fr1_fr2")), raoResult.getActivatedNetworkActionsDuringState(crac.getPreventiveState()));
        assertEquals(Set.of(crac.getNetworkAction("open_fr1_fr3")), raoResult.getActivatedNetworkActionsDuringState(crac.getState(crac.getContingency("co1_fr2_fr3_1"), crac.getLastInstant())));
        checkExecutionDetails(raoResult, OptimizationStepsExecuted.SECOND_PREVENTIVE_IMPROVED_FIRST);
    }

    private void enableDcPreSolve(RaoParameters raoParameters, SolutionUsage solutionUsage) {
        SearchTreeRaoPreSolveParameters preSolveParameters = new SearchTreeRaoPreSolveParameters(ReportNode.NO_OP);
        preSolveParameters.setMaxPreventiveSearchTreeDepth(5);
        preSolveParameters.setMaxCurativeSearchTreeDepth(5);
        preSolveParameters.setPreventiveSolutionUsage(solutionUsage);
        preSolveParameters.setCurativeSolutionUsage(solutionUsage);
        raoParameters.getExtension(OpenRaoSearchTreeParameters.class).setPreSolveParameters(preSolveParameters);
    }

    private void activatePossibleCurativeImprovementSecondPreventive(RaoParameters raoParameters) {
        raoParameters.getExtension(OpenRaoSearchTreeParameters.class).getSecondPreventiveRaoParameters()
            .setExecutionCondition(SecondPreventiveRaoParameters.ExecutionCondition.POSSIBLE_CURATIVE_IMPROVEMENT);
    }

    // Injection correctness itself is covered by CastorSearchTreeHelperTest and SearchTreeTest
    private void assertDcPreSolveLogsFiredOncePerPerimeter(List<ILoggingEvent> technicalLogs, int expectedPerimeterCount) {
        long proposalLogCount = technicalLogs.stream()
            .filter(log -> log.getFormattedMessage().startsWith("DC pre-solve proposes network action(s):")
                || log.getFormattedMessage().equals("DC pre-solve found no network action to propose."))
            .count();
        long retainedLogCount = technicalLogs.stream()
            .filter(log -> log.getFormattedMessage().startsWith("DC pre-solve combination retained in the AC search result:"))
            .count();
        assertEquals(expectedPerimeterCount, proposalLogCount);
        assertEquals(expectedPerimeterCount, retainedLogCount);
    }

    @Test
    void smallRaoWithout2PAndDcPreSolveHint() throws IOException {
        setup("small-network-2P.uct", "small-crac-2P.json");
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_2P_v2.json"), ReportNode.NO_OP);
        enableDcPreSolve(raoParameters, SolutionUsage.HINT);
        List<ILoggingEvent> technicalLogs = ReportsTestUtils.getTechnicalLogs().list;

        RaoResult raoResult = new CastorFullOptimization(raoInput, raoParameters, null, ReportNode.NO_OP, RaoStopCondition.NO_OP).run().join();
        CostResult costResult = raoResult.getExtension(CostResult.class);
        assertEquals(371.88, costResult.getFunctionalCost(null), 1.);
        assertEquals(493.56, costResult.getFunctionalCost(crac.getPreventiveInstant()), 1.);
        assertEquals(256.78, costResult.getFunctionalCost(crac.getLastInstant()), 1.);
        assertEquals(Set.of(crac.getNetworkAction("close_de3_de4"), crac.getNetworkAction("close_fr1_fr5")), raoResult.getActivatedNetworkActionsDuringState(crac.getPreventiveState()));
        assertEquals(Set.of(crac.getNetworkAction("open_fr1_fr3")), raoResult.getActivatedNetworkActionsDuringState(crac.getState(crac.getContingency("co1_fr2_fr3_1"), crac.getLastInstant())));

        assertDcPreSolveLogsFiredOncePerPerimeter(technicalLogs, 2);
    }

    @Test
    void smallRaoWithout2PAndDcPreSolveForced() throws IOException {
        setup("small-network-2P.uct", "small-crac-2P.json");
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_2P_v2.json"), ReportNode.NO_OP);
        enableDcPreSolve(raoParameters, SolutionUsage.FORCED);
        List<ILoggingEvent> technicalLogs = ReportsTestUtils.getTechnicalLogs().list;

        RaoResult raoResult = new CastorFullOptimization(raoInput, raoParameters, null, ReportNode.NO_OP, RaoStopCondition.NO_OP).run().join();
        CostResult costResult = raoResult.getExtension(CostResult.class);
        assertEquals(371.88, costResult.getFunctionalCost(null), 1.);
        assertEquals(493.56, costResult.getFunctionalCost(crac.getPreventiveInstant()), 1.);
        assertEquals(256.78, costResult.getFunctionalCost(crac.getLastInstant()), 1.);
        assertEquals(Set.of(crac.getNetworkAction("close_de3_de4"), crac.getNetworkAction("close_fr1_fr5")), raoResult.getActivatedNetworkActionsDuringState(crac.getPreventiveState()));
        assertEquals(Set.of(crac.getNetworkAction("open_fr1_fr3")), raoResult.getActivatedNetworkActionsDuringState(crac.getState(crac.getContingency("co1_fr2_fr3_1"), crac.getLastInstant())));

        assertDcPreSolveLogsFiredOncePerPerimeter(technicalLogs, 2);
    }

    @Test
    void initialDcSensitivityAnalysisFailureDisablesPreSolve() throws Exception {
        setup("small-network-2P.uct", "small-crac-2P.json");
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_2P_v2.json"), ReportNode.NO_OP);
        enableDcPreSolve(raoParameters, SolutionUsage.HINT);

        CastorFullOptimization castorFullOptimization = new CastorFullOptimization(raoInput, raoParameters, null, ReportNode.NO_OP, RaoStopCondition.NO_OP);
        RaoRunContext context = new RaoRunContext(new SearchTreeRunContext(ToolProvider.buildFromRaoInputAndParameters(raoInput, raoParameters), raoParameters));

        // mock ToolProvider to return FAILURE status
        ToolProvider failingPreSolveToolProvider = Mockito.mock(ToolProvider.class);
        SystematicSensitivityInterface failingSensitivityInterface = Mockito.mock(SystematicSensitivityInterface.class);
        SystematicSensitivityResult failingSensitivityResult = Mockito.mock(SystematicSensitivityResult.class);
        when(failingSensitivityInterface.run(network)).thenReturn(failingSensitivityResult);
        when(failingSensitivityResult.getStatus()).thenReturn(SystematicSensitivityResult.SensitivityComputationStatus.FAILURE);
        when(failingSensitivityResult.getStatus(any())).thenReturn(SystematicSensitivityResult.SensitivityComputationStatus.FAILURE);
        when(failingPreSolveToolProvider.getSystematicSensitivityInterface(any(), any(), anyBoolean(), anyBoolean(), any(), any(), any(), any()))
            .thenReturn(failingSensitivityInterface);
        context.setPresolve(new SearchTreeRunContext(failingPreSolveToolProvider, raoParameters));
        context.setPreSolveEnabled(true);

        ReportNode rootReportNode = ReportsTestUtils.getTestRootNode();
        Method runInitialSensitivityAnalysisMethod = CastorFullOptimization.class.getDeclaredMethod(
            "runInitialSensitivityAnalysis", RaoRunContext.class, ReportNode.class);
        runInitialSensitivityAnalysisMethod.setAccessible(true);
        runInitialSensitivityAnalysisMethod.invoke(castorFullOptimization, context, rootReportNode);

        assertEquals(ComputationStatus.DEFAULT, context.getMainSolve().getInitialOutput().getSensitivityStatus());
        assertFalse(context.isPreSolveEnabled());
        assertEquals(1, ReportsTestUtils.findReportNodes(rootReportNode, "openrao.searchtreerao.reportInitialDcSensitivityAnalysisFailed").size());
    }

    @Test
    void smallRaoWith2PAndDcPreSolveHint() throws IOException {
        setup("small-network-2P.uct", "small-crac-2P.json");
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_2P_v2.json"), ReportNode.NO_OP);
        activatePossibleCurativeImprovementSecondPreventive(raoParameters);
        enableDcPreSolve(raoParameters, SolutionUsage.HINT);
        List<ILoggingEvent> technicalLogs = ReportsTestUtils.getTechnicalLogs().list;

        RaoResult raoResult = new CastorFullOptimization(raoInput, raoParameters, null, ReportNode.NO_OP, RaoStopCondition.NO_OP).run().join();
        CostResult costResult = raoResult.getExtension(CostResult.class);
        assertEquals(371.88, costResult.getFunctionalCost(null), 1.);
        assertEquals(694.30, costResult.getFunctionalCost(crac.getPreventiveInstant()), 1.);
        assertEquals(-555.91, costResult.getFunctionalCost(crac.getLastInstant()), 1.);
        assertEquals(Set.of(crac.getNetworkAction("open_fr1_fr2")), raoResult.getActivatedNetworkActionsDuringState(crac.getPreventiveState()));
        assertEquals(Set.of(crac.getNetworkAction("open_fr1_fr3")), raoResult.getActivatedNetworkActionsDuringState(crac.getState(crac.getContingency("co1_fr2_fr3_1"), crac.getLastInstant())));
        checkExecutionDetails(raoResult, OptimizationStepsExecuted.SECOND_PREVENTIVE_IMPROVED_FIRST);

        assertDcPreSolveLogsFiredOncePerPerimeter(technicalLogs, 3);
    }

    @Test
    void smallRaoWith2PAndDcPreSolveForced() throws IOException {
        setup("small-network-2P.uct", "small-crac-2P.json");
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_2P_v2.json"), ReportNode.NO_OP);
        activatePossibleCurativeImprovementSecondPreventive(raoParameters);
        enableDcPreSolve(raoParameters, SolutionUsage.FORCED);
        List<ILoggingEvent> technicalLogs = ReportsTestUtils.getTechnicalLogs().list;

        RaoResult raoResult = new CastorFullOptimization(raoInput, raoParameters, null, ReportNode.NO_OP, RaoStopCondition.NO_OP).run().join();
        CostResult costResult = raoResult.getExtension(CostResult.class);
        assertEquals(371.88, costResult.getFunctionalCost(null), 1.);
        assertEquals(694.30, costResult.getFunctionalCost(crac.getPreventiveInstant()), 1.);
        assertEquals(-555.91, costResult.getFunctionalCost(crac.getLastInstant()), 1.);
        assertEquals(Set.of(crac.getNetworkAction("open_fr1_fr2")), raoResult.getActivatedNetworkActionsDuringState(crac.getPreventiveState()));
        assertEquals(Set.of(crac.getNetworkAction("open_fr1_fr3")), raoResult.getActivatedNetworkActionsDuringState(crac.getState(crac.getContingency("co1_fr2_fr3_1"), crac.getLastInstant())));
        checkExecutionDetails(raoResult, OptimizationStepsExecuted.SECOND_PREVENTIVE_IMPROVED_FIRST);

        assertDcPreSolveLogsFiredOncePerPerimeter(technicalLogs, 3);
    }

    @Test
    void smallRaoWithShallowPreventiveDepthMissesTheBestCombination() throws IOException {
        // Baseline for the two tests below: depth 1 can only pick one single action, missing the combination
        setup("small-network-2P.uct", "small-crac-2P.json");
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_2P_v2.json"), ReportNode.NO_OP);
        raoParameters.getExtension(OpenRaoSearchTreeParameters.class).getTopoOptimizationParameters().setMaxPreventiveSearchTreeDepth(1);

        RaoResult raoResult = new CastorFullOptimization(raoInput, raoParameters, null, ReportNode.NO_OP, RaoStopCondition.NO_OP).run().join();
        assertEquals(Set.of(crac.getNetworkAction("close_fr1_fr5")), raoResult.getActivatedNetworkActionsDuringState(crac.getPreventiveState()));
        assertEquals(536.82, raoResult.getExtension(CostResult.class).getFunctionalCost(crac.getPreventiveInstant()), 1.);
    }

    @Test
    void smallRaoWithShallowPreventiveDepthAndDcPreSolveHintRecoversTheBestCombination() throws IOException {
        // Same depth-1 cap, but a deeper DC pre-solve proposes the combination and HINT recovers it
        setup("small-network-2P.uct", "small-crac-2P.json");
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_2P_v2.json"), ReportNode.NO_OP);
        SearchTreeRaoTopoOptimizationParameters topoOptimizationParameters =
            raoParameters.getExtension(OpenRaoSearchTreeParameters.class).getTopoOptimizationParameters();
        topoOptimizationParameters.setMaxPreventiveSearchTreeDepth(1);
        SearchTreeRaoPreSolveParameters preSolveParameters = new SearchTreeRaoPreSolveParameters(ReportNode.NO_OP);
        preSolveParameters.setMaxPreventiveSearchTreeDepth(2);
        preSolveParameters.setPreventiveSolutionUsage(SolutionUsage.HINT);
        raoParameters.getExtension(OpenRaoSearchTreeParameters.class).setPreSolveParameters(preSolveParameters);

        RaoResult raoResult = new CastorFullOptimization(raoInput, raoParameters, null, ReportNode.NO_OP, RaoStopCondition.NO_OP).run().join();
        assertEquals(Set.of(crac.getNetworkAction("close_de3_de4"), crac.getNetworkAction("close_fr1_fr5")), raoResult.getActivatedNetworkActionsDuringState(crac.getPreventiveState()));
        assertEquals(493.56, raoResult.getExtension(CostResult.class).getFunctionalCost(crac.getPreventiveInstant()), 1.);
    }

    @Test
    void smallRaoWithShallowPreventiveDepthAndDcPreSolveForcedRecoversTheBestCombination() throws IOException {
        // Same as above but in FORCED mode
        setup("small-network-2P.uct", "small-crac-2P.json");
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_2P_v2.json"), ReportNode.NO_OP);
        SearchTreeRaoTopoOptimizationParameters topoOptimizationParameters =
            raoParameters.getExtension(OpenRaoSearchTreeParameters.class).getTopoOptimizationParameters();
        topoOptimizationParameters.setMaxPreventiveSearchTreeDepth(1);
        SearchTreeRaoPreSolveParameters preSolveParameters = new SearchTreeRaoPreSolveParameters(ReportNode.NO_OP);
        preSolveParameters.setMaxPreventiveSearchTreeDepth(2);
        preSolveParameters.setPreventiveSolutionUsage(SolutionUsage.FORCED);
        raoParameters.getExtension(OpenRaoSearchTreeParameters.class).setPreSolveParameters(preSolveParameters);

        RaoResult raoResult = new CastorFullOptimization(raoInput, raoParameters, null, ReportNode.NO_OP, RaoStopCondition.NO_OP).run().join();
        assertEquals(Set.of(crac.getNetworkAction("close_de3_de4"), crac.getNetworkAction("close_fr1_fr5")), raoResult.getActivatedNetworkActionsDuringState(crac.getPreventiveState()));
        assertEquals(493.56, raoResult.getExtension(CostResult.class).getFunctionalCost(crac.getPreventiveInstant()), 1.);
    }

    @Test
    void testOptimizationStepsExecutedAndLogsWhenFallbackOnFirstPrev() throws IOException {
        // Catch future logs
        Logger logger = (Logger) LoggerFactory.getLogger(RaoBusinessLogs.class);
        ListAppender<ILoggingEvent> listAppender = new ListAppender<>();
        listAppender.start();
        logger.addAppender(listAppender);

        // Set up RAO and run
        setup("small-network-2P.uct", "small-crac-2P_cost_increase.json");
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_2P_v2.json"), ReportNode.NO_OP);
        RaoResult raoResult = new CastorFullOptimization(raoInput, raoParameters, null, ReportNode.NO_OP, RaoStopCondition.NO_OP).run().join();

        // Test Optimization steps executed
        checkExecutionDetails(raoResult, OptimizationStepsExecuted.FIRST_PREVENTIVE_FELLBACK_TO_INITIAL_SITUATION);

        // Test final log after RAO fallbacks
        listAppender.stop();
        List<ILoggingEvent> logsList = listAppender.list;
        assert logsList.getLast().toString().equals("[INFO] Cost before RAO = 371.88 (functional: 371.88, virtual: 0.0), cost after RAO = 371.88 (functional: 371.88, virtual: 0.0)");
    }

    @Test
    void testThreeCurativeInstantsWithSecondCurativeHavingNoCnecAndNoRa() {
        network = Network.read("small-network-2P.uct", getClass().getResourceAsStream("/network/small-network-2P.uct"));
        crac = CracFactory.findDefault().create("crac");

        crac.newInstant("preventive", InstantKind.PREVENTIVE)
            .newInstant("outage", InstantKind.OUTAGE)
            .newInstant("auto", InstantKind.AUTO)
            .newInstant("curative1", InstantKind.CURATIVE)
            .newInstant("curative2", InstantKind.CURATIVE)
            .newInstant("curative3", InstantKind.CURATIVE);

        Contingency co = crac.newContingency().withId("co1").withContingencyElement("FFR2AA1  FFR3AA1  1", ContingencyElementType.LINE).add();

        crac.newFlowCnec().withId("c1-prev").withInstant("preventive").withNetworkElement("FFR1AA1  FFR4AA1  1").withNominalVoltage(400.)
            .newThreshold().withSide(TwoSides.ONE).withMax(2000.).withUnit(Unit.AMPERE).add()
            .withOptimized().add();
        crac.newFlowCnec().withId("c1-out").withInstant("auto").withContingency("co1").withNetworkElement("FFR1AA1  FFR4AA1  1").withNominalVoltage(400.)
            .newThreshold().withSide(TwoSides.ONE).withMax(2500.).withUnit(Unit.AMPERE).add()
            .withOptimized().add();
        crac.newFlowCnec().withId("c1-cur1").withInstant("curative1").withContingency("co1").withNetworkElement("FFR1AA1  FFR4AA1  1").withNominalVoltage(400.)
            .newThreshold().withSide(TwoSides.ONE).withMax(2400.).withUnit(Unit.AMPERE).add()
            .withOptimized().add();
        crac.newFlowCnec().withId("c1-cur3").withInstant("curative3").withContingency("co1").withNetworkElement("FFR1AA1  FFR4AA1  1").withNominalVoltage(400.)
            .newThreshold().withSide(TwoSides.ONE).withMax(1700.).withUnit(Unit.AMPERE).add()
            .withOptimized().add();

        NetworkAction pstPrev = crac.newNetworkAction().withId("pst_fr@10-prev")
            .newPhaseTapChangerTapPositionAction().withNetworkElement("FFR2AA1  FFR4AA1  1").withTapPosition(10).add()
            .newOnInstantUsageRule().withInstant("preventive").add()
            .add();
        NetworkAction naCur1 = crac.newNetworkAction().withId("open_fr1_fr3-cur1")
            .newTerminalsConnectionAction().withActionType(ActionType.OPEN).withNetworkElement("FFR1AA1  FFR3AA1  1").add()
            .newOnInstantUsageRule().withInstant("curative1").add()
            .add();
        NetworkAction pstCur = crac.newNetworkAction().withId("pst_fr@-16-cur3")
            .newPhaseTapChangerTapPositionAction().withNetworkElement("FFR2AA1  FFR4AA1  1").withTapPosition(-16).add()
            .newOnInstantUsageRule().withInstant("curative3").add()
            .add();

        raoInput = RaoInput.build(network, crac).build();
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_2P_v2.json"), ReportNode.NO_OP);
        raoParameters.getObjectiveFunctionParameters().setType(ObjectiveFunctionParameters.ObjectiveFunctionType.MAX_MIN_MARGIN);

        RaoResult raoResult = new CastorFullOptimization(raoInput, raoParameters, null, ReportNode.NO_OP, RaoStopCondition.NO_OP).run().join();

        assertEquals(Set.of(pstPrev), raoResult.getActivatedNetworkActionsDuringState(crac.getPreventiveState()));
        assertEquals(Set.of(naCur1), raoResult.getActivatedNetworkActionsDuringState(crac.getState(co, crac.getInstant("curative1"))));
        assertEquals(Set.of(pstCur), raoResult.getActivatedNetworkActionsDuringState(crac.getState(co, crac.getInstant("curative3"))));

        FlowResult flowResult = raoResult.getExtension(FlowResult.class);
        assertNotNull(flowResult);

        FlowCnec cnec;
        cnec = crac.getFlowCnec("c1-prev");
        assertEquals(2228.9, flowResult.getFlow(null, cnec, TwoSides.ONE, Unit.AMPERE), 1.);
        assertEquals(1979.7, flowResult.getFlow(crac.getInstant(InstantKind.PREVENTIVE), cnec, TwoSides.ONE, Unit.AMPERE), 1.);
        assertEquals(-228.9, flowResult.getMargin(null, cnec, Unit.AMPERE), 1.);
        assertEquals(20.3, flowResult.getMargin(crac.getInstant(InstantKind.PREVENTIVE), cnec, Unit.AMPERE), 1.);

        cnec = crac.getFlowCnec("c1-out");
        assertEquals(2371.88, flowResult.getFlow(null, cnec, TwoSides.ONE, Unit.AMPERE), 1.);
        assertEquals(2129.22, flowResult.getFlow(crac.getInstant(InstantKind.PREVENTIVE), cnec, TwoSides.ONE, Unit.AMPERE), 1.);
        assertEquals(128.12, flowResult.getMargin(null, cnec, Unit.AMPERE), 1.);
        assertEquals(370.78, flowResult.getMargin(crac.getInstant(InstantKind.PREVENTIVE), cnec, Unit.AMPERE), 1.);

        cnec = crac.getFlowCnec("c1-cur1");
        assertEquals(2371.88, flowResult.getFlow(null, cnec, TwoSides.ONE, Unit.AMPERE), 1.);
        assertEquals(2129.22, flowResult.getFlow(crac.getInstant(InstantKind.PREVENTIVE), cnec, TwoSides.ONE, Unit.AMPERE), 1.);
        assertEquals(1549.18, flowResult.getFlow(crac.getInstant("curative1"), cnec, TwoSides.ONE, Unit.AMPERE), 1.);
        assertEquals(28.12, flowResult.getMargin(null, cnec, Unit.AMPERE), 1.);
        assertEquals(270.78, flowResult.getMargin(crac.getInstant(InstantKind.PREVENTIVE), cnec, Unit.AMPERE), 1.);
        assertEquals(850.82, flowResult.getMargin(crac.getInstant("curative1"), cnec, Unit.AMPERE), 1.);

        cnec = crac.getFlowCnec("c1-cur3");
        assertEquals(2371.88, flowResult.getFlow(null, cnec, TwoSides.ONE, Unit.AMPERE), 1.);
        assertEquals(2129.22, flowResult.getFlow(crac.getInstant(InstantKind.PREVENTIVE), cnec, TwoSides.ONE, Unit.AMPERE), 1.);
        assertEquals(1549.18, flowResult.getFlow(crac.getInstant("curative1"), cnec, TwoSides.ONE, Unit.AMPERE), 1.);
        assertEquals(432.73, flowResult.getFlow(crac.getInstant("curative3"), cnec, TwoSides.ONE, Unit.AMPERE), 1.);
        assertEquals(-671.88, flowResult.getMargin(null, cnec, Unit.AMPERE), 1.);
        assertEquals(-429.22, flowResult.getMargin(crac.getInstant(InstantKind.PREVENTIVE), cnec, Unit.AMPERE), 1.);
        assertEquals(150.82, flowResult.getMargin(crac.getInstant("curative1"), cnec, Unit.AMPERE), 1.);
        assertEquals(1267.27, flowResult.getMargin(crac.getInstant("curative3"), cnec, Unit.AMPERE), 1.);

        CostResult costResult = raoResult.getExtension(CostResult.class);
        assertNotNull(costResult);

        assertEquals(671.88, costResult.getFunctionalCost(null), 1.);
        assertEquals(429.22, costResult.getFunctionalCost(crac.getInstant(InstantKind.PREVENTIVE)), 1.);
        assertEquals(-20.30, costResult.getFunctionalCost(crac.getInstant("curative1")), 1.);
        assertEquals(-20.30, costResult.getFunctionalCost(crac.getInstant("curative3")), 1.);
    }

    @Test
    void testThreeCurativeInstants() {
        network = Network.read("small-network-2P.uct", getClass().getResourceAsStream("/network/small-network-2P.uct"));
        crac = CracFactory.findDefault().create("crac");

        crac.newInstant("preventive", InstantKind.PREVENTIVE)
            .newInstant("outage", InstantKind.OUTAGE)
            .newInstant("auto", InstantKind.AUTO)
            .newInstant("curative1", InstantKind.CURATIVE)
            .newInstant("curative2", InstantKind.CURATIVE)
            .newInstant("curative3", InstantKind.CURATIVE);

        Contingency co = crac.newContingency().withId("co1").withContingencyElement("FFR2AA1  FFR3AA1  1", ContingencyElementType.LINE).add();

        crac.newFlowCnec().withId("c1-prev").withInstant("preventive").withNetworkElement("FFR1AA1  FFR4AA1  1").withNominalVoltage(400.)
            .newThreshold().withSide(TwoSides.ONE).withMax(2000.).withUnit(Unit.AMPERE).add()
            .withOptimized().add();
        crac.newFlowCnec().withId("c1-out").withInstant("auto").withContingency("co1").withNetworkElement("FFR1AA1  FFR4AA1  1").withNominalVoltage(400.)
            .newThreshold().withSide(TwoSides.ONE).withMax(2500.).withUnit(Unit.AMPERE).add()
            .withOptimized().add();
        crac.newFlowCnec().withId("c1-cur1").withInstant("curative1").withContingency("co1").withNetworkElement("FFR1AA1  FFR4AA1  1").withNominalVoltage(400.)
            .newThreshold().withSide(TwoSides.ONE).withMax(2400.).withUnit(Unit.AMPERE).add()
            .withOptimized().add();
        crac.newFlowCnec().withId("c1-cur2").withInstant("curative2").withContingency("co1").withNetworkElement("FFR1AA1  FFR4AA1  1").withNominalVoltage(400.)
            .newThreshold().withSide(TwoSides.ONE).withMax(2300.).withUnit(Unit.AMPERE).add()
            .withOptimized().add();
        crac.newFlowCnec().withId("c1-cur3").withInstant("curative3").withContingency("co1").withNetworkElement("FFR1AA1  FFR4AA1  1").withNominalVoltage(400.)
            .newThreshold().withSide(TwoSides.ONE).withMax(1700.).withUnit(Unit.AMPERE).add()
            .withOptimized().add();

        NetworkAction pstPrev = crac.newNetworkAction().withId("pst_fr@10-prev")
            .newPhaseTapChangerTapPositionAction().withNetworkElement("FFR2AA1  FFR4AA1  1").withTapPosition(10).add()
            .newOnInstantUsageRule().withInstant("preventive").add()
            .add();
        NetworkAction naCur1 = crac.newNetworkAction().withId("open_fr1_fr3-cur1")
            .newTerminalsConnectionAction().withActionType(ActionType.OPEN).withNetworkElement("FFR1AA1  FFR3AA1  1").add()
            .newOnInstantUsageRule().withInstant("curative1").add()
            .add();
        NetworkAction pstCur2 = crac.newNetworkAction().withId("pst_fr@-3-cur2")
            .newPhaseTapChangerTapPositionAction().withNetworkElement("FFR2AA1  FFR4AA1  1").withTapPosition(-3).add()
            .newOnInstantUsageRule().withInstant("curative2").add()
            .add();
        NetworkAction pstCur = crac.newNetworkAction().withId("pst_fr@-16-cur3")
            .newPhaseTapChangerTapPositionAction().withNetworkElement("FFR2AA1  FFR4AA1  1").withTapPosition(-16).add()
            .newOnInstantUsageRule().withInstant("curative3").add()
            .add();

        raoInput = RaoInput.build(network, crac).build();
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_2P_v2.json"), ReportNode.NO_OP);
        raoParameters.getObjectiveFunctionParameters().setType(ObjectiveFunctionParameters.ObjectiveFunctionType.MAX_MIN_MARGIN);

        RaoResult raoResult = new CastorFullOptimization(raoInput, raoParameters, null, ReportNode.NO_OP, RaoStopCondition.NO_OP).run().join();

        assertEquals(Set.of(pstPrev), raoResult.getActivatedNetworkActionsDuringState(crac.getPreventiveState()));
        assertEquals(Set.of(naCur1), raoResult.getActivatedNetworkActionsDuringState(crac.getState(co, crac.getInstant("curative1"))));
        assertEquals(Set.of(pstCur2), raoResult.getActivatedNetworkActionsDuringState(crac.getState(co, crac.getInstant("curative2"))));
        assertEquals(Set.of(pstCur), raoResult.getActivatedNetworkActionsDuringState(crac.getState(co, crac.getInstant("curative3"))));

        FlowResult flowResult = raoResult.getExtension(FlowResult.class);
        assertNotNull(flowResult);

        FlowCnec cnec;
        cnec = crac.getFlowCnec("c1-prev");
        assertEquals(2228.9, flowResult.getFlow(null, cnec, TwoSides.ONE, Unit.AMPERE), 1.);
        assertEquals(1979.7, flowResult.getFlow(crac.getInstant(InstantKind.PREVENTIVE), cnec, TwoSides.ONE, Unit.AMPERE), 1.);
        assertEquals(-228.9, flowResult.getMargin(null, cnec, Unit.AMPERE), 1.);
        assertEquals(20.3, flowResult.getMargin(crac.getInstant(InstantKind.PREVENTIVE), cnec, Unit.AMPERE), 1.);

        cnec = crac.getFlowCnec("c1-out");
        assertEquals(2371.88, flowResult.getFlow(null, cnec, TwoSides.ONE, Unit.AMPERE), 1.);
        assertEquals(2129.22, flowResult.getFlow(crac.getInstant(InstantKind.PREVENTIVE), cnec, TwoSides.ONE, Unit.AMPERE), 1.);
        assertEquals(128.12, flowResult.getMargin(null, cnec, Unit.AMPERE), 1.);
        assertEquals(370.78, flowResult.getMargin(crac.getInstant(InstantKind.PREVENTIVE), cnec, Unit.AMPERE), 1.);

        cnec = crac.getFlowCnec("c1-cur1");
        assertEquals(2371.88, flowResult.getFlow(null, cnec, TwoSides.ONE, Unit.AMPERE), 1.);
        assertEquals(2129.22, flowResult.getFlow(crac.getInstant(InstantKind.PREVENTIVE), cnec, TwoSides.ONE, Unit.AMPERE), 1.);
        assertEquals(1549.18, flowResult.getFlow(crac.getInstant("curative1"), cnec, TwoSides.ONE, Unit.AMPERE), 1.);
        assertEquals(28.12, flowResult.getMargin(null, cnec, Unit.AMPERE), 1.);
        assertEquals(270.78, flowResult.getMargin(crac.getInstant(InstantKind.PREVENTIVE), cnec, Unit.AMPERE), 1.);
        assertEquals(850.82, flowResult.getMargin(crac.getInstant("curative1"), cnec, Unit.AMPERE), 1.);

        cnec = crac.getFlowCnec("c1-cur2");
        assertEquals(2371.88, flowResult.getFlow(null, cnec, TwoSides.ONE, Unit.AMPERE), 1.);
        assertEquals(2129.22, flowResult.getFlow(crac.getInstant(InstantKind.PREVENTIVE), cnec, TwoSides.ONE, Unit.AMPERE), 1.);
        assertEquals(1549.18, flowResult.getFlow(crac.getInstant("curative1"), cnec, TwoSides.ONE, Unit.AMPERE), 1.);
        assertEquals(990.32, flowResult.getFlow(crac.getInstant("curative2"), cnec, TwoSides.ONE, Unit.AMPERE), 1.);
        assertEquals(-71.88, flowResult.getMargin(null, cnec, Unit.AMPERE), 1.);
        assertEquals(170.78, flowResult.getMargin(crac.getInstant(InstantKind.PREVENTIVE), cnec, Unit.AMPERE), 1.);
        assertEquals(750.82, flowResult.getMargin(crac.getInstant("curative1"), cnec, Unit.AMPERE), 1.);
        assertEquals(1309.68, flowResult.getMargin(crac.getInstant("curative2"), cnec, Unit.AMPERE), 1.);

        cnec = crac.getFlowCnec("c1-cur3");
        assertEquals(2371.88, flowResult.getFlow(null, cnec, TwoSides.ONE, Unit.AMPERE), 1.);
        assertEquals(2129.22, flowResult.getFlow(crac.getInstant(InstantKind.PREVENTIVE), cnec, TwoSides.ONE, Unit.AMPERE), 1.);
        assertEquals(1549.18, flowResult.getFlow(crac.getInstant("curative1"), cnec, TwoSides.ONE, Unit.AMPERE), 1.);
        assertEquals(990.32, flowResult.getFlow(crac.getInstant("curative2"), cnec, TwoSides.ONE, Unit.AMPERE), 1.);
        assertEquals(432.73, flowResult.getFlow(crac.getInstant("curative3"), cnec, TwoSides.ONE, Unit.AMPERE), 1.);
        assertEquals(-671.88, flowResult.getMargin(null, cnec, Unit.AMPERE), 1.);
        assertEquals(-429.22, flowResult.getMargin(crac.getInstant(InstantKind.PREVENTIVE), cnec, Unit.AMPERE), 1.);
        assertEquals(150.82, flowResult.getMargin(crac.getInstant("curative1"), cnec, Unit.AMPERE), 1.);
        assertEquals(709.68, flowResult.getMargin(crac.getInstant("curative2"), cnec, Unit.AMPERE), 1.);
        assertEquals(1267.27, flowResult.getMargin(crac.getInstant("curative3"), cnec, Unit.AMPERE), 1.);

        CostResult costResult = raoResult.getExtension(CostResult.class);
        assertNotNull(costResult);

        assertEquals(671.88, costResult.getFunctionalCost(null), 1.);
        assertEquals(429.22, costResult.getFunctionalCost(crac.getInstant(InstantKind.PREVENTIVE)), 1.);
        assertEquals(-20.30, costResult.getFunctionalCost(crac.getInstant("curative1")), 1.);
        assertEquals(-20.30, costResult.getFunctionalCost(crac.getInstant("curative2")), 1.);
        assertEquals(-20.30, costResult.getFunctionalCost(crac.getInstant("curative3")), 1.);
    }

    @Test
    void testAutomatonReportsAreNestedInTheirContingencyScenario() throws IOException {
        setup("2Nodes8ParallelLines5LinesClosed.uct", "small-crac-costly-auto-and-curative-4-scenarios.json");
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_2P_v2.json"), ReportNode.NO_OP);
        ReportNode rootReportNode = ReportsTestUtils.getTestRootNode();

        new CastorFullOptimization(raoInput, raoParameters, null, rootReportNode, RaoStopCondition.NO_OP).run().join();

        List<ReportNode> automatonReportNodes = ReportsTestUtils.findReportNodes(rootReportNode, "openrao.searchtreerao.reportOptimizingAutomatonState");
        List<ReportNode> automatonReportNodesInScenarios = ReportsTestUtils.findReportNodes(rootReportNode, "openrao.searchtreerao.reportOptimizingScenarioForContingency").stream()
            .flatMap(scenarioReportNode -> ReportsTestUtils.findReportNodes(scenarioReportNode, "openrao.searchtreerao.reportOptimizingAutomatonState").stream())
            .toList();
        assertEquals(2, automatonReportNodes.size());
        assertEquals(automatonReportNodes, automatonReportNodesInScenarios);
    }

    @Test
    void threeCurativeInstantsWithCumulativeMaximumNumberOfApplicableRemedialActions() throws IOException {
        setup("12Nodes_4ParallelLines.uct", "small-crac-ra-limits-per-instant.json");
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_DC.json"), ReportNode.NO_OP);

        RaoResult raoResult = new CastorFullOptimization(raoInput, raoParameters, null, ReportNode.NO_OP, RaoStopCondition.NO_OP).run().join();

        // SearchTree stop criterion is MIN_OBJECTIVE so all 3 remedial actions should be applied during the first curative instant
        // Yet, the number of RAs that can be applied is restricted to 1 (resp. 2) in total for curative1 (resp. curative2)
        assertEquals(1, raoResult.getActivatedNetworkActionsDuringState(crac.getState("contingency", crac.getInstant("curative1"))).size());
        assertEquals(1, raoResult.getActivatedNetworkActionsDuringState(crac.getState("contingency", crac.getInstant("curative2"))).size());
    }

    @Test
    void curativeOptimizationShouldNotBeDoneIfPreventiveUnsecure() throws IOException {
        setup("small-network-2P.uct", "small-crac-to-check-curative-optimization-if-preventive-unsecure.json");
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_2P_v2.json"), ReportNode.NO_OP);

        raoParameters.getObjectiveFunctionParameters().setType(ObjectiveFunctionParameters.ObjectiveFunctionType.SECURE_FLOW);
        raoParameters.getObjectiveFunctionParameters().setEnforceCurativeSecurity(false);

        // Run RAO
        RaoResult raoResult = new CastorFullOptimization(raoInput, raoParameters, null, ReportNode.NO_OP, RaoStopCondition.NO_OP).run().join();
        assertEquals(
            Collections.emptySet(),
            raoResult.getActivatedNetworkActionsDuringState(crac.getState("Contingency FFR2AA1  FFR3AA1  1", crac.getLastInstant()))
        );
    }

    @Test
    void curativeOptimizationShouldBeDoneIfPreventiveSecure() throws IOException {
        setup("small-network-2P.uct", "small-crac-to-check-curative-optimization-if-preventive-secure.json");
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_2P_v2.json"), ReportNode.NO_OP);

        raoParameters.getObjectiveFunctionParameters().setType(ObjectiveFunctionParameters.ObjectiveFunctionType.SECURE_FLOW);
        raoParameters.getObjectiveFunctionParameters().setEnforceCurativeSecurity(false);

        // Run RAO
        RaoResult raoResult = new CastorFullOptimization(raoInput, raoParameters, null, ReportNode.NO_OP, RaoStopCondition.NO_OP).run().join();
        assertEquals(
            Set.of(crac.getNetworkAction("Open FFR1AA1  FFR4AA1  1")),
            raoResult.getActivatedNetworkActionsDuringState(crac.getState("Contingency FFR2AA1  FFR3AA1  1", crac.getLastInstant()))
        );
    }

    @Test
    void curativeOptimizationShouldBeDoneIfPreventiveMinMarginNegative() throws IOException {
        setup("small-network-2P.uct", "small-crac-to-check-curative-optimization-if-preventive-secure.json");
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_2P_v2.json"), ReportNode.NO_OP);

        raoParameters.getObjectiveFunctionParameters().setEnforceCurativeSecurity(false);

        // Run RAO
        RaoResult raoResult = new CastorFullOptimization(raoInput, raoParameters, null, ReportNode.NO_OP, RaoStopCondition.NO_OP).run().join();
        assertEquals(
            Set.of(crac.getNetworkAction("Open FFR1AA1  FFR4AA1  1")),
            raoResult.getActivatedNetworkActionsDuringState(crac.getState("Contingency FFR2AA1  FFR3AA1  1", crac.getLastInstant()))
        );
    }

    @Test
    void curativeOptimizationShouldBeDoneIfPreventiveUnsecureAndAssociatedParameterSet() throws IOException {
        setup("small-network-2P.uct", "small-crac-to-check-curative-optimization-if-preventive-secure.json");
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_2P_v2.json"), ReportNode.NO_OP);

        raoParameters.getObjectiveFunctionParameters().setType(ObjectiveFunctionParameters.ObjectiveFunctionType.SECURE_FLOW);
        raoParameters.getObjectiveFunctionParameters().setEnforceCurativeSecurity(true);

        // Run RAO
        RaoResult raoResult = new CastorFullOptimization(raoInput, raoParameters, null, ReportNode.NO_OP, RaoStopCondition.NO_OP).run().join();
        assertEquals(
            Set.of(crac.getNetworkAction("Open FFR1AA1  FFR4AA1  1")),
            raoResult.getActivatedNetworkActionsDuringState(crac.getState("Contingency FFR2AA1  FFR3AA1  1", crac.getLastInstant()))
        );
    }

    @Test
    void curativeOptimizationShouldBeDoneIfPreventiveSecureAndAssociatedParameterSet() throws IOException {
        setup("small-network-2P.uct", "small-crac-to-check-curative-optimization-if-preventive-secure.json");
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_2P_v2.json"), ReportNode.NO_OP);

        raoParameters.getObjectiveFunctionParameters().setType(ObjectiveFunctionParameters.ObjectiveFunctionType.SECURE_FLOW);
        raoParameters.getObjectiveFunctionParameters().setEnforceCurativeSecurity(true);

        // Run RAO
        RaoResult raoResult = new CastorFullOptimization(raoInput, raoParameters, null, ReportNode.NO_OP, RaoStopCondition.NO_OP).run().join();
        assertEquals(
            Set.of(crac.getNetworkAction("Open FFR1AA1  FFR4AA1  1")),
            raoResult.getActivatedNetworkActionsDuringState(crac.getState("Contingency FFR2AA1  FFR3AA1  1", crac.getLastInstant()))
        );
    }

    @Test
    void curativeOptimizationShouldBeDoneIfPreventiveMinMarginNegativeAndAssociatedParameterSet() throws IOException {
        setup("small-network-2P.uct", "small-crac-to-check-curative-optimization-if-preventive-secure.json");
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_2P_v2.json"), ReportNode.NO_OP);

        raoParameters.getObjectiveFunctionParameters().setEnforceCurativeSecurity(true);

        // Run RAO
        RaoResult raoResult = new CastorFullOptimization(raoInput, raoParameters, null, ReportNode.NO_OP, RaoStopCondition.NO_OP).run().join();
        assertEquals(
            Set.of(crac.getNetworkAction("Open FFR1AA1  FFR4AA1  1")),
            raoResult.getActivatedNetworkActionsDuringState(crac.getState("Contingency FFR2AA1  FFR3AA1  1", crac.getLastInstant()))
        );
    }

    @Test
    void testRaoWithNoPreventiveState() throws IOException {
        setup("small-network-2P.uct", "small-crac-no-preventive-state.json");
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_2P_v2.json"), ReportNode.NO_OP);

        raoParameters.getObjectiveFunctionParameters().setType(ObjectiveFunctionParameters.ObjectiveFunctionType.SECURE_FLOW);
        raoParameters.getObjectiveFunctionParameters().setEnforceCurativeSecurity(false);

        // Run RAO
        RaoResult raoResult = new CastorFullOptimization(raoInput, raoParameters, null, ReportNode.NO_OP, RaoStopCondition.NO_OP).run().join();
        assertEquals(
            Set.of(crac.getNetworkAction("Open FFR1AA1  FFR4AA1  1")),
            raoResult.getActivatedNetworkActionsDuringState(crac.getState("Contingency FFR2AA1  FFR3AA1  1", crac.getLastInstant()))
        );
    }

    @Test
    void curativeStopCriterionReachedSkipsPerimeterBuilding() throws IOException {
        setup("small-network-2P.uct", "small-crac-purely-virtual-curative.json");
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_secure.json"), ReportNode.NO_OP);

        raoParameters.getObjectiveFunctionParameters().setEnforceCurativeSecurity(true);

        // Run RAO, if not skipping, then tap to -15, since skipping, it stays at preventive optimization value (-12)
        RaoResult raoResult = new CastorFullOptimization(raoInput, raoParameters, null, ReportNode.NO_OP, RaoStopCondition.NO_OP).run().join();
        assertEquals(-12, raoResult.getOptimizedTapOnState(crac.getState("N-1 NL1-NL3", crac.getLastInstant()), crac.getPstRangeAction("CRA_PST_BE")));
    }

    @Test
    void catchDuringDataInitialization() throws IOException {
        setup("small-network-2P.uct", "small-crac-2P.json");
        RaoParameters raoParameters = Mockito.mock(RaoParameters.class);
        when(raoParameters.getObjectiveFunctionParameters()).thenThrow(new OpenRaoException("This exception should be caught"));
        RaoResult raoResult = new CastorFullOptimization(raoInput, raoParameters, null, ReportNode.NO_OP, RaoStopCondition.NO_OP).run().join();
        Metadata metadata = raoResult.getExtension(Metadata.class);
        assertNotNull(metadata);
        assertEquals(ComputationStatus.FAILURE, metadata.getComputationStatus());
        checkExecutionDetails(raoResult, "RAO failed during data initialization : This exception should be caught");
    }

    @Test
    void catchDuringInitialSensitivity() throws IOException {
        setup("small-network-2P.uct", "small-crac-2P.json");
        RaoParameters raoParameters = new RaoParameters(ReportNode.NO_OP);
        OpenRaoSearchTreeParameters searchTreeParameters = Mockito.spy(new OpenRaoSearchTreeParameters(ReportNode.NO_OP));
        raoParameters.addExtension(OpenRaoSearchTreeParameters.class, searchTreeParameters);
        LoadFlowAndSensitivityParameters loadFlowAndSensitivityParameters = Mockito.spy(new LoadFlowAndSensitivityParameters(ReportNode.NO_OP));
        when(searchTreeParameters.getLoadFlowAndSensitivityParameters()).thenReturn(loadFlowAndSensitivityParameters);
        when(loadFlowAndSensitivityParameters.getSensitivityProvider()).thenThrow(new OpenRaoException("Testing exception handling"));

        RaoResult raoResult = new CastorFullOptimization(raoInput, raoParameters, null, ReportNode.NO_OP, RaoStopCondition.NO_OP).run().join();
        Metadata metadata = raoResult.getExtension(Metadata.class);
        assertNotNull(metadata);
        assertEquals(ComputationStatus.FAILURE, metadata.getComputationStatus());
        checkExecutionDetails(raoResult, "RAO failed during initial sensitivity analysis : Testing exception handling");
    }

    @Test
    void catchDuringFirstPreventive() throws IOException {
        setup("small-network-2P.uct", "small-crac-2P.json");
        RaoParameters raoParameters = Mockito.spy(JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_2P_v2.json"), ReportNode.NO_OP));
        when(raoParameters.getTopoOptimizationParameters()).thenThrow(new OpenRaoException("Testing exception handling"));

        RaoResult raoResult = new CastorFullOptimization(raoInput, raoParameters, null, ReportNode.NO_OP, RaoStopCondition.NO_OP).run().join();
        checkExecutionDetails(raoResult, "RAO failed during first preventive : Testing exception handling");
    }

    @Test
    void catchDuringContingencyScenarios() throws IOException {
        setup("small-network-2P.uct", "small-crac-2P.json");
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_2P_v2.json"), ReportNode.NO_OP);

        SearchTreeRaoTopoOptimizationParameters topoOptimizationParameters = Mockito.spy(raoParameters.getExtension(OpenRaoSearchTreeParameters.class).getTopoOptimizationParameters());
        when(topoOptimizationParameters.getMaxCurativeSearchTreeDepth()).thenThrow(new OpenRaoException("Testing exception handling"));
        raoParameters.getExtension(OpenRaoSearchTreeParameters.class).setTopoOptimizationParameters(topoOptimizationParameters);

        RaoResult raoResult = new CastorFullOptimization(raoInput, raoParameters, null, ReportNode.NO_OP, RaoStopCondition.NO_OP).run().join();
        checkExecutionDetails(raoResult, "RAO failed during contingency scenarios : Testing exception handling");
    }

    @Test
    void catchDuringSecondPreventive() throws IOException {
        setup("small-network-2P.uct", "small-crac-2P.json");
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_2P_v2.json"), ReportNode.NO_OP);
        OpenRaoSearchTreeParameters searchTreeParameters = raoParameters.getExtension(OpenRaoSearchTreeParameters.class);
        OpenRaoSearchTreeParameters searchTreeParametersSpied = Mockito.spy(searchTreeParameters);
        raoParameters.removeExtension(OpenRaoSearchTreeParameters.class);
        raoParameters.addExtension(OpenRaoSearchTreeParameters.class, searchTreeParametersSpied);
        when(searchTreeParametersSpied.getSecondPreventiveRaoParameters()).thenThrow(new OpenRaoException("Testing exception handling"));

        RaoResult raoResult = new CastorFullOptimization(raoInput, raoParameters, null, ReportNode.NO_OP, RaoStopCondition.NO_OP).run().join();
        checkExecutionDetails(raoResult, "RAO failed during second preventive optimization : Testing exception handling");
    }

    // Costly optimization tests

    @Test
    void costlyPreventiveRaoNetworkActionsOnly() throws IOException {
        network = Network.read("2Nodes4ParallelLines.uct", getClass().getResourceAsStream("/network/2Nodes4ParallelLines.uct"));
        crac = Crac.read("small-crac-costly-preventive-only.json", getClass().getResourceAsStream("/crac/small-crac-costly-preventive-only.json"), network);
        RaoInput raoInput = RaoInput.build(network, crac).build();
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_dc_minObjective.json"), ReportNode.NO_OP);

        // Run RAO
        RaoResult raoResult = new CastorFullOptimization(raoInput, raoParameters, null, ReportNode.NO_OP, RaoStopCondition.NO_OP).run().join();

        assertEquals(Set.of(crac.getNetworkAction("closeBeFr4")), raoResult.getActivatedNetworkActionsDuringState(crac.getPreventiveState()));

        CostResult costResult = raoResult.getExtension(CostResult.class);
        assertNotNull(costResult);

        assertEquals(Set.of("min-margin-violation-evaluator", "sensitivity-failure-cost"), costResult.getVirtualCostNames());

        assertEquals(10.0, costResult.getCost(crac.getInstant("preventive")), DOUBLE_TOLERANCE);
        assertEquals(10.0, costResult.getFunctionalCost(crac.getInstant("preventive")), DOUBLE_TOLERANCE);
        assertEquals(0.0, costResult.getVirtualCost(crac.getInstant("preventive")), DOUBLE_TOLERANCE);
    }

    @Test
    void testRaoWithEmptyCrac() throws IOException {
        setup("4Nodes.uct", "empty-crac.json");
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_2P_v2.json"), ReportNode.NO_OP);

        // Run RAO
        RaoResult raoResult = new CastorFullOptimization(raoInput, raoParameters, null, ReportNode.NO_OP, RaoStopCondition.NO_OP).run().join();
        assertNotNull(raoResult);

        // When no cnec is present, a default value of -1e9 is returned
        CostResult costResult = raoResult.getExtension(CostResult.class);
        assertNotNull(costResult);

        assertEquals(-1e9, costResult.getCost(null));
    }

    @Test
    void checkWithHvdc() throws IOException {
        // same test as US 15.17.8
        setup("TestCase16NodesWithHvdc_AC_emulation.xiidm", "jsonCrac_ep15us12-5case8.json");
        RaoParameters raoParameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_AC.json"), ReportNode.NO_OP);
        RaoResult raoResult = new OpenRao().run(raoInput, raoParameters, ReportNode.NO_OP).join();

        CostResult costResult = raoResult.getExtension(CostResult.class);
        assertNotNull(costResult);

        assertEquals(-432.82, costResult.getCost(crac.getInstant("curative")), 1e-2);

        assertEquals(1, raoResult.getActivatedRangeActionsDuringState(crac.getState("co1_be1_fr5", crac.getInstant(InstantKind.CURATIVE))).size());
        assertEquals("CRA_HVDC", raoResult.getActivatedRangeActionsDuringState(crac.getState("co1_be1_fr5", crac.getInstant(InstantKind.CURATIVE))).iterator().next().getId());
    }

    private static void checkExecutionDetails(RaoResult raoResult, String expectedExecutionDetails) {
        Metadata metadata = raoResult.getExtension(Metadata.class);
        assertNotNull(metadata);
        assertTrue(metadata.getExecutionDetails().isPresent());
        assertEquals(expectedExecutionDetails, metadata.getExecutionDetails().get());
    }
}
