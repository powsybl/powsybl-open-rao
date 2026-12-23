/*
 * Copyright (c) 2023, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.io.nc.craccreator;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.powsybl.openrao.commons.logs.RaoBusinessWarns;
import com.powsybl.openrao.data.crac.api.Crac;
import org.junit.jupiter.api.Test;

import java.util.Comparator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Martin Belthle {@literal <martin.belthle at rte-france.com>}
 */
class NcCracFilteringTest {

    @Test
    void testCracCreatorFiltersOutBadTimeStamps() {
        ListAppender<ILoggingEvent> listAppender = NcCracCreationTestUtil.getLogs(RaoBusinessWarns.class);
        List<ILoggingEvent> logsList = listAppender.list;

        NcCracCreationContext context = NcCracCreationTestUtil.getNcCracCreationContext("/profiles/ProfilesWithIncoherentTimestamps.zip");
        Crac crac = context.getCrac();

        // check files filtering
        assertEquals(8, logsList.size());
        logsList.sort(Comparator.comparing(ILoggingEvent::getMessage));
        assertEquals(
            "[NC Importer] File contexts:CSA_RA_bad_end_date_remove.xml ignored because its validity end date is invalid.",
            logsList.get(0).getFormattedMessage()
        );
        assertEquals(
            "[NC Importer] File contexts:CSA_RA_outdated_remove.xml ignored because its validity end date 2023-01-01T01:00Z is anterior to the import timestamp.",
            logsList.get(1).getFormattedMessage()
        );
        assertEquals(
            "[NC Importer] File contexts:CSA_RA_bad_start_date_remove.xml ignored because its validity start date is invalid.",
            logsList.get(2).getFormattedMessage()
        );
        assertEquals(
            "[NC Importer] File contexts:CSA_RA_start_date_after_end_date_remove.xml ignored because its validity start date 2100-01-01T00:00Z is posterior to the import timestamp.",
            logsList.get(3).getFormattedMessage()
        );
        assertEquals(
            "[NC Importer] File contexts:CSA_RA_not_yet_valid_remove.xml ignored because its validity start date 2100-01-01T00:00Z is posterior to the import timestamp.",
            logsList.get(4).getFormattedMessage()
        );

        // check crac content
        assertEquals(3, crac.getRemedialActions().size());
        assertEquals(1, crac.getContingencies().size());
        assertEquals("RTE_co1_fr2_fr3_1", crac.getContingencies().stream().iterator().next().getName().get());
    }
}
