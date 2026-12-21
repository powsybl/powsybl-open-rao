/*
 * Copyright (c) 2024, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.raoresult.api.io;

import com.powsybl.openrao.commons.TemporalData;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.raoresult.api.RaoResult;

import java.io.InputStream;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
public interface Importer {
    /**
     * Get a unique identifier of the format.
     */
    String getFormat();

    boolean exists(InputStream inputStream);

    /**
     * Create a RaoResult.
     *
     * @param inputStream RaoResult data
     * @param crac        the crac on which the RaoResult data is based
     * @return the model
     */
    RaoResult importData(InputStream inputStream, Crac crac);

    /**
     * Create a RaoResult.
     *
     * @param inputStream RaoResult data
     * @param cracs       the cracs on which the RaoResult data is based
     * @return the model
     */
    RaoResult importData(InputStream inputStream, TemporalData<Crac> cracs);
}
