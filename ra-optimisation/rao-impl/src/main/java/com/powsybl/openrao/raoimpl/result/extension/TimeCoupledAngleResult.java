/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.result.extension;

import com.powsybl.openrao.commons.TemporalData;
import com.powsybl.openrao.commons.TemporalDataImpl;
import com.powsybl.openrao.data.raoresult.api.extension.AngleResult;

import java.time.OffsetDateTime;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
public final class TimeCoupledAngleResult extends AbstractTimeCoupledRaoResultExtension<AngleResult> {
    private static final String EXTENSION_NAME = "time-coupled-angle-results";

    private TimeCoupledAngleResult(TemporalData<AngleResult> angleResults) {
        super(angleResults);
    }

    @Override
    public String getName() {
        return EXTENSION_NAME;
    }

    public static TimeCoupledAngleResultBuilder builder() {
        return new TimeCoupledAngleResultBuilder();
    }

    public static final class TimeCoupledAngleResultBuilder {
        TemporalData<AngleResult> angleResults;

        private TimeCoupledAngleResultBuilder() {
            this.angleResults = new TemporalDataImpl<>();
        }

        public TimeCoupledAngleResultBuilder addAngleResult(OffsetDateTime timestamp, AngleResult angleResult) {
            angleResults.put(timestamp, angleResult);
            return this;
        }

        public TimeCoupledAngleResult build() {
            return new TimeCoupledAngleResult(angleResults);
        }
    }
}
