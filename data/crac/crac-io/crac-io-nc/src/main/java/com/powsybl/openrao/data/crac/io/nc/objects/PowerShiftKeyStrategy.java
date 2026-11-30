/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.io.nc.objects;

import com.powsybl.openrao.data.crac.io.nc.craccreator.constants.NcConstants;
import com.powsybl.triplestore.api.PropertyBag;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
public record PowerShiftKeyStrategy(String mrid, String powerRemedialAction, String method, String powerShiftKey) implements NCObject {
    public static PowerShiftKeyStrategy fromPropertyBag(PropertyBag propertyBag) {
        return new PowerShiftKeyStrategy(
            propertyBag.getId(NcConstants.POWER_SHIFT_KEY_STRATEGY),
            propertyBag.getId(NcConstants.POWER_REMEDIAL_ACTION),
            propertyBag.get(NcConstants.METHOD),
            propertyBag.get(NcConstants.POWER_SHIFT_KEY)
        );
    }
}
