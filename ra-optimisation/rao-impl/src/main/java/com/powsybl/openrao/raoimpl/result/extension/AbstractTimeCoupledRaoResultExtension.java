/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.result.extension;

import com.powsybl.commons.extensions.AbstractExtension;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.commons.TemporalData;
import com.powsybl.openrao.commons.TemporalDataImpl;
import com.powsybl.openrao.data.raoresult.api.RaoResult;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
public abstract class AbstractTimeCoupledRaoResultExtension<T extends AbstractExtension<RaoResult>> extends AbstractExtension<RaoResult> {
    protected final TemporalData<T> resultPerTimestamp;

    protected AbstractTimeCoupledRaoResultExtension(TemporalData<T> resultPerTimestamp) {
        this.resultPerTimestamp = new TemporalDataImpl<>();
        resultPerTimestamp.getDataPerTimestamp().forEach(this.resultPerTimestamp::put);
    }

    public List<OffsetDateTime> getTimestamps() {
        return resultPerTimestamp.getTimestamps();
    }

    public T get(OffsetDateTime timestamp) {
        return resultPerTimestamp.getData(timestamp).orElseThrow(
            () -> new OpenRaoException("No result found for timestamp " + DateTimeFormatter.ISO_DATE_TIME.format(timestamp))
        );
    }
}
