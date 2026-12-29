/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.io.nc.craccreator;

import com.powsybl.contingency.BranchContingency;
import com.powsybl.contingency.Contingency;
import com.powsybl.iidm.network.Branch;
import com.powsybl.iidm.network.Network;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
class GeographicFilterTest {

    private static final Network NETWORK = NcCracCreationTestUtil.NETWORK;

    @Test
    void branchAndContingencyInSameCountryAreClose() {
        Contingency contingency = new Contingency("contingency", "contingency", new BranchContingency("FFR1AA1  FFR3AA1  1"));
        Branch<?> branch = NETWORK.getBranch("FFR1AA1  FFR2AA1  1");
        GeographicFilter geographicFilter = new GeographicFilter(NETWORK, Set.of(contingency));

        assertTrue(geographicFilter.areBranchAndContingencyClose(branch, contingency));
    }

    @Test
    void branchAndContingencyInNeighbouringCountriesAreClose() {
        // branch is located in France, contingency in Germany, and France and Germany share a border
        Contingency contingency = new Contingency("contingency", "contingency", new BranchContingency("DDE1AA1  DDE2AA1  1"));
        Branch<?> branch = NETWORK.getBranch("FFR1AA1  FFR2AA1  1");
        GeographicFilter geographicFilter = new GeographicFilter(NETWORK, Set.of(contingency));

        assertTrue(geographicFilter.areBranchAndContingencyClose(branch, contingency));
    }

    @Test
    void branchAndContingencyInNonNeighbouringCountriesAreNotClose() {
        // branch is located in Belgium, contingency in Germany, and Belgium and Germany do not share a border
        // (Belgium - France - Germany, two boundaries away)
        Contingency contingency = new Contingency("contingency", "contingency", new BranchContingency("DDE1AA1  DDE2AA1  1"));
        Branch<?> branch = NETWORK.getBranch("BBE1AA1  BBE2AA1  1");
        GeographicFilter geographicFilter = new GeographicFilter(NETWORK, Set.of(contingency));

        assertFalse(geographicFilter.areBranchAndContingencyClose(branch, contingency));
    }

    @Test
    void contingencyWithoutLocationIsAlwaysClose() {
        Contingency contingency = new Contingency("contingency", "contingency", Collections.emptyList());
        Branch<?> branch = NETWORK.getBranch("BBE1AA1  BBE2AA1  1");
        GeographicFilter geographicFilter = new GeographicFilter(NETWORK, Set.of(contingency));

        assertTrue(geographicFilter.areBranchAndContingencyClose(branch, contingency));
    }

    @Test
    void unknownContingencyIsConsideredWithoutLocation() {
        Contingency knownContingency = new Contingency("known-contingency", "known-contingency", new BranchContingency("DDE1AA1  DDE2AA1  1"));
        Contingency unknownContingency = new Contingency("unknown-contingency", "unknown-contingency", new BranchContingency("DDE1AA1  DDE2AA1  1"));
        Branch<?> branch = NETWORK.getBranch("BBE1AA1  BBE2AA1  1");
        // the geographic filter is only built with the known contingency, so the unknown one has no computed location
        GeographicFilter geographicFilter = new GeographicFilter(NETWORK, Set.of(knownContingency));

        assertTrue(geographicFilter.areBranchAndContingencyClose(branch, unknownContingency));
    }

    @Test
    void crossBorderBranchIsCloseToContingenciesInBothItsCountries() {
        Branch<?> crossBorderBranch = NETWORK.getBranch("FFR2AA1  DDE3AA1  1");

        Contingency frenchContingency = new Contingency("french-contingency", "french-contingency", new BranchContingency("FFR1AA1  FFR3AA1  1"));
        Contingency germanContingency = new Contingency("german-contingency", "german-contingency", new BranchContingency("DDE1AA1  DDE2AA1  1"));
        GeographicFilter geographicFilter = new GeographicFilter(NETWORK, Set.of(frenchContingency, germanContingency));

        assertTrue(geographicFilter.areBranchAndContingencyClose(crossBorderBranch, frenchContingency));
        assertTrue(geographicFilter.areBranchAndContingencyClose(crossBorderBranch, germanContingency));
    }
}
