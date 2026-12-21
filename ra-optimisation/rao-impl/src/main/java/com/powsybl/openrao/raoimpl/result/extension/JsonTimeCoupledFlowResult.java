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
import com.powsybl.openrao.data.raoresult.api.extension.FlowResult;
import com.powsybl.openrao.data.raoresult.io.json.RaoResultJsonUtils;
import com.powsybl.openrao.data.raoresult.io.json.extension.JsonFlowResult;

import java.io.IOException;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
@AutoService(RaoResultJsonUtils.ExtensionSerializer.class)
public class JsonTimeCoupledFlowResult extends JsonAbstractTimeCoupledRaoResultExtension<FlowResult, TimeCoupledFlowResult> {
    @Override
    public TimeCoupledFlowResult deserialize(JsonParser jsonParser, DeserializationContext deserializationContext) throws IOException {
        TimeCoupledFlowResult.TimeCoupledFlowResultBuilder timeCoupledFlowResult = TimeCoupledFlowResult.builder();
        TemporalData<FlowResult> flowResults = deserializeAsTemporalData(jsonParser, deserializationContext);
        flowResults.getDataPerTimestamp().forEach(timeCoupledFlowResult::addFlowResult);
        return timeCoupledFlowResult.build();
    }

    @Override
    public String getExtensionName() {
        return "time-coupled-flow-results";
    }

    @Override
    protected RaoResultJsonUtils.ExtensionSerializer<FlowResult> getIndividualSerializer() {
        return new JsonFlowResult();
    }

    @Override
    public Class<? super TimeCoupledFlowResult> getExtensionClass() {
        return TimeCoupledFlowResult.class;
    }
}
