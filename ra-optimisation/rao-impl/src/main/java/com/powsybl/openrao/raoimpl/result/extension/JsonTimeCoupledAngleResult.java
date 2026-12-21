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
import com.powsybl.openrao.data.raoresult.api.extension.AngleResult;
import com.powsybl.openrao.data.raoresult.io.json.RaoResultJsonUtils;
import com.powsybl.openrao.data.raoresult.io.json.extension.JsonAngleResult;

import java.io.IOException;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
@AutoService(RaoResultJsonUtils.ExtensionSerializer.class)
public class JsonTimeCoupledAngleResult extends JsonAbstractTimeCoupledRaoResultExtension<AngleResult, TimeCoupledAngleResult> {
    @Override
    public TimeCoupledAngleResult deserialize(JsonParser jsonParser, DeserializationContext deserializationContext) throws IOException {
        TimeCoupledAngleResult.TimeCoupledAngleResultBuilder timeCoupledAngleResult = TimeCoupledAngleResult.builder();
        TemporalData<AngleResult> angleResults = deserializeAsTemporalData(jsonParser, deserializationContext);
        angleResults.getDataPerTimestamp().forEach(timeCoupledAngleResult::addAngleResult);
        return timeCoupledAngleResult.build();
    }

    @Override
    public String getExtensionName() {
        return "time-coupled-angle-results";
    }

    @Override
    protected RaoResultJsonUtils.ExtensionSerializer<AngleResult> getIndividualSerializer() {
        return new JsonAngleResult();
    }

    @Override
    public Class<? super TimeCoupledAngleResult> getExtensionClass() {
        return TimeCoupledAngleResult.class;
    }
}
