/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.result.extension;

import com.powsybl.openrao.commons.TemporalData;
import com.powsybl.openrao.commons.TemporalDataImpl;
import com.powsybl.openrao.data.raoresult.api.extension.FlowResult;

import java.time.OffsetDateTime;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
public final class TimeCoupledFlowResult extends AbstractTimeCoupledRaoResultExtension<FlowResult> {
    private static final String EXTENSION_NAME = "time-coupled-flow-results";

    private TimeCoupledFlowResult(TemporalData<FlowResult> flowResults) {
        super(flowResults);
    }

    @Override
    public String getName() {
        return EXTENSION_NAME;
    }

    public static TimeCoupledFlowResultBuilder builder() {
        return new TimeCoupledFlowResultBuilder();
    }

    public static final class TimeCoupledFlowResultBuilder {
        TemporalData<FlowResult> flowResults;

        private TimeCoupledFlowResultBuilder() {
            this.flowResults = new TemporalDataImpl<>();
        }

        public TimeCoupledFlowResultBuilder addFlowResult(OffsetDateTime timestamp, FlowResult flowResult) {
            flowResults.put(timestamp, flowResult);
            return this;
        }

        public TimeCoupledFlowResult build() {
            return new TimeCoupledFlowResult(flowResults);
        }
    }
}
