/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.io.nc.craccreator;

import com.powsybl.contingency.Contingency;
import com.powsybl.iidm.network.Branch;
import com.powsybl.iidm.network.Country;
import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.commons.CountryGraph;
import com.powsybl.openrao.commons.CountryLocation;

import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
public class GeographicFilter {

    private final Network network;
    private final CountryGraph countryGraph;
    private final Map<Contingency, Set<Country>> contingenciesLocations;

    public GeographicFilter(Network network, Set<Contingency> contingencies) {
        this.network = network;
        this.countryGraph = new CountryGraph(network);
        this.contingenciesLocations = contingencies.stream().collect(Collectors.toMap(Function.identity(), this::getContingencyCountries));
    }

    public boolean areBranchAndContingencyClose(Branch<?> branch, Contingency contingency) {
        Set<Country> branchLocations = CountryLocation.getLocation(network, branch.getId());
        if (branchLocations.isEmpty()) {
            return true; // by default, branch is considered close to contingency otherwise will be completely ignored
        }
        for (Country country : branchLocations) {
            Set<Country> contingencyLocations = contingenciesLocations.getOrDefault(contingency, Set.of());
            if (contingencyLocations.contains(country)
                || contingencyLocations.isEmpty()
                || contingencyLocations.stream().anyMatch(coCountry -> countryGraph.areNeighbors(country, coCountry))) {
                return true;
            }
        }
        return false;
    }

    private Set<Country> getContingencyCountries(Contingency contingency) {
        return contingency.getElements()
            .stream()
            .flatMap(contingencyElement -> CountryLocation.getLocation(network, contingencyElement.getId()).stream())
            .collect(Collectors.toSet());
    }
}
