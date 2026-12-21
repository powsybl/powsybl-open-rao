/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.result.extension;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.google.auto.service.AutoService;
import com.powsybl.openrao.commons.TemporalData;
import com.powsybl.openrao.data.raoresult.api.extension.CostResult;
import com.powsybl.openrao.data.raoresult.io.json.RaoResultJsonUtils;
import com.powsybl.openrao.data.raoresult.io.json.extension.JsonCostResult;

import java.io.IOException;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
@AutoService(RaoResultJsonUtils.ExtensionSerializer.class)
public class JsonTimeCoupledCostResult extends JsonAbstractTimeCoupledRaoResultExtension<CostResult, TimeCoupledCostResult> {
    @Override
    public TimeCoupledCostResult deserialize(JsonParser jsonParser, DeserializationContext deserializationContext) throws IOException {
        TimeCoupledCostResult.TimeCoupledCostResultBuilder timeCoupledCostResult = TimeCoupledCostResult.builder();
        TemporalData<CostResult> costResults = deserializeAsTemporalData(jsonParser, deserializationContext);
        costResults.getDataPerTimestamp().forEach(timeCoupledCostResult::addCostResult);
        return timeCoupledCostResult.build();
    }

    @Override
    public String getExtensionName() {
        return "time-coupled-cost-results";
    }

    @Override
    protected RaoResultJsonUtils.ExtensionSerializer<CostResult> getIndividualSerializer() {
        return new JsonCostResult();
    }

    @Override
    public Class<? super TimeCoupledCostResult> getExtensionClass() {
        return TimeCoupledCostResult.class;
    }
}
