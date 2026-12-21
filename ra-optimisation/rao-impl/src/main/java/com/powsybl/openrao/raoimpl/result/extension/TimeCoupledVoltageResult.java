/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.result.extension;

import com.powsybl.openrao.commons.TemporalData;
import com.powsybl.openrao.commons.TemporalDataImpl;
import com.powsybl.openrao.data.raoresult.api.extension.VoltageResult;

import java.time.OffsetDateTime;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
public final class TimeCoupledVoltageResult extends AbstractTimeCoupledRaoResultExtension<VoltageResult> {
    private static final String EXTENSION_NAME = "time-coupled-voltage-results";

    private TimeCoupledVoltageResult(TemporalData<VoltageResult> voltageResults) {
        super(voltageResults);
    }

    @Override
    public String getName() {
        return EXTENSION_NAME;
    }

    public static TimeCoupledVoltageResultBuilder builder() {
        return new TimeCoupledVoltageResultBuilder();
    }

    public static final class TimeCoupledVoltageResultBuilder {
        TemporalData<VoltageResult> voltageResults;

        private TimeCoupledVoltageResultBuilder() {
            this.voltageResults = new TemporalDataImpl<>();
        }

        public TimeCoupledVoltageResultBuilder addVoltageResult(OffsetDateTime timestamp, VoltageResult voltageResult) {
            voltageResults.put(timestamp, voltageResult);
            return this;
        }

        public TimeCoupledVoltageResult build() {
            return new TimeCoupledVoltageResult(voltageResults);
        }
    }
}
