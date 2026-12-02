/*
 * Copyright (c) 2021, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.io.json;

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
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.Instant;
import com.powsybl.openrao.data.crac.api.InstantKind;
import com.powsybl.openrao.data.crac.api.RaUsageLimits;
import com.powsybl.openrao.data.crac.api.RemedialAction;
import com.powsybl.openrao.data.crac.api.cnec.AngleCnec;
import com.powsybl.openrao.data.crac.api.cnec.FlowCnec;
import com.powsybl.openrao.data.crac.api.cnec.VoltageCnec;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.api.networkaction.SwitchPair;
import com.powsybl.openrao.data.crac.api.parameters.CracCreationParameters;
import com.powsybl.openrao.data.crac.api.range.RangeType;
import com.powsybl.openrao.data.crac.api.range.StandardRange;
import com.powsybl.openrao.data.crac.api.range.TapRange;
import com.powsybl.openrao.data.crac.api.rangeaction.CounterTradeRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.RedispatchingRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.VariationDirection;
import com.powsybl.openrao.data.crac.api.usagerule.OnConstraint;
import com.powsybl.openrao.data.crac.api.usagerule.OnContingencyState;
import com.powsybl.openrao.data.crac.api.usagerule.OnFlowConstraintInCountry;
import com.powsybl.openrao.data.crac.api.usagerule.OnInstant;
import com.powsybl.openrao.data.crac.api.usagerule.UsageRule;
import com.powsybl.openrao.data.crac.impl.utils.NetworkImportsUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.InputStream;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Baptiste Seguinot {@literal <baptiste.seguinot at rte-france.com>}
 * @author Peter Mitri {@literal <peter.mitri at rte-france.com>}
 */
class JsonRetrocompatibilityTest {

    /*
    The goal of this test class is to ensure that former JSON CRAC files are still
    importable, even when modifications are brought to the JSON importer.
     */

    /*
    CARE: the existing json file used in this test case SHOULD NOT BE MODIFIED. If
    the current tests do not pass, it means that formerly generated JSON CRAC will
    not be compatible anymore with the next version of open-rao -> This is NOT
    desirable.

    Instead, we need to ensure that the JSON CRAC files used in this class can still
    be imported as is. Using versioning of the importer if needed.
     */

    private Network network;

    @BeforeEach
    public void setUp() {
        network = NetworkImportsUtil.createNetworkForJsonRetrocompatibilityTest(0.0);
    }

    @Test
    void testFormat() {
        assertEquals("JSON", new JsonImport().getFormat());
    }

    @Test
    void testNoNetworkProvided() {
        JsonImport jsonImport = new JsonImport();
        OpenRaoException exception;
        try (InputStream inputStream = getClass().getResourceAsStream("/retrocompatibility/v2/crac-v2.5.json")) {
            CracCreationParameters cracCreationParameters = CracCreationParameters.load();
            exception = assertThrows(OpenRaoException.class, () -> jsonImport.importData(inputStream, cracCreationParameters, null));
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        assertEquals("Network object is null but it is needed to map contingency's elements", exception.getMessage());
    }

    @Test
    void importV1Point0Test() throws IOException {

        // JSON file of open-rao v3.4.3
        String cracFilePath = "/retrocompatibility/v1/crac-v1.0.json";
        InputStream cracFile = getClass().getResourceAsStream(cracFilePath);

        Crac crac = Crac.read(cracFilePath, cracFile, network);

        assertEquals(2, crac.getContingencies().size());
        assertEquals(7, crac.getFlowCnecs().size());
        assertEquals(3, crac.getNetworkActions().size());
        assertEquals(2, crac.getPstRangeActions().size());
        assertEquals(2, crac.getHvdcRangeActions().size());
        testContentOfV1Point0Crac(crac);
    }

    @Test
    void importV1Point1Test() throws IOException {

        // JSON file of open-rao v3.5
        // addition of switch pairs
        String cracFilePath = "/retrocompatibility/v1/crac-v1.1.json";
        InputStream cracFile = getClass().getResourceAsStream(cracFilePath);

        Crac crac = Crac.read(cracFilePath, cracFile, network);

        assertEquals(2, crac.getContingencies().size());
        assertEquals(7, crac.getFlowCnecs().size());
        assertEquals(4, crac.getNetworkActions().size());
        assertEquals(2, crac.getPstRangeActions().size());
        assertEquals(2, crac.getHvdcRangeActions().size());
        testContentOfV1Point1Crac(crac);
    }

    @Test
    void importV1Point2Test() throws IOException {

        // JSON file of open-rao v3.6
        // addition of injection range action
        String cracFilePath = "/retrocompatibility/v1/crac-v1.2.json";
        InputStream cracFile = getClass().getResourceAsStream(cracFilePath);

        Crac crac = Crac.read(cracFilePath, cracFile, network);

        assertEquals(2, crac.getContingencies().size());
        assertEquals(7, crac.getFlowCnecs().size());
        assertEquals(4, crac.getNetworkActions().size());
        assertEquals(2, crac.getPstRangeActions().size());
        assertEquals(2, crac.getHvdcRangeActions().size());
        assertEquals(1, crac.getInjectionRangeActions().size());
        testContentOfV1Point2Crac(crac);
    }

    @Test
    void importV1Point3Test() throws IOException {

        // JSON file of open-rao v3.9
        // addition of initial setpoints for InjectionRangeActions and HvdcRangeActions
        String cracFilePath = "/retrocompatibility/v1/crac-v1.3.json";
        InputStream cracFile = getClass().getResourceAsStream(cracFilePath);

        Crac crac = Crac.read(cracFilePath, cracFile, network);

        assertEquals(2, crac.getContingencies().size());
        assertEquals(7, crac.getFlowCnecs().size());
        assertEquals(4, crac.getNetworkActions().size());
        assertEquals(2, crac.getPstRangeActions().size());
        assertEquals(2, crac.getHvdcRangeActions().size());
        assertEquals(1, crac.getInjectionRangeActions().size());
        testContentOfV1Point3Crac(crac);
    }

    @Test
    void importV1Point4Test() throws IOException {

        // JSON file of open-rao v4.0
        // addition of angle cnecs
        String cracFilePath = "/retrocompatibility/v1/crac-v1.4.json";
        InputStream cracFile = getClass().getResourceAsStream(cracFilePath);

        Crac crac = Crac.read(cracFilePath, cracFile, network);

        assertEquals(2, crac.getContingencies().size());
        assertEquals(7, crac.getFlowCnecs().size());
        assertEquals(1, crac.getAngleCnecs().size());
        assertEquals(4, crac.getNetworkActions().size());
        assertEquals(3, crac.getPstRangeActions().size());
        assertEquals(2, crac.getHvdcRangeActions().size());
        assertEquals(1, crac.getInjectionRangeActions().size());
        testContentOfV1Point4Crac(crac);
    }

    @Test
    void importV1Point5Test() throws IOException {

        // JSON file of open-rao v4.1
        // addition of voltage cnecs
        String cracFilePath = "/retrocompatibility/v1/crac-v1.5.json";
        InputStream cracFile = getClass().getResourceAsStream(cracFilePath);

        Crac crac = Crac.read(cracFilePath, cracFile, network);

        assertEquals(2, crac.getContingencies().size());
        assertEquals(7, crac.getFlowCnecs().size());
        assertEquals(1, crac.getAngleCnecs().size());
        assertEquals(1, crac.getVoltageCnecs().size());
        assertEquals(4, crac.getNetworkActions().size());
        assertEquals(3, crac.getPstRangeActions().size());
        assertEquals(2, crac.getHvdcRangeActions().size());
        assertEquals(1, crac.getInjectionRangeActions().size());
        testContentOfV1Point5Crac(crac);
    }

    @Test
    void importV1Point6Test() throws IOException {

        // renaming usage rules
        // Branch threshold rule no longer handled
        String cracFilePath = "/retrocompatibility/v1/crac-v1.6.json";
        InputStream cracFile = getClass().getResourceAsStream(cracFilePath);

        Crac crac = Crac.read(cracFilePath, cracFile, network);

        assertEquals(2, crac.getContingencies().size());
        assertEquals(7, crac.getFlowCnecs().size());
        assertEquals(1, crac.getAngleCnecs().size());
        assertEquals(1, crac.getVoltageCnecs().size());
        assertEquals(4, crac.getNetworkActions().size());
        assertEquals(3, crac.getPstRangeActions().size());
        assertEquals(2, crac.getHvdcRangeActions().size());
        assertEquals(1, crac.getInjectionRangeActions().size());
        testContentOfV1Point6Crac(crac);
    }

    @Test
    void importV1Point7Test() throws IOException {

        // renaming usage rules
        // Branch threshold rule no longer handled
        String cracFilePath = "/retrocompatibility/v1/crac-v1.7.json";
        InputStream cracFile = getClass().getResourceAsStream(cracFilePath);

        Crac crac = Crac.read(cracFilePath, cracFile, network);

        assertEquals(2, crac.getContingencies().size());
        assertEquals(7, crac.getFlowCnecs().size());
        assertEquals(1, crac.getAngleCnecs().size());
        assertEquals(1, crac.getVoltageCnecs().size());
        assertEquals(4, crac.getNetworkActions().size());
        assertEquals(4, crac.getPstRangeActions().size());
        assertEquals(2, crac.getHvdcRangeActions().size());
        assertEquals(1, crac.getInjectionRangeActions().size());
        testContentOfV1Point7Crac(crac);
    }

    @Test
    void importV1Point8Test() throws IOException {

        // renaming usage rules
        // Branch threshold rule no longer handled
        String cracFilePath = "/retrocompatibility/v1/crac-v1.8.json";
        InputStream cracFile = getClass().getResourceAsStream(cracFilePath);

        Crac crac = Crac.read(cracFilePath, cracFile, network);

        assertEquals(2, crac.getContingencies().size());
        assertEquals(7, crac.getFlowCnecs().size());
        assertEquals(1, crac.getAngleCnecs().size());
        assertEquals(1, crac.getVoltageCnecs().size());
        assertEquals(4, crac.getNetworkActions().size());
        assertEquals(4, crac.getPstRangeActions().size());
        assertEquals(2, crac.getHvdcRangeActions().size());
        assertEquals(1, crac.getInjectionRangeActions().size());
        testContentOfV1Point8Crac(crac);
    }

    @Test
    void importV1Point9Test() throws IOException {
        // Add support for CounterTrade remedial actions
        String cracFilePath = "/retrocompatibility/v1/crac-v1.9.json";
        InputStream cracFile = getClass().getResourceAsStream(cracFilePath);

        Crac crac = Crac.read(cracFilePath, cracFile, network);

        assertEquals(2, crac.getContingencies().size());
        assertEquals(7, crac.getFlowCnecs().size());
        assertEquals(1, crac.getAngleCnecs().size());
        assertEquals(1, crac.getVoltageCnecs().size());
        assertEquals(4, crac.getNetworkActions().size());
        assertEquals(4, crac.getPstRangeActions().size());
        assertEquals(2, crac.getHvdcRangeActions().size());
        assertEquals(1, crac.getInjectionRangeActions().size());
        assertEquals(1, crac.getCounterTradeRangeActions().size());
        testContentOfV1Point9Crac(crac);
    }

    @Test
    void importV2Point0Test() throws IOException {
        // Add support for user-defined Instants
        String cracFilePath = "/retrocompatibility/v2/crac-v2.0.json";
        InputStream cracFile = getClass().getResourceAsStream(cracFilePath);

        Crac crac = Crac.read(cracFilePath, cracFile, network);
        assertEquals(4, crac.getNetworkActions().size());
        testContentOfV2Point0Crac(crac);
    }

    @Test
    void importV2Point1Test() throws IOException {
        // Add support for CNECs' borders and relative-to-previous-time-step ranges for PSTs
        String cracFilePath = "/retrocompatibility/v2/crac-v2.1.json";
        InputStream cracFile = getClass().getResourceAsStream(cracFilePath);

        Crac crac = Crac.read(cracFilePath, cracFile, network);
        testContentOfV2Point1Crac(crac);
    }

    @Test
    void importV2Point2Test() throws IOException {
        // Add support for CNECs' borders and relative-to-previous-time-step ranges for PSTs
        String cracFilePath = "/retrocompatibility/v2/crac-v2.2.json";
        InputStream cracFile = getClass().getResourceAsStream(cracFilePath);

        Crac crac = Crac.read(cracFilePath, cracFile, network);
        assertEquals(6, crac.getNetworkActions().size());
        testContentOfV2Point2Crac(crac);
    }

    @Test
    void importV2Point3Test() throws IOException {
        // Add support for unified onConstraint usage rules
        String cracFilePath = "/retrocompatibility/v2/crac-v2.3.json";
        InputStream cracFile = getClass().getResourceAsStream(cracFilePath);

        Crac crac = Crac.read(cracFilePath, cracFile, network);
        assertEquals(6, crac.getNetworkActions().size());
        testContentOfV2Point3Crac(crac);
    }

    @Test
    void importV2Point4Test() throws IOException {
        // Add support for contingency in OnFlowConstraintInCountry
        // Side left/right replaced by one/two (from powsybl-core)
        String cracFilePath = "/retrocompatibility/v2/crac-v2.4.json";
        InputStream cracFile = getClass().getResourceAsStream(cracFilePath);

        Crac crac = Crac.read(cracFilePath, cracFile, network);
        assertEquals(7, crac.getNetworkActions().size());
        testContentOfV2Point4Crac(crac);
    }

    @Test
    void importV2Point5Test() throws IOException {
        // ElementaryAction are now Action from powsybl-core (more different types and fields name changes)
        String cracFilePath = "/retrocompatibility/v2/crac-v2.5.json";
        InputStream cracFile = getClass().getResourceAsStream(cracFilePath);

        Crac crac = Crac.read(cracFilePath, cracFile, network);
        assertEquals(7, crac.getNetworkActions().size());
        testContentOfV2Point5Crac(crac);
    }

    @Test
    void importV2Point6Test() throws IOException {
        String cracFilePath = "/retrocompatibility/v2/crac-v2.6.json";
        InputStream cracFile = getClass().getResourceAsStream(cracFilePath);

        Crac crac = Crac.read(cracFilePath, cracFile, network);
        assertEquals(7, crac.getNetworkActions().size());
        assertTrue(crac.getTimestamp().isEmpty());
        testContentOfV2Point6Crac(crac);
    }

    @Test
    void importV2Point7Test() throws IOException {
        // added timestamp to crac
        // removed initial tap and conversion map from pst range actions
        String cracFilePath = "/retrocompatibility/v2/crac-v2.7.json";
        InputStream cracFile = getClass().getResourceAsStream(cracFilePath);

        Crac crac = Crac.read(cracFilePath, cracFile, network);
        assertEquals(7, crac.getNetworkActions().size());
        testContentOfV2Point7Crac(crac);
    }

    @Test
    void importV2Point8Test() throws IOException {
        // removed initialSetPoint field for range action (hvdc, injection, counter trade range action) and iMax from FlowCNECs
        String cracFilePath = "/retrocompatibility/v2/crac-v2.8.json";
        InputStream cracFile = getClass().getResourceAsStream(cracFilePath);

        Crac crac = Crac.read(cracFilePath, cracFile, network);
        assertEquals(7, crac.getNetworkActions().size());
        testContentOfV2Point8Crac(crac);
    }

    @Test
    void importV2Point9Test() throws IOException {
        // added acEmulationDeactivationActions
        String cracFilePath = "/retrocompatibility/v2/crac-v2.9.json";
        InputStream cracFile = getClass().getResourceAsStream(cracFilePath);

        Crac crac = Crac.read(cracFilePath, cracFile, network);
        testContentOfV2Point9Crac(crac);
    }

    @Test
    void importV2Point10Test() throws IOException {
        // added more flexibility on range types of non tap ranges
        String cracFilePath = "/retrocompatibility/v2/crac-v2.10.json";
        InputStream cracFile = getClass().getResourceAsStream(cracFilePath);

        Crac crac = Crac.read(cracFilePath, cracFile, network);
        testContentOfV2Point10Crac(crac);
    }

    @Test
    void importV2Point10WithMaxTso() throws IOException {
        // max tso has been removed from the crac, so this case will not pass validation
        String cracFilePath = "/crac2.10-with_maxtso.json";
        InputStream cracFile = getClass().getResourceAsStream(cracFilePath);

        OpenRaoException exception = assertThrows(OpenRaoException.class, () -> Crac.read(cracFilePath, cracFile, network));
        assertEquals("JSON file is not a valid CRAC v2.10. Reasons: /ra-usage-limits-per-instant/0: " +
                         "property 'max-tso' is not defined in the schema and the schema does not allow additional properties",
                     exception.getMessage());
    }

    @Test
    void importV2Point11Test() throws IOException {
        String cracFilePath = "/retrocompatibility/v2/crac-v2.11.json";
        InputStream cracFile = getClass().getResourceAsStream(cracFilePath);

        Crac crac = Crac.read(cracFilePath, cracFile, network);
        testContentOfV2Point11Crac(crac);
    }

    @Test
    void importV2Point12Test() throws IOException {
        // removal of counter-trade actions' exportingArea and importingArea, replaced by connectedAreas
        String cracFilePath = "/retrocompatibility/v2/crac-v2.12.json";
        InputStream cracFile = getClass().getResourceAsStream(cracFilePath);

        Crac crac = Crac.read(cracFilePath, cracFile, network);
        testContentOfV2Point12Crac(crac);
    }

    @Test
    void importV2Point13Test() throws IOException {
        String cracFilePath = "/retrocompatibility/v2/crac-v2.13.json";
        InputStream cracFile = getClass().getResourceAsStream(cracFilePath);

        Crac crac = Crac.read(cracFilePath, cracFile, network);
        testContentOfV2Point13Crac(crac);
    }

    @Test
    void importV2Point14Test() throws IOException {
        String cracFilePath = "/retrocompatibility/v2/crac-v2.14.json";
        InputStream cracFile = getClass().getResourceAsStream(cracFilePath);

        Crac crac = Crac.read(cracFilePath, cracFile, network);
        testContentOfV2Point14Crac(crac);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "/retrocompatibility/v1/crac-v1.9.json", "/retrocompatibility/v2/crac-v2.0.json", "/retrocompatibility/v2/crac-v2.1.json",
        "/retrocompatibility/v2/crac-v2.2.json", "/retrocompatibility/v2/crac-v2.3.json", "/retrocompatibility/v2/crac-v2.4.json",
        "/retrocompatibility/v2/crac-v2.5.json", "/retrocompatibility/v2/crac-v2.6.json", "/retrocompatibility/v2/crac-v2.7.json",
        "/retrocompatibility/v2/crac-v2.8.json", "/retrocompatibility/v2/crac-v2.9.json", "/retrocompatibility/v2/crac-v2.10.json",
        "/retrocompatibility/v2/crac-v2.11.json"
    })
    void importCounterTradeRangeActionBeforeV2Point12Test(String cracFilePath) throws IOException {
        // exporting area becomes the area and importing area becomes a connected area
        InputStream cracFile = getClass().getResourceAsStream(cracFilePath);

        Crac crac = Crac.read(cracFilePath, cracFile, network);
        CounterTradeRangeAction counterTradeRangeAction = crac.getCounterTradeRangeAction("counterTradeRange1Id");
        assertEquals("FR", counterTradeRangeAction.getAreaId());
        // only the importing area DE is a connected area, BE is not added although it shares a border with FR in the network
        assertEquals(1, counterTradeRangeAction.getConnectedAreas().size());
        assertEquals("DE", counterTradeRangeAction.getConnectedAreas().get(0).getAreaId());
        assertTrue(counterTradeRangeAction.getConnectedAreas().get(0).getBorderRanges().isEmpty());
    }

    private void testContentOfV1Point0Crac(Crac crac) {
        Instant preventiveInstant = crac.getInstant("preventive");
        Instant autoInstant = crac.getInstant("auto");
        Instant curativeInstant = crac.getInstant("curative");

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
        assertEquals(400., crac.getFlowCnec("cnec2prevId").getNominalVoltage(TwoSides.ONE), 1e-3);
        assertEquals(400., crac.getFlowCnec("cnec2prevId").getNominalVoltage(TwoSides.TWO), 1e-3);
        assertEquals(400., crac.getFlowCnec("cnec1prevId").getNominalVoltage(TwoSides.ONE), 1e-3);
        assertEquals(400., crac.getFlowCnec("cnec1prevId").getNominalVoltage(TwoSides.TWO), 1e-3);

        // check threshold

        FlowCnec flowCnec1 = crac.getFlowCnec("cnec4prevId");
        assertTrue(flowCnec1.getRawLowerBound(TwoSides.ONE, Unit.MEGAWATT).isEmpty());
        assertTrue(flowCnec1.getRawLowerBound(TwoSides.TWO, Unit.MEGAWATT).isEmpty());
        assertEquals(500., flowCnec1.getRawUpperBound(TwoSides.ONE, Unit.MEGAWATT).get());
        assertTrue(flowCnec1.getRawUpperBound(TwoSides.TWO, Unit.MEGAWATT).isEmpty());

        assertTrue(flowCnec1.getRawUpperBound(TwoSides.TWO, Unit.AMPERE).isEmpty());
        assertTrue(flowCnec1.getRawUpperBound(TwoSides.ONE, Unit.AMPERE).isEmpty());
        assertTrue(flowCnec1.getRawLowerBound(TwoSides.ONE, Unit.AMPERE).isEmpty());
        assertTrue(flowCnec1.getRawLowerBound(TwoSides.TWO, Unit.AMPERE).isEmpty());

        // lowerbound = max(-800,-800,-0.3*2000)
        assertEquals(-600, crac.getFlowCnec("cnec2prevId").getRawLowerBound(TwoSides.ONE, Unit.AMPERE).get());

        // nominalV is the same on both sides so the threshold can either be defined on side ONE or TWO
        assertTrue(
            crac.getFlowCnec("cnec2prevId").getRawUpperBound(TwoSides.ONE, Unit.AMPERE)
                .filter(bound -> bound.equals(1200.))
                .isPresent()
                || crac.getFlowCnec("cnec2prevId").getRawUpperBound(TwoSides.TWO, Unit.AMPERE)
                .filter(bound -> bound.equals(1200.))
                .isPresent()
        );

        // ---------------------------
        // --- test NetworkActions ---
        // ---------------------------

        // check that NetworkAction are present
        assertNotNull(crac.getNetworkAction("pstSetpointRaId"));
        assertNotNull(crac.getNetworkAction("injectionSetpointRaId"));
        assertNotNull(crac.getNetworkAction("complexNetworkActionId"));

        // check elementaryActions
        assertEquals(1, crac.getNetworkAction("pstSetpointRaId").getElementaryActions().size());
        assertTrue(crac.getNetworkAction("pstSetpointRaId").getElementaryActions().iterator().next() instanceof PhaseTapChangerTapPositionAction);
        assertEquals(1, crac.getNetworkAction("injectionSetpointRaId").getElementaryActions().size());
        assertTrue(crac.getNetworkAction("injectionSetpointRaId").getElementaryActions().iterator().next() instanceof GeneratorAction);
        assertEquals(2, crac.getNetworkAction("complexNetworkActionId").getElementaryActions().size());

        // check onInstant usage rule
        assertEquals(1, crac.getNetworkAction("complexNetworkActionId").getUsageRules().size());
        UsageRule complexNetworkActionUsageRule = crac.getNetworkAction("complexNetworkActionId").getUsageRules().iterator().next();

        assertTrue(complexNetworkActionUsageRule instanceof OnInstant);
        OnInstant onInstant = (OnInstant) complexNetworkActionUsageRule;
        assertEquals(preventiveInstant, onInstant.getInstant());

        // check several usage rules
        assertEquals(2, crac.getNetworkAction("pstSetpointRaId").getUsageRules().size());

        // check onContingencyState usage Rule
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

        // ----------------------------
        // --- test PstRangeActions ---
        // ----------------------------

        // check that RangeActions are present
        assertNotNull(crac.getRangeAction("pstRange1Id"));
        assertNotNull(crac.getRangeAction("pstRange2Id"));

        // check groupId
        assertTrue(crac.getRangeAction("pstRange1Id").getGroupId().isEmpty());
        assertEquals("group-1-pst", crac.getRangeAction("pstRange2Id").getGroupId().orElseThrow());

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

        // -----------------------------
        // --- test HvdcRangeActions ---
        // -----------------------------

        assertNotNull(crac.getRangeAction("hvdcRange1Id"));
        assertNotNull(crac.getRangeAction("hvdcRange2Id"));

        // check groupId
        assertTrue(crac.getRangeAction("hvdcRange1Id").getGroupId().isEmpty());
        assertEquals("group-1-hvdc", crac.getRangeAction("hvdcRange2Id").getGroupId().orElseThrow());

        // check preventive OnFlowConstraint usage rule
        assertEquals(1, crac.getHvdcRangeAction("hvdcRange2Id").getUsageRules().size());
        UsageRule hvdcRange2UsageRule = crac.getHvdcRangeAction("hvdcRange2Id").getUsageRules().iterator().next();

        assertTrue(hvdcRange2UsageRule instanceof OnConstraint<?>);
        OnConstraint<?> onFlowConstraint3 = (OnConstraint<?>) hvdcRange2UsageRule;
        assertEquals(preventiveInstant, onFlowConstraint3.getInstant());
        assertSame(crac.getCnec("cnec3curId"), onFlowConstraint3.getCnec());
        assertTrue(onFlowConstraint3.getCnec() instanceof FlowCnec);

        // check Hvdc range
        assertEquals(1, crac.getHvdcRangeAction("hvdcRange1Id").getRanges().size());
        StandardRange hvdcRange = crac.getHvdcRangeAction("hvdcRange1Id").getRanges().get(0);
        assertEquals(-1000, hvdcRange.getMin(), 1e-3);
        assertEquals(1000, hvdcRange.getMax(), 1e-3);
        assertEquals(Unit.MEGAWATT, hvdcRange.getUnit());

        // check usage rules
        assertEquals(4, (int) crac.getRemedialActions().stream().map(RemedialAction::getUsageRules).flatMap(Set::stream).filter(OnInstant.class::isInstance).count());
    }

    void testContentOfV1Point1Crac(Crac crac) {

        testContentOfV1Point0Crac(crac);

        // test SwitchPair
        assertNotNull(crac.getNetworkAction("switchPairRaId"));

        assertEquals(1, crac.getNetworkAction("switchPairRaId").getElementaryActions().size());
        assertTrue(crac.getNetworkAction("switchPairRaId").getElementaryActions().iterator().next() instanceof SwitchPair);

        SwitchPair switchPair = (SwitchPair) crac.getNetworkAction("switchPairRaId").getElementaryActions().iterator().next();
        assertEquals("to-open", switchPair.getSwitchToOpenId());
        assertEquals("to-close", switchPair.getSwitchToCloseId());
    }

    void testContentOfV1Point2Crac(Crac crac) {

        testContentOfV1Point1Crac(crac);

        // test injection range action
        assertNotNull(crac.getInjectionRangeAction("injectionRange1Id"));

        assertEquals("injectionRange1Name", crac.getInjectionRangeAction("injectionRange1Id").getName());
        assertNull(crac.getInjectionRangeAction("injectionRange1Id").getOperator());
        assertTrue(crac.getInjectionRangeAction("injectionRange1Id").getGroupId().isEmpty());
        Map<String, Double> networkElementAndKeys = crac.getInjectionRangeAction("injectionRange1Id").getInjectionDistributionKeysIds();
        assertEquals(2, networkElementAndKeys.size());
        assertEquals(1., networkElementAndKeys.get("generator1Id"), 1e-3);
        assertEquals(-1., networkElementAndKeys.get("generator2Id"), 1e-3);
        assertEquals(2, crac.getInjectionRangeAction("injectionRange1Id").getRanges().size());

        // check usage rules
        assertEquals(3, (int) crac.getRemedialActions().stream()
            .map(RemedialAction::getUsageRules)
            .flatMap(Set::stream)
            .filter(OnContingencyState.class::isInstance)
            .count());
        assertEquals(3, (int) crac.getRemedialActions().stream()
            .map(RemedialAction::getUsageRules)
            .flatMap(Set::stream)
            .filter(OnConstraint.class::isInstance)
            .filter(oc -> ((OnConstraint<?>) oc).getCnec() instanceof FlowCnec)
            .count());
    }

    void testContentOfV1Point3Crac(Crac crac) {

        testContentOfV1Point2Crac(crac);

        assertEquals(100, crac.getHvdcRangeAction("hvdcRange1Id").getInitialSetpoint(), 1e-3);
        assertEquals(-100, crac.getHvdcRangeAction("hvdcRange2Id").getInitialSetpoint(), 1e-3);
        assertEquals(50, crac.getInjectionRangeAction("injectionRange1Id").getInitialSetpoint(), 1e-3);
    }

    void testContentOfV1Point4Crac(Crac crac) {
        Instant curativeInstant = crac.getInstant("curative");

        testContentOfV1Point3Crac(crac);

        // test angle cnec
        AngleCnec angleCnec = crac.getAngleCnec("angleCnecId");
        assertNotNull(angleCnec);

        assertEquals("eneId", angleCnec.getExportingNetworkElementId());
        assertEquals("ineId", angleCnec.getImportingNetworkElementId());
        assertEquals(curativeInstant, angleCnec.getState().getInstant());
        assertEquals("contingency1Id", angleCnec.getState().getContingency().get().getId());
        assertFalse(angleCnec.isOptimized());
        assertTrue(angleCnec.isMonitored());
        assertEquals("operator1", angleCnec.getOperator());
        assertFalse(angleCnec.getUpperBound(Unit.DEGREE).isPresent());
        assertTrue(angleCnec.getLowerBound(Unit.DEGREE).isPresent());
        assertEquals(-100., angleCnec.getLowerBound(Unit.DEGREE).get(), 1e-3);

        //test onAngleCnec range action
        RangeAction rangeAction = crac.getRangeAction("pstRange3Id");
        assertEquals(1, rangeAction.getUsageRules().size());
        UsageRule pstRange3UsageRule = crac.getRangeAction("pstRange3Id").getUsageRules().iterator().next();

        assertTrue(pstRange3UsageRule instanceof OnConstraint<?>);
        OnConstraint<?> onAngleConstraint = (OnConstraint<?>) pstRange3UsageRule;
        assertEquals("angleCnecId", onAngleConstraint.getCnec().getId());
        assertTrue(onAngleConstraint.getCnec() instanceof AngleCnec);
        assertEquals(curativeInstant, onAngleConstraint.getInstant());

        // check usage rules
        assertEquals(1, (int) crac.getRemedialActions().stream()
            .map(RemedialAction::getUsageRules)
            .flatMap(Set::stream)
            .filter(OnConstraint.class::isInstance)
            .filter(oc -> ((OnConstraint<?>) oc).getCnec() instanceof AngleCnec)
            .count());
    }

    void testContentOfV1Point5Crac(Crac crac) {
        Instant curativeInstant = crac.getInstant("curative");

        testContentOfV1Point4Crac(crac);

        // test voltage cnec
        VoltageCnec voltageCnec = crac.getVoltageCnec("voltageCnecId");
        assertNotNull(voltageCnec);

        assertEquals("voltageCnecNeId", voltageCnec.getNetworkElementId());
        assertEquals(curativeInstant, voltageCnec.getState().getInstant());
        assertEquals("contingency1Id", voltageCnec.getState().getContingency().get().getId());
        assertFalse(voltageCnec.isOptimized());
        assertTrue(voltageCnec.isMonitored());
        assertEquals("operator1", voltageCnec.getOperator());
        assertTrue(voltageCnec.getLowerBound(Unit.KILOVOLT).isPresent());
        assertFalse(voltageCnec.getUpperBound(Unit.KILOVOLT).isPresent());
        assertEquals(380., voltageCnec.getLowerBound(Unit.KILOVOLT).get(), 1e-3);
    }

    void testContentOfV1Point6Crac(Crac crac) {

        testContentOfV1Point5Crac(crac);
        // test usage rules
        assertEquals(4, (int) crac.getRemedialActions().stream()
            .map(RemedialAction::getUsageRules)
            .flatMap(Set::stream)
            .filter(OnInstant.class::isInstance) //OnInstant usage rules
            .count());
        assertEquals(3, (int) crac.getRemedialActions().stream()
            .map(RemedialAction::getUsageRules)
            .flatMap(Set::stream)
            .filter(OnContingencyState.class::isInstance) //OnContingencyState usage rules
            .count());
        assertEquals(3, (int) crac.getRemedialActions().stream()
            .map(RemedialAction::getUsageRules)
            .flatMap(Set::stream)
            .filter(OnConstraint.class::isInstance) //OnConstraint usage rules with a FlowCnec constraint
            .filter(oc -> ((OnConstraint<?>) oc).getCnec() instanceof FlowCnec)
            .count());
        assertEquals(1, (int) crac.getRemedialActions().stream()
            .map(RemedialAction::getUsageRules)
            .flatMap(Set::stream)
            .filter(OnConstraint.class::isInstance) //OnConstraint usage rules with an AngleCnec constraint
            .filter(oc -> ((OnConstraint<?>) oc).getCnec() instanceof AngleCnec)
            .count());
        // test speed
        assertEquals(10, crac.getPstRangeAction("pstRange1Id").getSpeed().get().intValue());
        assertEquals(20, crac.getHvdcRangeAction("hvdcRange1Id").getSpeed().get().intValue());
        assertEquals(30, crac.getInjectionRangeAction("injectionRange1Id").getSpeed().get().intValue());
        assertEquals(40, crac.getNetworkAction("complexNetworkActionId").getSpeed().get().intValue());
    }

    void testContentOfV1Point7Crac(Crac crac) {

        testContentOfV1Point6Crac(crac);
        // test new voltage constraint usage rules
        assertEquals(1, crac.getRemedialActions().stream()
            .map(RemedialAction::getUsageRules)
            .flatMap(Set::stream)
            .filter(OnConstraint.class::isInstance) //OnConstraint usage rules with a VoltageCnec constraint
            .filter(oc -> ((OnConstraint<?>) oc).getCnec() instanceof VoltageCnec)
            .count());
    }

    void testContentOfV1Point8Crac(Crac crac) {
        testContentOfV1Point7Crac(crac);
        // Unit no longer exist so nothing specific to test for this version
    }

    void testContentOfV1Point9Crac(Crac crac) {

        testContentOfV1Point8Crac(crac);
        // test counter trade range action
        assertNotNull(crac.getCounterTradeRangeAction("counterTradeRange1Id"));

        assertEquals("counterTradeRange1Name", crac.getCounterTradeRangeAction("counterTradeRange1Id").getName());
        assertNull(crac.getCounterTradeRangeAction("counterTradeRange1Id").getOperator());
        assertTrue(crac.getCounterTradeRangeAction("counterTradeRange1Id").getGroupId().isEmpty());
        assertEquals(2, crac.getCounterTradeRangeAction("counterTradeRange1Id").getRanges().size());

        // remedial actions defined with at least one OnConstraint usage rule involving a VoltageCnec
        assertEquals(1, crac.getRemedialActions().stream()
            .filter(ra -> ra.getUsageRules().stream()
                .anyMatch(usageRule -> usageRule instanceof OnConstraint<?> && ((OnConstraint<?>) usageRule).getCnec() instanceof VoltageCnec))
            .count());
    }

    private void testContentOfV2Point0Crac(Crac crac) {
        assertEquals(2, crac.getContingencies().size());
        assertEquals(7, crac.getFlowCnecs().size());
        assertEquals(1, crac.getAngleCnecs().size());
        assertEquals(1, crac.getVoltageCnecs().size());
        assertEquals(4, crac.getPstRangeActions().size());
        assertEquals(2, crac.getHvdcRangeActions().size());
        assertEquals(1, crac.getInjectionRangeActions().size());
        assertEquals(1, crac.getCounterTradeRangeActions().size());
        assertEquals(5, crac.getSortedInstants().size());
        testContentOfV1Point9Crac(crac);
        // test instants are well-defined
        List<Instant> instants = crac.getSortedInstants();
        assertEquals("preventive", instants.get(0).getId());
        assertEquals(InstantKind.PREVENTIVE, instants.get(0).getKind());
        assertEquals(0, instants.get(0).getOrder());
        assertEquals("outage", instants.get(1).getId());
        assertEquals(InstantKind.OUTAGE, instants.get(1).getKind());
        assertEquals(1, instants.get(1).getOrder());
        assertEquals("auto", instants.get(2).getId());
        assertEquals(InstantKind.AUTO, instants.get(2).getKind());
        assertEquals(2, instants.get(2).getOrder());
        assertEquals("toto", instants.get(3).getId());
        assertEquals(InstantKind.CURATIVE, instants.get(3).getKind());
        assertEquals(3, instants.get(3).getOrder());
        assertEquals("curative", instants.get(4).getId());
        assertEquals(InstantKind.CURATIVE, instants.get(4).getKind());
        assertEquals(4, instants.get(4).getOrder());
    }

    private void testContentOfV2Point1Crac(Crac crac) {
        testContentOfV2Point0Crac(crac);
        Map<Instant, RaUsageLimits> raUsageLimitsMap = crac.getRaUsageLimitsPerInstant();
        assertEquals(Set.of(crac.getInstant("curative")), raUsageLimitsMap.keySet());
        RaUsageLimits curativeRaUsageLimits = raUsageLimitsMap.get(crac.getInstant("curative"));
        assertEquals(4, curativeRaUsageLimits.getMaxRa());
        assertEquals(Map.of("BE", 6, "FR", 5), curativeRaUsageLimits.getMaxTopoPerTso());
        assertEquals(Map.of("FR", 7), curativeRaUsageLimits.getMaxPstPerTso());
        assertEquals(Map.of("FR", 12), curativeRaUsageLimits.getMaxRaPerTso());
        assertEquals(Map.of("FR", 21), curativeRaUsageLimits.getMaxElementaryActionsPerTso());
    }

    private void testContentOfV2Point2Crac(Crac crac) {
        testContentOfV2Point1Crac(crac);

        Set<OnFlowConstraintInCountry> urs = crac.getRemedialAction("injectionSetpointRa2Id").getUsageRules()
            .stream().filter(OnFlowConstraintInCountry.class::isInstance)
            .map(OnFlowConstraintInCountry.class::cast)
            .collect(Collectors.toSet());
        assertEquals(1, urs.size());
        OnFlowConstraintInCountry ur = urs.iterator().next();
        assertEquals(crac.getInstant("curative"), ur.getInstant());
        assertTrue(ur.getContingency().isPresent());
        assertEquals("contingency2Id", ur.getContingency().get().getId());
        assertEquals(Country.FR, ur.getCountry());

        urs = crac.getRemedialAction("injectionSetpointRa3Id").getUsageRules()
            .stream().filter(OnFlowConstraintInCountry.class::isInstance)
            .map(OnFlowConstraintInCountry.class::cast)
            .collect(Collectors.toSet());
        assertEquals(1, urs.size());
        ur = urs.iterator().next();
        assertEquals(crac.getInstant("curative"), ur.getInstant());
        assertTrue(ur.getContingency().isEmpty());
        assertEquals(Country.FR, ur.getCountry());
    }

    private void testContentOfV2Point3Crac(Crac crac) {
        testContentOfV2Point2Crac(crac);

        // check that RangeAction4 is present with new range relative to previous instant
        assertNotNull(crac.getRangeAction("pstRange4Id"));
        assertEquals(2, crac.getPstRangeAction("pstRange4Id").getRanges().size());
        TapRange absRange = crac.getPstRangeAction("pstRange4Id").getRanges().stream()
            .filter(tapRange -> tapRange.getRangeType().equals(RangeType.ABSOLUTE))
            .findAny().orElse(null);
        TapRange relTimeStepRange = crac.getPstRangeAction("pstRange4Id").getRanges().stream()
            .filter(tapRange -> tapRange.getRangeType().equals(RangeType.RELATIVE_TO_PREVIOUS_TIME_STEP))
            .findAny().orElse(null);

        assertNotNull(absRange);
        assertEquals(-2, absRange.getMinTap());
        assertEquals(7, absRange.getMaxTap());
        assertNotNull(relTimeStepRange);
        assertEquals(-1, relTimeStepRange.getMinTap());
        assertEquals(4, relTimeStepRange.getMaxTap());
        assertEquals(Unit.TAP, relTimeStepRange.getUnit());

        // check new border attribute
        assertEquals("border1", crac.getCnec("cnec1outageId").getBorder());
        assertEquals("border1", crac.getCnec("cnec1prevId").getBorder());
        assertEquals("border2", crac.getCnec("cnec2prevId").getBorder());
        assertEquals("border3", crac.getCnec("cnec3autoId").getBorder());
        assertEquals("border3", crac.getCnec("cnec3curId").getBorder());
        assertEquals("border3", crac.getCnec("cnec3prevId").getBorder());
        assertEquals("border1", crac.getCnec("cnec4prevId").getBorder());
        assertEquals("border4", crac.getCnec("angleCnecId").getBorder());
        assertEquals("border5", crac.getCnec("voltageCnecId").getBorder());
    }

    private void testContentOfV2Point4Crac(Crac crac) {
        testContentOfV2Point3Crac(crac);

        // check (new) elementaryActions
        Iterator<Action> raPstIt = crac.getNetworkAction("pstSetpointRaId").getElementaryActions().iterator();
        assertEquals("pst", ((PhaseTapChangerTapPositionAction) raPstIt.next()).getTransformerId());

        Iterator<Action> ra1It = crac.getNetworkAction("injectionSetpointRaId").getElementaryActions().iterator();
        assertEquals("injection", ((GeneratorAction) ra1It.next()).getGeneratorId());

        assertEquals(4, crac.getNetworkAction("complexNetworkAction2Id").getElementaryActions().size());
        List<Action> ra2Actions = crac.getNetworkAction("complexNetworkAction2Id").getElementaryActions().stream().sorted(Comparator.comparing(Action::getId)).toList();
        assertInstanceOf(BoundaryLineAction.class, ra2Actions.get(0));
        assertEquals("BL1", ((BoundaryLineAction) ra2Actions.get(0)).getBoundaryLineId());
        assertInstanceOf(LoadAction.class, ra2Actions.get(1));
        assertEquals("LD1", ((LoadAction) ra2Actions.get(1)).getLoadId());
        assertInstanceOf(ShuntCompensatorPositionAction.class, ra2Actions.get(2));
        assertEquals("SC1", ((ShuntCompensatorPositionAction) ra2Actions.get(2)).getShuntCompensatorId());
        assertInstanceOf(SwitchAction.class, ra2Actions.get(3));
        assertEquals("BR1", ((SwitchAction) ra2Actions.get(3)).getSwitchId());

        assertEquals(2, crac.getNetworkAction("complexNetworkActionId").getElementaryActions().size());
        List<Action> raCompleActions = crac.getNetworkAction("complexNetworkActionId").getElementaryActions().stream().sorted(Comparator.comparing(Action::getId)).toList();
        assertInstanceOf(PhaseTapChangerTapPositionAction.class, raCompleActions.get(0));
        assertEquals("pst", ((PhaseTapChangerTapPositionAction) raCompleActions.get(0)).getTransformerId());
        assertInstanceOf(TerminalsConnectionAction.class, raCompleActions.get(1));
        assertEquals("ne1Id", ((TerminalsConnectionAction) raCompleActions.get(1)).getElementId());
    }

    private void testContentOfV2Point5Crac(Crac crac) {
        testContentOfV2Point4Crac(crac);
    }

    private void testContentOfV2Point6Crac(Crac crac) {
        testContentOfV2Point5Crac(crac);

        // activation cost
        assertEquals(Optional.of(0.0), crac.getPstRangeAction("pstRange3Id").getActivationCost());
        assertTrue(crac.getPstRangeAction("pstRange1Id").getActivationCost().isEmpty());
        assertTrue(crac.getRangeAction("hvdcRange1Id").getActivationCost().isEmpty());
        assertEquals(Optional.of(100.0), crac.getRangeAction("hvdcRange2Id").getActivationCost());
        assertEquals(Optional.of(800.0), crac.getRangeAction("injectionRange1Id").getActivationCost());
        assertEquals(Optional.of(10000.0), crac.getRangeAction("counterTradeRange1Id").getActivationCost());
        assertEquals(Optional.of(500.0), crac.getNetworkAction("complexNetworkAction2Id").getActivationCost());
        assertTrue(crac.getNetworkAction("switchPairRaId").getActivationCost().isEmpty());

        // variation costs
        assertEquals(Optional.of(0.0), crac.getPstRangeAction("pstRange3Id").getVariationCost(VariationDirection.UP));
        assertEquals(Optional.of(0.0), crac.getPstRangeAction("pstRange3Id").getVariationCost(VariationDirection.DOWN));
        assertTrue(crac.getPstRangeAction("pstRange1Id").getVariationCost(VariationDirection.UP).isEmpty());
        assertTrue(crac.getPstRangeAction("pstRange1Id").getVariationCost(VariationDirection.DOWN).isEmpty());
        assertTrue(crac.getRangeAction("hvdcRange1Id").getVariationCost(VariationDirection.UP).isEmpty());
        assertTrue(crac.getRangeAction("hvdcRange1Id").getVariationCost(VariationDirection.DOWN).isEmpty());
        assertTrue(crac.getRangeAction("hvdcRange2Id").getVariationCost(VariationDirection.UP).isEmpty());
        assertEquals(Optional.of(500.0), crac.getRangeAction("hvdcRange2Id").getVariationCost(VariationDirection.DOWN));
        assertEquals(Optional.of(2000.0), crac.getRangeAction("injectionRange1Id").getVariationCost(VariationDirection.UP));
        assertTrue(crac.getRangeAction("injectionRange1Id").getVariationCost(VariationDirection.DOWN).isEmpty());
        assertEquals(Optional.of(15000.0), crac.getRangeAction("counterTradeRange1Id").getVariationCost(VariationDirection.UP));
        assertEquals(Optional.of(18000.0), crac.getRangeAction("counterTradeRange1Id").getVariationCost(VariationDirection.DOWN));
    }

    private void testContentOfV2Point7Crac(Crac crac) {
        testContentOfV2Point6Crac(crac);
        Optional<OffsetDateTime> timestamp = crac.getTimestamp();
        assertTrue(timestamp.isPresent());
        assertEquals(OffsetDateTime.of(2025, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC), timestamp.get());
    }

    private void testContentOfV2Point8Crac(Crac crac) {
        testContentOfV2Point7Crac(crac);

        assertEquals(100, crac.getHvdcRangeAction("hvdcRange1Id").getInitialSetpoint(), 1e-3);
        assertEquals(-100, crac.getHvdcRangeAction("hvdcRange2Id").getInitialSetpoint(), 1e-3);
        assertEquals(50, crac.getInjectionRangeAction("injectionRange1Id").getInitialSetpoint(), 1e-3);
    }

    private void testContentOfV2Point9Crac(Crac crac) {
        testContentOfV2Point8Crac(crac);

        NetworkAction acEmulationDeactivationAction = crac.getNetworkAction("hvdc-ac-emulation-deactivation");
        assertNotNull(acEmulationDeactivationAction);
        assertEquals("hvdc-ac-emulation-deactivation", acEmulationDeactivationAction.getId());

        assertEquals(1, acEmulationDeactivationAction.getElementaryActions().size());
        assertInstanceOf(HvdcAction.class, acEmulationDeactivationAction.getElementaryActions().stream().toList().getFirst());

        HvdcAction hvdcAction = (HvdcAction) acEmulationDeactivationAction.getElementaryActions().stream().toList().getFirst();
        assertEquals("hvdc", hvdcAction.getHvdcId());
    }

    private void testContentOfV2Point10Crac(Crac crac) {
        testContentOfV2Point9Crac(crac);

        assertEquals(
            1,
            crac.getInjectionRangeAction("injectionRange1Id").getRanges().stream()
                .filter(range -> range.getRangeType().equals(RangeType.RELATIVE_TO_PREVIOUS_INSTANT))
                .count()
        );
        assertEquals(
            1,
            crac.getInjectionRangeAction("injectionRange1Id").getRanges().stream()
                .filter(range -> range.getRangeType().equals(RangeType.ABSOLUTE))
                .count()
        );
    }

    private void testContentOfV2Point11Crac(Crac crac) {
        testContentOfV2Point10Crac(crac);
    }

    private void testContentOfV2Point12Crac(Crac crac) {
        testContentOfV2Point11Crac(crac);

        // test connected areas, replacing the removed exportingArea and importingArea
        assertEquals("BE", crac.getCounterTradeRangeAction("counterTradeRange1Id").getAreaId());
        // FR and DE are defined in the CRAC, so they are kept with their border ranges instead of being deduced from the network
        assertEquals(2, crac.getCounterTradeRangeAction("counterTradeRange1Id").getConnectedAreas().size());
        assertEquals("FR", crac.getCounterTradeRangeAction("counterTradeRange1Id").getConnectedAreas().get(0).getAreaId());
        assertEquals(1, crac.getCounterTradeRangeAction("counterTradeRange1Id").getConnectedAreas().get(0).getBorderRanges().size());
        assertEquals("DE", crac.getCounterTradeRangeAction("counterTradeRange1Id").getConnectedAreas().get(1).getAreaId());
    }

    private void testContentOfV2Point13Crac(Crac crac) {
        testContentOfV2Point12Crac(crac);

        assertFalse(crac.getFlowCnec("cnec2prevId").getRawLowerBound(TwoSides.ONE, Unit.MEGAWATT).isPresent());
        assertFalse(crac.getFlowCnec("cnec2prevId").getRawLowerBound(TwoSides.TWO, Unit.MEGAWATT).isPresent());
        assertFalse(crac.getFlowCnec("cnec2prevId").getRawUpperBound(TwoSides.ONE, Unit.MEGAWATT).isPresent());
        assertFalse(crac.getFlowCnec("cnec2prevId").getRawUpperBound(TwoSides.TWO, Unit.MEGAWATT).isPresent());

        assertEquals(-600, crac.getFlowCnec("cnec2prevId").getRawLowerBound(TwoSides.ONE, Unit.AMPERE).get());
        assertFalse(crac.getFlowCnec("cnec2prevId").getRawLowerBound(TwoSides.TWO, Unit.AMPERE).isPresent());
        assertFalse(crac.getFlowCnec("cnec2prevId").getRawUpperBound(TwoSides.ONE, Unit.AMPERE).isPresent());
        assertEquals(1200, crac.getFlowCnec("cnec2prevId").getRawUpperBound(TwoSides.TWO, Unit.AMPERE).get());
    }

    private void testContentOfV2Point14Crac(Crac crac) {
        testContentOfV2Point13Crac(crac);

        RedispatchingRangeAction action = crac.getRedispatchingRangeAction("redispatchingRangeActionId");
        assertEquals("redispatchingRangeActionName", action.getName());
        assertEquals("RTE", action.getOperator());
        assertEquals(30, action.getSpeed().orElseThrow());
        assertEquals(800., action.getActivationCost().orElseThrow());
        assertEquals(2000., action.getVariationCost(VariationDirection.UP).orElseThrow());
        assertEquals(VariationDirection.UP, action.getVariationDirection());
        assertTrue(action.getVariationCost(VariationDirection.DOWN).isEmpty());
        assertEquals(Map.of("generator1Id", 1.0, "generator2Id", -1.0), action.getInjectionDistributionKeysIds());
        assertEquals(Map.of("generator1Id", 50d, "generator2Id", -50d), action.getInitialPowers());
        assertEquals(0d, action.getInitialSetpoint());
        assertEquals(-500d, action.getMinAdmissibleSetpoint(0d));
        assertEquals(500d, action.getMaxAdmissibleSetpoint(0d));
    }
}
