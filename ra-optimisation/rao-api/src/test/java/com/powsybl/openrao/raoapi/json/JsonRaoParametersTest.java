/*
 * Copyright (c) 2018, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoapi.json;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.google.auto.service.AutoService;
import com.powsybl.commons.extensions.AbstractExtension;
import com.powsybl.commons.report.ReportNode;
import com.powsybl.commons.test.AbstractSerDeTest;
import com.powsybl.commons.test.ComparisonUtils;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.raoapi.parameters.ObjectiveFunctionParameters;
import com.powsybl.openrao.raoapi.parameters.RaoParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.FastRaoParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.MarmotParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.OpenRaoSearchTreeParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.PtdfApproximation;
import com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoCostlyMinMarginParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoLoopFlowParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoMnecParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoPreSolveParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoPreSolveParameters.SolutionUsage;
import com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoRangeActionsOptimizationParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoRangeActionsOptimizationParameters.PstModel;
import com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoRangeActionsOptimizationParameters.RaRangeShrinking;
import com.powsybl.openrao.raoapi.parameters.extensions.SearchTreeRaoRelativeMarginsParameters;
import com.powsybl.openrao.raoapi.parameters.extensions.SecondPreventiveRaoParameters;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static com.powsybl.openrao.raoapi.RaoParametersCommons.RAO_PARAMETERS_VERSION;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Baptiste Seguinot {@literal <baptiste.seguinot at rte-france.com>}
 */
class JsonRaoParametersTest extends AbstractSerDeTest {
    static final double DOUBLE_TOLERANCE = 1e-6;

    @Test
    void roundTripDefault() throws IOException {
        RaoParameters parameters = new RaoParameters(ReportNode.NO_OP);
        roundTripTest(
                parameters,
                (params, path) -> JsonRaoParameters.write(params, path, ReportNode.NO_OP),
                path -> JsonRaoParameters.read(path, ReportNode.NO_OP),
                "/RaoParameters_v2.json");
    }

    @Test
    void roundTrip() throws IOException {
        RaoParameters parameters = new RaoParameters(ReportNode.NO_OP);
        parameters.addExtension(OpenRaoSearchTreeParameters.class, new OpenRaoSearchTreeParameters(ReportNode.NO_OP));
        OpenRaoSearchTreeParameters searchTreeParameters = parameters.getExtension(OpenRaoSearchTreeParameters.class);
        // Objective Function parameters
        parameters.getObjectiveFunctionParameters().setType(ObjectiveFunctionParameters.ObjectiveFunctionType.MAX_MIN_MARGIN);
        searchTreeParameters.getObjectiveFunctionParameters().setCurativeMinObjImprovement(983, ReportNode.NO_OP);
        parameters.getObjectiveFunctionParameters().setEnforceCurativeSecurity(true);
        // RangeActionsOptimization parameters
        searchTreeParameters.getRangeActionsOptimizationParameters().setSeparatePreventiveAndCurativeOptimizations(true);
        searchTreeParameters.getRangeActionsOptimizationParameters().setMaxMipIterations(30);
        parameters.getRangeActionsOptimizationParameters().setPstRAMinImpactThreshold(10);
        searchTreeParameters.getRangeActionsOptimizationParameters().setPstSensitivityThreshold(0.2);
        parameters.getRangeActionsOptimizationParameters().setHvdcRAMinImpactThreshold(1);
        searchTreeParameters.getRangeActionsOptimizationParameters().setHvdcSensitivityThreshold(0.3);
        parameters.getRangeActionsOptimizationParameters().setInjectionRAMinImpactThreshold(1.2);
        searchTreeParameters.getRangeActionsOptimizationParameters().setInjectionRaSensitivityThreshold(0.7);
        parameters.getRangeActionsOptimizationParameters().setCounterTradeRAMinImpactThreshold(1.3);
        searchTreeParameters.getRangeActionsOptimizationParameters().setCounterTradeRaSensitivityThreshold(0.8);
        searchTreeParameters.getRangeActionsOptimizationParameters().getLinearOptimizationSolver().setSolverSpecificParameters("TREEMEMORYLIMIT 20");
        searchTreeParameters.getRangeActionsOptimizationParameters().getLinearOptimizationSolver().setSolver(SearchTreeRaoRangeActionsOptimizationParameters.Solver.SCIP);
        searchTreeParameters.getRangeActionsOptimizationParameters().getLinearOptimizationSolver().setRelativeMipGap(1e-5);
        searchTreeParameters.getRangeActionsOptimizationParameters().setPstModel(PstModel.APPROXIMATED_INTEGERS);
        searchTreeParameters.getRangeActionsOptimizationParameters().setRaRangeShrinking(RaRangeShrinking.ENABLED);
        // TopologicalActions optimization parameters
        searchTreeParameters.getTopoOptimizationParameters().setMaxPreventiveSearchTreeDepth(10);
        searchTreeParameters.getTopoOptimizationParameters().setMaxCurativeSearchTreeDepth(10);
        parameters.getTopoOptimizationParameters().setRelativeMinImpactThreshold(0.1);
        parameters.getTopoOptimizationParameters().setAbsoluteMinImpactThreshold(20);
        searchTreeParameters.getTopoOptimizationParameters().setPredefinedCombinations(List.of(List.of("na-id-1", "na-id-2"), List.of("na-id-1", "na-id-3", "na-id-4")));
        searchTreeParameters.getTopoOptimizationParameters().setAllowElectricalIslandCreation(false);
        // Multi-threading parameters
        searchTreeParameters.getMultithreadingParameters().setAvailableCPUs(21);
        // Second preventive RAO parameters
        searchTreeParameters.getSecondPreventiveRaoParameters().setExecutionCondition(SecondPreventiveRaoParameters.ExecutionCondition.POSSIBLE_CURATIVE_IMPROVEMENT);
        searchTreeParameters.getSecondPreventiveRaoParameters().setHintFromFirstPreventiveRao(true);
        // Not optimized cnecs parameters
        parameters.getNotOptimizedCnecsParameters().setDoNotOptimizeCurativeCnecsForTsosWithoutCras(false);
        // LoadFlow and sensitivity parameters
        searchTreeParameters.getLoadFlowAndSensitivityParameters().setLoadFlowProvider("OpenLoadFlowProvider");
        searchTreeParameters.getLoadFlowAndSensitivityParameters().setSensitivityProvider("OpenSensitivityAnalysis");
        // Extensions
        // -- LoopFlow parameters
        com.powsybl.openrao.raoapi.parameters.LoopFlowParameters loopFlowParameters = new com.powsybl.openrao.raoapi.parameters.LoopFlowParameters();
        SearchTreeRaoLoopFlowParameters loopFlowParametersExtension = new SearchTreeRaoLoopFlowParameters();
        loopFlowParameters.setAcceptableIncrease(20.);
        loopFlowParametersExtension.setPtdfApproximation(PtdfApproximation.UPDATE_PTDF_WITH_TOPO_AND_PST);
        loopFlowParametersExtension.setConstraintAdjustmentCoefficient(0.5);
        List<String> countries = new ArrayList<>();
        countries.add("BE");
        countries.add("FR");
        loopFlowParameters.setCountries(countries);
        parameters.setLoopFlowParameters(loopFlowParameters);
        searchTreeParameters.setLoopFlowParameters(loopFlowParametersExtension);
        // -- Mnec parameters
        com.powsybl.openrao.raoapi.parameters.MnecParameters mnecParameters = new com.powsybl.openrao.raoapi.parameters.MnecParameters();
        SearchTreeRaoMnecParameters mnecParametersExtension = new SearchTreeRaoMnecParameters();
        mnecParametersExtension.setViolationCost(20);
        mnecParameters.setAcceptableMarginDecrease(30);
        mnecParametersExtension.setConstraintAdjustmentCoefficient(3);
        parameters.setMnecParameters(mnecParameters);
        searchTreeParameters.setMnecParameters(mnecParametersExtension);
        // -- Relative Margins parameters
        com.powsybl.openrao.raoapi.parameters.RelativeMarginsParameters relativeMarginsParameters = new com.powsybl.openrao.raoapi.parameters.RelativeMarginsParameters();
        SearchTreeRaoRelativeMarginsParameters relativeMarginsParametersExtension = new SearchTreeRaoRelativeMarginsParameters();
        List<String> stringBoundaries = new ArrayList<>(Arrays.asList("{FR}-{ES}", "{ES}-{PT}", "{BE}-{22Y201903144---9}-{DE}-{22Y201903145---4}"));
        relativeMarginsParameters.setPtdfBoundariesFromString(stringBoundaries);
        relativeMarginsParametersExtension.setPtdfApproximation(PtdfApproximation.UPDATE_PTDF_WITH_TOPO);
        relativeMarginsParametersExtension.setPtdfSumLowerBound(0.05);
        parameters.setRelativeMarginsParameters(relativeMarginsParameters);
        searchTreeParameters.setRelativeMarginsParameters(relativeMarginsParametersExtension);
        // -- Min Margins parameters
        SearchTreeRaoCostlyMinMarginParameters minMarginsParameters = new SearchTreeRaoCostlyMinMarginParameters();
        minMarginsParameters.setShiftedViolationPenalty(800.0);
        minMarginsParameters.setShiftedViolationThreshold(3.0);
        searchTreeParameters.setMinMarginsParameters(minMarginsParameters);
        // -- Pre-solve parameters
        SearchTreeRaoPreSolveParameters preSolveParameters = new SearchTreeRaoPreSolveParameters(ReportNode.NO_OP);
        preSolveParameters.setMaxPreventiveSearchTreeDepth(3);
        preSolveParameters.setMaxCurativeSearchTreeDepth(2);
        preSolveParameters.setPreventiveSolutionUsage(SolutionUsage.FORCED);
        preSolveParameters.setCurativeSolutionUsage(SolutionUsage.HINT);
        searchTreeParameters.setPreSolveParameters(preSolveParameters);
        // -- Fast Rao Parameters
        parameters.addExtension(FastRaoParameters.class, new FastRaoParameters());
        FastRaoParameters fastRaoParameters = parameters.getExtension(FastRaoParameters.class);
        fastRaoParameters.setMarginLimit(5);
        fastRaoParameters.setAddUnsecureCnecs(false);
        fastRaoParameters.setNumberOfCnecsToAdd(20);
        // -- Marmot Parameters
        parameters.addExtension(MarmotParameters.class, new MarmotParameters());
        MarmotParameters marmotParameters = parameters.getExtension(MarmotParameters.class);
        marmotParameters.setMarginWindowToConsider(7);
        marmotParameters.setMinRelativeImprovementOnMargin(12);
        marmotParameters.setNumberOfCnecsToAddPerVirtualCostName(25);
        marmotParameters.setMaxMipIterations(13);
        marmotParameters.setNumberOfThreads(1515);
        marmotParameters.setCurativeRangeActionsSynchronization(true);
        marmotParameters.setCurativeTopologicalActionsSynchronization(true);

        roundTripTest(
                parameters,
                (params, path) -> JsonRaoParameters.write(params, path, ReportNode.NO_OP),
                path -> JsonRaoParameters.read(path, ReportNode.NO_OP),
                "/RaoParametersSet_v2.json");
    }

    @Test
    void roundTripGurobiSolver() {
        RaoParameters parameters = new RaoParameters(ReportNode.NO_OP);
        parameters.addExtension(OpenRaoSearchTreeParameters.class, new OpenRaoSearchTreeParameters(ReportNode.NO_OP));
        OpenRaoSearchTreeParameters searchTreeParameters = parameters.getExtension(OpenRaoSearchTreeParameters.class);
        searchTreeParameters.getRangeActionsOptimizationParameters().getLinearOptimizationSolver().setSolver(SearchTreeRaoRangeActionsOptimizationParameters.Solver.GUROBI);
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        JsonRaoParameters.write(parameters, outputStream, ReportNode.NO_OP);
        RaoParameters readParameters = JsonRaoParameters.read(new ByteArrayInputStream(outputStream.toByteArray()), ReportNode.NO_OP);
        assertEquals(SearchTreeRaoRangeActionsOptimizationParameters.Solver.GUROBI,
            readParameters.getExtension(OpenRaoSearchTreeParameters.class).getRangeActionsOptimizationParameters().getLinearOptimizationSolver().getSolver());
    }

    @ParameterizedTest
    @EnumSource(PstModel.class)
    void roundTripPstModel(PstModel pstModel) {
        RaoParameters parameters = new RaoParameters(ReportNode.NO_OP);
        parameters.addExtension(OpenRaoSearchTreeParameters.class, new OpenRaoSearchTreeParameters(ReportNode.NO_OP));
        parameters.getExtension(OpenRaoSearchTreeParameters.class).getRangeActionsOptimizationParameters().setPstModel(pstModel);
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        JsonRaoParameters.write(parameters, outputStream, ReportNode.NO_OP);
        String serializedParameters = outputStream.toString(StandardCharsets.UTF_8);
        assertTrue(serializedParameters.contains("\"pst-model\""));
        assertTrue(serializedParameters.contains(pstModel.name()));
        RaoParameters readParameters = JsonRaoParameters.read(new ByteArrayInputStream(outputStream.toByteArray()), ReportNode.NO_OP);
        assertEquals(pstModel, readParameters.getExtension(OpenRaoSearchTreeParameters.class).getRangeActionsOptimizationParameters().getPstModel());
    }

    @Test
    void readUnknownSolver() {
        String json = """
                {
                  "version": "%s",
                  "extensions": {
                    "open-rao-search-tree-parameters": {
                      "range-actions-optimization": {
                        "linear-optimization-solver": { "solver": "GUROB" }
                      }
                    }
                  }
                }
                """.formatted(RAO_PARAMETERS_VERSION);
        InputStream inputStream = new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8));
        OpenRaoException e = assertThrows(OpenRaoException.class, () -> JsonRaoParameters.read(inputStream, ReportNode.NO_OP));
        assertEquals("Unknown solver: GUROB", e.getMessage());
    }

    @Test
    void readUnknownSolutionUsage() {
        String json = """
                {
                  "version": "%s",
                  "extensions": {
                    "open-rao-search-tree-parameters": {
                      "pre-solve-parameters": {
                        "preventive-solution-usage": "FORCE"
                      }
                    }
                  }
                }
                """.formatted(RAO_PARAMETERS_VERSION);
        InputStream inputStream = new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8));
        OpenRaoException e = assertThrows(OpenRaoException.class, () -> JsonRaoParameters.read(inputStream, ReportNode.NO_OP));
        assertEquals("Unknown solution usage: FORCE", e.getMessage());
    }

    @Test
    void update() {
        RaoParameters parameters = JsonRaoParameters.read(getClass().getResourceAsStream("/RaoParameters_default_v2.json"), ReportNode.NO_OP);
        assertEquals(1, parameters.getExtensions().size());
        JsonRaoParameters.update(parameters, getClass().getResourceAsStream("/RaoParameters_update_v2.json"), ReportNode.NO_OP);
        assertEquals(1, parameters.getExtensions().size());
        assertEquals(ObjectiveFunctionParameters.ObjectiveFunctionType.MAX_MIN_MARGIN, parameters.getObjectiveFunctionParameters().getType());
        OpenRaoSearchTreeParameters searchTreeParameters = parameters.getExtension(OpenRaoSearchTreeParameters.class);
        assertEquals(5, searchTreeParameters.getTopoOptimizationParameters().getMaxPreventiveSearchTreeDepth(), DOUBLE_TOLERANCE);
        assertEquals(5, searchTreeParameters.getTopoOptimizationParameters().getMaxCurativeSearchTreeDepth(), DOUBLE_TOLERANCE);
        assertEquals(0, parameters.getTopoOptimizationParameters().getRelativeMinImpactThreshold(), DOUBLE_TOLERANCE);
        assertEquals(1, parameters.getTopoOptimizationParameters().getAbsoluteMinImpactThreshold(), DOUBLE_TOLERANCE);
        assertEquals(8, searchTreeParameters.getMultithreadingParameters().getAvailableCPUs());
        assertTrue(searchTreeParameters.getTopoOptimizationParameters().getSkipActionsFarFromMostLimitingElement());
        assertEquals(2, searchTreeParameters.getTopoOptimizationParameters().getMaxNumberOfBoundariesForSkippingActions());
        assertTrue(parameters.getNotOptimizedCnecsParameters().getDoNotOptimizeCurativeCnecsForTsosWithoutCras());
        assertEquals(SecondPreventiveRaoParameters.ExecutionCondition.COST_INCREASE, searchTreeParameters.getSecondPreventiveRaoParameters().getExecutionCondition());
        assertTrue(searchTreeParameters.getSecondPreventiveRaoParameters().getHintFromFirstPreventiveRao());
        // Extensions
        assertEquals(888, parameters.getMnecParameters().get().getAcceptableMarginDecrease(), DOUBLE_TOLERANCE);
        assertEquals(23, searchTreeParameters.getMnecParameters().get().getViolationCost(), DOUBLE_TOLERANCE);
        assertEquals(4, searchTreeParameters.getMnecParameters().get().getConstraintAdjustmentCoefficient(), DOUBLE_TOLERANCE);
        assertEquals(0.06, searchTreeParameters.getRelativeMarginsParameters().get().getPtdfSumLowerBound(), DOUBLE_TOLERANCE);
        assertEquals(List.of("{FR}-{ES}"), parameters.getRelativeMarginsParameters().get().getPtdfBoundariesAsString());

    }

    @Test
    void writeExtension() throws IOException {
        RaoParameters parameters = new RaoParameters(ReportNode.NO_OP);
        parameters.addExtension(DummyExtension.class, new DummyExtension());
        writeTest(
                parameters,
                (params, path) -> JsonRaoParameters.write(params, path, ReportNode.NO_OP),
                ComparisonUtils::assertTxtEquals,
                "/RaoParametersWithExtension_v2.json");
    }

    @Test
    void readExtension() {
        RaoParameters parameters = JsonRaoParameters.read(getClass().getResourceAsStream("/RaoParametersWithExtension_v2.json"), ReportNode.NO_OP);
        assertEquals(1, parameters.getExtensions().size());
        assertNotNull(parameters.getExtension(DummyExtension.class));
        assertNotNull(parameters.getExtensionByName("dummy-extension"));
    }

    @Test
    void readErrorUnexpectedExtension() {
        InputStream inputStream = getClass().getResourceAsStream("/RaoParametersError_v2.json");
        OpenRaoException e = assertThrows(OpenRaoException.class, () -> JsonRaoParameters.read(inputStream, ReportNode.NO_OP));
        assertEquals("Unexpected field in rao parameters: unknownField", e.getMessage());
    }

    @Test
    void testFailOnOldVersion() {
        InputStream inputStream = getClass().getResourceAsStream("/RaoParameters_oldVersion.json");
        OpenRaoException e = assertThrows(OpenRaoException.class, () -> JsonRaoParameters.read(inputStream, ReportNode.NO_OP));
        assertEquals(String.format("RaoParameters version '2.0' cannot be deserialized. The only supported version currently is '%s'.", RAO_PARAMETERS_VERSION), e.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {"LoopFlowError", "ObjFuncTypeError", "WrongField"})
    void importNokTest(String source) {
        InputStream inputStream = getClass().getResourceAsStream("/RaoParametersWith" + source + "_v2.json");
        assertThrows(OpenRaoException.class, () -> JsonRaoParameters.read(inputStream, ReportNode.NO_OP));
    }

    static class DummyExtension extends AbstractExtension<RaoParameters> {

        DummyExtension() {
            super();
        }

        @Override
        public String getName() {
            return "dummy-extension";
        }
    }

    @AutoService(JsonRaoParameters.ExtensionSerializer.class)
    public static class DummySerializer implements JsonRaoParameters.ExtensionSerializer<DummyExtension> {

        @Override
        public void serialize(DummyExtension extension, JsonGenerator jsonGenerator, SerializerProvider serializerProvider) throws IOException {
            jsonGenerator.writeStartObject();
            jsonGenerator.writeEndObject();
        }

        @Override
        public DummyExtension deserialize(JsonParser jsonParser, DeserializationContext deserializationContext) {
            return new DummyExtension();
        }

        @Override
        public String getExtensionName() {
            return "dummy-extension";
        }

        @Override
        public String getCategoryName() {
            return "rao-parameters";
        }

        @Override
        public Class<? super DummyExtension> getExtensionClass() {
            return DummyExtension.class;
        }
    }
}
