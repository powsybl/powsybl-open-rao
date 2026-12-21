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
import com.powsybl.openrao.data.raoresult.api.extension.VoltageResult;
import com.powsybl.openrao.data.raoresult.io.json.RaoResultJsonUtils;
import com.powsybl.openrao.data.raoresult.io.json.extension.JsonVoltageResult;

import java.io.IOException;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
@AutoService(RaoResultJsonUtils.ExtensionSerializer.class)
public class JsonTimeCoupledVoltageResult extends JsonAbstractTimeCoupledRaoResultExtension<VoltageResult, TimeCoupledVoltageResult> {
    @Override
    public TimeCoupledVoltageResult deserialize(JsonParser jsonParser, DeserializationContext deserializationContext) throws IOException {
        TimeCoupledVoltageResult.TimeCoupledVoltageResultBuilder timeCoupledVoltageResult = TimeCoupledVoltageResult.builder();
        TemporalData<VoltageResult> voltageResults = deserializeAsTemporalData(jsonParser, deserializationContext);
        voltageResults.getDataPerTimestamp().forEach(timeCoupledVoltageResult::addVoltageResult);
        return timeCoupledVoltageResult.build();
    }

    @Override
    public String getExtensionName() {
        return "time-coupled-voltage-results";
    }

    @Override
    protected RaoResultJsonUtils.ExtensionSerializer<VoltageResult> getIndividualSerializer() {
        return new JsonVoltageResult();
    }

    @Override
    public Class<? super TimeCoupledVoltageResult> getExtensionClass() {
        return TimeCoupledVoltageResult.class;
    }
}
