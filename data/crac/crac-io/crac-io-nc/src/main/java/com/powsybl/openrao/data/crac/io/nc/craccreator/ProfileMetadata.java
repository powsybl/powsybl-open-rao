/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.io.nc.craccreator;

import com.powsybl.openrao.commons.Version;
import com.powsybl.openrao.data.crac.io.nc.craccreator.constants.NcKeyword;

import java.time.OffsetDateTime;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
public record ProfileMetadata(String fileName, NcKeyword ncKeyword, Version version, boolean isValid,
                              OffsetDateTime startDate, OffsetDateTime endDate) {

    public static ProfileMetadata valid(String fileName, NcKeyword ncKeyword, Version version, OffsetDateTime startDate, OffsetDateTime endDate) {
        return new ProfileMetadata(fileName, ncKeyword, version, true, startDate, endDate);
    }

    public static ProfileMetadata invalid(String fileName) {
        return new ProfileMetadata(fileName, null, null, false, null, null);
    }
}
