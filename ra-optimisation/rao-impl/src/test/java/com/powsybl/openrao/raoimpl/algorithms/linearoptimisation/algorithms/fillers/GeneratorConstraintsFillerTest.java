/*
 * Copyright (c) 2025, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.fillers;

import com.powsybl.commons.report.ReportNode;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.TwoSides;
import com.powsybl.openrao.commons.TemporalData;
import com.powsybl.openrao.commons.TemporalDataImpl;
import com.powsybl.openrao.commons.Unit;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.CracFactory;
import com.powsybl.openrao.data.crac.api.InstantKind;
import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.rangeaction.InjectionRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.openrao.data.raoresult.api.ComputationStatus;
import com.powsybl.openrao.data.timecoupledconstraints.GeneratorConstraints;
import com.powsybl.openrao.data.timecoupledconstraints.TimeCoupledConstraints;
import com.powsybl.openrao.raoapi.RaoInput;
import com.powsybl.openrao.raoapi.TimeCoupledRaoInput;
import com.powsybl.openrao.raoapi.json.JsonRaoParameters;
import com.powsybl.openrao.raoapi.parameters.RangeActionsOptimizationParameters;
import com.powsybl.openrao.raoapi.parameters.RaoParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoRangeActionsOptimizationParameters;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.linearproblem.LinearProblem;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.linearproblem.LinearProblemBuilder;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.linearproblem.OpenRaoMPConstraint;
import com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.linearproblem.OpenRaoMPVariable;
import com.powsybl.openrao.raoimpl.commons.optimizationperimeters.OptimizationPerimeter;
import com.powsybl.openrao.raoimpl.commons.optimizationperimeters.PreventiveOptimizationPerimeter;
import com.powsybl.openrao.raoimpl.result.api.FlowResult;
import com.powsybl.openrao.raoimpl.result.api.RangeActionSetpointResult;
import com.powsybl.openrao.raoimpl.result.api.SensitivityResult;
import com.powsybl.openrao.raoimpl.result.impl.RangeActionSetpointResultImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * @author Roxane Chen {@literal <roxane.chen at rte-france.com>}
 * @author Godelaine de Montmorillon {@literal <godelaine.demontmorillon at rte-france.com>}
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
class GeneratorConstraintsFillerTest {
    private static final double DEFAULT_POWER_GRADIENT = 100000.0;
    private static final double OFF_POWER_THRESHOLD = 0.499;

    private final LinearProblemBuilder linearProblemBuilder = new LinearProblemBuilder().withSolver(SearchTreeRaoRangeActionsOptimizationParameters.Solver.SCIP);
    private LinearProblem linearProblem;
    private static final double DOUBLE_EPSILON = 1e-3;
    TimeCoupledRaoInput input;
    RaoParameters parameters;
    List<OffsetDateTime> hourlyTimestamps;

    @BeforeEach
    void setUp() {
        createTimestamps();
    }

    private void createTimestamps() {
        hourlyTimestamps = new ArrayList<>();
        hourlyTimestamps.add(OffsetDateTime.of(2026, 1, 9, 0, 0, 0, 0, ZoneOffset.UTC));
        hourlyTimestamps.add(OffsetDateTime.of(2026, 1, 9, 1, 0, 0, 0, ZoneOffset.UTC));
        hourlyTimestamps.add(OffsetDateTime.of(2026, 1, 9, 2, 0, 0, 0, ZoneOffset.UTC));
        hourlyTimestamps.add(OffsetDateTime.of(2026, 1, 9, 3, 0, 0, 0, ZoneOffset.UTC));
        hourlyTimestamps.add(OffsetDateTime.of(2026, 1, 9, 4, 0, 0, 0, ZoneOffset.UTC));
    }

    private void createCoreProblemFillers() {
        for (OffsetDateTime timestamp : input.getTimestampsToRun()) {
            RaoInput raoInput = input.getRaoInputs().getData(timestamp).orElseThrow();
            Crac crac = raoInput.getCrac();
            OptimizationPerimeter optimizationPerimeter = new PreventiveOptimizationPerimeter(
                crac.getPreventiveState(),
                crac.getFlowCnecs(),
                Set.of(),
                crac.getNetworkActions(crac.getPreventiveState()),
                crac.getRangeActions(crac.getPreventiveState())
            );

            RangeActionsOptimizationParameters rangeActionParameters = parameters.getRangeActionsOptimizationParameters();
            Map<RangeAction<?>, Double> map = new HashMap<>();
            crac.getRangeActions(crac.getPreventiveState()).forEach(action -> map.put(action, 5000.0));
            RangeActionSetpointResult rangeActionSetpointResult = new RangeActionSetpointResultImpl(map);
            CostCoreProblemFiller coreProblemFiller = new CostCoreProblemFiller(
                optimizationPerimeter,
                rangeActionSetpointResult,
                rangeActionParameters,
                null,
                Unit.MEGAWATT,
                false,
                SearchTreeRaoRangeActionsOptimizationParameters.PstModel.APPROXIMATED_INTEGERS,
                timestamp
            );
            linearProblemBuilder.withProblemFiller(coreProblemFiller);
        }
    }

    private void createGeneratorConstraintFiller() {
        TemporalData<Network> networks = input.getRaoInputs().map(RaoInput::getNetwork);
        TemporalData<State> preventiveStates = input.getRaoInputs().map(RaoInput::getCrac).map(Crac::getPreventiveState);
        TemporalData<Set<InjectionRangeAction>> injectionRangeActions = input.getRaoInputs()
            .map(RaoInput::getCrac)
            .map(crac -> crac.getRangeActions(crac.getPreventiveState()).stream()
                .filter(InjectionRangeAction.class::isInstance)
                .map(InjectionRangeAction.class::cast)
                .collect(Collectors.toSet())
            );
        Set<GeneratorConstraints> generatorConstraints = input.getTimeCoupledConstraints().getGeneratorConstraints();
        GeneratorConstraintsFiller generatorConstraintsFiller = new GeneratorConstraintsFiller(
            networks,
            preventiveStates,
            injectionRangeActions,
            generatorConstraints);
        linearProblemBuilder.withProblemFiller(generatorConstraintsFiller);
    }

    private void buildAndFillLinearProblem() {
        FlowResult flowResult = Mockito.mock(FlowResult.class);
        when(flowResult.getFlow(any(), any(), any())).thenReturn(5000.0);
        SensitivityResult sensitivityResult = Mockito.mock(SensitivityResult.class);
        when(sensitivityResult.getSensitivityStatus(any())).thenReturn(ComputationStatus.DEFAULT);
        linearProblem = linearProblemBuilder.build();
        linearProblem.fill(flowResult, sensitivityResult);
    }

    private void setUpLinearProblem() {
        createCoreProblemFillers();
        createGeneratorConstraintFiller();
        buildAndFillLinearProblem();
    }

    private static Crac createSimpleRedispatchingCrac(OffsetDateTime timestamp, double cnecThreshold) {
        String cracId = "crac-" + timestamp.format(DateTimeFormatter.ISO_DATE_TIME);
        Crac crac = CracFactory.findDefault().create(cracId, cracId, timestamp);
        crac.newInstant("preventive", InstantKind.PREVENTIVE);
        crac.newFlowCnec()
            .withId("BE2 FR2 - preventive")
            .withNetworkElement("BBE2AA1  FFR2AA1  1")
            .withInstant("preventive")
            .withOptimized()
            .withNominalVoltage(380.0)
            .newThreshold()
            .withSide(TwoSides.ONE)
            .withMax(cnecThreshold)
            .withMin(-cnecThreshold)
            .withUnit(Unit.MEGAWATT)
            .add()
            .add();
        crac.newInjectionRangeAction()
            .withId("Redispatching BE-FR")
            .withName("Redispatching BE-FR")
            .withNetworkElementAndKey(-1.0, "FFR1AA1 _load")
            .withNetworkElementAndKey(1.0, "BBE1AA1 _generator")
            .newRange()
            .withMin(-3000.0)
            .withMax(3000.0)
            .add()
            .newOnInstantUsageRule()
            .withInstant("preventive")
            .add()
            .add();
        return crac;
    }

    private void setUpLinearProblemWithTimeCoupledConstraints(TimeCoupledConstraints timeCoupledConstraints, List<OffsetDateTime> timestamps) {
        if (timestamps.size() != 5) {
            throw new IllegalArgumentException("Timestamps size should be 5");
        }

        Network network = Network.read("6Nodes.xiidm", getClass().getResourceAsStream("/network/6Nodes.xiidm"));
        Map<OffsetDateTime, RaoInput> raoInputPerTimestamp = new HashMap<>();
        raoInputPerTimestamp.put(
            timestamps.get(0),
            RaoInput.build(network, createSimpleRedispatchingCrac(OffsetDateTime.of(2026, 1, 9, 0, 0, 0, 0, ZoneOffset.UTC), 5000.0)).build()
        );
        raoInputPerTimestamp.put(
            timestamps.get(1),
            RaoInput.build(network, createSimpleRedispatchingCrac(OffsetDateTime.of(2026, 1, 9, 1, 0, 0, 0, ZoneOffset.UTC), 5000.0)).build()
        );
        raoInputPerTimestamp.put(
            timestamps.get(2),
            RaoInput.build(network, createSimpleRedispatchingCrac(OffsetDateTime.of(2026, 1, 9, 2, 0, 0, 0, ZoneOffset.UTC), 0.0)).build()
        );
        raoInputPerTimestamp.put(
            timestamps.get(3),
            RaoInput.build(network, createSimpleRedispatchingCrac(OffsetDateTime.of(2026, 1, 9, 3, 0, 0, 0, ZoneOffset.UTC), 0.0)).build()
        );
        raoInputPerTimestamp.put(
            timestamps.get(4),
            RaoInput.build(network, createSimpleRedispatchingCrac(OffsetDateTime.of(2026, 1, 9, 4, 0, 0, 0, ZoneOffset.UTC), 0.0)).build()
        );

        input = new TimeCoupledRaoInput(new TemporalDataImpl<>(raoInputPerTimestamp), timeCoupledConstraints);
        parameters = JsonRaoParameters.read(getClass().getResourceAsStream("/parameters/RaoParameters_minCost_megawatt_dc.json"), ReportNode.NO_OP);
        setUpLinearProblem();
    }

    @Test
    void testNoTimeCoupledConstraints() {
        setUpLinearProblemWithTimeCoupledConstraints(new TimeCoupledConstraints(), hourlyTimestamps);

        // For each timestamp:
        // -> no power variables created because no time-coupled constraints

        // - VARIABLES (20):
        //   - flow
        //   - redispatching set-point
        //   - upward set-point variation
        //   - downward set-point variation

        // - CONSTRAINTS (15):
        //   - flow
        //   - set-point variation
        //   - network balancing

        assertEquals(20, linearProblem.numVariables());
        assertEquals(15, linearProblem.numConstraints());
    }

    @Test
    void testNoLeadNoLag() {
        TimeCoupledConstraints timeCoupledConstraints = new TimeCoupledConstraints();
        GeneratorConstraints generatorConstraints = GeneratorConstraints.create().withGeneratorId("BBE1AA1 _generator").build();
        timeCoupledConstraints.addGeneratorConstraints(generatorConstraints);
        setUpLinearProblemWithTimeCoupledConstraints(timeCoupledConstraints, hourlyTimestamps);

        // For each timestamp:

        // - VARIABLES (51):
        //   - flow
        //   - redispatching set-point
        //   - upward set-point variation
        //   - downward set-point variation
        //   - generator power
        //   - ON state
        //   - OFF state
        //   - ON -> ON transition (except for last timestamp)
        //   - ON -> OFF transition (except for last timestamp)
        //   - OFF -> OFF transition (except for last timestamp)
        //   - OFF -> ON transition (except for last timestamp)

        // - CONSTRAINTS (59):
        //   - flow
        //   - set-point variation
        //   - network balancing
        //   - generator power to redispatching
        //   - ON / OFF power (lower bound)
        //   - ON / OFF power (upper bound)
        //   - only one state
        //   - state from ON (except for last timestamp)
        //   - state from OFF (except for last timestamp)
        //   - state to ON (except for last timestamp)
        //   - state to OFF (except for last timestamp)
        //   - power transition (lower bound; except for last timestamp)
        //   - power transition (upper bound; except for last timestamp)

        assertEquals(51, linearProblem.numVariables());
        assertEquals(59, linearProblem.numConstraints());

        checkInjectionKey();
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.ON);
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.OFF);
        checkOnOffAndOffOnTransitionPowerVariation(generatorConstraints);
    }

    @Test
    void testPowerGradients() {
        TimeCoupledConstraints timeCoupledConstraints = new TimeCoupledConstraints();
        GeneratorConstraints generatorConstraints = GeneratorConstraints.create().withGeneratorId("BBE1AA1 _generator").withUpwardPowerGradient(1500.0).withDownwardPowerGradient(-1000.0).build();
        timeCoupledConstraints.addGeneratorConstraints(generatorConstraints);
        setUpLinearProblemWithTimeCoupledConstraints(timeCoupledConstraints, hourlyTimestamps);

        // For each timestamp:

        // - VARIABLES (51):
        //   - flow
        //   - redispatching set-point
        //   - upward set-point variation
        //   - downward set-point variation
        //   - generator power
        //   - ON state
        //   - OFF state
        //   - ON -> ON transition (except for last timestamp)
        //   - ON -> OFF transition (except for last timestamp)
        //   - OFF -> OFF transition (except for last timestamp)
        //   - OFF -> ON transition (except for last timestamp)

        // - CONSTRAINTS (59):
        //   - flow
        //   - set-point variation
        //   - network balancing
        //   - generator power to redispatching
        //   - ON / OFF power (lower bound)
        //   - ON / OFF power (upper bound)
        //   - only one state
        //   - state from ON (except for last timestamp)
        //   - state from OFF (except for last timestamp)
        //   - state to ON (except for last timestamp)
        //   - state to OFF (except for last timestamp)
        //   - power transition (lower bound; except for last timestamp)
        //   - power transition (upper bound; except for last timestamp)

        assertEquals(51, linearProblem.numVariables());
        assertEquals(59, linearProblem.numConstraints());

        checkInjectionKey();
        checkUpwardGradient();
        checkDownwardGradient();
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.ON);
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.OFF);
        checkOnOffAndOffOnTransitionPowerVariation(generatorConstraints);
    }

    @Test
    void testShorterTimeGaps() {
        TimeCoupledConstraints timeCoupledConstraints = new TimeCoupledConstraints();
        timeCoupledConstraints.addGeneratorConstraints(GeneratorConstraints.create().withGeneratorId("BBE1AA1 _generator").withUpwardPowerGradient(1500.0).withDownwardPowerGradient(-1000.0).build());
        List<OffsetDateTime> minuteTimestamps = new ArrayList<>();
        minuteTimestamps.add(OffsetDateTime.of(2026, 1, 9, 1, 0, 0, 0, ZoneOffset.UTC));
        minuteTimestamps.add(OffsetDateTime.of(2026, 1, 9, 1, 10, 0, 0, ZoneOffset.UTC));
        minuteTimestamps.add(OffsetDateTime.of(2026, 1, 9, 1, 20, 0, 0, ZoneOffset.UTC));
        minuteTimestamps.add(OffsetDateTime.of(2026, 1, 9, 1, 30, 0, 0, ZoneOffset.UTC));
        minuteTimestamps.add(OffsetDateTime.of(2026, 1, 9, 1, 40, 0, 0, ZoneOffset.UTC));
        setUpLinearProblemWithTimeCoupledConstraints(timeCoupledConstraints, minuteTimestamps);

        assertEquals(51, linearProblem.numVariables());
        assertEquals(59, linearProblem.numConstraints());

        double timeGap = 10. / 60.; // 10 minutes

        for (OffsetDateTime timestamp : minuteTimestamps) {
            if (timestamp.isBefore(minuteTimestamps.getLast())) {
                // checkUpwardGradient
                assertEquals(
                    1500.0 * timeGap,
                    -linearProblem
                        .getGeneratorPowerTransitionConstraint("BBE1AA1 _generator", timestamp, LinearProblem.AbsExtension.NEGATIVE)
                        .getCoefficient(linearProblem.getGeneratorStateTransitionVariable("BBE1AA1 _generator", timestamp, LinearProblem.GeneratorState.ON, LinearProblem.GeneratorState.ON)),
                    DOUBLE_EPSILON
                );
                // checkDownwardGradient
                assertEquals(
                    -1000.0 * timeGap,
                    -linearProblem
                        .getGeneratorPowerTransitionConstraint("BBE1AA1 _generator", timestamp, LinearProblem.AbsExtension.POSITIVE)
                        .getCoefficient(linearProblem.getGeneratorStateTransitionVariable("BBE1AA1 _generator", timestamp, LinearProblem.GeneratorState.ON, LinearProblem.GeneratorState.ON)),
                    DOUBLE_EPSILON
                );
                InjectionRangeAction injectionRangeAction = input.getRaoInputs().getData(timestamp).orElseThrow().getCrac().getInjectionRangeAction("Redispatching BE-FR");
                // checkInjectionKey
                assertEquals(
                    1.0,
                    linearProblem
                        .getGeneratorToInjectionConstraint("BBE1AA1 _generator", injectionRangeAction, timestamp)
                        .getCoefficient(linearProblem.getGeneratorPowerVariable("BBE1AA1 _generator", timestamp)),
                    DOUBLE_EPSILON
                );
            }
            // checkGeneratorStateVariableExists
            assertNotNull(linearProblem.getGeneratorStateVariable("BBE1AA1 _generator", timestamp, LinearProblem.GeneratorState.OFF));
            assertNotNull(linearProblem.getGeneratorStateVariable("BBE1AA1 _generator", timestamp, LinearProblem.GeneratorState.ON));
        }
    }

    @Test
    void testShortLeadTime() {
        TimeCoupledConstraints timeCoupledConstraints = new TimeCoupledConstraints();
        GeneratorConstraints generatorConstraints = GeneratorConstraints.create().withGeneratorId("BBE1AA1 _generator").withLeadTime(0.2).build();
        timeCoupledConstraints.addGeneratorConstraints(generatorConstraints);
        setUpLinearProblemWithTimeCoupledConstraints(timeCoupledConstraints, hourlyTimestamps);

        // For each timestamp:

        // - VARIABLES (51):
        //   - flow
        //   - redispatching set-point
        //   - upward set-point variation
        //   - downward set-point variation
        //   - generator power
        //   - ON state
        //   - OFF state
        //   - ON -> ON transition (except for last timestamp)
        //   - ON -> OFF transition (except for last timestamp)
        //   - OFF -> OFF transition (except for last timestamp)
        //   - OFF -> ON transition (except for last timestamp)

        // - CONSTRAINTS (59):
        //   - flow
        //   - set-point variation
        //   - network balancing
        //   - generator power to redispatching
        //   - ON / OFF power (lower bound)
        //   - ON / OFF power (upper bound)
        //   - only one state
        //   - state from ON (except for last timestamp)
        //   - state from OFF (except for last timestamp)
        //   - state to ON (except for last timestamp)
        //   - state to OFF (except for last timestamp)
        //   - power transition (lower bound; except for last timestamp)
        //   - power transition (upper bound; except for last timestamp)

        assertEquals(51, linearProblem.numVariables());
        assertEquals(59, linearProblem.numConstraints());

        checkInjectionKey();
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.ON);
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.OFF);
        checkOnOffAndOffOnTransitionPowerVariation(generatorConstraints);
        checkStartingUpConstraint(0.2);
    }

    @Test
    void testShortLagTime() {
        TimeCoupledConstraints timeCoupledConstraints = new TimeCoupledConstraints();
        GeneratorConstraints generatorConstraints = GeneratorConstraints.create().withGeneratorId("BBE1AA1 _generator").withLagTime(0.2).build();
        timeCoupledConstraints.addGeneratorConstraints(generatorConstraints);
        setUpLinearProblemWithTimeCoupledConstraints(timeCoupledConstraints, hourlyTimestamps);

        // For each timestamp:

        // - VARIABLES (51):
        //   - flow
        //   - redispatching set-point
        //   - upward set-point variation
        //   - downward set-point variation
        //   - generator power
        //   - ON state
        //   - OFF state
        //   - ON -> ON transition (except for last timestamp)
        //   - ON -> OFF transition (except for last timestamp)
        //   - OFF -> OFF transition (except for last timestamp)
        //   - OFF -> ON transition (except for last timestamp)

        // - CONSTRAINTS (59):
        //   - flow
        //   - set-point variation
        //   - network balancing
        //   - generator power to redispatching
        //   - ON / OFF power (lower bound)
        //   - ON / OFF power (upper bound)
        //   - only one state
        //   - state from ON (except for last timestamp)
        //   - state from OFF (except for last timestamp)
        //   - state to ON (except for last timestamp)
        //   - state to OFF (except for last timestamp)
        //   - power transition (lower bound; except for last timestamp)
        //   - power transition (upper bound; except for last timestamp)

        assertEquals(51, linearProblem.numVariables());
        assertEquals(59, linearProblem.numConstraints());

        checkInjectionKey();
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.ON);
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.OFF);
        checkOnOffAndOffOnTransitionPowerVariation(generatorConstraints);
        checkShutingDownConstraint(0.2);
    }

    @Test
    void testShortLeadAndShortLagTimes() {
        TimeCoupledConstraints timeCoupledConstraints = new TimeCoupledConstraints();
        GeneratorConstraints generatorConstraints = GeneratorConstraints.create().withGeneratorId("BBE1AA1 _generator").withLeadTime(0.2).withLagTime(0.2).build();
        timeCoupledConstraints.addGeneratorConstraints(generatorConstraints);
        setUpLinearProblemWithTimeCoupledConstraints(timeCoupledConstraints, hourlyTimestamps);

        // For each timestamp:

        // - VARIABLES (51):
        //   - flow
        //   - redispatching set-point
        //   - upward set-point variation
        //   - downward set-point variation
        //   - generator power
        //   - ON state
        //   - OFF state
        //   - ON -> ON transition (except for last timestamp)
        //   - ON -> OFF transition (except for last timestamp)
        //   - OFF -> OFF transition (except for last timestamp)
        //   - OFF -> ON transition (except for last timestamp)

        // - CONSTRAINTS (59):
        //   - flow
        //   - set-point variation
        //   - network balancing
        //   - generator power to redispatching
        //   - ON / OFF power (lower bound)
        //   - ON / OFF power (upper bound)
        //   - only one state
        //   - state from ON (except for last timestamp)
        //   - state from OFF (except for last timestamp)
        //   - state to ON (except for last timestamp)
        //   - state to OFF (except for last timestamp)
        //   - power transition (lower bound; except for last timestamp)
        //   - power transition (upper bound; except for last timestamp)

        assertEquals(51, linearProblem.numVariables());
        assertEquals(59, linearProblem.numConstraints());

        checkInjectionKey();
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.ON);
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.OFF);
        checkOnOffAndOffOnTransitionPowerVariation(generatorConstraints);
        checkShutingDownConstraint(0.4);
        checkStartingUpConstraint(0.2);
    }

    @Test
    void testShortLeadAndShortLagTimesAndPowerGradients() {
        TimeCoupledConstraints timeCoupledConstraints = new TimeCoupledConstraints();
        GeneratorConstraints generatorConstraints = GeneratorConstraints.create()
            .withGeneratorId("BBE1AA1 _generator")
            .withUpwardPowerGradient(1500.0).withDownwardPowerGradient(-1000.0)
            .withLeadTime(0.2).withLagTime(0.2).build();
        timeCoupledConstraints.addGeneratorConstraints(generatorConstraints);
        setUpLinearProblemWithTimeCoupledConstraints(timeCoupledConstraints, hourlyTimestamps);

        // For each timestamp:

        // - VARIABLES (51):
        //   - flow
        //   - redispatching set-point
        //   - upward set-point variation
        //   - downward set-point variation
        //   - generator power
        //   - ON state
        //   - OFF state
        //   - ON -> ON transition (except for last timestamp)
        //   - ON -> OFF transition (except for last timestamp)
        //   - OFF -> OFF transition (except for last timestamp)
        //   - OFF -> ON transition (except for last timestamp)

        // - CONSTRAINTS (59):
        //   - flow
        //   - set-point variation
        //   - network balancing
        //   - generator power to redispatching
        //   - ON / OFF power (lower bound)
        //   - ON / OFF power (upper bound)
        //   - only one state
        //   - state from ON (except for last timestamp)
        //   - state from OFF (except for last timestamp)
        //   - state to ON (except for last timestamp)
        //   - state to OFF (except for last timestamp)
        //   - power transition (lower bound; except for last timestamp)
        //   - power transition (upper bound; except for last timestamp)

        assertEquals(51, linearProblem.numVariables());
        assertEquals(59, linearProblem.numConstraints());

        checkInjectionKey();
        checkUpwardGradient();
        checkDownwardGradient();
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.ON);
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.OFF);
        checkOnOffAndOffOnTransitionPowerVariation(generatorConstraints);
        checkShutingDownConstraint(0.4);
        checkStartingUpConstraint(0.2);
    }

    @Test
    void testLongLeadTime() {
        TimeCoupledConstraints timeCoupledConstraints = new TimeCoupledConstraints();
        GeneratorConstraints generatorConstraints = GeneratorConstraints.create().withGeneratorId("BBE1AA1 _generator").withLeadTime(1.2).build();
        timeCoupledConstraints.addGeneratorConstraints(generatorConstraints);
        setUpLinearProblemWithTimeCoupledConstraints(timeCoupledConstraints, hourlyTimestamps);

        // For each timestamp:

        // - VARIABLES (51):
        //   - flow
        //   - redispatching set-point
        //   - upward set-point variation
        //   - downward set-point variation
        //   - generator power
        //   - ON state
        //   - OFF state
        //   - ON -> ON transition (except for last timestamp)
        //   - ON -> OFF transition (except for last timestamp)
        //   - OFF -> OFF transition (except for last timestamp)
        //   - OFF -> ON transition (except for last timestamp)

        // - CONSTRAINTS (6):
        //   - flow
        //   - set-point variation
        //   - network balancing
        //   - generator power to redispatching
        //   - ON / OFF power (lower bound)
        //   - ON / OFF power (upper bound)
        //   - only one state
        //   - state from ON (except for last timestamp)
        //   - state from OFF (except for last timestamp)
        //   - state to ON (except for last timestamp)
        //   - state to OFF (except for last timestamp)
        //   - power transition (lower bound; except for last timestamp)
        //   - power transition (upper bound; except for last timestamp)
        //   - starting up constraint

        assertEquals(51, linearProblem.numVariables());
        assertEquals(66, linearProblem.numConstraints());

        checkInjectionKey();
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.ON);
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.OFF);
        checkOnOffAndOffOnTransitionPowerVariation(generatorConstraints);
        checkStartingUpConstraint(1.2);
    }

    @Test
    void testLongLagTime() {
        TimeCoupledConstraints timeCoupledConstraints = new TimeCoupledConstraints();
        GeneratorConstraints generatorConstraints = GeneratorConstraints.create().withGeneratorId("BBE1AA1 _generator").withLagTime(1.2).build();
        timeCoupledConstraints.addGeneratorConstraints(generatorConstraints);
        setUpLinearProblemWithTimeCoupledConstraints(timeCoupledConstraints, hourlyTimestamps);

        // For each timestamp:

        // - VARIABLES (51):
        //   - flow
        //   - redispatching set-point
        //   - upward set-point variation
        //   - downward set-point variation
        //   - generator power
        //   - ON state
        //   - OFF state
        //   - ON -> ON transition (except for last timestamp)
        //   - ON -> OFF transition (except for last timestamp)
        //   - OFF -> OFF transition (except for last timestamp)
        //   - OFF -> ON transition (except for last timestamp)

        // - CONSTRAINTS (66):
        //   - flow
        //   - set-point variation
        //   - network balancing
        //   - generator power to redispatching
        //   - ON / OFF power (lower bound)
        //   - ON / OFF power (upper bound)
        //   - only one state
        //   - state from ON (except for last timestamp)
        //   - state from OFF (except for last timestamp)
        //   - state to ON (except for last timestamp)
        //   - state to OFF (except for last timestamp)
        //   - power transition (lower bound; except for last timestamp)
        //   - power transition (upper bound; except for last timestamp)
        //   - shutting down constraint (3 * 2 + 1)

        assertEquals(51, linearProblem.numVariables());
        assertEquals(66, linearProblem.numConstraints());

        checkInjectionKey();
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.ON);
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.OFF);
        checkOnOffAndOffOnTransitionPowerVariation(generatorConstraints);
        checkShutingDownConstraint(1.2);
    }

    @Test
    void testLongLeadAndLongLagTimes() {
        TimeCoupledConstraints timeCoupledConstraints = new TimeCoupledConstraints();
        GeneratorConstraints generatorConstraints = GeneratorConstraints.create().withGeneratorId("BBE1AA1 _generator").withLeadTime(1.2).withLagTime(1.2).build();
        timeCoupledConstraints.addGeneratorConstraints(generatorConstraints);
        setUpLinearProblemWithTimeCoupledConstraints(timeCoupledConstraints, hourlyTimestamps);

        // For each timestamp:

        // - VARIABLES (51):
        //   - flow
        //   - redispatching set-point
        //   - upward set-point variation
        //   - downward set-point variation
        //   - generator power
        //   - ON state
        //   - OFF state
        //   - ON -> ON transition (except for last timestamp)
        //   - ON -> OFF transition (except for last timestamp)
        //   - OFF -> OFF transition (except for last timestamp)
        //   - OFF -> ON transition (except for last timestamp)

        // - CONSTRAINTS (75):
        //   - flow
        //   - set-point variation
        //   - network balancing
        //   - generator power to redispatching
        //   - ON / OFF power (lower bound)
        //   - ON / OFF power (upper bound)
        //   - only one state
        //   - state from ON (except for last timestamp)
        //   - state from OFF (except for last timestamp)
        //   - state to ON (except for last timestamp)
        //   - state to OFF (except for last timestamp)
        //   - power transition (lower bound; except for last timestamp)
        //   - power transition (upper bound; except for last timestamp)
        //   - starting up constraint
        //   - shutting down constraint

        assertEquals(51, linearProblem.numVariables());
        assertEquals(75, linearProblem.numConstraints());

        checkInjectionKey();
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.ON);
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.OFF);
        checkOnOffAndOffOnTransitionPowerVariation(generatorConstraints);
        checkShutingDownConstraint(2.4);
        checkStartingUpConstraint(1.2);
    }

    @Test
    void testLongLeadAndLongLagTimesAndPowerGradients() {
        TimeCoupledConstraints timeCoupledConstraints = new TimeCoupledConstraints();
        GeneratorConstraints generatorConstraints = GeneratorConstraints.create()
            .withGeneratorId("BBE1AA1 _generator")
            .withUpwardPowerGradient(1500.0).withDownwardPowerGradient(-1000.0)
            .withLeadTime(1.2).withLagTime(1.2)
            .build();
        timeCoupledConstraints.addGeneratorConstraints(generatorConstraints);
        setUpLinearProblemWithTimeCoupledConstraints(timeCoupledConstraints, hourlyTimestamps);

        // For each timestamp:

        // - VARIABLES (51):
        //   - flow
        //   - redispatching set-point
        //   - upward set-point variation
        //   - downward set-point variation
        //   - generator power
        //   - ON state
        //   - OFF state
        //   - ON -> ON transition (except for last timestamp)
        //   - ON -> OFF transition (except for last timestamp)
        //   - OFF -> OFF transition (except for last timestamp)
        //   - OFF -> ON transition (except for last timestamp)

        // - CONSTRAINTS (75):
        //   - flow
        //   - set-point variation
        //   - network balancing
        //   - generator power to redispatching
        //   - ON / OFF power (lower bound)
        //   - ON / OFF power (upper bound)
        //   - only one state
        //   - state from ON (except for last timestamp)
        //   - state from OFF (except for last timestamp)
        //   - state to ON (except for last timestamp)
        //   - state to OFF (except for last timestamp)
        //   - power transition (lower bound; except for last timestamp)
        //   - power transition (upper bound; except for last timestamp)
        //   - starting up constraint
        //   - shutting down constraint

        assertEquals(51, linearProblem.numVariables());
        assertEquals(75, linearProblem.numConstraints());

        checkInjectionKey();
        checkUpwardGradient();
        checkDownwardGradient();
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.ON);
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.OFF);
        checkOnOffAndOffOnTransitionPowerVariation(generatorConstraints);
        checkShutingDownConstraint(2.4);
        checkStartingUpConstraint(1.2);
    }

    @Test
    void testShortLeadAndLongLagTimesAndPowerGradients() {
        TimeCoupledConstraints timeCoupledConstraints = new TimeCoupledConstraints();
        GeneratorConstraints generatorConstraints = GeneratorConstraints.create()
            .withGeneratorId("BBE1AA1 _generator")
            .withUpwardPowerGradient(1500.0).withDownwardPowerGradient(-1000.0)
            .withLeadTime(0.2).withLagTime(1.2)
            .build();
        timeCoupledConstraints.addGeneratorConstraints(generatorConstraints);
        setUpLinearProblemWithTimeCoupledConstraints(timeCoupledConstraints, hourlyTimestamps);

        // For each timestamp:

        // - VARIABLES (66):
        //   - flow
        //   - redispatching set-point
        //   - upward set-point variation
        //   - downward set-point variation
        //   - generator power
        //   - ON state
        //   - OFF state
        //   - ON -> ON transition (except for last timestamp)
        //   - ON -> OFF transition (except for last timestamp)
        //   - OFF -> OFF transition (except for last timestamp)
        //   - OFF -> ON transition (except for last timestamp)

        // - CONSTRAINTS (66):
        //   - flow
        //   - set-point variation
        //   - network balancing
        //   - generator power to redispatching
        //   - ON / OFF power (lower bound)
        //   - ON / OFF power (upper bound)
        //   - only one state
        //   - state from ON (except for last timestamp)
        //   - state from OFF (except for last timestamp)
        //   - state to ON (except for last timestamp)
        //   - state to OFF (except for last timestamp)
        //   - power transition (lower bound; except for last timestamp)
        //   - power transition (upper bound; except for last timestamp)
        //   - shutting down constraint

        assertEquals(51, linearProblem.numVariables());
        assertEquals(66, linearProblem.numConstraints());

        checkInjectionKey();
        checkUpwardGradient();
        checkDownwardGradient();
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.ON);
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.OFF);
        checkOnOffAndOffOnTransitionPowerVariation(generatorConstraints);
        checkShutingDownConstraint(1.4);
        checkStartingUpConstraint(0.2);
    }

    @Test
    void testShortLeadAndLongLagTimesAndPowerGradientsAndShutDownProhibited() {
        TimeCoupledConstraints timeCoupledConstraints = new TimeCoupledConstraints();
        GeneratorConstraints generatorConstraints =
            GeneratorConstraints.create()
                .withGeneratorId("BBE1AA1 _generator")
                .withUpwardPowerGradient(1500.0)
                .withDownwardPowerGradient(-1000.0)
                .withLeadTime(0.2).withLagTime(1.2)
                .withShutDownAllowed(false)
                .build();
        timeCoupledConstraints.addGeneratorConstraints(generatorConstraints);
        setUpLinearProblemWithTimeCoupledConstraints(timeCoupledConstraints, hourlyTimestamps);

        // For each timestamp:

        // - VARIABLES (51):
        //   - flow
        //   - redispatching set-point
        //   - upward set-point variation
        //   - downward set-point variation
        //   - generator power
        //   - ON state
        //   - OFF state
        //   - ON -> ON transition (except for last timestamp)
        //   - ON -> OFF transition (except for last timestamp)
        //   - OFF -> OFF transition (except for last timestamp)
        //   - OFF -> ON transition (except for last timestamp)

        // - CONSTRAINTS (70):
        //   - flow
        //   - set-point variation
        //   - network balancing
        //   - generator power to redispatching
        //   - ON / OFF power (lower bound)
        //   - ON / OFF power (upper bound)
        //   - only one state
        //   - state from ON (except for last timestamp)
        //   - state from OFF (except for last timestamp)
        //   - state to ON (except for last timestamp)
        //   - state to OFF (except for last timestamp)
        //   - power transition (lower bound; except for last timestamp)
        //   - power transition (upper bound; except for last timestamp)
        //   - shutting down constraint
        //   - shut down prohibited constraint

        assertEquals(51, linearProblem.numVariables());
        assertEquals(70, linearProblem.numConstraints());

        checkInjectionKey();
        checkUpwardGradient();
        checkDownwardGradient();
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.ON);
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.OFF);
        checkOnOffAndOffOnTransitionPowerVariation(generatorConstraints);
        checkShutingDownConstraint(1.4);
        checkStartingUpConstraint(0.2);
    }

    @Test
    void testShortLeadAndLongLagTimesAndPowerGradientsAndStartUpProhibited() {
        TimeCoupledConstraints timeCoupledConstraints = new TimeCoupledConstraints();
        GeneratorConstraints generatorConstraints = GeneratorConstraints.create()
            .withGeneratorId("BBE1AA1 _generator")
            .withUpwardPowerGradient(1500.0)
            .withDownwardPowerGradient(-1000.0)
            .withLeadTime(0.2)
            .withLagTime(1.2)
            .withStartUpAllowed(false)
            .build();
        timeCoupledConstraints.addGeneratorConstraints(generatorConstraints);
        setUpLinearProblemWithTimeCoupledConstraints(timeCoupledConstraints, hourlyTimestamps);

        // For each timestamp:

        // - VARIABLES (51):
        //   - flow
        //   - redispatching set-point
        //   - upward set-point variation
        //   - downward set-point variation
        //   - generator power
        //   - ON state
        //   - OFF state
        //   - ON -> ON transition (except for last timestamp)
        //   - ON -> OFF transition (except for last timestamp)
        //   - OFF -> OFF transition (except for last timestamp)
        //   - OFF -> ON transition (except for last timestamp)

        // - CONSTRAINTS (71):
        //   - flow
        //   - set-point variation
        //   - network balancing
        //   - generator power to redispatching
        //   - ON / OFF power (lower bound)
        //   - ON / OFF power (upper bound)
        //   - only one state
        //   - state from ON (except for last timestamp)
        //   - state from OFF (except for last timestamp)
        //   - state to ON (except for last timestamp)
        //   - state to OFF (except for last timestamp)
        //   - power transition (lower bound; except for last timestamp)
        //   - power transition (upper bound; except for last timestamp)
        //   - shutting down constraint
        //   - start up prohibited constraint
        //   - start up prohibited first timestamp constraint

        assertEquals(51, linearProblem.numVariables());
        assertEquals(71, linearProblem.numConstraints());

        checkInjectionKey();
        checkUpwardGradient();
        checkDownwardGradient();
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.ON);
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.OFF);
        checkOnOffAndOffOnTransitionPowerVariation(generatorConstraints);
        checkShutingDownConstraint(1.4);
        checkStartingUpConstraint(0.2);
    }

    @Test
    void testShortLeadAndLongLagTimesAndPowerGradientsAndShutDownAndStartUpProhibited() {
        TimeCoupledConstraints timeCoupledConstraints = new TimeCoupledConstraints();
        GeneratorConstraints generatorConstraints = GeneratorConstraints.create()
            .withGeneratorId("BBE1AA1 _generator")
            .withUpwardPowerGradient(1500.0)
            .withDownwardPowerGradient(-1000.0)
            .withLeadTime(0.2).withLagTime(1.2)
            .withShutDownAllowed(false)
            .withStartUpAllowed(false)
            .build();
        timeCoupledConstraints.addGeneratorConstraints(generatorConstraints);
        setUpLinearProblemWithTimeCoupledConstraints(timeCoupledConstraints, hourlyTimestamps);

        // For each timestamp:

        // - VARIABLES (51):
        //   - flow
        //   - redispatching set-point
        //   - upward set-point variation
        //   - downward set-point variation
        //   - generator power
        //   - ON state
        //   - OFF state
        //   - ON -> ON transition (except for last timestamp)
        //   - ON -> OFF transition (except for last timestamp)
        //   - OFF -> OFF transition (except for last timestamp)
        //   - OFF -> ON transition (except for last timestamp)

        // - CONSTRAINTS (75):
        //   - flow
        //   - set-point variation
        //   - network balancing
        //   - generator power to redispatching
        //   - ON / OFF power (lower bound)
        //   - ON / OFF power (upper bound)
        //   - only one state
        //   - state from ON (except for last timestamp)
        //   - state from OFF (except for last timestamp)
        //   - state to ON (except for last timestamp)
        //   - state to OFF (except for last timestamp)
        //   - power transition (lower bound; except for last timestamp)
        //   - power transition (upper bound; except for last timestamp)
        //   - shutting down constraint
        //   - shut down prohibited constraint
        //   - start up prohibited constraint
        //   - start up prohibited first timestamp constraint

        assertEquals(51, linearProblem.numVariables());
        assertEquals(75, linearProblem.numConstraints());

        checkInjectionKey();
        checkUpwardGradient();
        checkDownwardGradient();
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.ON);
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.OFF);
        checkOnOffAndOffOnTransitionPowerVariation(generatorConstraints);
        checkShutingDownConstraint(1.4);
        checkStartingUpConstraint(0.2);
    }

    @Test
    void testMinOffTimeConstraint() {
        TimeCoupledConstraints timeCoupledConstraints = new TimeCoupledConstraints();
        GeneratorConstraints generatorConstraints = GeneratorConstraints.create()
            .withGeneratorId("BBE1AA1 _generator")
            .withMinOffTime(1.2)
            .build();
        timeCoupledConstraints.addGeneratorConstraints(generatorConstraints);
        setUpLinearProblemWithTimeCoupledConstraints(timeCoupledConstraints, hourlyTimestamps);

        // For each timestamp:

        // - VARIABLES (51):
        //   - flow
        //   - redispatching set-point
        //   - upward set-point variation
        //   - downward set-point variation
        //   - generator power
        //   - ON state
        //   - OFF state
        //   - ON -> ON transition (except for last timestamp)
        //   - ON -> OFF transition (except for last timestamp)
        //   - OFF -> OFF transition (except for last timestamp)
        //   - OFF -> ON transition (except for last timestamp)

        // - CONSTRAINTS (66):
        //   - flow * 5
        //   - set-point variation * 5
        //   - network balancing * 5
        //   - generator power to redispatching * 5
        //   - ON / OFF power (lower bound) * 5
        //   - ON / OFF power (upper bound) * 5
        //   - only one state * 5
        //   - state from ON (except for last timestamp) * 4
        //   - state from OFF (except for last timestamp) * 4
        //   - state to ON (except for last timestamp) * 4
        //   - state to OFF (except for last timestamp) * 4
        //   - power transition (lower bound; except for last timestamp) * 4
        //   - power transition (upper bound; except for last timestamp) * 4
        //   - generator shutting down constraint * 7
        //   -> if transition_0N_OFF at timestamp 0 = 1 -> the generator is OFF for at least timestamp 1 and 2 -> 2 constraints
        //   -> if transition_0N_OFF at timestamp 1 = 1 -> the generator is OFF for at least timestamp 2 and 3  -> 2 constraints
        //   -> if transition_0N_OFF at timestamp 2 = 1 -> the generator is OFF for at least timestamp 3 and 4 -> 2 constraints
        //   -> if transition_0N_OFF at timestamp 3 = 1 -> the generator is OFF for at least timestamp 4 -> 1 constraints

        assertEquals(51, linearProblem.numVariables());
        assertEquals(66, linearProblem.numConstraints());

        checkInjectionKey();
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.ON);
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.OFF);
        checkOnOffAndOffOnTransitionPowerVariation(generatorConstraints);
        checkShutingDownConstraint(1.2);
    }

    @Test
    void testMinOffTimeAndLagConstraint() {
        TimeCoupledConstraints timeCoupledConstraints = new TimeCoupledConstraints();
        GeneratorConstraints generatorConstraints = GeneratorConstraints.create()
            .withGeneratorId("BBE1AA1 _generator")
            .withMinOffTime(1.2)
            .withLagTime(1.)
            .build();
        timeCoupledConstraints.addGeneratorConstraints(generatorConstraints);
        setUpLinearProblemWithTimeCoupledConstraints(timeCoupledConstraints, hourlyTimestamps);

        // For each timestamp:

        // - VARIABLES (51):
        //   - flow
        //   - redispatching set-point
        //   - upward set-point variation
        //   - downward set-point variation
        //   - generator power
        //   - ON state
        //   - OFF state
        //   - ON -> ON transition (except for last timestamp)
        //   - ON -> OFF transition (except for last timestamp)
        //   - OFF -> OFF transition (except for last timestamp)
        //   - OFF -> ON transition (except for last timestamp)

        // - CONSTRAINTS (68):
        //   - flow * 5
        //   - set-point variation * 5
        //   - network balancing * 5
        //   - generator power to redispatching * 5
        //   - ON / OFF power (lower bound) * 5
        //   - ON / OFF power (upper bound) * 5
        //   - only one state * 5
        //   - state from ON (except for last timestamp) * 4
        //   - state from OFF (except for last timestamp) * 4
        //   - state to ON (except for last timestamp) * 4
        //   - state to OFF (except for last timestamp) * 4
        //   - power transition (lower bound; except for last timestamp) * 4
        //   - power transition (upper bound; except for last timestamp) * 4
        //   - generator shutting down constraint * 9
        //   -> if transition_0N_OFF at timestamp 0 = 1 -> the generator is OFF for timestamp 1, 2 and 3 -> 3 constraints
        //   -> if transition_0N_OFF at timestamp 1 = 1 -> the generator is OFF for timestamp 2, 3 and 4 -> 3 constraints
        //   -> if transition_0N_OFF at timestamp 2 = 1 -> the generator is OFF for timestamp 3 and 4 (only have 5 timestamps defined) -> 2 constraints
        //   -> if transition_0N_OFF at timestamp 3 = 1 -> the generator is OFF for timestamp 4 -> 1 constraints

        assertEquals(51, linearProblem.numVariables());
        assertEquals(68, linearProblem.numConstraints());

        checkInjectionKey();
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.ON);
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.OFF);
        checkOnOffAndOffOnTransitionPowerVariation(generatorConstraints);
        checkShutingDownConstraint(2.2);
    }

    @Test
    void testMinOffTimeAndLeadConstraint() {
        TimeCoupledConstraints timeCoupledConstraints = new TimeCoupledConstraints();
        GeneratorConstraints generatorConstraints = GeneratorConstraints.create()
            .withGeneratorId("BBE1AA1 _generator")
            .withMinOffTime(1.2)
            .withLeadTime(1.2)
            .build();
        timeCoupledConstraints.addGeneratorConstraints(generatorConstraints);
        setUpLinearProblemWithTimeCoupledConstraints(timeCoupledConstraints, hourlyTimestamps);

        // For each timestamp:

        // - VARIABLES (51):
        //   - flow
        //   - redispatching set-point
        //   - upward set-point variation
        //   - downward set-point variation
        //   - generator power
        //   - ON state
        //   - OFF state
        //   - ON -> ON transition (except for last timestamp)
        //   - ON -> OFF transition (except for last timestamp)
        //   - OFF -> OFF transition (except for last timestamp)
        //   - OFF -> ON transition (except for last timestamp)

        // - CONSTRAINTS (75):
        //   - flow * 5
        //   - set-point variation * 5
        //   - network balancing * 5
        //   - generator power to redispatching * 5
        //   - ON / OFF power (lower bound) * 5
        //   - ON / OFF power (upper bound) * 5
        //   - only one state * 5
        //   - state from ON (except for last timestamp) * 4
        //   - state from OFF (except for last timestamp) * 4
        //   - state to ON (except for last timestamp) * 4
        //   - state to OFF (except for last timestamp) * 4
        //   - power transition (lower bound; except for last timestamp) * 4
        //   - power transition (upper bound; except for last timestamp) * 4
        //   - generator shutting down constraint * 9
        //   -> if transition_0N_OFF at timestamp 0 = 1 -> the generator is OFF for timestamp 1, 2 and 3 -> 3 constraints
        //   -> if transition_0N_OFF at timestamp 1 = 1 -> the generator is OFF for timestamp 2, 3 and 4 -> 3 constraints
        //   -> if transition_0N_OFF at timestamp 2 = 1 -> the generator is OFF for timestamp 3 and 4 -> 2 constraints
        //   -> if transition_0N_OFF at timestamp 3 = 1 -> the generator is OFF for timestamp 4 -> 1 constraints
        //   - generator starting up constraint * 7

        assertEquals(51, linearProblem.numVariables());
        assertEquals(75, linearProblem.numConstraints());

        checkInjectionKey();
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.ON);
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.OFF);
        checkOnOffAndOffOnTransitionPowerVariation(generatorConstraints);
        checkShutingDownConstraint(2.2);
        checkStartingUpConstraint(1.2);
    }

    @Test
    void testMinOnTimeConstraint() {
        TimeCoupledConstraints timeCoupledConstraints = new TimeCoupledConstraints();
        GeneratorConstraints generatorConstraints = GeneratorConstraints.create()
            .withGeneratorId("BBE1AA1 _generator")
            .withMinOnTime(1.2)
            .build();
        timeCoupledConstraints.addGeneratorConstraints(generatorConstraints);
        setUpLinearProblemWithTimeCoupledConstraints(timeCoupledConstraints, hourlyTimestamps);

        // For each timestamp:

        // - VARIABLES (51):
        //   - flow
        //   - redispatching set-point
        //   - upward set-point variation
        //   - downward set-point variation
        //   - generator power
        //   - ON state
        //   - OFF state
        //   - ON -> ON transition (except for last timestamp)
        //   - ON -> OFF transition (except for last timestamp)
        //   - OFF -> OFF transition (except for last timestamp)
        //   - OFF -> ON transition (except for last timestamp)

        // - CONSTRAINTS (66):
        //   - flow * 5
        //   - set-point variation * 5
        //   - network balancing * 5
        //   - generator power to redispatching * 5
        //   - ON / OFF power (lower bound) * 5
        //   - ON / OFF power (upper bound) * 5
        //   - only one state * 5
        //   - state from ON (except for last timestamp) * 4
        //   - state from OFF (except for last timestamp) * 4
        //   - state to ON (except for last timestamp) * 4
        //   - state to OFF (except for last timestamp) * 4
        //   - power transition (lower bound; except for last timestamp) * 4
        //   - power transition (upper bound; except for last timestamp) * 4
        //   - generator starting up constraint * 7
        //   -> if transition_0FF_ON at timestamp 0 = 1 -> the generator is ON for timestamp 1 and 2 -> 2 constraints
        //   -> if transition_0FF_ON at timestamp 1 = 1 -> the generator is OFF for timestamp 2 and 3 -> 2 constraints
        //   -> if transition_0FF_ON at timestamp 2 = 1 -> the generator is OFF for timestamp 3 and 4 -> 2 constraints
        //   -> if transition_0FF_ON at timestamp 3 = 1 -> the generator is OFF for timestamp 4 -> 1 constraints

        assertEquals(51, linearProblem.numVariables());
        assertEquals(66, linearProblem.numConstraints());

        checkInjectionKey();
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.ON);
        checkGeneratorStateVariableExists(LinearProblem.GeneratorState.OFF);
        checkOnOffAndOffOnTransitionPowerVariation(generatorConstraints);
        checkStayingOnConstraint(1.2);
    }

    private void checkInjectionKey() {
        iterateOnHourlyTimestamps(
            timestamp -> assertEquals(
                1.0,
                linearProblem
                    .getGeneratorToInjectionConstraint("BBE1AA1 _generator", input.getRaoInputs().getData(timestamp).orElseThrow().getCrac().getInjectionRangeAction("Redispatching BE-FR"), timestamp)
                    .getCoefficient(linearProblem.getGeneratorPowerVariable("BBE1AA1 _generator", timestamp))),
            3
        );
    }

    private void checkUpwardGradient() {
        iterateOnHourlyTimestamps(
            timestamp -> assertEquals(
                1500.0,
                -linearProblem
                    .getGeneratorPowerTransitionConstraint("BBE1AA1 _generator", timestamp, LinearProblem.AbsExtension.NEGATIVE)
                    .getCoefficient(linearProblem.getGeneratorStateTransitionVariable("BBE1AA1 _generator", timestamp, LinearProblem.GeneratorState.ON, LinearProblem.GeneratorState.ON))),
            3
        );
    }

    private void checkDownwardGradient() {
        iterateOnHourlyTimestamps(
            timestamp -> assertEquals(
                -1000.0,
                -linearProblem
                    .getGeneratorPowerTransitionConstraint("BBE1AA1 _generator", timestamp, LinearProblem.AbsExtension.POSITIVE)
                    .getCoefficient(linearProblem.getGeneratorStateTransitionVariable("BBE1AA1 _generator", timestamp, LinearProblem.GeneratorState.ON, LinearProblem.GeneratorState.ON))),
            3
        );
    }

    private void checkGeneratorStateVariableExists(LinearProblem.GeneratorState generatorState) {
        iterateOnHourlyTimestamps(timestamp -> assertNotNull(linearProblem.getGeneratorStateVariable("BBE1AA1 _generator", timestamp, generatorState)), 4);
    }

    private static void iterateOnHourlyTimestamps(Consumer<OffsetDateTime> consumer, int lastHour) {
        for (int hour = 0; hour <= lastHour; hour++) {
            OffsetDateTime timestamp = OffsetDateTime.of(2026, 1, 9, hour, 0, 0, 0, ZoneOffset.UTC);
            consumer.accept(timestamp);
        }
    }

    void checkOnOffAndOffOnTransitionPowerVariation(GeneratorConstraints generatorConstraints) {
        for (OffsetDateTime timestamp : hourlyTimestamps.subList(0, hourlyTimestamps.size() - 1)) {
            double upwardPowerGradient = generatorConstraints.getUpwardPowerGradient().orElse(DEFAULT_POWER_GRADIENT);
            double downwardPowerGradient = generatorConstraints.getDownwardPowerGradient().orElse(-DEFAULT_POWER_GRADIENT);

            OpenRaoMPConstraint powerTransitionConstraintSup = linearProblem.getGeneratorPowerTransitionConstraint(
                generatorConstraints.getGeneratorId(), timestamp, LinearProblem.AbsExtension.NEGATIVE
            );
            OpenRaoMPConstraint powerTransitionConstraintInf = linearProblem.getGeneratorPowerTransitionConstraint(
                generatorConstraints.getGeneratorId(), timestamp, LinearProblem.AbsExtension.POSITIVE
            );
            OpenRaoMPVariable offOnTransitionVariable = linearProblem.getGeneratorStateTransitionVariable(
                generatorConstraints.getGeneratorId(), timestamp, LinearProblem.GeneratorState.OFF, LinearProblem.GeneratorState.ON
            );
            assertEquals(-100 - upwardPowerGradient, powerTransitionConstraintSup.getCoefficient(offOnTransitionVariable));
            assertEquals(-(100 - OFF_POWER_THRESHOLD), powerTransitionConstraintInf.getCoefficient(offOnTransitionVariable), 1E-4);

            OpenRaoMPVariable onOffTransitionVariable = linearProblem.getGeneratorStateTransitionVariable(
                generatorConstraints.getGeneratorId(), timestamp, LinearProblem.GeneratorState.ON, LinearProblem.GeneratorState.OFF
            );
            assertEquals(100 - downwardPowerGradient, powerTransitionConstraintInf.getCoefficient(onOffTransitionVariable));
            assertEquals(100 - OFF_POWER_THRESHOLD, powerTransitionConstraintSup.getCoefficient(onOffTransitionVariable), 1E-4);
        }
    }

    void checkShutingDownConstraint(Double lagAndLeadAndMinOffTime) {
        if (lagAndLeadAndMinOffTime <= 1.) {
            return;
        }
        for (int timestampIdx = 0; timestampIdx < hourlyTimestamps.size() - 1; timestampIdx++) {
            for (OffsetDateTime otherTimestamp : hourlyTimestamps.subList(timestampIdx + 1, (int) Math.min(timestampIdx + Math.ceil(lagAndLeadAndMinOffTime) + 1, hourlyTimestamps.size()))) {
                OpenRaoMPConstraint shuttingDownConstraint = linearProblem.getGeneratorShuttingDownConstraint("BBE1AA1 _generator", hourlyTimestamps.get(timestampIdx), otherTimestamp);
                assertEquals(
                    1,
                    shuttingDownConstraint.getCoefficient(
                        linearProblem.getGeneratorStateTransitionVariable("BBE1AA1 _generator", hourlyTimestamps.get(timestampIdx), LinearProblem.GeneratorState.ON, LinearProblem.GeneratorState.OFF)
                    )
                );
                assertEquals(-1, shuttingDownConstraint.getCoefficient(linearProblem.getGeneratorStateVariable("BBE1AA1 _generator", otherTimestamp, LinearProblem.GeneratorState.OFF)));
            }
        }
    }

    void checkStartingUpConstraint(Double leadTime) {
        if (leadTime <= 1.) {
            return;
        }

        for (int timestampIdx = 1; timestampIdx < hourlyTimestamps.size() - 1; timestampIdx++) {
            for (OffsetDateTime otherTimestamp : hourlyTimestamps.subList((int) Math.max(0, timestampIdx - Math.ceil(leadTime) + 1), timestampIdx + 1)) {
                OpenRaoMPConstraint startingUpConstraint = linearProblem.getGeneratorStartingUpConstraint("BBE1AA1 _generator", hourlyTimestamps.get(timestampIdx), otherTimestamp);
                assertEquals(
                    1.0,
                    startingUpConstraint.getCoefficient(
                        linearProblem.getGeneratorStateTransitionVariable("BBE1AA1 _generator", hourlyTimestamps.get(timestampIdx), LinearProblem.GeneratorState.OFF, LinearProblem.GeneratorState.ON)
                    )
                );
                assertEquals(-1.0, startingUpConstraint.getCoefficient(linearProblem.getGeneratorStateVariable("BBE1AA1 _generator", otherTimestamp, LinearProblem.GeneratorState.OFF)));
            }
        }
    }

    void checkStayingOnConstraint(Double minOnTime) {
        if (minOnTime <= 1.) {
            return;
        }
        for (int timestampIdx = 0; timestampIdx < hourlyTimestamps.size() - 1; timestampIdx++) {
            for (OffsetDateTime otherTimestamp : hourlyTimestamps.subList(timestampIdx + 1, (int) Math.min(timestampIdx + Math.ceil(minOnTime) + 1, hourlyTimestamps.size()))) {
                OpenRaoMPConstraint stayingConstraint = linearProblem.getGeneratorStayingOnConstraint("BBE1AA1 _generator", hourlyTimestamps.get(timestampIdx), otherTimestamp);
                assertEquals(
                    1,
                    stayingConstraint.getCoefficient(
                        linearProblem.getGeneratorStateTransitionVariable("BBE1AA1 _generator", hourlyTimestamps.get(timestampIdx), LinearProblem.GeneratorState.OFF, LinearProblem.GeneratorState.ON)
                    )
                );
                assertEquals(-1, stayingConstraint.getCoefficient(linearProblem.getGeneratorStateVariable("BBE1AA1 _generator", otherTimestamp, LinearProblem.GeneratorState.ON)));
            }
        }
    }

    @Test
    void testGetGeneratorDataThrowsWhenNoDataForTimestamp() throws Exception {
        GeneratorConstraintsFiller filler = new GeneratorConstraintsFiller(
            new TemporalDataImpl<>(Map.of(hourlyTimestamps.get(0), Mockito.mock(Network.class), hourlyTimestamps.get(1), Mockito.mock(Network.class))),
            new TemporalDataImpl<>(Map.of(hourlyTimestamps.get(0), Mockito.mock(State.class), hourlyTimestamps.get(1), Mockito.mock(State.class))),
            new TemporalDataImpl<>(Map.of(hourlyTimestamps.get(0), Set.of(), hourlyTimestamps.get(1), Set.of())),
            Set.of());
        java.lang.reflect.Method getGeneratorData = GeneratorConstraintsFiller.class.getDeclaredMethod("getGeneratorData", String.class, OffsetDateTime.class);
        getGeneratorData.setAccessible(true);
        Exception exception = assertThrows(java.lang.reflect.InvocationTargetException.class,
            () -> getGeneratorData.invoke(filler, "unknownGenerator", hourlyTimestamps.get(0)));
        assertEquals("Generator unknownGenerator has no data for timestamp " + hourlyTimestamps.get(0) + ".", exception.getCause().getMessage());
    }

    @Test
    void testGeneratorDataOfThrowsWhenNotAGenerator() throws Exception {
        Network network = Mockito.mock(Network.class);
        when(network.getGenerator("notAGenerator")).thenReturn(null);
        Class<?> generatorDataClass = Class.forName("com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.fillers.GeneratorConstraintsFiller$GeneratorData");
        java.lang.reflect.Method of = generatorDataClass.getDeclaredMethod("of", String.class, Network.class);
        of.setAccessible(true);
        Exception exception = assertThrows(java.lang.reflect.InvocationTargetException.class,
            () -> of.invoke(null, "notAGenerator", network));
        assertEquals("Network element notAGenerator is not a generator.", exception.getCause().getMessage());
    }
}
