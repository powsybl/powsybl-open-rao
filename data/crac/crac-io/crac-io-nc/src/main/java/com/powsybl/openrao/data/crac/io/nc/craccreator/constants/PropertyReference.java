/*
 * Copyright (c) 2024, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.io.nc.craccreator.constants;

/**
 * @author Jean-Pierre Arnould {@literal <jean-pierre.arnould at rte-france.com>}
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
public enum PropertyReference {
    EQUIVALENT_INJECTION("EquivalentInjection.p"),
    SWITCH("Switch.open"),
    ROTATING_MACHINE("RotatingMachine.p"),
    TAP_CHANGER("TapChanger.step"),
    SHUNT_COMPENSATOR("ShuntCompensator.sections");

    PropertyReference(String name) {
        this.name = name;
    }

    private final String name;
    private static final String HTTP_URL = "http://energy.referencedata.eu/PropertyReference/";
    private static final String HTTP_URL_ENTSOE = "http://entsoe.eu/PropertyReference/";
    private static final String HTTPS_URL = "https://energy.referencedata.eu/PropertyReference/";
    private static final String HTTPS_URL_ENTSOE = "https://entsoe.eu/PropertyReference/";

    @Override
    public String toString() {
        return HTTP_URL + this.name;
    }

    public boolean matches(String string) {
        return (HTTP_URL + this.name).equals(string) || (HTTPS_URL + this.name).equals(string) ||
            (HTTPS_URL_ENTSOE + this.name).equals(string) || (HTTP_URL_ENTSOE + this.name).equals(string);
    }
}
