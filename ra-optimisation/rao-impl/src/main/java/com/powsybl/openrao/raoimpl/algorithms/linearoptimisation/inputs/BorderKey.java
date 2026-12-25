/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.inputs;

/**
 * Border between two areas, always ordered alphabetically: the exchange on the border
 * is defined from {@code first} to {@code second}.
 *
 * @author Enrico Bettiol {@literal <enrico.bettiol at artelys.com>}
 */
public record BorderKey(String first, String second) implements Comparable<BorderKey> {

    public static BorderKey of(String area, String otherArea) {
        return area.compareTo(otherArea) < 0 ? new BorderKey(area, otherArea) : new BorderKey(otherArea, area);
    }

    @Override
    public int compareTo(BorderKey other) {
        int byFirst = first.compareTo(other.first);
        return byFirst != 0 ? byFirst : second.compareTo(other.second);
    }
}
