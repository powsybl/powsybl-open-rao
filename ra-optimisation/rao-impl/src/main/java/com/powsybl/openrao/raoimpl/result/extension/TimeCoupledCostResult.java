/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.result.extension;

import com.powsybl.openrao.commons.TemporalData;
import com.powsybl.openrao.commons.TemporalDataImpl;
import com.powsybl.openrao.data.raoresult.api.extension.CostResult;

import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.Set;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
public final class TimeCoupledCostResult extends AbstractTimeCoupledRaoResultExtension<CostResult> {
    private static final String EXTENSION_NAME = "time-coupled-cost-results";

    private TimeCoupledCostResult(TemporalData<CostResult> costResults) {
        super(costResults);
    }

    public Set<String> getVirtualCostNames() {
        Set<String> allVirtualCostNames = new HashSet<>();
        resultPerTimestamp.getDataPerTimestamp().values().forEach(costResult -> allVirtualCostNames.addAll(costResult.getVirtualCostNames()));
        return allVirtualCostNames;
    }

    public Set<String> getVirtualCostNames(OffsetDateTime timestamp) {
        return get(timestamp).getVirtualCostNames();
    }

    @Override
    public String getName() {
        return EXTENSION_NAME;
    }

    public static TimeCoupledCostResultBuilder builder() {
        return new TimeCoupledCostResultBuilder();
    }

    public static final class TimeCoupledCostResultBuilder {
        TemporalData<CostResult> costResults;

        private TimeCoupledCostResultBuilder() {
            this.costResults = new TemporalDataImpl<>();
        }

        public TimeCoupledCostResultBuilder addCostResult(OffsetDateTime timestamp, CostResult costResult) {
            costResults.put(timestamp, costResult);
            return this;
        }

        public TimeCoupledCostResult build() {
            return new TimeCoupledCostResult(costResults);
        }
    }
}
