/*
 * Copyright (c) 2020, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.io.json;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.powsybl.action.Action;
import com.powsybl.action.BoundaryLineAction;
import com.powsybl.action.GeneratorAction;
import com.powsybl.action.HvdcAction;
import com.powsybl.action.LoadAction;
import com.powsybl.action.PhaseTapChangerTapPositionAction;
import com.powsybl.action.ShuntCompensatorPositionAction;
import com.powsybl.action.SwitchAction;
import com.powsybl.action.TerminalsConnectionAction;
import com.powsybl.iidm.network.Country;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.TwoSides;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.commons.Unit;
import com.powsybl.openrao.commons.logs.RaoBusinessWarns;
import com.powsybl.openrao.data.crac.api.ConnectedArea;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.CracCreationContext;
import com.powsybl.openrao.data.crac.api.CracFactory;
import com.powsybl.openrao.data.crac.api.Instant;
import com.powsybl.openrao.data.crac.api.InstantKind;
import com.powsybl.openrao.data.crac.api.RaUsageLimits;
import com.powsybl.openrao.data.crac.api.cnec.AngleCnec;
import com.powsybl.openrao.data.crac.api.cnec.FlowCnec;
import com.powsybl.openrao.data.crac.api.cnec.VoltageCnec;
import com.powsybl.openrao.data.crac.api.networkaction.SwitchPair;
import com.powsybl.openrao.data.crac.api.parameters.CracCreationParameters;
import com.powsybl.openrao.data.crac.api.range.RangeType;
import com.powsybl.openrao.data.crac.api.range.StandardRange;
import com.powsybl.openrao.data.crac.api.range.TapRange;
import com.powsybl.openrao.data.crac.api.rangeaction.InjectionRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.PstRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RedispatchingMethod;
import com.powsybl.openrao.data.crac.api.rangeaction.RedispatchingRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.VariationDirection;
import com.powsybl.openrao.data.crac.api.usagerule.OnConstraint;
import com.powsybl.openrao.data.crac.api.usagerule.OnContingencyState;
import com.powsybl.openrao.data.crac.api.usagerule.OnFlowConstraintInCountry;
import com.powsybl.openrao.data.crac.api.usagerule.OnInstant;
import com.powsybl.openrao.data.crac.api.usagerule.UsageRule;
import com.powsybl.openrao.data.crac.impl.utils.ExhaustiveCracCreation;
import com.powsybl.openrao.data.crac.impl.utils.NetworkImportsUtil;
import com.powsybl.openrao.data.crac.io.json.deserializers.CracDeserializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mockito;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static com.powsybl.openrao.data.crac.io.json.RoundTripUtil.implicitJsonRoundTrip;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Joris Mancini {@literal <joris.mancini at rte-france.com>}
 */
class CracImportExportTest {

    @Test
    void testExists() {
        assertTrue(new JsonImport().exists("crac-v2.5.json", getClass().getResourceAsStream("/retrocompatibility/v2/crac-v2.5.json")));
        assertTrue(new JsonImport().exists("cracHeader.json", getClass().getResourceAsStream("/cracHeader.json")));
        assertFalse(new JsonImport().exists("invalidCrac.json", getClass().getResourceAsStream("/invalidCrac.json")));
        assertFalse(new JsonImport().exists("invalidCrac.txt", getClass().getResourceAsStream("/invalidCrac.txt")));
    }

    @Test
    void testImportCracWithUnknownVersion() {
        OpenRaoException exception = assertThrows(OpenRaoException.class, () -> new JsonImport().exists("crac-v100.0.json", getClass().getResourceAsStream("/crac-v100.0.json")));
        assertEquals("v100.0 is not a valid JSON CRAC version.", exception.getMessage());
    }

    @Test
    void testNonNullOffsetDateTime() {
        Network network = NetworkImportsUtil.createNetworkForJsonRetrocompatibilityTest(0.0);
        CracCreationContext context = new JsonImport().importData(getClass().getResourceAsStream("/retrocompatibility/v2/crac-v2.5.json"), new CracCreationParameters(), network);
        assertTrue(context.isCreationSuccessful());
        assertNull(context.getTimeStamp());
        assertEquals("test", context.getNetworkName());
    }

    @Test
    void testPstMissingInNetwork() {
        Network network = NetworkImportsUtil.createNetworkForJsonRetrocompatibilityTest(0.0);
        CracCreationContext context = new JsonImport().importData(getClass().getResourceAsStream("/cracMissingPst.json"), new CracCreationParameters(), network);
        assertFalse(context.isCreationSuccessful());
        assertEquals(List.of("[ERROR] PST missing-pst does not exist in the current network"), context.getCreationReport().getReport());
    }

    @Test
    void testTwoInjectionOnOneGenerator() {
        Logger logger = (Logger) LoggerFactory.getLogger(CracDeserializer.class);
        ListAppender<ILoggingEvent> listAppender = new ListAppender<>();
        listAppender.start();
        logger.addAppender(listAppender);

        List<ILoggingEvent> logsList = listAppender.list;

        Network network = NetworkImportsUtil.createNetworkForJsonRetrocompatibilityTest(0.0);
        CracCreationContext context = new JsonImport().importData(
            getClass().getResourceAsStream("/cracTwoInjectionOneGenerator.json"),
            new CracCreationParameters(),
            network
        );
        assertTrue(context.isCreationSuccessful());

        logsList.sort(Comparator.comparing(ILoggingEvent::getMessage));
        assertEquals(2, logsList.size());
        assertEquals(
            "If the injection range action is used to represent a redispatching remedial action : " +
                "two different injection actions in the crac can not be defined on the same network element : generator1Id",
            logsList.get(0).getFormattedMessage()
        );
        assertEquals(
            "If the injection range action is used to represent a redispatching remedial action : " +
                "two different injection actions in the crac can not be defined on the same network element : generator2Id",
            logsList.get(1).getFormattedMessage()
        );

    }

    @Test
    void testImportFailure() {
        CracCreationContext context = new JsonImport().importData(
            getClass().getResourceAsStream("/retrocompatibility/v2/crac-v2.5.json"),
            new CracCreationParameters(),
            Mockito.mock(Network.class)
        );
        assertNotNull(context);
        assertFalse(context.isCreationSuccessful());
        assertNull(context.getCrac());
        assertEquals(
            List.of("[ERROR] In Contingency, network element with id ne1Id does not exist in network null, " +
                "so it does not have type information and can not be converted to a contingency element."),
            context.getCreationReport().getReport()
        );
    }

    @Test
    void explicitJsonRoundTripTest() {
        Crac crac = ExhaustiveCracCreation.create();
        Crac importedCrac = RoundTripUtil.explicitJsonRoundTrip(crac, ExhaustiveCracCreation.createAssociatedNetwork());
        checkContent(importedCrac);
    }

    @Test
    void implicitJsonRoundTripTest() {
        Crac crac = ExhaustiveCracCreation.create();
        Crac importedCrac = implicitJsonRoundTrip(crac, ExhaustiveCracCreation.createAssociatedNetwork());
        checkContent(importedCrac);
    }

    @Test
    void redispatchingRangeActionRoundTripTest() {
        Network network = ExhaustiveCracCreation.createAssociatedNetwork();
        Crac crac = createRedispatchingCrac(network);

        Crac importedCrac = implicitJsonRoundTrip(crac, network);
        RedispatchingRangeAction action = importedCrac.getRedispatchingRangeAction("redispatchingRangeId");

        assertNotNull(action);
        assertEquals("redispatchingRangeName", action.getName());
        assertEquals("RTE", action.getOperator());
        assertEquals("redispatchingGroup", action.getGroupId().orElseThrow());
        assertEquals(60, action.getSpeed().orElseThrow());
        assertEquals(10d, action.getActivationCost().orElseThrow());
        assertEquals(20d, action.getVariationCost(VariationDirection.UP).orElseThrow());
        assertEquals(30d, action.getVariationCost(VariationDirection.DOWN).orElseThrow());
        assertEquals(RedispatchingMethod.SHARED, action.getRedispatchingMethod());
        assertEquals(Map.of("generator1Id", 0.25, "generator2Id", 0.75), action.getInjectionDistributionKeysIds());
        assertEquals(Map.of("generator1Id", 50d, "generator2Id", -50d), action.getInitialPowers());
        assertEquals(0d, action.getInitialSetpoint());
        assertEquals(1, action.getUsageRules().size());
        assertEquals(-500d, action.getMinAdmissibleSetpoint(0d));
        assertEquals(500d, action.getMaxAdmissibleSetpoint(0d));
        assertEquals(1, importedCrac.getRangeActions().size());
    }

    @Test
    void redispatchingRangeActionImportRejectsUnsupportedMethodAndUnknownInjection() {
        Network network = ExhaustiveCracCreation.createAssociatedNetwork();
        Crac crac = createRedispatchingCrac(network);
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        crac.write("JSON", outputStream);
        String json = outputStream.toString(StandardCharsets.UTF_8);

        CracCreationContext unsupportedMethodContext = new JsonImport().importData(
            new ByteArrayInputStream(json.replace("\"SHARED\"", "\"MERIT_ORDER\"").getBytes(StandardCharsets.UTF_8)),
            new CracCreationParameters(), network
        );
        assertFalse(unsupportedMethodContext.isCreationSuccessful());
        assertEquals(List.of("[ERROR] Redispatching method MERIT_ORDER is not supported yet"), unsupportedMethodContext.getCreationReport().getReport());

        CracCreationContext unknownInjectionContext = new JsonImport().importData(
            new ByteArrayInputStream(json.replace("generator1Id", "unknownInjection").getBytes(StandardCharsets.UTF_8)),
            new CracCreationParameters(), network
        );
        assertFalse(unknownInjectionContext.isCreationSuccessful());
        assertEquals(List.of("[ERROR] Injection unknownInjection not found in network"), unknownInjectionContext.getCreationReport().getReport());

        assertThrows(OpenRaoException.class, () -> new JsonImport().exists("invalid-method.json",
            new ByteArrayInputStream(json.replace("\"SHARED\"", "\"UNKNOWN\"").getBytes(StandardCharsets.UTF_8))));
    }

    private static Crac createRedispatchingCrac(Network network) {
        Crac crac = CracFactory.findDefault().create("redispatching-crac")
            .newInstant("preventive", InstantKind.PREVENTIVE);
        crac.newRedispatchingRangeAction()
            .withId("redispatchingRangeId")
            .withName("redispatchingRangeName")
            .withOperator("RTE")
            .withGroupId("redispatchingGroup")
            .withSpeed(60)
            .withActivationCost(10d)
            .withVariationCost(20d, VariationDirection.UP)
            .withVariationCost(30d, VariationDirection.DOWN)
            .withNetworkElementAndKey(0.25, "generator1Id")
            .withInitialPower("generator1Id", network.getGenerator("generator1Id").getTargetP())
            .withNetworkElementAndKey(0.75, "generator2Id")
            .withInitialPower("generator2Id", network.getGenerator("generator2Id").getTargetP())
            .withRedispatchingMethod(RedispatchingMethod.SHARED)
            .newRange().withMin(-500d).withMax(500d).add()
            .newOnInstantUsageRule().withInstant("preventive").add()
            .add();
        return crac;
    }

    @Test
    void importCounterTradeRangeActionWithoutConnectedAreasTest() throws IOException {
        // without connected areas in the JSON, all the areas sharing a border with BE in the network are used
        Crac crac = Crac.read("cracCounterTradeWithoutConnectedAreas.json",
            getClass().getResourceAsStream("/cracCounterTradeWithoutConnectedAreas.json"), ExhaustiveCracCreation.createAssociatedNetwork());
        List<ConnectedArea> connectedAreas = crac.getCounterTradeRangeAction("counterTradeRangeId").getConnectedAreas();
        assertEquals(List.of("DE", "FR"), connectedAreas.stream().map(ConnectedArea::getAreaId).toList());
        assertTrue(connectedAreas.stream().allMatch(connectedArea -> connectedArea.getBorderRanges().isEmpty()));
    }

    @Test
    void importCounterTradeRangeActionWithEmptyConnectedAreasTest() throws IOException {
        // an empty list of connected areas is kept as it is: the areas sharing a border with BE in the network are not added
        Crac crac = Crac.read("cracCounterTradeWithEmptyConnectedAreas.json",
            getClass().getResourceAsStream("/cracCounterTradeWithEmptyConnectedAreas.json"), ExhaustiveCracCreation.createAssociatedNetwork());
        assertTrue(crac.getCounterTradeRangeAction("counterTradeRangeId").getConnectedAreas().isEmpty());
    }

    @Test
    void counterTradeRangeActionWithEmptyConnectedAreasRoundTripTest() {
        Crac crac = ExhaustiveCracCreation.create();
        crac.newCounterTradeRangeAction().withId("counterTradeRange2Id")
            .withAreaId("BE")
            .newRange().withMin(-500).withMax(500).add()
            .add();

        Crac importedCrac = implicitJsonRoundTrip(crac, ExhaustiveCracCreation.createAssociatedNetwork());

        // the empty list is exported, so the areas sharing a border with BE in the network are not added at import
        assertTrue(importedCrac.getCounterTradeRangeAction("counterTradeRange2Id").getConnectedAreas().isEmpty());
    }

    @Test
    void importCounterTradeRangeActionWithConnectedAreaWithoutCommonBorderTest() throws IOException {
        Crac crac = ExhaustiveCracCreation.create();
        crac.newCounterTradeRangeAction().withId("counterTradeRange2Id")
            .withAreaId("BE")
            .newConnectedArea().withAreaId("NL").add()
            .newRange().withMin(-500).withMax(500).add()
            .add();
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        crac.write("JSON", outputStream);

        try (InputStream inputStream = new ByteArrayInputStream(outputStream.toByteArray())) {
            CracCreationContext context = new JsonImport().importData(inputStream, new CracCreationParameters(), ExhaustiveCracCreation.createAssociatedNetwork());
            assertFalse(context.isCreationSuccessful());
            assertEquals(List.of(
                "[ERROR] Connected area NL of CounterTradeRangeAction counterTradeRange2Id does not share a border with area BE in the network"),
                context.getCreationReport().getReport()
            );
        }
    }

    private void checkContent(Crac crac) {
        Instant preventiveInstant = crac.getInstant("preventive");
        Instant autoInstant = crac.getInstant("auto");
        Instant curativeInstant = crac.getInstant("curative");

        // check timestamp
        assertTrue(crac.getTimestamp().isPresent());
        assertEquals(
            OffsetDateTime.of(2025, 2, 3, 10, 12, 0, 0, ZoneOffset.UTC),
            crac.getTimestamp().get()
        );

        // check overall content
        assertNotNull(crac);
        assertEquals(5, crac.getStates().size());
        assertEquals(2, crac.getContingencies().size());
        assertEquals(7, crac.getFlowCnecs().size());
        assertEquals(1, crac.getAngleCnecs().size());
        assertEquals(1, crac.getVoltageCnecs().size());
        assertEquals(9, crac.getRangeActions().size());
        assertEquals(7, crac.getNetworkActions().size());

        // --------------------------
        // --- test Ra Usage Limits ---
        // --------------------------

        RaUsageLimits expectedUsageLimits = crac.getRaUsageLimits(curativeInstant);
        assertEquals(4, expectedUsageLimits.getMaxRa());
        assertEquals(Map.of("FR", 12), expectedUsageLimits.getMaxRaPerTso());
        assertEquals(Map.of("FR", 7), expectedUsageLimits.getMaxPstPerTso());
        assertEquals(Map.of("FR", 5, "BE", 6), expectedUsageLimits.getMaxTopoPerTso());
        assertEquals(Map.of("FR", 21), expectedUsageLimits.getMaxElementaryActionsPerTso());
        // check instant with no limits
        assertEquals(new RaUsageLimits(), crac.getRaUsageLimits(preventiveInstant));

        // --------------------------
        // --- test Contingencies ---
        // --------------------------

        // check that Contingencies are present
        assertNotNull(crac.getContingency("contingency1Id"));
        assertNotNull(crac.getContingency("contingency2Id"));

        // check network elements
        assertEquals(1, crac.getContingency("contingency1Id").getElements().size());
        assertEquals("ne1Id", crac.getContingency("contingency1Id").getElements().iterator().next().getId());
        assertEquals(2, crac.getContingency("contingency2Id").getElements().size());

        // ----------------------
        // --- test FlowCnecs ---
        // ----------------------

        testFlowCnecs(crac, preventiveInstant, curativeInstant, autoInstant);

        // ----------------------
        // --- test AngleCnec ---
        // ----------------------
        AngleCnec angleCnec = crac.getAngleCnec("angleCnecId");
        assertNotNull(angleCnec);
        assertEquals("eneId", angleCnec.getExportingNetworkElementId());
        assertEquals("ineId", angleCnec.getImportingNetworkElementId());
        assertEquals(curativeInstant, angleCnec.getState().getInstant());
        assertEquals("contingency1Id", angleCnec.getState().getContingency().get().getId());
        assertFalse(angleCnec.isOptimized());
        assertTrue(angleCnec.isMonitored());
        assertEquals("operator1", angleCnec.getOperator());
        assertEquals(-90., angleCnec.getLowerBound(Unit.DEGREE).orElseThrow(), 1e-3);
        assertEquals(90., angleCnec.getUpperBound(Unit.DEGREE).orElseThrow(), 1e-3);

        // ----------------------
        // --- test VoltageCnec ---
        // ----------------------
        VoltageCnec voltageCnec = crac.getVoltageCnec("voltageCnecId");
        assertNotNull(voltageCnec);
        assertEquals("voltageCnecNeId", voltageCnec.getNetworkElementId());
        assertEquals(curativeInstant, voltageCnec.getState().getInstant());
        assertEquals("contingency1Id", voltageCnec.getState().getContingency().get().getId());
        assertFalse(voltageCnec.isOptimized());
        assertTrue(voltageCnec.isMonitored());
        assertEquals("operator1", voltageCnec.getOperator());
        assertEquals(381, voltageCnec.getLowerBound(Unit.KILOVOLT).orElseThrow(), 1e-3);

        // ---------------------------
        // --- test NetworkActions ---
        // ---------------------------

        testNetworkActions(crac, preventiveInstant, curativeInstant, autoInstant);

        // ----------------------------
        // --- test PstRangeActions ---
        // ----------------------------

        testPstRangeActions(crac, preventiveInstant, curativeInstant);

        // -----------------------------
        // --- test HvdcRangeActions ---
        // -----------------------------

        testHvdcRangeActions(crac, preventiveInstant);

        // ---------------------------------
        // --- test InjectionRangeAction ---
        // ---------------------------------

        testInjectionRangeAction(crac, curativeInstant);

        // ---------------------------------
        // --- test CounterTradeRangeAction ---
        // ---------------------------------

        testCounterTradeRangeAction(crac, curativeInstant);
    }

    private static void testCounterTradeRangeAction(Crac crac, Instant curativeInstant) {
        assertNotNull(crac.getCounterTradeRangeAction("counterTradeRange1Id"));

        assertEquals("counterTradeRange1Name", crac.getCounterTradeRangeAction("counterTradeRange1Id").getName());
        assertNull(crac.getCounterTradeRangeAction("counterTradeRange1Id").getOperator());
        assertTrue(crac.getCounterTradeRangeAction("counterTradeRange1Id").getGroupId().isEmpty());
        assertEquals(2, crac.getCounterTradeRangeAction("counterTradeRange1Id").getRanges().size());
        assertEquals("BE", crac.getCounterTradeRangeAction("counterTradeRange1Id").getAreaId());
        // only FR is defined, so DE is not added although it shares a border with BE in the network
        assertEquals(1, crac.getCounterTradeRangeAction("counterTradeRange1Id").getConnectedAreas().size());
        assertEquals("FR", crac.getCounterTradeRangeAction("counterTradeRange1Id").getConnectedAreas().get(0).getAreaId());
        assertEquals(1, crac.getCounterTradeRangeAction("counterTradeRange1Id").getConnectedAreas().get(0).getBorderRanges().size());

        // Check OnFlowConstraintInCountry usage rules
        Set<UsageRule> usageRules = crac.getRemedialAction("counterTradeRange1Id").getUsageRules();
        assertEquals(2, usageRules.size());
        OnFlowConstraintInCountry ur = (OnFlowConstraintInCountry) usageRules.stream().filter(OnFlowConstraintInCountry.class::isInstance).findAny().orElseThrow();
        assertEquals(curativeInstant, ur.getInstant());
        assertEquals(Country.ES, ur.getCountry());
    }

    private static void testInjectionRangeAction(Crac crac, Instant curativeInstant) {
        assertNotNull(crac.getInjectionRangeAction("injectionRange1Id"));

        assertEquals("injectionRange1Name", crac.getInjectionRangeAction("injectionRange1Id").getName());
        assertNull(crac.getInjectionRangeAction("injectionRange1Id").getOperator());
        assertTrue(crac.getInjectionRangeAction("injectionRange1Id").getGroupId().isEmpty());
        Map<String, Double> networkElementAndKeys = crac.getInjectionRangeAction("injectionRange1Id").getInjectionDistributionKeysIds();
        assertEquals(2, networkElementAndKeys.size());
        assertEquals(1., networkElementAndKeys.get("generator1Id"), 1e-3);
        assertEquals(-1., networkElementAndKeys.get("generator2Id"), 1e-3);
        assertEquals(2, crac.getInjectionRangeAction("injectionRange1Id").getRanges().size());

        // Check OnFlowConstraintInCountry usage rules
        Set<UsageRule> usageRules = crac.getInjectionRangeAction("injectionRange1Id").getUsageRules();
        assertEquals(2, usageRules.size());
        OnFlowConstraintInCountry ur = (OnFlowConstraintInCountry) usageRules.stream().filter(OnFlowConstraintInCountry.class::isInstance).findAny().orElseThrow();
        assertEquals(curativeInstant, ur.getInstant());
        assertEquals(Country.ES, ur.getCountry());
        assertTrue(ur.getContingency().isPresent());
        assertEquals("contingency2Id", ur.getContingency().get().getId());
    }

    private static void testHvdcRangeActions(Crac crac, Instant preventiveInstant) {
        assertNotNull(crac.getRangeAction("hvdcRange1Id"));
        assertNotNull(crac.getRangeAction("hvdcRange2Id"));

        // check groupId
        assertTrue(crac.getRangeAction("hvdcRange1Id").getGroupId().isEmpty());
        assertEquals("group-1-hvdc", crac.getRangeAction("hvdcRange2Id").getGroupId().orElseThrow());

        // check preventive OnFlowConstraint usage rule
        assertEquals(3, crac.getHvdcRangeAction("hvdcRange2Id").getUsageRules().size());
        OnConstraint<?> onFlowConstraint3 = (OnConstraint<?>) crac.getHvdcRangeAction("hvdcRange2Id").getUsageRules().stream()
            .filter(OnConstraint.class::isInstance)
            .filter(oc -> ((OnConstraint<?>) oc).getCnec() instanceof FlowCnec)
            .findAny().orElseThrow();
        assertEquals(preventiveInstant, onFlowConstraint3.getInstant());
        assertSame(crac.getCnec("cnec3curId"), onFlowConstraint3.getCnec());
        assertTrue(onFlowConstraint3.getCnec() instanceof FlowCnec);

        // check Hvdc range
        assertEquals(1, crac.getHvdcRangeAction("hvdcRange1Id").getRanges().size());
        StandardRange hvdcRange = crac.getHvdcRangeAction("hvdcRange1Id").getRanges().get(0);
        assertEquals(-1000, hvdcRange.getMin(), 1e-3);
        assertEquals(1000, hvdcRange.getMax(), 1e-3);
        assertEquals(Unit.MEGAWATT, hvdcRange.getUnit());

        // Check OnFlowConstraintInCountry usage rules
        Set<UsageRule> usageRules = crac.getHvdcRangeAction("hvdcRange1Id").getUsageRules();
        assertEquals(1, usageRules.size());
        UsageRule hvdcRange1UsageRule = usageRules.iterator().next();

        assertTrue(hvdcRange1UsageRule instanceof OnFlowConstraintInCountry);
        OnFlowConstraintInCountry ur = (OnFlowConstraintInCountry) hvdcRange1UsageRule;
        assertEquals(preventiveInstant, ur.getInstant());
        assertEquals(Country.FR, ur.getCountry());
    }

    private static void testPstRangeActions(Crac crac, Instant preventiveInstant, Instant curativeInstant) {
        // check that RangeActions are present
        assertNotNull(crac.getRangeAction("pstRange1Id"));
        assertNotNull(crac.getRangeAction("pstRange2Id"));
        assertNotNull(crac.getRangeAction("pstRange3Id"));
        assertNotNull(crac.getRangeAction("pstRange5Id"));

        // check groupId
        assertTrue(crac.getRangeAction("pstRange1Id").getGroupId().isEmpty());
        assertEquals("group-1-pst", crac.getRangeAction("pstRange2Id").getGroupId().orElseThrow());
        assertEquals("group-3-pst", crac.getRangeAction("pstRange3Id").getGroupId().orElseThrow());

        // check Tap Range
        assertEquals(2, crac.getPstRangeAction("pstRange1Id").getRanges().size());

        TapRange absRange = crac.getPstRangeAction("pstRange1Id").getRanges().stream()
            .filter(tapRange -> tapRange.getRangeType().equals(RangeType.ABSOLUTE))
            .findAny().orElse(null);
        TapRange relRange = crac.getPstRangeAction("pstRange1Id").getRanges().stream()
            .filter(tapRange -> tapRange.getRangeType().equals(RangeType.RELATIVE_TO_INITIAL_NETWORK))
            .findAny().orElse(null);

        assertNotNull(absRange);
        assertEquals(1, absRange.getMinTap());
        assertEquals(7, absRange.getMaxTap());
        assertNotNull(relRange);
        assertEquals(-3, relRange.getMinTap());
        assertEquals(3, relRange.getMaxTap());
        assertEquals(Unit.TAP, relRange.getUnit());

        // check OnFlowConstraint usage rule
        assertEquals(1, crac.getPstRangeAction("pstRange2Id").getUsageRules().size());
        UsageRule pstRange2UsageRule = crac.getPstRangeAction("pstRange2Id").getUsageRules().iterator().next();

        assertTrue(pstRange2UsageRule instanceof OnConstraint<?>);
        OnConstraint<?> onFlowConstraint2 = (OnConstraint<?>) pstRange2UsageRule;
        assertEquals(preventiveInstant, onFlowConstraint2.getInstant());
        assertSame(crac.getCnec("cnec3prevId"), onFlowConstraint2.getCnec());
        assertTrue(onFlowConstraint2.getCnec() instanceof FlowCnec);

        // check Tap Range
        assertEquals(3, crac.getPstRangeAction("pstRange2Id").getRanges().size());

        absRange = crac.getPstRangeAction("pstRange2Id").getRanges().stream()
            .filter(tapRange -> tapRange.getRangeType().equals(RangeType.ABSOLUTE))
            .findAny().orElse(null);
        relRange = crac.getPstRangeAction("pstRange2Id").getRanges().stream()
            .filter(tapRange -> tapRange.getRangeType().equals(RangeType.RELATIVE_TO_INITIAL_NETWORK))
            .findAny().orElse(null);
        TapRange relTimestampRange = crac.getPstRangeAction("pstRange2Id").getRanges().stream()
            .filter(tapRange -> tapRange.getRangeType().equals(RangeType.RELATIVE_TO_PREVIOUS_TIME_STEP))
            .findAny().orElse(null);

        assertNotNull(absRange);
        assertEquals(-4, absRange.getMinTap());
        assertEquals(3, absRange.getMaxTap());
        assertNotNull(relRange);
        assertEquals(-5, relRange.getMinTap());
        assertEquals(1, relRange.getMaxTap());
        assertNotNull(relTimestampRange);
        assertEquals(-2, relTimestampRange.getMinTap());
        assertEquals(5, relTimestampRange.getMaxTap());
        assertEquals(Unit.TAP, relRange.getUnit());
        assertEquals(Unit.TAP, relTimestampRange.getUnit());

        // check OnAngleConstraint usage rule
        assertEquals(1, crac.getPstRangeAction("pstRange3Id").getUsageRules().size());
        UsageRule pstRange3UsageRule = crac.getPstRangeAction("pstRange3Id").getUsageRules().iterator().next();

        assertTrue(pstRange3UsageRule instanceof OnConstraint<?>);
        OnConstraint<?> onConstraint = (OnConstraint<?>) pstRange3UsageRule;
        assertEquals(curativeInstant, onConstraint.getInstant());
        assertSame(crac.getCnec("angleCnecId"), onConstraint.getCnec());
        assertTrue(onConstraint.getCnec() instanceof AngleCnec);

        // check OnVoltageConstraint usage rule
        Set<UsageRule> pstRange4IdUsageRules = crac.getPstRangeAction("pstRange4Id").getUsageRules();
        assertEquals(1, pstRange4IdUsageRules.size());
        UsageRule pstRange4IdFirstUsageRules = pstRange4IdUsageRules.iterator().next();
        assertTrue(pstRange4IdFirstUsageRules instanceof OnConstraint<?>);
        OnConstraint<?> onVoltageConstraint = (OnConstraint<?>) pstRange4IdFirstUsageRules;
        assertEquals(curativeInstant, onVoltageConstraint.getInstant());
        assertSame(crac.getCnec("voltageCnecId"), onVoltageConstraint.getCnec());
        assertTrue(onVoltageConstraint.getCnec() instanceof VoltageCnec);

        PstRangeAction pst5 = crac.getPstRangeAction("pstRange5Id");
        assertEquals(2, pst5.getUsageRules().size());

        List<UsageRule> onFlowConstrainRule = pst5.getUsageRules().stream()
            .filter(usageRule -> usageRule instanceof OnConstraint<?>)
            .filter(oc -> ((OnConstraint<?>) oc).getCnec() instanceof FlowCnec)
            .toList();
        assertEquals(1, onFlowConstrainRule.size());

        List<UsageRule> onInstantRule = pst5.getUsageRules().stream().filter(usageRule -> usageRule instanceof OnInstant).toList();
        assertEquals(1, onInstantRule.size());
    }

    private static void testNetworkActions(Crac crac, Instant preventiveInstant, Instant curativeInstant, Instant autoInstant) {
        // check that NetworkAction are present
        assertNotNull(crac.getNetworkAction("pstSetpointRaId"));
        assertNotNull(crac.getNetworkAction("injectionSetpointRaId"));
        assertNotNull(crac.getNetworkAction("complexNetworkActionId"));
        assertNotNull(crac.getNetworkAction("switchPairRaId"));
        assertNotNull(crac.getNetworkAction("complexNetworkAction2Id"));
        assertNotNull(crac.getNetworkAction("acEmulationDeactivationId"));
        assertNotNull(crac.getNetworkAction("acEmulationDeactivationId2"));

        // check elementaryActions
        assertEquals(1, crac.getNetworkAction("pstSetpointRaId").getElementaryActions().size());
        Action pstAction = crac.getNetworkAction("pstSetpointRaId").getElementaryActions().iterator().next();
        assertInstanceOf(PhaseTapChangerTapPositionAction.class, pstAction);
        assertEquals("pst", ((PhaseTapChangerTapPositionAction) pstAction).getTransformerId());

        assertEquals(1, crac.getNetworkAction("injectionSetpointRaId").getElementaryActions().size());
        Action ra1Action = crac.getNetworkAction("injectionSetpointRaId").getElementaryActions().iterator().next();
        assertInstanceOf(GeneratorAction.class, ra1Action);
        assertEquals("injection", ((GeneratorAction) ra1Action).getGeneratorId());

        assertEquals(2, crac.getNetworkAction("complexNetworkActionId").getElementaryActions().size());
        List<Action> raComplexActions = crac.getNetworkAction("complexNetworkActionId").getElementaryActions().stream().sorted(Comparator.comparing(Action::getId)).toList();
        assertInstanceOf(PhaseTapChangerTapPositionAction.class, raComplexActions.get(0));
        assertEquals("pst", ((PhaseTapChangerTapPositionAction) raComplexActions.get(0)).getTransformerId());
        assertInstanceOf(TerminalsConnectionAction.class, raComplexActions.get(1));
        assertEquals("ne1Id", ((TerminalsConnectionAction) raComplexActions.get(1)).getElementId());

        assertEquals(4, crac.getNetworkAction("complexNetworkAction2Id").getElementaryActions().size());
        List<Action> raComplex2Actions = crac.getNetworkAction("complexNetworkAction2Id").getElementaryActions().stream().sorted(Comparator.comparing(Action::getId)).toList();
        assertInstanceOf(BoundaryLineAction.class, raComplex2Actions.get(0));
        assertEquals("BL1", ((BoundaryLineAction) raComplex2Actions.get(0)).getBoundaryLineId());
        assertInstanceOf(LoadAction.class, raComplex2Actions.get(1));
        assertEquals("LD1", ((LoadAction) raComplex2Actions.get(1)).getLoadId());
        assertInstanceOf(ShuntCompensatorPositionAction.class, raComplex2Actions.get(2));
        assertEquals("SC1", ((ShuntCompensatorPositionAction) raComplex2Actions.get(2)).getShuntCompensatorId());
        assertInstanceOf(SwitchAction.class, raComplex2Actions.get(3));
        assertEquals("BR1", ((SwitchAction) raComplex2Actions.get(3)).getSwitchId());

        assertEquals(1, crac.getNetworkAction("acEmulationDeactivationId").getElementaryActions().size());
        Action hvdcAction = crac.getNetworkAction("acEmulationDeactivationId").getElementaryActions().iterator().next();
        assertInstanceOf(HvdcAction.class, hvdcAction);
        assertEquals("hvdc", ((HvdcAction) hvdcAction).getHvdcId());
        assertEquals(1, crac.getNetworkAction("acEmulationDeactivationId").getUsageRules().size());

        assertEquals(1, crac.getNetworkAction("acEmulationDeactivationId2").getElementaryActions().size());
        Action hvdcAction2 = crac.getNetworkAction("acEmulationDeactivationId2").getElementaryActions().iterator().next();
        assertInstanceOf(HvdcAction.class, hvdcAction2);
        assertEquals("hvdc2", ((HvdcAction) hvdcAction2).getHvdcId());
        assertEquals(3, crac.getNetworkAction("acEmulationDeactivationId2").getUsageRules().size());

        // check onInstant usage rule
        assertEquals(1, crac.getNetworkAction("complexNetworkActionId").getUsageRules().size());
        OnInstant onInstant = crac.getNetworkAction("complexNetworkActionId").getUsageRules().stream()
            .filter(ur -> ur instanceof OnInstant)
            .map(ur -> (OnInstant) ur)
            .findAny().orElse(null);
        assertNotNull(onInstant);
        assertEquals(preventiveInstant, onInstant.getInstant());

        // check several usage rules
        assertEquals(2, crac.getNetworkAction("pstSetpointRaId").getUsageRules().size());

        // check onContingencyState usage Rule (curative)
        OnContingencyState onContingencyState = crac.getNetworkAction("pstSetpointRaId").getUsageRules().stream()
            .filter(ur -> ur instanceof OnContingencyState)
            .map(ur -> (OnContingencyState) ur)
            .findAny().orElse(null);
        assertNotNull(onContingencyState);
        assertEquals("contingency1Id", onContingencyState.getContingency().getId());
        assertEquals(curativeInstant, onContingencyState.getInstant());

        // check automaton OnFlowConstraint usage rule
        assertEquals(1, crac.getNetworkAction("injectionSetpointRaId").getUsageRules().size());
        UsageRule injectionSetpointRaUsageRule = crac.getNetworkAction("injectionSetpointRaId").getUsageRules().iterator().next();

        assertTrue(injectionSetpointRaUsageRule instanceof OnConstraint<?>);
        OnConstraint<?> onFlowConstraint1 = (OnConstraint<?>) injectionSetpointRaUsageRule;
        assertEquals("cnec3autoId", onFlowConstraint1.getCnec().getId());
        assertTrue(onFlowConstraint1.getCnec() instanceof FlowCnec);
        assertEquals(autoInstant, onFlowConstraint1.getInstant());

        // test SwitchPair

        assertEquals(1, crac.getNetworkAction("switchPairRaId").getElementaryActions().size());
        assertTrue(crac.getNetworkAction("switchPairRaId").getElementaryActions().iterator().next() instanceof SwitchPair);

        SwitchPair switchPair = (SwitchPair) crac.getNetworkAction("switchPairRaId").getElementaryActions().iterator().next();
        assertEquals("to-open", switchPair.getSwitchToOpenId());
        assertEquals("to-close", switchPair.getSwitchToCloseId());
    }

    private static void testFlowCnecs(Crac crac, Instant preventiveInstant, Instant curativeInstant, Instant autoInstant) {
        // check that Cnecs are present
        assertNotNull(crac.getFlowCnec("cnec1prevId"));
        assertNotNull(crac.getFlowCnec("cnec1outageId"));
        assertNotNull(crac.getFlowCnec("cnec2prevId"));
        assertNotNull(crac.getFlowCnec("cnec3prevId"));
        assertNotNull(crac.getFlowCnec("cnec3autoId"));
        assertNotNull(crac.getFlowCnec("cnec3curId"));
        assertNotNull(crac.getFlowCnec("cnec4prevId"));

        // check network element
        assertEquals("ne2Id", crac.getFlowCnec("cnec3prevId").getNetworkElementId());
        assertEquals("ne4Id", crac.getFlowCnec("cnec1outageId").getNetworkElementId());

        // check instants and contingencies
        assertEquals(preventiveInstant, crac.getFlowCnec("cnec1prevId").getState().getInstant());
        assertTrue(crac.getFlowCnec("cnec1prevId").getState().getContingency().isEmpty());
        assertEquals(curativeInstant, crac.getFlowCnec("cnec3curId").getState().getInstant());
        assertEquals("contingency2Id", crac.getFlowCnec("cnec3curId").getState().getContingency().get().getId());
        assertEquals(autoInstant, crac.getFlowCnec("cnec3autoId").getState().getInstant());
        assertEquals("contingency2Id", crac.getFlowCnec("cnec3autoId").getState().getContingency().get().getId());

        // check monitored and optimized
        assertFalse(crac.getFlowCnec("cnec3prevId").isOptimized());
        assertTrue(crac.getFlowCnec("cnec3prevId").isMonitored());
        assertTrue(crac.getFlowCnec("cnec4prevId").isOptimized());
        assertTrue(crac.getFlowCnec("cnec4prevId").isMonitored());

        // check operators
        assertEquals("operator1", crac.getFlowCnec("cnec1prevId").getOperator());
        assertEquals("operator1", crac.getFlowCnec("cnec1outageId").getOperator());
        assertEquals("operator2", crac.getFlowCnec("cnec2prevId").getOperator());
        assertEquals("operator3", crac.getFlowCnec("cnec3prevId").getOperator());
        assertEquals("operator4", crac.getFlowCnec("cnec4prevId").getOperator());

        // check iMax and nominal voltage
        // iMax is never added to FlowCnec object from Crac JSON deserialization
        assertTrue(crac.getFlowCnec("cnec2prevId").getIMax(TwoSides.ONE).isEmpty());
        assertTrue(crac.getFlowCnec("cnec2prevId").getIMax(TwoSides.TWO).isEmpty());
        assertEquals(400., crac.getFlowCnec("cnec2prevId").getNominalVoltage(TwoSides.ONE), 1e-3);
        assertEquals(400., crac.getFlowCnec("cnec2prevId").getNominalVoltage(TwoSides.TWO), 1e-3);
        assertTrue(crac.getFlowCnec("cnec1prevId").getIMax(TwoSides.ONE).isEmpty());
        assertTrue(crac.getFlowCnec("cnec1prevId").getIMax(TwoSides.TWO).isEmpty());
        assertEquals(400., crac.getFlowCnec("cnec1prevId").getNominalVoltage(TwoSides.ONE), 1e-3);
        assertEquals(400., crac.getFlowCnec("cnec1prevId").getNominalVoltage(TwoSides.TWO), 1e-3);

        // check bound
        FlowCnec flowCnec1 = crac.getFlowCnec("cnec4prevId");
        assertTrue(flowCnec1.getRawLowerBound(TwoSides.ONE, Unit.MEGAWATT).isEmpty());
        assertTrue(flowCnec1.getRawLowerBound(TwoSides.TWO, Unit.MEGAWATT).isEmpty());
        assertEquals(500., flowCnec1.getRawUpperBound(TwoSides.ONE, Unit.MEGAWATT).get());
        assertTrue(flowCnec1.getRawUpperBound(TwoSides.TWO, Unit.MEGAWATT).isEmpty());

        assertTrue(flowCnec1.getRawUpperBound(TwoSides.TWO, Unit.AMPERE).isEmpty());
        assertTrue(flowCnec1.getRawUpperBound(TwoSides.ONE, Unit.AMPERE).isEmpty());
        assertTrue(flowCnec1.getRawLowerBound(TwoSides.ONE, Unit.AMPERE).isEmpty());
        assertTrue(flowCnec1.getRawLowerBound(TwoSides.TWO, Unit.AMPERE).isEmpty());

        FlowCnec flowCnec2 = crac.getFlowCnec("cnec2prevId");
        assertTrue(flowCnec2.getRawLowerBound(TwoSides.ONE, Unit.MEGAWATT).isEmpty());
        assertTrue(flowCnec2.getRawLowerBound(TwoSides.TWO, Unit.MEGAWATT).isEmpty());
        assertTrue(flowCnec2.getRawUpperBound(TwoSides.ONE, Unit.MEGAWATT).isEmpty());
        assertTrue(flowCnec2.getRawUpperBound(TwoSides.TWO, Unit.MEGAWATT).isEmpty());

        assertTrue(flowCnec2.getRawUpperBound(TwoSides.ONE, Unit.AMPERE).isEmpty());
        assertEquals(1200., flowCnec2.getRawUpperBound(TwoSides.TWO, Unit.AMPERE).get());
        assertEquals(-600., flowCnec2.getRawLowerBound(TwoSides.ONE, Unit.AMPERE).get());
        assertEquals(-800., flowCnec2.getRawLowerBound(TwoSides.TWO, Unit.AMPERE).get());
    }

    @Test
    void testImportNotJsonFile() {
        InputStream inputStream = Mockito.mock(InputStream.class);
        assertFalse(new JsonImport().exists("file.xml", inputStream));
    }

    @Test
    void testImportEmptyCrac() throws IOException {
        Network network = Mockito.mock(Network.class);
        Crac crac = Crac.read("emptyCrac.json", CracImportExportTest.class.getResourceAsStream("/emptyCrac.json"), network);
        assertNotNull(crac);

        // round-trip
        Crac roundTripCrac = implicitJsonRoundTrip(crac, network);
        assertTrue(roundTripCrac.getTimestamp().isEmpty());
        assertTrue(roundTripCrac.getContingencies().isEmpty());
        assertTrue(roundTripCrac.getRemedialActions().isEmpty());
        assertTrue(roundTripCrac.getCnecs().isEmpty());
    }

    @Test
    void testImportCracWithErrors() {
        OpenRaoException exception = assertThrows(OpenRaoException.class,
            () -> new JsonImport().exists("cracWithErrors.json", CracImportExportTest.class.getResourceAsStream("/cracWithErrors.json")));
        assertEquals("JSON file is not a valid CRAC v2.5. Reasons: " +
            "/instants/3/kind: does not have a value in the enumeration [\"PREVENTIVE\", \"OUTAGE\", \"AUTO\", \"CURATIVE\"]; " +
            "/contingencies/1/networkElementsIds/0: integer found, string expected; " +
            "/contingencies/1/networkElementsIds/1: integer found, string expected; " +
            "/contingencies/2: required property 'networkElementsIds' not found",
            exception.getMessage());
    }

    @Test
    void testImportCracWithInitialSetpoint() {
        // From version 2.8, the initial setpoint of a range action is read from the network
        OpenRaoException exception = assertThrows(OpenRaoException.class,
            () -> new JsonImport().exists("crac2.8-with-initialsetpoint.json", CracImportExportTest.class.getResourceAsStream("/crac2.8-with-initialsetpoint.json")));
        assertEquals("JSON file is not a valid CRAC v2.8. Reasons: " +
            "/hvdcRangeActions/0: property 'initialSetpoint' is not defined in the schema and the schema does not allow additional properties; " +
            "/injectionRangeActions/0: property 'initialSetpoint' is not defined in the schema and the schema does not allow additional properties; " +
            "/counterTradeRangeActions/0: property 'initialSetpoint' is not defined in the schema and the schema does not allow additional properties",
            exception.getMessage());
    }

    @Test
    void testImportCracWithBadFieldsOrderForFlowCnec() {
        // "networkElementId" must be declared before "thresholds"
        CracCreationContext cracCreationContext = new JsonImport().importData(
            CracImportExportTest.class.getResourceAsStream("/crac2.8-with-wrong-order-for-flow-cnec.json"),
            new CracCreationParameters(),
            NetworkImportsUtil.createNetworkForJsonRetrocompatibilityTest(0.0)
        );
        assertEquals(1, cracCreationContext.getCreationReport().getReport().size());
        assertEquals("[ERROR] Cannot deserialize thresholds before networkElementId for FlowCNECs.",
            cracCreationContext.getCreationReport().getReport().get(0));
    }

    @Test
    void testImportInjectionRangeActionWithDisconnectedGenerator() throws IOException {
        Logger logger = (Logger) LoggerFactory.getLogger(RaoBusinessWarns.class);
        ListAppender<ILoggingEvent> listAppender = new ListAppender<>();
        listAppender.start();
        logger.addAppender(listAppender);

        List<ILoggingEvent> logsList = listAppender.list;

        Network network = Network.read(
            "3Nodes_FFR3AA1_disconnected.xiidm",
            getClass().getResourceAsStream("/3Nodes_FFR3AA1_disconnected.xiidm")
        );
        Crac crac = Crac.read(
            "crac-2-redispatching-actions.json",
            getClass().getResourceAsStream("/crac-2-redispatching-actions.json"),
            network
        );

        assertEquals(1, crac.getInjectionRangeActions().size());

        Set<String> ids = crac.getInjectionRangeActions().stream()
            .map(InjectionRangeAction::getId)
            .collect(Collectors.toSet());
        assertTrue(ids.contains("redispatchingActionFR1"));

        logsList.sort(Comparator.comparing(ILoggingEvent::getMessage));
        assertEquals(1, logsList.size());
        assertEquals("The injection range action redispatchingActionFR3 will not be imported because it uses disconnected generator(s)/load(s): FFR3AA1 _generator.",
            logsList.get(0).getFormattedMessage());
    }

    @Test
    void testNoPreventiveCnecOrRemedialAction() throws IOException {
        // Check that even if the CRAC does not contain any preventive CNEC or RA, a preventive state is still created.
        Network network = Network.read(
            "3Nodes_FFR3AA1_disconnected.xiidm",
            getClass().getResourceAsStream("/3Nodes_FFR3AA1_disconnected.xiidm")
        );
        Crac crac = Crac.read(
            "crac_no_preventive.json",
            getClass().getResourceAsStream("/crac_no_preventive.json"),
            network
        );
        assertNotNull(crac.getPreventiveState());
    }

    @Test
    void testPercentImaxThreshold() {
        CracCreationContext cracCreationContext = new JsonImport().importData(
            CracImportExportTest.class.getResourceAsStream("/crac_percent_imax_threshold.json"),
            new CracCreationParameters(),
            Network.read(
                "3Nodes_FFR3AA1_disconnected.xiidm",
                getClass().getResourceAsStream("/3Nodes_FFR3AA1_disconnected.xiidm")
            )
        );
        assertEquals(1, cracCreationContext.getCreationReport().getReport().size());
        assertEquals("[ERROR] PERCENT_IMAX thresholds are no longer supported in CRAC JSON format since CRAC version 2.13",
            cracCreationContext.getCreationReport().getReport().get(0));
    }

    @Test
    void testTwoThresholdOnSameSide() {
        // Check that two min thresholds (one in megawatt, one in ampere) defined on same side is not allowed
        CracCreationContext cracCreationContext = new JsonImport().importData(
            CracImportExportTest.class.getResourceAsStream("/crac_two_min_side_one.json"),
            new CracCreationParameters(),
            Network.read(
                "3Nodes_FFR3AA1_disconnected.xiidm",
                getClass().getResourceAsStream("/3Nodes_FFR3AA1_disconnected.xiidm")
            )
        );
        assertEquals(1, cracCreationContext.getCreationReport().getReport().size());
        assertEquals("[ERROR] Min threshold can only be defined once for side ONE since CRAC v2.13",
            cracCreationContext.getCreationReport().getReport().get(0));

        // Check that two max thresholds (one in megawatt, one in ampere) defined on same side is not allowed
        cracCreationContext = new JsonImport().importData(
            CracImportExportTest.class.getResourceAsStream("/crac_two_max_side_two.json"),
            new CracCreationParameters(),
            Network.read(
                "3Nodes_FFR3AA1_disconnected.xiidm",
                getClass().getResourceAsStream("/3Nodes_FFR3AA1_disconnected.xiidm")
            )
        );
        assertEquals(1, cracCreationContext.getCreationReport().getReport().size());
        assertEquals("[ERROR] Max threshold can only be defined once for side TWO since CRAC v2.13",
            cracCreationContext.getCreationReport().getReport().get(0));

        // Check that two thresholds (one max in megawatt, one min in ampere) defined on same side is allowed
        cracCreationContext = new JsonImport().importData(
            CracImportExportTest.class.getResourceAsStream("/crac_min_max_same_side_diff_unit.json"),
            new CracCreationParameters(),
            Network.read(
                "3Nodes_FFR3AA1_disconnected.xiidm",
                getClass().getResourceAsStream("/3Nodes_FFR3AA1_disconnected.xiidm")
            )
        );

        assertEquals(0, cracCreationContext.getCreationReport().getReport().size());
    }

    @ParameterizedTest
    @CsvSource({
        "crac_angle_two_max.json, Max",
        "crac_voltage_two_max.json, Max",
        "crac_angle_two_min.json, Min",
        "crac_voltage_two_min.json, Min"
    })
    void testSameLimitTwiceCnec(String cracFile, String bound) {
        CracCreationContext cracCreationContext = new JsonImport().importData(
            CracImportExportTest.class.getResourceAsStream("/" + cracFile),
            new CracCreationParameters(),
            Network.read(
                "3Nodes_FFR3AA1_disconnected.xiidm",
                getClass().getResourceAsStream("/3Nodes_FFR3AA1_disconnected.xiidm")
            )
        );

        assertEquals(1, cracCreationContext.getCreationReport().getReport().size());
        assertEquals(
            "[ERROR] " + bound + " threshold can only be defined once since CRAC v2.13",
            cracCreationContext.getCreationReport().getReport().get(0)
        );
    }

}
