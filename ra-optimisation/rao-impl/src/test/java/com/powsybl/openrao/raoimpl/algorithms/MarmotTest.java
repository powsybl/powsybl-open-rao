/*
 * Copyright (c) 2025, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.algorithms;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.commons.TemporalData;
import com.powsybl.openrao.commons.TemporalDataImpl;
import com.powsybl.openrao.commons.logs.TechnicalLogs;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.cnec.FlowCnec;
import com.powsybl.openrao.data.raoresult.api.ComputationStatus;
import com.powsybl.openrao.data.raoresult.api.RaoResult;
import com.powsybl.openrao.data.raoresult.api.extension.CostResult;
import com.powsybl.openrao.data.raoresult.api.extension.Metadata;
import com.powsybl.openrao.data.timecoupledconstraints.GeneratorConstraints;
import com.powsybl.openrao.data.timecoupledconstraints.TimeCoupledConstraints;
import com.powsybl.openrao.raoapi.LazyNetwork;
import com.powsybl.openrao.raoapi.RaoInput;
import com.powsybl.openrao.raoapi.RaoStopCondition;
import com.powsybl.openrao.raoapi.TimeCoupledRaoInput;
import com.powsybl.openrao.raoapi.json.JsonRaoParameters;
import com.powsybl.openrao.raoapi.parameters.LoopFlowParameters;
import com.powsybl.openrao.raoapi.parameters.RaoParameters;
import com.powsybl.openrao.raoimpl.commons.optimizationperimeters.OptimizationPerimeter;
import com.powsybl.openrao.raoimpl.result.extension.PreTimeCouplingOverloadedCnecs;
import com.powsybl.openrao.raoimpl.result.extension.TimeCoupledCostResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 * @author Godelaine de Montmorillon {@literal <godelaine.demontmorillon at rte-france.com>}
 */
class MarmotTest {
    @TempDir
    private Path tempDir;

    private final Map<Network, NetworkSnapshot> normalNetworkSnapshots = new IdentityHashMap<>();

    public static String getResourcesPath() {
        return "src/test/resources/";
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(NetworkType.class)
    void testTwoTimestampsAndGradientOnGeneratorWithNoAssociatedRemedialAction(NetworkType networkType) throws IOException {
        // we need to import twice the network to avoid variant names conflicts on the same network object
        String networkFilePath = "/network/2Nodes2ParallelLinesPST_1000MW.uct";
        Network network1 = Network.read(networkFilePath, MarmotTest.class.getResourceAsStream(networkFilePath));
        Network network2 = Network.read(networkFilePath, MarmotTest.class.getResourceAsStream(networkFilePath));
        // Create postIcsNetwork:
        String networkFilePathPostIcsImport = networkFilePath.split(".uct")[0].concat("_modified.jiidm");
        network1.write("JIIDM", new Properties(), Path.of(getResourcesPath().concat(networkFilePathPostIcsImport)));

        Crac crac1 = Crac.read("/crac/crac-20250213.json", MarmotTest.class.getResourceAsStream("/crac/crac-20250213.json"), network1);
        Crac crac2 = Crac.read("/crac/crac-20250214.json", MarmotTest.class.getResourceAsStream("/crac/crac-20250214.json"), network2);
        RaoParameters raoParameters = JsonRaoParameters.read(MarmotTest.class.getResourceAsStream("/parameters/RaoParameters_dc_minObjective_discretePst.json"), ReportNode.NO_OP);

        OffsetDateTime timestamp1 = OffsetDateTime.of(2025, 2, 13, 11, 35, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp2 = OffsetDateTime.of(2025, 2, 14, 11, 35, 0, 0, ZoneOffset.UTC);

        TemporalData<RaoInput> raoInputs = new TemporalDataImpl<>(
            Map.of(
                timestamp1, RaoInput.build(createNetwork(networkType, getResourcesPath().concat(networkFilePathPostIcsImport)), crac1).build(),
                timestamp2, RaoInput.build(createNetwork(networkType, getResourcesPath().concat(networkFilePathPostIcsImport)), crac2).build()
            ));

        TimeCoupledConstraints timeCoupledConstraints = new TimeCoupledConstraints();
        timeCoupledConstraints.addGeneratorConstraints(
            GeneratorConstraints.create()
                .withGeneratorId("FFR1AA1 _generator")
                .withLeadTime(0.0).withLagTime(0.0)
                .withUpwardPowerGradient(1000.0).withDownwardPowerGradient(-1000.0)
                .build()
        );

        TimeCoupledRaoInput input = new TimeCoupledRaoInput(raoInputs, timeCoupledConstraints);

        // first RAOs shift tap to -5 for a cost of 55 each
        // MARMOT should also move the tap to -5 for both timestamps with a total cost of 110
        RaoResult results = new Marmot().run(input, raoParameters, ReportNode.NO_OP, RaoStopCondition.NO_OP).join();
        assertEquals(-5, results.getOptimizedTapOnState(crac1.getPreventiveState(), crac1.getPstRangeAction("pstBeFr2")));
        assertEquals(-5, results.getOptimizedTapOnState(crac2.getPreventiveState(), crac2.getPstRangeAction("pstBeFr2")));

        assertEquals(110., results.getExtension(CostResult.class).getCost(crac1.getLastInstant()));

        TimeCoupledCostResult costResult = results.getExtension(TimeCoupledCostResult.class);
        assertNotNull(costResult);
        assertEquals(55., costResult.get(timestamp1).getFunctionalCost(crac1.getLastInstant()));
        assertEquals(55., costResult.get(timestamp2).getFunctionalCost(crac2.getLastInstant()));

        // check metadata
        Metadata metadata = results.getExtension(Metadata.class);
        assertNotNull(metadata);
        assertTrue(metadata.getExecutionDetails().isPresent());
        assertEquals("RAO went through independent topological optimizations and global time-coupled linear optimization.", metadata.getExecutionDetails().get());
        assertEquals(ComputationStatus.DEFAULT, metadata.getComputationStatus());
        assertEquals(ComputationStatus.DEFAULT, metadata.getComputationStatus(crac1.getPreventiveState()));
        assertEquals(ComputationStatus.DEFAULT, metadata.getComputationStatus(crac2.getPreventiveState()));

        // Clean created networks
        cleanExistingNetwork(getResourcesPath().concat(networkFilePathPostIcsImport));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(NetworkType.class)
    void testWithRedispatchingAndNoGradientOnImplicatedGenerators(NetworkType networkType) throws IOException {
        String networkFilePath = "/network/3Nodes.uct";
        Network network1 = Network.read(networkFilePath, MarmotTest.class.getResourceAsStream(networkFilePath));
        Network network2 = Network.read(networkFilePath, MarmotTest.class.getResourceAsStream(networkFilePath));
        Network network3 = Network.read(networkFilePath, MarmotTest.class.getResourceAsStream(networkFilePath));
        // Create postIcsNetwork:
        String networkFilePathPostIcsImport = networkFilePath.split(".uct")[0].concat("_modified.jiidm");
        network1.write("JIIDM", new Properties(), Path.of(getResourcesPath().concat(networkFilePathPostIcsImport)));

        Crac crac1 = Crac.read("/crac/crac-redispatching-202502141040.json", MarmotTest.class.getResourceAsStream("/crac/crac-redispatching-202502141040.json"), network1);
        Crac crac2 = Crac.read("/crac/crac-redispatching-202502141140.json", MarmotTest.class.getResourceAsStream("/crac/crac-redispatching-202502141140.json"), network2);
        Crac crac3 = Crac.read("/crac/crac-redispatching-202502141240.json", MarmotTest.class.getResourceAsStream("/crac/crac-redispatching-202502141240.json"), network3);
        RaoParameters raoParameters = JsonRaoParameters.read(MarmotTest.class.getResourceAsStream("/parameters/RaoParameters_minCost_megawatt_dc.json"), ReportNode.NO_OP);

        OffsetDateTime timestamp1 = OffsetDateTime.of(2025, 2, 14, 10, 40, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp2 = OffsetDateTime.of(2025, 2, 14, 11, 40, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp3 = OffsetDateTime.of(2025, 2, 14, 12, 40, 0, 0, ZoneOffset.UTC);

        TemporalData<RaoInput> raoInputs = new TemporalDataImpl<>(
            Map.of(
                timestamp1, RaoInput.build(createNetwork(networkType, getResourcesPath().concat(networkFilePathPostIcsImport)), crac1).build(),
                timestamp2, RaoInput.build(createNetwork(networkType, getResourcesPath().concat(networkFilePathPostIcsImport)), crac2).build(),
                timestamp3, RaoInput.build(createNetwork(networkType, getResourcesPath().concat(networkFilePathPostIcsImport)), crac3).build()
            ));

        TimeCoupledConstraints timeCoupledConstraints = new TimeCoupledConstraints();
        timeCoupledConstraints.addGeneratorConstraints(
            GeneratorConstraints.create()
                .withGeneratorId("FFR1AA1 _generator")
                .withLeadTime(0.0).withLagTime(0.0)
                .withUpwardPowerGradient(250.0).withDownwardPowerGradient(-250.0)
                .build()
        );

        TimeCoupledRaoInput input = new TimeCoupledRaoInput(raoInputs, timeCoupledConstraints);

        // no redispatching required during the first timestamp
        // redispatching of 500 MW in both timestamps 2 & 3 with a cost of 26510 each
        // MARMOT should also activate redispatching at 530 MW for second and third timestamps
        RaoResult results = new Marmot().run(input, raoParameters, ReportNode.NO_OP, RaoStopCondition.NO_OP).join();

        assertEquals(-0.0, results.getOptimizedSetPointOnState(crac1.getPreventiveState(), crac1.getRangeAction("redispatchingAction")));
        assertEquals(530.0, results.getOptimizedSetPointOnState(crac2.getPreventiveState(), crac2.getRangeAction("redispatchingAction")));
        assertEquals(530.0, results.getOptimizedSetPointOnState(crac3.getPreventiveState(), crac3.getRangeAction("redispatchingAction")));

        // Check initial setpoint value
        assertEquals(-0.0, results.getPreOptimizationSetPointOnState(crac1.getPreventiveState(), crac1.getRangeAction("redispatchingAction")));
        assertEquals(-0.0, results.getPreOptimizationSetPointOnState(crac2.getPreventiveState(), crac2.getRangeAction("redispatchingAction")));
        assertEquals(-0.0, results.getPreOptimizationSetPointOnState(crac3.getPreventiveState(), crac3.getRangeAction("redispatchingAction")));

        assertEquals(53020., results.getExtension(CostResult.class).getCost(crac1.getLastInstant()));

        TimeCoupledCostResult costResult = results.getExtension(TimeCoupledCostResult.class);
        assertNotNull(costResult);
        assertEquals(0., costResult.get(timestamp1).getFunctionalCost(crac1.getLastInstant()));
        assertEquals(26510, costResult.get(timestamp2).getFunctionalCost(crac2.getLastInstant()));
        assertEquals(26510, costResult.get(timestamp3).getFunctionalCost(crac3.getLastInstant()));

        assertNotNull(results.getExtension(PreTimeCouplingOverloadedCnecs.class));
        assertTrue(results.getExtension(PreTimeCouplingOverloadedCnecs.class).getCriticalCnecIds().isEmpty());

        // Clean created networks
        cleanExistingNetwork(getResourcesPath().concat(networkFilePathPostIcsImport));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(NetworkType.class)
    void testWithRedispatchingAndNoGradients(NetworkType networkType) throws IOException {
        String networkFilePath = "/network/3Nodes.uct";
        Network network1 = Network.read(networkFilePath, MarmotTest.class.getResourceAsStream(networkFilePath));
        Network network2 = Network.read(networkFilePath, MarmotTest.class.getResourceAsStream(networkFilePath));
        Network network3 = Network.read(networkFilePath, MarmotTest.class.getResourceAsStream(networkFilePath));
        // Create postIcsNetwork:
        String networkFilePathPostIcsImport = networkFilePath.split(".uct")[0].concat("_modified.jiidm");
        network1.write("JIIDM", new Properties(), Path.of(getResourcesPath().concat(networkFilePathPostIcsImport)));

        Crac crac1 = Crac.read("/crac/crac-redispatching-202502141040.json", MarmotTest.class.getResourceAsStream("/crac/crac-redispatching-202502141040.json"), network1);
        Crac crac2 = Crac.read("/crac/crac-redispatching-202502141140.json", MarmotTest.class.getResourceAsStream("/crac/crac-redispatching-202502141140.json"), network2);
        Crac crac3 = Crac.read("/crac/crac-redispatching-202502141240.json", MarmotTest.class.getResourceAsStream("/crac/crac-redispatching-202502141240.json"), network3);
        RaoParameters raoParameters = JsonRaoParameters.read(MarmotTest.class.getResourceAsStream("/parameters/RaoParameters_minCost_megawatt_dc.json"), ReportNode.NO_OP);

        OffsetDateTime timestamp1 = OffsetDateTime.of(2025, 2, 14, 10, 40, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp2 = OffsetDateTime.of(2025, 2, 14, 11, 40, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp3 = OffsetDateTime.of(2025, 2, 14, 12, 40, 0, 0, ZoneOffset.UTC);

        TemporalData<RaoInput> raoInputs = new TemporalDataImpl<>(
            Map.of(
                timestamp1, RaoInput.build(createNetwork(networkType, getResourcesPath().concat(networkFilePathPostIcsImport)), crac1).build(),
                timestamp2, RaoInput.build(createNetwork(networkType, getResourcesPath().concat(networkFilePathPostIcsImport)), crac2).build(),
                timestamp3, RaoInput.build(createNetwork(networkType, getResourcesPath().concat(networkFilePathPostIcsImport)), crac3).build()
            ));
        TimeCoupledRaoInput input = new TimeCoupledRaoInput(raoInputs, new TimeCoupledConstraints());

        // no redispatching required during the first timestamp
        // redispatching of 500 MW in both timestamps 2 & 3 with a cost of 26510 each
        // MARMOT should also activate redispatching at 530 MW for second and third timestamps
        RaoResult results = new Marmot().run(input, raoParameters, ReportNode.NO_OP, RaoStopCondition.NO_OP).join();

        assertEquals(-0.0, results.getOptimizedSetPointOnState(crac1.getPreventiveState(), crac1.getRangeAction("redispatchingAction")));
        assertEquals(530.0, results.getOptimizedSetPointOnState(crac2.getPreventiveState(), crac2.getRangeAction("redispatchingAction")));
        assertEquals(530.0, results.getOptimizedSetPointOnState(crac3.getPreventiveState(), crac3.getRangeAction("redispatchingAction")));

        assertEquals(53020., results.getExtension(CostResult.class).getCost(crac1.getLastInstant()));

        TimeCoupledCostResult costResult = results.getExtension(TimeCoupledCostResult.class);
        assertNotNull(costResult);
        assertEquals(0., costResult.get(timestamp1).getFunctionalCost(crac1.getLastInstant()));
        assertEquals(26510, costResult.get(timestamp2).getFunctionalCost(crac2.getLastInstant()));
        assertEquals(26510, costResult.get(timestamp3).getFunctionalCost(crac3.getLastInstant()));

        // Clean created networks
        cleanExistingNetwork(getResourcesPath().concat(networkFilePathPostIcsImport));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(NetworkType.class)
    void testWithRedispatchingAndGradientOnImplicatedGenerators(NetworkType networkType) throws IOException {
        String networkRelativePath = "/network/3Nodes.uct";
        String networkAbsolutePath = getResourcesPath().concat(networkRelativePath);
        Network network = Network.read(networkRelativePath, MarmotTest.class.getResourceAsStream(networkRelativePath));

        // Create postIcsNetwork:
        String networkFilePathPostIcsImport = networkRelativePath.split(".uct")[0].concat("_modified.jiidm");
        network.write("JIIDM", new Properties(), Path.of(getResourcesPath().concat(networkFilePathPostIcsImport)));

        Crac crac1 = Crac.read("/crac/crac-redispatching-202502141040.json", MarmotTest.class.getResourceAsStream("/crac/crac-redispatching-202502141040.json"), network);
        Crac crac2 = Crac.read("/crac/crac-redispatching-202502141140.json", MarmotTest.class.getResourceAsStream("/crac/crac-redispatching-202502141140.json"), network);
        Crac crac3 = Crac.read("/crac/crac-redispatching-202502141240.json", MarmotTest.class.getResourceAsStream("/crac/crac-redispatching-202502141240.json"), network);
        RaoParameters raoParameters = JsonRaoParameters.read(MarmotTest.class.getResourceAsStream("/parameters/RaoParameters_minCost_megawatt_dc.json"), ReportNode.NO_OP);

        OffsetDateTime timestamp1 = OffsetDateTime.of(2025, 2, 14, 10, 40, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp2 = OffsetDateTime.of(2025, 2, 14, 11, 40, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp3 = OffsetDateTime.of(2025, 2, 14, 12, 40, 0, 0, ZoneOffset.UTC);

        TimeCoupledConstraints timeCoupledConstraints = new TimeCoupledConstraints();
        timeCoupledConstraints.addGeneratorConstraints(
            GeneratorConstraints.create()
                .withGeneratorId("FFR3AA1 _generator")
                .withLeadTime(0.0).withLagTime(0.0)
                .withUpwardPowerGradient(200.0).withDownwardPowerGradient(0.0)
                .build()
        );

        TimeCoupledRaoInput input = new TimeCoupledRaoInput(
            new TemporalDataImpl<>(Map.of(
                timestamp1, RaoInput.build(createNetwork(networkType, networkAbsolutePath), crac1).build(),
                timestamp2, RaoInput.build(createNetwork(networkType, networkAbsolutePath), crac2).build(),
                timestamp3, RaoInput.build(createNetwork(networkType, networkAbsolutePath), crac3).build())),
            timeCoupledConstraints
        );

        // no redispatching required during the first timestamp
        // MARMOT will activate 330 MW however in timestamp 1 : it is the minimum necessary to be able to activate 500 MW in timestamp 2
        // due to the max gradient of 200. Not activating 530 MW in timestamps 2 and 3 will create an overload and be very costly.
        // redispatching of 530 MW in both timestamps 2 & 3 with a cost of 26510 each
        // MARMOT should also activate redispatching at 530 MW for second and third timestamps
        RaoResult results = new Marmot().run(input, raoParameters, ReportNode.NO_OP, RaoStopCondition.NO_OP).join();
        assertEquals(330.0, results.getOptimizedSetPointOnState(crac1.getPreventiveState(), crac1.getRangeAction("redispatchingAction")));
        assertEquals(530.0, results.getOptimizedSetPointOnState(crac2.getPreventiveState(), crac2.getRangeAction("redispatchingAction")));
        assertEquals(530.0, results.getOptimizedSetPointOnState(crac3.getPreventiveState(), crac3.getRangeAction("redispatchingAction")));

        assertEquals(69530., results.getExtension(CostResult.class).getCost(crac1.getLastInstant()));

        TimeCoupledCostResult costResult = results.getExtension(TimeCoupledCostResult.class);
        assertNotNull(costResult);
        assertEquals(16510., costResult.get(timestamp1).getFunctionalCost(crac1.getLastInstant()));
        assertEquals(26510, costResult.get(timestamp2).getFunctionalCost(crac2.getLastInstant()));
        assertEquals(26510, costResult.get(timestamp3).getFunctionalCost(crac3.getLastInstant()));

        // Clean created networks
        cleanExistingNetwork(getResourcesPath().concat(networkFilePathPostIcsImport));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(NetworkType.class)
    void testWithPreventiveTopologicalAction(NetworkType networkType) throws IOException {
        String networkFilePath = "/network/2Nodes3ParallelLinesPST2LinesClosed.uct";
        Network network1 = Network.read(networkFilePath, MarmotTest.class.getResourceAsStream(networkFilePath));
        Network network2 = Network.read(networkFilePath, MarmotTest.class.getResourceAsStream(networkFilePath));
        // Create postIcsNetwork:
        String networkFilePathPostIcsImport = networkFilePath.split(".uct")[0].concat("_modified.jiidm");
        network1.write("JIIDM", new Properties(), Path.of(getResourcesPath().concat(networkFilePathPostIcsImport)));

        Crac crac1 = Crac.read("/crac/crac-topo-202502181007.json", MarmotTest.class.getResourceAsStream("/crac/crac-topo-202502181007.json"), network1);
        Crac crac2 = Crac.read("/crac/crac-topo-202502191007.json", MarmotTest.class.getResourceAsStream("/crac/crac-topo-202502191007.json"), network2);
        RaoParameters raoParameters = JsonRaoParameters.read(MarmotTest.class.getResourceAsStream("/parameters/RaoParameters_minCost_megawatt_dc.json"), ReportNode.NO_OP);

        OffsetDateTime timestamp1 = OffsetDateTime.of(2025, 2, 18, 10, 7, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp2 = OffsetDateTime.of(2025, 2, 19, 10, 7, 0, 0, ZoneOffset.UTC);

        TemporalData<RaoInput> raoInputs = new TemporalDataImpl<>(
            Map.of(
                timestamp1, RaoInput.build(createNetwork(networkType, getResourcesPath().concat(networkFilePathPostIcsImport)), crac1).build(),
                timestamp2, RaoInput.build(createNetwork(networkType, getResourcesPath().concat(networkFilePathPostIcsImport)), crac2).build()

            ));

        TimeCoupledConstraints timeCoupledConstraints = new TimeCoupledConstraints();
        timeCoupledConstraints.addGeneratorConstraints(
            GeneratorConstraints.create()
                .withGeneratorId("FFR1AA1 _generator")
                .withLeadTime(0.0).withLagTime(0.0)
                .withUpwardPowerGradient(250.0).withDownwardPowerGradient(-250.0)
                .build()
        );

        TimeCoupledRaoInput input = new TimeCoupledRaoInput(raoInputs, timeCoupledConstraints);

        RaoResult results = new Marmot().run(input, raoParameters, ReportNode.NO_OP, RaoStopCondition.NO_OP).join();
        assertTrue(results.isActivated(crac1.getPreventiveState(), crac1.getNetworkAction("closeBeFr2")));
        assertTrue(results.isActivated(crac2.getPreventiveState(), crac2.getNetworkAction("closeBeFr2")));
        assertEquals(40.0, results.getExtension(CostResult.class).getCost(crac1.getPreventiveInstant()));

        assertEquals(40., results.getExtension(CostResult.class).getCost(crac1.getLastInstant()));

        TimeCoupledCostResult costResult = results.getExtension(TimeCoupledCostResult.class);
        assertNotNull(costResult);
        assertEquals(20., costResult.get(timestamp1).getFunctionalCost(crac1.getLastInstant()));
        assertEquals(20., costResult.get(timestamp2).getFunctionalCost(crac2.getLastInstant()));

        // Clean created networks
        cleanExistingNetwork(getResourcesPath().concat(networkFilePathPostIcsImport));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(NetworkType.class)
    void testWithTenTimestampsAndGeneratorConstraints(NetworkType networkType) throws IOException {
        String networkPath = getResourcesPath().concat("/network/4Nodes_1_PST.xiidm");

        Network network = Network.read("/network/4Nodes_1_PST.xiidm", MarmotTest.class.getResourceAsStream("/network/4Nodes_1_PST.xiidm"));
        Crac crac1 = Crac.read("/crac/crac-202503251030.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251030.json"), network);
        Crac crac2 = Crac.read("/crac/crac-202503251130.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251130.json"), network);
        Crac crac3 = Crac.read("/crac/crac-202503251230.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251230.json"), network);
        Crac crac4 = Crac.read("/crac/crac-202503251330.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251330.json"), network);
        Crac crac5 = Crac.read("/crac/crac-202503251430.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251430.json"), network);
        Crac crac6 = Crac.read("/crac/crac-202503251530.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251530.json"), network);
        Crac crac7 = Crac.read("/crac/crac-202503251630.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251630.json"), network);
        Crac crac8 = Crac.read("/crac/crac-202503251730.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251730.json"), network);
        Crac crac9 = Crac.read("/crac/crac-202503251830.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251830.json"), network);
        Crac crac10 = Crac.read("/crac/crac-202503251930.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251930.json"), network);

        RaoParameters raoParameters = JsonRaoParameters.read(MarmotTest.class.getResourceAsStream("/parameters/RaoParameters_minCost_megawatt_dc_with_offset.json"), ReportNode.NO_OP);

        OffsetDateTime timestamp1 = OffsetDateTime.of(2025, 3, 25, 10, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp2 = OffsetDateTime.of(2025, 3, 25, 11, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp3 = OffsetDateTime.of(2025, 3, 25, 12, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp4 = OffsetDateTime.of(2025, 3, 25, 13, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp5 = OffsetDateTime.of(2025, 3, 25, 14, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp6 = OffsetDateTime.of(2025, 3, 25, 15, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp7 = OffsetDateTime.of(2025, 3, 25, 16, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp8 = OffsetDateTime.of(2025, 3, 25, 17, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp9 = OffsetDateTime.of(2025, 3, 25, 18, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp10 = OffsetDateTime.of(2025, 3, 25, 19, 30, 0, 0, ZoneOffset.UTC);

        Map<OffsetDateTime, RaoInput> inputPerTimestamp = new HashMap<>();
        inputPerTimestamp.put(timestamp1, RaoInput.build(createNetwork(networkType, networkPath), crac1).build());
        inputPerTimestamp.put(timestamp2, RaoInput.build(createNetwork(networkType, networkPath), crac2).build());
        inputPerTimestamp.put(timestamp3, RaoInput.build(createNetwork(networkType, networkPath), crac3).build());
        inputPerTimestamp.put(timestamp4, RaoInput.build(createNetwork(networkType, networkPath), crac4).build());
        inputPerTimestamp.put(timestamp5, RaoInput.build(createNetwork(networkType, networkPath), crac5).build());
        inputPerTimestamp.put(timestamp6, RaoInput.build(createNetwork(networkType, networkPath), crac6).build());
        inputPerTimestamp.put(timestamp7, RaoInput.build(createNetwork(networkType, networkPath), crac7).build());
        inputPerTimestamp.put(timestamp8, RaoInput.build(createNetwork(networkType, networkPath), crac8).build());
        inputPerTimestamp.put(timestamp9, RaoInput.build(createNetwork(networkType, networkPath), crac9).build());
        inputPerTimestamp.put(timestamp10, RaoInput.build(createNetwork(networkType, networkPath), crac10).build());

        TimeCoupledConstraints timeCoupledConstraints = new TimeCoupledConstraints();
        timeCoupledConstraints.addGeneratorConstraints(
            GeneratorConstraints.create()
                .withGeneratorId("FFR3AA1 _generator")
                .withLeadTime(0.0).withLagTime(0.0)
                .withUpwardPowerGradient(500.0).withDownwardPowerGradient(-500.0)
                .build()
        );

        TimeCoupledRaoInput input = new TimeCoupledRaoInput(new TemporalDataImpl<>(inputPerTimestamp), timeCoupledConstraints);

        RaoResult timeCoupledRaoResult = new Marmot().run(input, raoParameters, ReportNode.NO_OP, RaoStopCondition.NO_OP).join();

        assertEquals(625070.0, timeCoupledRaoResult.getExtension(CostResult.class).getFunctionalCost(crac1.getPreventiveInstant()));

        assertFunctionalCostAndRedispatchingSetPoint(crac1, timeCoupledRaoResult, 0.0, 5000.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac2, timeCoupledRaoResult, 0.0, 5000.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac3, timeCoupledRaoResult, 0.0, 5000.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac4, timeCoupledRaoResult, 25010.0, 4500.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac5, timeCoupledRaoResult, 50010.0, 4000.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac6, timeCoupledRaoResult, 75010.0, 3500.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac7, timeCoupledRaoResult, 100010.0, 3000.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac8, timeCoupledRaoResult, 125010.0, 2500.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac9, timeCoupledRaoResult, 125010.0, 2500.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac10, timeCoupledRaoResult, 125010.0, 2500.0);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(NetworkType.class)
    void testWithTenTimestampsAndNoGeneratorConstraints(NetworkType networkType) throws IOException {
        String networkPath = getResourcesPath().concat("/network/4Nodes_1_PST.xiidm");

        Network network = Network.read("/network/4Nodes_1_PST.xiidm", MarmotTest.class.getResourceAsStream("/network/4Nodes_1_PST.xiidm"));
        Crac crac1 = Crac.read("/crac/crac-202503251030.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251030.json"), network);
        Crac crac2 = Crac.read("/crac/crac-202503251130.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251130.json"), network);
        Crac crac3 = Crac.read("/crac/crac-202503251230.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251230.json"), network);
        Crac crac4 = Crac.read("/crac/crac-202503251330.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251330.json"), network);
        Crac crac5 = Crac.read("/crac/crac-202503251430.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251430.json"), network);
        Crac crac6 = Crac.read("/crac/crac-202503251530.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251530.json"), network);
        Crac crac7 = Crac.read("/crac/crac-202503251630.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251630.json"), network);
        Crac crac8 = Crac.read("/crac/crac-202503251730.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251730.json"), network);
        Crac crac9 = Crac.read("/crac/crac-202503251830.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251830.json"), network);
        Crac crac10 = Crac.read("/crac/crac-202503251930.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251930.json"), network);

        RaoParameters raoParameters = JsonRaoParameters.read(MarmotTest.class.getResourceAsStream("/parameters/RaoParameters_minCost_megawatt_dc_with_offset.json"), ReportNode.NO_OP);

        OffsetDateTime timestamp1 = OffsetDateTime.of(2025, 3, 25, 10, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp2 = OffsetDateTime.of(2025, 3, 25, 11, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp3 = OffsetDateTime.of(2025, 3, 25, 12, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp4 = OffsetDateTime.of(2025, 3, 25, 13, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp5 = OffsetDateTime.of(2025, 3, 25, 14, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp6 = OffsetDateTime.of(2025, 3, 25, 15, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp7 = OffsetDateTime.of(2025, 3, 25, 16, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp8 = OffsetDateTime.of(2025, 3, 25, 17, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp9 = OffsetDateTime.of(2025, 3, 25, 18, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp10 = OffsetDateTime.of(2025, 3, 25, 19, 30, 0, 0, ZoneOffset.UTC);

        Map<OffsetDateTime, RaoInput> inputPerTimestamp = new HashMap<>();
        inputPerTimestamp.put(timestamp1, RaoInput.build(createNetwork(networkType, networkPath), crac1).build());
        inputPerTimestamp.put(timestamp2, RaoInput.build(createNetwork(networkType, networkPath), crac2).build());
        inputPerTimestamp.put(timestamp3, RaoInput.build(createNetwork(networkType, networkPath), crac3).build());
        inputPerTimestamp.put(timestamp4, RaoInput.build(createNetwork(networkType, networkPath), crac4).build());
        inputPerTimestamp.put(timestamp5, RaoInput.build(createNetwork(networkType, networkPath), crac5).build());
        inputPerTimestamp.put(timestamp6, RaoInput.build(createNetwork(networkType, networkPath), crac6).build());
        inputPerTimestamp.put(timestamp7, RaoInput.build(createNetwork(networkType, networkPath), crac7).build());
        inputPerTimestamp.put(timestamp8, RaoInput.build(createNetwork(networkType, networkPath), crac8).build());
        inputPerTimestamp.put(timestamp9, RaoInput.build(createNetwork(networkType, networkPath), crac9).build());
        inputPerTimestamp.put(timestamp10, RaoInput.build(createNetwork(networkType, networkPath), crac10).build());

        TimeCoupledRaoInput input = new TimeCoupledRaoInput(new TemporalDataImpl<>(inputPerTimestamp), new TimeCoupledConstraints());

        RaoResult timeCoupledRaoResult = new Marmot().run(input, raoParameters, ReportNode.NO_OP, RaoStopCondition.NO_OP).join();

        assertEquals(375030.0, timeCoupledRaoResult.getExtension(CostResult.class).getFunctionalCost(crac1.getPreventiveInstant()));

        assertFunctionalCostAndRedispatchingSetPoint(crac1, timeCoupledRaoResult, 0.0, 5000.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac2, timeCoupledRaoResult, 0.0, 5000.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac3, timeCoupledRaoResult, 0.0, 5000.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac4, timeCoupledRaoResult, 0.0, 5000.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac5, timeCoupledRaoResult, 0.0, 5000.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac6, timeCoupledRaoResult, 0.0, 5000.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac7, timeCoupledRaoResult, 0.0, 5000.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac8, timeCoupledRaoResult, 125010.0, 2500.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac9, timeCoupledRaoResult, 125010.0, 2500.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac10, timeCoupledRaoResult, 125010.0, 2500.0);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(NetworkType.class)
    void testWithTenTimestampsAndGeneratorConstraintsInjectionKeyGreaterThan1(NetworkType networkType) throws IOException {
        String networkPath = getResourcesPath().concat("/network/4Nodes_1_PST.xiidm");

        Network network = Network.read("/network/4Nodes_1_PST.xiidm", MarmotTest.class.getResourceAsStream("/network/4Nodes_1_PST.xiidm"));
        Crac crac1 = Crac.read("/crac/crac-202503251030.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251030.json"), network);
        Crac crac2 = Crac.read("/crac/crac-202503251130.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251130.json"), network);
        Crac crac3 = Crac.read("/crac/crac-202503251230.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251230.json"), network);
        Crac crac4 = Crac.read("/crac/crac-202503251330.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251330.json"), network);
        Crac crac5 = Crac.read("/crac/crac-202503251430.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251430.json"), network);
        Crac crac6 = Crac.read("/crac/crac-202503251530.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251530.json"), network);
        Crac crac7 = Crac.read("/crac/crac-202503251630.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251630.json"), network);
        Crac crac8 = Crac.read("/crac/crac-202503251730.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251730.json"), network);
        Crac crac9 = Crac.read("/crac/crac-202503251830.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251830.json"), network);
        // injection keys are doubled for last timestamp
        Crac crac10 = Crac.read("/crac/crac-202503251930-key-2.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251930-key-2.json"), network);

        RaoParameters raoParameters = JsonRaoParameters.read(MarmotTest.class.getResourceAsStream("/parameters/RaoParameters_minCost_megawatt_dc_with_offset.json"), ReportNode.NO_OP);

        OffsetDateTime timestamp1 = OffsetDateTime.of(2025, 3, 25, 10, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp2 = OffsetDateTime.of(2025, 3, 25, 11, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp3 = OffsetDateTime.of(2025, 3, 25, 12, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp4 = OffsetDateTime.of(2025, 3, 25, 13, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp5 = OffsetDateTime.of(2025, 3, 25, 14, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp6 = OffsetDateTime.of(2025, 3, 25, 15, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp7 = OffsetDateTime.of(2025, 3, 25, 16, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp8 = OffsetDateTime.of(2025, 3, 25, 17, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp9 = OffsetDateTime.of(2025, 3, 25, 18, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp10 = OffsetDateTime.of(2025, 3, 25, 19, 30, 0, 0, ZoneOffset.UTC);

        Map<OffsetDateTime, RaoInput> inputPerTimestamp = new HashMap<>();
        inputPerTimestamp.put(timestamp1, RaoInput.build(createNetwork(networkType, networkPath), crac1).build());
        inputPerTimestamp.put(timestamp2, RaoInput.build(createNetwork(networkType, networkPath), crac2).build());
        inputPerTimestamp.put(timestamp3, RaoInput.build(createNetwork(networkType, networkPath), crac3).build());
        inputPerTimestamp.put(timestamp4, RaoInput.build(createNetwork(networkType, networkPath), crac4).build());
        inputPerTimestamp.put(timestamp5, RaoInput.build(createNetwork(networkType, networkPath), crac5).build());
        inputPerTimestamp.put(timestamp6, RaoInput.build(createNetwork(networkType, networkPath), crac6).build());
        inputPerTimestamp.put(timestamp7, RaoInput.build(createNetwork(networkType, networkPath), crac7).build());
        inputPerTimestamp.put(timestamp8, RaoInput.build(createNetwork(networkType, networkPath), crac8).build());
        inputPerTimestamp.put(timestamp9, RaoInput.build(createNetwork(networkType, networkPath), crac9).build());
        inputPerTimestamp.put(timestamp10, RaoInput.build(createNetwork(networkType, networkPath), crac10).build());

        TimeCoupledConstraints timeCoupledConstraints = new TimeCoupledConstraints();
        timeCoupledConstraints.addGeneratorConstraints(GeneratorConstraints.create().withGeneratorId("FFR3AA1 _generator").withUpwardPowerGradient(500.0).withDownwardPowerGradient(-500.0).build());

        TimeCoupledRaoInput input = new TimeCoupledRaoInput(new TemporalDataImpl<>(inputPerTimestamp), timeCoupledConstraints);

        RaoResult timeCoupledRaoResult = new Marmot().run(input, raoParameters, ReportNode.NO_OP, RaoStopCondition.NO_OP).join();

        assertEquals(625070.0, timeCoupledRaoResult.getExtension(CostResult.class).getFunctionalCost(crac1.getPreventiveInstant()));

        assertFunctionalCostAndRedispatchingSetPoint(crac1, timeCoupledRaoResult, 0.0, 5000.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac2, timeCoupledRaoResult, 0.0, 5000.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac3, timeCoupledRaoResult, 0.0, 5000.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac4, timeCoupledRaoResult, 25010.0, 4500.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac5, timeCoupledRaoResult, 50010.0, 4000.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac6, timeCoupledRaoResult, 75010.0, 3500.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac7, timeCoupledRaoResult, 100010.0, 3000.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac8, timeCoupledRaoResult, 125010.0, 2500.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac9, timeCoupledRaoResult, 125010.0, 2500.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac10, timeCoupledRaoResult, 125010.0, 1250.0);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(NetworkType.class)
    void testWithTenTimestampsAndGeneratorConstraintsFromRaoResults(NetworkType networkType) throws IOException {
        String networkPath = getResourcesPath().concat("/network/4Nodes_1_PST.xiidm");

        Network network = Network.read("/network/4Nodes_1_PST.xiidm", MarmotTest.class.getResourceAsStream("/network/4Nodes_1_PST.xiidm"));
        Crac crac1 = Crac.read("/crac/crac-202503251030.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251030.json"), network);
        Crac crac2 = Crac.read("/crac/crac-202503251130.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251130.json"), network);
        Crac crac3 = Crac.read("/crac/crac-202503251230.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251230.json"), network);
        Crac crac4 = Crac.read("/crac/crac-202503251330.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251330.json"), network);
        Crac crac5 = Crac.read("/crac/crac-202503251430.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251430.json"), network);
        Crac crac6 = Crac.read("/crac/crac-202503251530.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251530.json"), network);
        Crac crac7 = Crac.read("/crac/crac-202503251630.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251630.json"), network);
        Crac crac8 = Crac.read("/crac/crac-202503251730.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251730.json"), network);
        Crac crac9 = Crac.read("/crac/crac-202503251830.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251830.json"), network);
        Crac crac10 = Crac.read("/crac/crac-202503251930.json", MarmotTest.class.getResourceAsStream("/crac/crac-202503251930.json"), network);

        RaoResult raoResult1 = RaoResult.read(MarmotTest.class.getResourceAsStream("/raoResult/rao-result-202503251030.json"), crac1);
        RaoResult raoResult2 = RaoResult.read(MarmotTest.class.getResourceAsStream("/raoResult/rao-result-202503251130.json"), crac2);
        RaoResult raoResult3 = RaoResult.read(MarmotTest.class.getResourceAsStream("/raoResult/rao-result-202503251230.json"), crac3);
        RaoResult raoResult4 = RaoResult.read(MarmotTest.class.getResourceAsStream("/raoResult/rao-result-202503251330.json"), crac4);
        RaoResult raoResult5 = RaoResult.read(MarmotTest.class.getResourceAsStream("/raoResult/rao-result-202503251430.json"), crac5);
        RaoResult raoResult6 = RaoResult.read(MarmotTest.class.getResourceAsStream("/raoResult/rao-result-202503251530.json"), crac6);
        RaoResult raoResult7 = RaoResult.read(MarmotTest.class.getResourceAsStream("/raoResult/rao-result-202503251630.json"), crac7);
        RaoResult raoResult8 = RaoResult.read(MarmotTest.class.getResourceAsStream("/raoResult/rao-result-202503251730.json"), crac8);
        RaoResult raoResult9 = RaoResult.read(MarmotTest.class.getResourceAsStream("/raoResult/rao-result-202503251830.json"), crac9);
        RaoResult raoResult10 = RaoResult.read(MarmotTest.class.getResourceAsStream("/raoResult/rao-result-202503251930.json"), crac10);

        RaoParameters raoParameters = JsonRaoParameters.read(MarmotTest.class.getResourceAsStream("/parameters/RaoParameters_minCost_megawatt_dc_with_offset.json"), ReportNode.NO_OP);

        OffsetDateTime timestamp1 = OffsetDateTime.of(2025, 3, 25, 10, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp2 = OffsetDateTime.of(2025, 3, 25, 11, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp3 = OffsetDateTime.of(2025, 3, 25, 12, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp4 = OffsetDateTime.of(2025, 3, 25, 13, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp5 = OffsetDateTime.of(2025, 3, 25, 14, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp6 = OffsetDateTime.of(2025, 3, 25, 15, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp7 = OffsetDateTime.of(2025, 3, 25, 16, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp8 = OffsetDateTime.of(2025, 3, 25, 17, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp9 = OffsetDateTime.of(2025, 3, 25, 18, 30, 0, 0, ZoneOffset.UTC);
        OffsetDateTime timestamp10 = OffsetDateTime.of(2025, 3, 25, 19, 30, 0, 0, ZoneOffset.UTC);

        Map<OffsetDateTime, RaoInput> inputPerTimestamp = new HashMap<>();
        inputPerTimestamp.put(timestamp1, RaoInput.build(createNetwork(networkType, networkPath), crac1).build());
        inputPerTimestamp.put(timestamp2, RaoInput.build(createNetwork(networkType, networkPath), crac2).build());
        inputPerTimestamp.put(timestamp3, RaoInput.build(createNetwork(networkType, networkPath), crac3).build());
        inputPerTimestamp.put(timestamp4, RaoInput.build(createNetwork(networkType, networkPath), crac4).build());
        inputPerTimestamp.put(timestamp5, RaoInput.build(createNetwork(networkType, networkPath), crac5).build());
        inputPerTimestamp.put(timestamp6, RaoInput.build(createNetwork(networkType, networkPath), crac6).build());
        inputPerTimestamp.put(timestamp7, RaoInput.build(createNetwork(networkType, networkPath), crac7).build());
        inputPerTimestamp.put(timestamp8, RaoInput.build(createNetwork(networkType, networkPath), crac8).build());
        inputPerTimestamp.put(timestamp9, RaoInput.build(createNetwork(networkType, networkPath), crac9).build());
        inputPerTimestamp.put(timestamp10, RaoInput.build(createNetwork(networkType, networkPath), crac10).build());

        TimeCoupledConstraints timeCoupledConstraints = new TimeCoupledConstraints();
        timeCoupledConstraints.addGeneratorConstraints(
            GeneratorConstraints.create()
                .withGeneratorId("FFR3AA1 _generator")
                .withLeadTime(0.0).withLagTime(0.0)
                .withUpwardPowerGradient(500.0).withDownwardPowerGradient(-500.0)
                .build()
        );

        TemporalData<RaoResult> raoResults = new TemporalDataImpl<>();
        raoResults.put(timestamp1, raoResult1);
        raoResults.put(timestamp2, raoResult2);
        raoResults.put(timestamp3, raoResult3);
        raoResults.put(timestamp4, raoResult4);
        raoResults.put(timestamp5, raoResult5);
        raoResults.put(timestamp6, raoResult6);
        raoResults.put(timestamp7, raoResult7);
        raoResults.put(timestamp8, raoResult8);
        raoResults.put(timestamp9, raoResult9);
        raoResults.put(timestamp10, raoResult10);

        TimeCoupledRaoInput input = new TimeCoupledRaoInput(new TemporalDataImpl<>(inputPerTimestamp), timeCoupledConstraints, raoResults);

        RaoResult timeCoupledRaoResult = new Marmot().run(input, raoParameters, ReportNode.NO_OP, RaoStopCondition.NO_OP).join();

        assertEquals(625070.0, timeCoupledRaoResult.getExtension(CostResult.class).getFunctionalCost(crac1.getPreventiveInstant()));

        assertFunctionalCostAndRedispatchingSetPoint(crac1, timeCoupledRaoResult, 0.0, 5000.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac2, timeCoupledRaoResult, 0.0, 5000.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac3, timeCoupledRaoResult, 0.0, 5000.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac4, timeCoupledRaoResult, 25010.0, 4500.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac5, timeCoupledRaoResult, 50010.0, 4000.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac6, timeCoupledRaoResult, 75010.0, 3500.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac7, timeCoupledRaoResult, 100010.0, 3000.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac8, timeCoupledRaoResult, 125010.0, 2500.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac9, timeCoupledRaoResult, 125010.0, 2500.0);
        assertFunctionalCostAndRedispatchingSetPoint(crac10, timeCoupledRaoResult, 125010.0, 2500.0);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(NetworkType.class)
    void testCaseWithInfeasibleLinearProblem(NetworkType networkType) throws IOException {
        // set-up log appender
        Logger logger = (Logger) LoggerFactory.getLogger(TechnicalLogs.class);
        ListAppender<ILoggingEvent> listAppender = new ListAppender<>();
        listAppender.start();
        logger.addAppender(listAppender);
        List<ILoggingEvent> logsList = listAppender.list;

        // simple 2-timestamp case with a generator power dropping by 500 MW in one hour (in the network) whereas its gradient is 250 MW/h
        // independent RAO results are ignored and the final result rolls back to the initial situation
        Network network00 = Network.read("/network/2Nodes2ParallelLinesPST_1000MW.uct", MarmotTest.class.getResourceAsStream("/network/2Nodes2ParallelLinesPST_1000MW.uct"));
        Network network01 = Network.read("/network/2Nodes2ParallelLinesPST_500MW.uct", MarmotTest.class.getResourceAsStream("/network/2Nodes2ParallelLinesPST_500MW.uct"));
        Crac crac00 = Crac.read("crac-pst-rd-0030.json", MarmotTest.class.getResourceAsStream("/crac/crac-pst-rd-0030.json"), network00);
        Crac crac01 = Crac.read("crac-pst-rd-0130.json", MarmotTest.class.getResourceAsStream("/crac/crac-pst-rd-0130.json"), network01);
        TimeCoupledConstraints timeCoupledConstraints = new TimeCoupledConstraints();
        timeCoupledConstraints.addGeneratorConstraints(GeneratorConstraints.create().withGeneratorId("BBE1AA1 _generator").withDownwardPowerGradient(-250.0).build());
        RaoParameters raoParameters = JsonRaoParameters.read(MarmotTest.class.getResourceAsStream("/parameters/RaoParameters_minCost_megawatt_dc_with_offset.json"), ReportNode.NO_OP);

        TemporalData<RaoInput> inputPerTimestamp = new TemporalDataImpl<>();
        inputPerTimestamp.put(OffsetDateTime.of(2026, 5, 11, 0, 30, 0, 0, ZoneOffset.UTC), RaoInput.build(createNetwork(networkType, network00), crac00).build());
        inputPerTimestamp.put(OffsetDateTime.of(2026, 5, 11, 1, 30, 0, 0, ZoneOffset.UTC), RaoInput.build(createNetwork(networkType, network01), crac01).build());

        TimeCoupledRaoInput timeCoupledRaoInput = new TimeCoupledRaoInput(inputPerTimestamp, timeCoupledConstraints);
        RaoResult timeCoupledRaoResult = new Marmot().run(timeCoupledRaoInput, raoParameters, ReportNode.NO_OP, RaoStopCondition.NO_OP).join();

        assertEquals(0.0, timeCoupledRaoResult.getExtension(CostResult.class).getFunctionalCost(crac00.getPreventiveInstant()));
        TimeCoupledCostResult costResult = timeCoupledRaoResult.getExtension(TimeCoupledCostResult.class);
        assertNotNull(costResult);
        assertEquals(0.0, costResult.get(crac00.getTimestamp().orElseThrow()).getFunctionalCost(crac00.getPreventiveInstant()));
        assertEquals(0.0, costResult.get(crac01.getTimestamp().orElseThrow()).getFunctionalCost(crac01.getPreventiveInstant()));

        listAppender.stop();

        // in independent RAOs, the PST is activated
        assertTrue(timeCoupledRaoResult.getActivatedRangeActionsDuringState(crac00.getPreventiveState()).isEmpty());
        assertTrue(timeCoupledRaoResult.getActivatedRangeActionsDuringState(crac01.getPreventiveState()).isEmpty());

        List<String> logMessages = logsList.stream().map(ILoggingEvent::getFormattedMessage).toList();
        assertTrue(logMessages.contains("pstBeFr2 variation of -9.00 taps at state preventive - 202605110030 (0.00 -> -9.00)"));
        assertTrue(logMessages.contains("pstBeFr2 variation of -4.00 taps at state preventive - 202605110130 (0.00 -> -4.00)"));
        assertTrue(logMessages.contains("[MARMOT] The global MIP was infeasible, " +
            "possibly due to time-coupled constraints that are incoherent/inconsistent " +
            "or that cannot be met. Rolling back to initial situation.")
        );
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(NetworkType.class)
    void mustThrowWhenLoopFlowParametersAreSet() throws IOException {
        String networkFilePath = "/network/2Nodes2ParallelLinesPST_1000MW.uct";
        Network network = Network.read(networkFilePath, MarmotTest.class.getResourceAsStream(networkFilePath));
        Crac crac = Crac.read("/crac/crac-20250213.json", MarmotTest.class.getResourceAsStream("/crac/crac-20250213.json"), network);

        TemporalData<RaoInput> raoInputs = new TemporalDataImpl<>(
            Map.of(OffsetDateTime.of(2025, 2, 13, 11, 35, 0, 0, ZoneOffset.UTC), RaoInput.build(network, crac).build()));
        TimeCoupledRaoInput input = new TimeCoupledRaoInput(raoInputs, new TimeCoupledConstraints());
        RaoParameters raoParameters = JsonRaoParameters.read(MarmotTest.class.getResourceAsStream("/parameters/RaoParameters_dc_minObjective_discretePst.json"), ReportNode.NO_OP);
        raoParameters.setLoopFlowParameters(new LoopFlowParameters());

        Marmot marmot = new Marmot();
        OpenRaoException exception = assertThrows(OpenRaoException.class, () -> marmot.run(input, raoParameters, ReportNode.NO_OP, RaoStopCondition.NO_OP));
        assertEquals("MARMOT does not support loop-flow constraints, which rely on commercial flows and PTDF zonal sums. Use CASTOR or FastRAO instead.", exception.getMessage());
    }

    private static void assertFunctionalCostAndRedispatchingSetPoint(Crac crac, RaoResult timeCoupledRaoResult, double expectedFunctionalCost, double expectedRdSetPoint) {
        OffsetDateTime timestamp = crac.getTimestamp().orElseThrow();
        TimeCoupledCostResult costResult = timeCoupledRaoResult.getExtension(TimeCoupledCostResult.class);
        assertNotNull(costResult);
        assertEquals(expectedFunctionalCost, costResult.get(timestamp).getFunctionalCost(crac.getPreventiveInstant()));
        assertEquals(expectedRdSetPoint, timeCoupledRaoResult.getOptimizedSetPointOnState(crac.getPreventiveState(), crac.getRangeAction("redispatchingAction")));
    }

    private void cleanExistingNetwork(String path) {
        File file = new File(Path.of(path).toUri());
        assertTrue(file.exists());
        file.delete();
    }

    private Network createNetwork(NetworkType networkType, String networkPath) throws IOException {
        if (networkType == NetworkType.NORMAL) {
            return trackNormalNetwork(Network.read(networkPath));
        }
        return LazyNetwork.of(networkPath);
    }

    private Network createNetwork(NetworkType networkType, Network network) throws IOException {
        if (networkType == NetworkType.NORMAL) {
            return trackNormalNetwork(network);
        }
        return new LazyNetwork(network);
    }

    private Network trackNormalNetwork(Network network) throws IOException {
        String workingVariantId = network.getVariantManager().getWorkingVariantId();
        Set<String> variantIds = new HashSet<>(network.getVariantManager().getVariantIds());
        Path snapshotPath = tempDir.resolve("network-" + normalNetworkSnapshots.size() + ".jiidm");
        network.write("JIIDM", new Properties(), snapshotPath);
        normalNetworkSnapshots.put(network, new NetworkSnapshot(variantIds, workingVariantId, Files.readAllBytes(snapshotPath)));
        return network;
    }

    @AfterEach
    void assertNormalNetworksUnchanged() throws IOException {
        for (Map.Entry<Network, NetworkSnapshot> entry : normalNetworkSnapshots.entrySet()) {
            Network network = entry.getKey();
            NetworkSnapshot snapshot = entry.getValue();
            String currentWorkingVariantId = network.getVariantManager().getWorkingVariantId();
            Set<String> currentVariantIds = new HashSet<>(network.getVariantManager().getVariantIds());
            byte[] currentContents = null;
            if (currentVariantIds.contains(snapshot.workingVariantId())) {
                Path currentPath = tempDir.resolve("network-current-" + normalNetworkSnapshots.size() + ".jiidm");
                try {
                    network.getVariantManager().setWorkingVariant(snapshot.workingVariantId());
                    network.write("JIIDM", new Properties(), currentPath);
                    currentContents = Files.readAllBytes(currentPath);
                } finally {
                    network.getVariantManager().setWorkingVariant(currentWorkingVariantId);
                }
            }
            byte[] finalCurrentContents = currentContents;
            assertAll(
                () -> assertEquals(snapshot.variantIds(), currentVariantIds, "Marmot must not add or remove network variants"),
                () -> assertEquals(snapshot.workingVariantId(), currentWorkingVariantId, "Marmot must not change the working variant"),
                () -> assertNotNull(finalCurrentContents, "Marmot must not remove the initial variant"),
                () -> assertArrayEquals(snapshot.contents(), finalCurrentContents, "Marmot must not modify the initial variant")
            );
        }
    }

    private record NetworkSnapshot(Set<String> variantIds, String workingVariantId, byte[] contents) {
    }

    private enum NetworkType {
        NORMAL,
        LAZY
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(NetworkType.class)
    void testWithCurativePst(NetworkType networkType) throws IOException {
        Network network00 = Network.read("/network/3Nodes6Lines.uct", MarmotTest.class.getResourceAsStream("/network/3Nodes6Lines.uct"));
        Network network01 = Network.read("/network/3Nodes6Lines.uct", MarmotTest.class.getResourceAsStream("/network/3Nodes6Lines.uct"));
        Crac crac00 = Crac.read("crac-2-psts-0030.json", MarmotTest.class.getResourceAsStream("/crac/crac-2-psts-0030.json"), network00);
        Crac crac01 = Crac.read("crac-2-psts-0130.json", MarmotTest.class.getResourceAsStream("/crac/crac-2-psts-0130.json"), network01);
        TimeCoupledConstraints timeCoupledConstraints = new TimeCoupledConstraints();
        RaoParameters raoParameters = JsonRaoParameters.read(MarmotTest.class.getResourceAsStream("/parameters/RaoParameters_minCost_megawatt_dc_with_offset.json"), ReportNode.NO_OP);

        TemporalData<RaoInput> inputPerTimestamp = new TemporalDataImpl<>();
        inputPerTimestamp.put(OffsetDateTime.of(2026, 5, 28, 0, 30, 0, 0, ZoneOffset.UTC), RaoInput.build(createNetwork(networkType, network00), crac00).build());
        inputPerTimestamp.put(OffsetDateTime.of(2026, 5, 28, 1, 30, 0, 0, ZoneOffset.UTC), RaoInput.build(createNetwork(networkType, network01), crac01).build());

        TimeCoupledRaoInput input = new TimeCoupledRaoInput(inputPerTimestamp, timeCoupledConstraints);

        RaoResult timeCoupledRaoResult = new Marmot().run(input, raoParameters, ReportNode.NO_OP, RaoStopCondition.NO_OP).join();
        assertEquals(80.0, timeCoupledRaoResult.getExtension(CostResult.class).getFunctionalCost(crac00.getPreventiveInstant()));
        TimeCoupledCostResult costResult = timeCoupledRaoResult.getExtension(TimeCoupledCostResult.class);
        assertNotNull(costResult);

        assertEquals(41.0, costResult.get(OffsetDateTime.of(2026, 5, 28, 0, 30, 0, 0, ZoneOffset.UTC)).getFunctionalCost(crac00.getPreventiveInstant()));
        assertEquals(41.0, costResult.get(OffsetDateTime.of(2026, 5, 28, 1, 30, 0, 0, ZoneOffset.UTC)).getFunctionalCost(crac01.getPreventiveInstant()));

        assertEquals(-3, timeCoupledRaoResult.getOptimizedTapOnState(crac00.getPreventiveState(), crac00.getPstRangeAction("pstFr1Fr2")));
        assertEquals(-3, timeCoupledRaoResult.getOptimizedTapOnState(crac01.getPreventiveState(), crac01.getPstRangeAction("pstFr1Fr2")));

        assertTrue(timeCoupledRaoResult.isActivatedDuringState(crac00.getPreventiveState(), crac00.getPstRangeAction("pstFr1Fr2")));
        assertTrue(timeCoupledRaoResult.isActivatedDuringState(crac01.getPreventiveState(), crac01.getPstRangeAction("pstFr1Fr2")));

        assertEquals(-5, timeCoupledRaoResult.getOptimizedTapOnState(crac00.getState("Contingency FR2 FR3 2", crac00.getLastInstant()), crac00.getPstRangeAction("pstFr2Fr3")));
        assertEquals(-5, timeCoupledRaoResult.getOptimizedTapOnState(crac01.getState("Contingency FR2 FR3 2", crac01.getLastInstant()), crac01.getPstRangeAction("pstFr2Fr3")));

        assertTrue(timeCoupledRaoResult.isActivatedDuringState(crac00.getState("Contingency FR2 FR3 2", crac00.getLastInstant()), crac00.getPstRangeAction("pstFr2Fr3")));
        assertTrue(timeCoupledRaoResult.isActivatedDuringState(crac01.getState("Contingency FR2 FR3 2", crac01.getLastInstant()), crac01.getPstRangeAction("pstFr2Fr3")));
        assertTrue(timeCoupledRaoResult.isActivated(crac00.getState("Contingency FR2 FR3 2", crac00.getLastInstant()), crac00.getNetworkAction("closeFr2Fr3")));
        assertTrue(timeCoupledRaoResult.isActivated(crac01.getState("Contingency FR2 FR3 2", crac01.getLastInstant()), crac01.getNetworkAction("closeFr2Fr3")));

        assertEquals(Set.of(crac00.getPstRangeAction("pstFr2Fr3")), timeCoupledRaoResult.getActivatedRangeActionsDuringState(crac00.getState("Contingency FR2 FR3 2", crac00.getLastInstant())));
        assertEquals(Set.of(crac01.getPstRangeAction("pstFr2Fr3")), timeCoupledRaoResult.getActivatedRangeActionsDuringState(crac01.getState("Contingency FR2 FR3 2", crac01.getLastInstant())));
        assertEquals(Set.of(crac00.getNetworkAction("closeFr2Fr3")), timeCoupledRaoResult.getActivatedNetworkActionsDuringState(crac00.getState("Contingency FR2 FR3 2", crac00.getLastInstant())));
        assertEquals(Set.of(crac01.getNetworkAction("closeFr2Fr3")), timeCoupledRaoResult.getActivatedNetworkActionsDuringState(crac01.getState("Contingency FR2 FR3 2", crac01.getLastInstant())));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(NetworkType.class)
    void testComputeOptimizationPerimetersPerTimestamp() throws Exception {
        OffsetDateTime timestamp = OffsetDateTime.parse("2025-02-13T00:30Z");
        Network network = Network.read("/network/3Nodes6Lines.uct", MarmotTest.class.getResourceAsStream("/network/3Nodes6Lines.uct"));
        Crac crac = Crac.read("crac-2-contingency.json", MarmotTest.class.getResourceAsStream("/crac/crac-2-contingency.json"), network);

        TemporalData<Crac> cracs = new TemporalDataImpl<>(Map.of(timestamp, crac));
        TemporalData<Set<FlowCnec>> consideredCnecs = new TemporalDataImpl<>(Map.of(timestamp, Set.of(crac.getFlowCnec("preventive-cnec"), crac.getFlowCnec("curative-cnec-1"))));

        Method method = Marmot.class.getDeclaredMethod("computeOptimizationPerimetersPerTimestamp", TemporalData.class, TemporalData.class, int.class);
        method.setAccessible(true);
        TemporalData<?> perimeters = (TemporalData<?>) method.invoke(null, cracs, consideredCnecs, 1);
        OptimizationPerimeter perimeter = (OptimizationPerimeter) perimeters.getData(timestamp).orElseThrow();

        // Curative-2 state and its related range action "PST - curative-2" is ignored because the state has no considered CNEC.
        State preventive1 = crac.getPreventiveState();
        State curative1 = crac.getState("contingency-1", crac.getInstant("curative"));
        assertEquals(preventive1, perimeter.getMainOptimizationState());
        assertEquals(consideredCnecs.getData(timestamp).orElseThrow(), perimeter.getFlowCnecs());
        assertEquals(Map.of(preventive1, Set.of(crac.getRangeAction("PST - preventive")),
            curative1, Set.of(crac.getRangeAction("PST - curative-1"))), perimeter.getRangeActionsPerState());
        assertEquals(Set.of(preventive1, curative1), perimeter.getRangeActionOptimizationStates());
    }
}
