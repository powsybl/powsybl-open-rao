/*
 * Copyright (c) 2025, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.io.fbconstraint.parameters;

import com.powsybl.iidm.network.BoundaryLine;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.Terminal;
import com.powsybl.iidm.network.VoltageLevel;
import com.powsybl.openrao.data.crac.api.parameters.CracCreationParameters;
import com.powsybl.openrao.data.crac.api.parameters.JsonCracCreationParameters;
import com.powsybl.openrao.virtualhubs.HvdcConverter;
import com.powsybl.openrao.virtualhubs.HvdcLine;
import com.powsybl.openrao.virtualhubs.HvdcPole;
import com.powsybl.openrao.virtualhubs.InternalHvdc;
import com.powsybl.openrao.virtualhubs.MarketArea;
import com.powsybl.openrao.virtualhubs.VirtualHub;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * @author Roxane Chen {@literal <roxane.chen at rte-france.com>}
 */
class JsonFbConstraintCracCreationParametersTest {
    private static final String POLE_ID = "ID_OF_POLE";
    private static final String POLE_EIC = "EIC_OF_POLE";
    private static final String HVDC_EIC = "EIC_OF_HVDC";
    private static final String HVDC_CODE = "CODE_OF_HVDC";

    private static FbConstraintCracCreationParameters getFbConstraintCracCreationParameters() {
        final FbConstraintCracCreationParameters exportedFbConstraintParameters = new FbConstraintCracCreationParameters();
        exportedFbConstraintParameters.setTimestamp(OffsetDateTime.parse("2025-01-10T05:00:00Z"));
        exportedFbConstraintParameters.setIcsCostUp(30.0);
        exportedFbConstraintParameters.setIcsCostDown(15.0);

        final HvdcPole pole1 = getHvdcPole("1");
        final HvdcPole pole2 = getHvdcPole("2");

        exportedFbConstraintParameters.addHvdcElementsFromInternalHvdcs(List.of(
            new InternalHvdc(
                HVDC_EIC,
                HVDC_CODE,
                List.of(pole1, pole2),
                new MarketArea("AreaCode", "AreaEic", true, false, true, false, null, null, false, true),
                false,
                false
            )
        ));

        final VirtualHub virtualHub1 = getVirtualHub("code1", "code2", "node1");
        final VirtualHub virtualHub2 = getVirtualHub("code2", "code1", "node2");
        final VirtualHub virtualHub3 = getVirtualHub("code3", null, "node3");
        final VirtualHub virtualHub4 = getVirtualHub("code4", "random", "node4");
        final VirtualHub virtualHub5 = getVirtualHub("code5", "code2", "node5");

        final BoundaryLine boundaryLine1 = getBoundaryLine("station1", "node1");
        final BoundaryLine boundaryLine2 = getBoundaryLine("station2", "node2");

        final Network network = Mockito.mock(Network.class);
        Mockito.when(network.getBoundaryLineStream()).thenAnswer(x -> Stream.of(boundaryLine1, boundaryLine2));

        final List<VirtualHub> virtualHubs = List.of(virtualHub1, virtualHub2, virtualHub3, virtualHub4, virtualHub5);
        exportedFbConstraintParameters.addHvdcElementsFromVirtualHubs(virtualHubs, List.of("code1", "code2", "code3", "code4", "code6"), network);

        return exportedFbConstraintParameters;
    }

    private static HvdcPole getHvdcPole(final String suffix) {
        return new HvdcPole(
            POLE_ID + suffix,
            POLE_EIC + suffix,
            List.of(
                new HvdcConverter("node " + suffix + "A", "station A"),
                new HvdcConverter("node " + suffix + "B", "station B")
            ),
            List.of(new HvdcLine(suffix, "node " + suffix + "A", "node " + suffix + "B"))
        );
    }

    private static VirtualHub getVirtualHub(final String vhCode, final String oppCode, final String nodeName) {
        final VirtualHub virtualHub = Mockito.mock(VirtualHub.class);
        Mockito.when(virtualHub.code()).thenReturn(vhCode);
        Mockito.when(virtualHub.oppositeHub()).thenReturn(oppCode);
        Mockito.when(virtualHub.nodeName()).thenReturn(nodeName);
        return virtualHub;
    }

    private static BoundaryLine getBoundaryLine(final String stationId, final String nodeName) {
        final VoltageLevel voltageLevel = Mockito.mock(VoltageLevel.class);
        Mockito.when(voltageLevel.getId()).thenReturn(stationId);

        final Terminal terminal = Mockito.mock(Terminal.class);
        Mockito.when(terminal.getVoltageLevel()).thenReturn(voltageLevel);

        final BoundaryLine boundaryLine = Mockito.mock(BoundaryLine.class);
        Mockito.when(boundaryLine.getPairingKey()).thenReturn(nodeName);
        Mockito.when(boundaryLine.getTerminal()).thenReturn(terminal);

        return boundaryLine;
    }

    @Test
    void roundTripTest() {
        // prepare parameters to export
        final CracCreationParameters exportedParameters = new CracCreationParameters();
        final FbConstraintCracCreationParameters exportedFbConstraintParameters = getFbConstraintCracCreationParameters();
        exportedParameters.addExtension(FbConstraintCracCreationParameters.class, exportedFbConstraintParameters);

        // roundTrip
        final ByteArrayOutputStream os = new ByteArrayOutputStream();
        JsonCracCreationParameters.write(exportedParameters, os);
        final ByteArrayInputStream is = new ByteArrayInputStream(os.toByteArray());
        final CracCreationParameters importedParameters = JsonCracCreationParameters.read(is);

        // test re-imported parameters
        final FbConstraintCracCreationParameters fbConstraintCracCreationParameters = importedParameters.getExtension(FbConstraintCracCreationParameters.class);
        Assertions.assertThat(fbConstraintCracCreationParameters).isNotNull();
        Assertions.assertThat(fbConstraintCracCreationParameters.getTimestamp()).isEqualTo(OffsetDateTime.parse("2025-01-10T05:00:00Z"));
        Assertions.assertThat(fbConstraintCracCreationParameters.getIcsCostUp()).isEqualTo(30.0);
        Assertions.assertThat(fbConstraintCracCreationParameters.getIcsCostDown()).isEqualTo(15.0);

        Assertions.assertThat(fbConstraintCracCreationParameters.getHvdcConverters())
            .containsExactlyInAnyOrderEntriesOf(Map.of(
                "node 1A", "station A",
                "node 1B", "station B",
                "node 2A", "station A",
                "node 2B", "station B",
                "node1", "station1",
                "node2", "station2"
            ));

        Assertions.assertThat(fbConstraintCracCreationParameters.getHvdcLines())
            .containsExactlyInAnyOrder(
                new com.powsybl.openrao.data.crac.io.fbconstraint.parameters.HvdcLine("node 1A", "node 1B"),
                new com.powsybl.openrao.data.crac.io.fbconstraint.parameters.HvdcLine("node 2A", "node 2B"),
                new com.powsybl.openrao.data.crac.io.fbconstraint.parameters.HvdcLine("node1", "node2")
            );

    }

    @Test
    void exportTest() {
        final CracCreationParameters exportedParameters = new CracCreationParameters();
        final FbConstraintCracCreationParameters exportedFbConstraintParameters = getFbConstraintCracCreationParameters();
        exportedParameters.addExtension(FbConstraintCracCreationParameters.class, exportedFbConstraintParameters);

        // roundTrip
        final ByteArrayOutputStream os = new ByteArrayOutputStream();
        JsonCracCreationParameters.write(exportedParameters, os);

        Assertions.assertThat(os.toString().replace("\r\n", "\n")).isEqualTo(
            """
                {
                  "crac-factory" : "CracImplFactory",
                  "default-monitored-line-side" : "monitor-lines-on-both-sides",
                  "ra-usage-limits-per-instant" : [ ],
                  "extensions" : {
                    "FbConstraintCracCreatorParameters" : {
                      "timestamp" : "2025-01-10T05:00:00Z",
                      "ics-cost-up" : 30.0,
                      "ics-cost-down" : 15.0,
                      "hvdc-converters" : {
                        "node 1A" : "station A",
                        "node 1B" : "station B",
                        "node 2A" : "station A",
                        "node 2B" : "station B",
                        "node1" : "station1",
                        "node2" : "station2"
                      },
                      "hvdc-lines" : [ {
                        "from" : "node 1A",
                        "to" : "node 1B"
                      }, {
                        "from" : "node 2A",
                        "to" : "node 2B"
                      }, {
                        "from" : "node1",
                        "to" : "node2"
                      } ]
                    }
                  }
                }"""
        );
    }

    @Test
    void importOkTest() {
        final CracCreationParameters importedParameters = JsonCracCreationParameters.read(getClass().getResourceAsStream("/parameters/fbconstraint-crac-creation-parameters_ok.json"));

        final FbConstraintCracCreationParameters fbConstraintCracCreationParameters = importedParameters.getExtension(FbConstraintCracCreationParameters.class);
        Assertions.assertThat(fbConstraintCracCreationParameters).isNotNull();
        Assertions.assertThat(fbConstraintCracCreationParameters.getTimestamp()).isEqualTo(OffsetDateTime.parse("2025-01-10T05:00:00Z"));
        Assertions.assertThat(fbConstraintCracCreationParameters.getIcsCostUp()).isEqualTo(50.0);
        Assertions.assertThat(fbConstraintCracCreationParameters.getIcsCostDown()).isEqualTo(20.0);
        Assertions.assertThat(fbConstraintCracCreationParameters.getHvdcConverters())
            .containsExactlyEntriesOf(Map.of("node1", "station1", "node2", "station2"));
        Assertions.assertThat(fbConstraintCracCreationParameters.getHvdcLines())
            .containsExactly(new com.powsybl.openrao.data.crac.io.fbconstraint.parameters.HvdcLine("node1", "node2"));
    }

    @Test
    void importNokTest() throws IOException {
        try (InputStream inputStream = getClass().getResourceAsStream("/parameters/fbconstraint-crac-creation-parameters_nok.json")) {
            Assertions.assertThatExceptionOfType(DateTimeParseException.class)
                .isThrownBy(() -> JsonCracCreationParameters.read(inputStream));
        }
    }
}
