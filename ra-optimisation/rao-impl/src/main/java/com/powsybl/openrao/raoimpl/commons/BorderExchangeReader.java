/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.commons;

import com.powsybl.iidm.network.Country;
import com.powsybl.iidm.network.Network;
import com.powsybl.networkarea.BorderBasedCountryArea;
import com.powsybl.openrao.commons.OpenRaoException;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * @author Enrico Bettiol {@literal <enrico.bettiol at artelys.com>}
 */
public final class BorderExchangeReader {
    private final Network network;
    private final Map<Country, BorderBasedCountryArea> countryAreas = new HashMap<>();

    private BorderExchangeReader(Network network) {
        this.network = Objects.requireNonNull(network);
    }

    public static BorderExchangeReader forNetwork(Network network) {
        return new BorderExchangeReader(network);
    }

    /** Flow leaving {@code fromArea} towards {@code toArea}, in MW. */
    public double exchange(String fromArea, String toArea) {
        return countryArea(toCountry(fromArea)).getLeavingFlowToCountry(countryArea(toCountry(toArea)));
    }

    private BorderBasedCountryArea countryArea(Country country) {
        return countryAreas.computeIfAbsent(country, c -> new BorderBasedCountryArea(network, List.of(c)));
    }

    private static Country toCountry(String areaId) {
        try {
            return Country.valueOf(areaId);
        } catch (IllegalArgumentException e) {
            throw new OpenRaoException("Area " + areaId + " is not a country code, its border exchanges cannot be computed");
        }
    }
}
