/*
 * Copyright (c) 2019, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.io.json;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.google.auto.service.AutoService;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.cnec.FlowCnec;
import com.powsybl.openrao.data.crac.api.io.Exporter;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.io.json.serializers.CracJsonSerializerModule;
import com.powsybl.openrao.data.crac.io.json.serializers.CracSerializer;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.Objects;
import java.util.function.Predicate;

import static com.powsybl.commons.json.JsonUtil.createObjectMapper;

/**
 * CRAC object export in json format
 *
 * @author Viktor Terrier {@literal <viktor.terrier at rte-france.com>}
 */
@AutoService(Exporter.class)
public class JsonExport implements Exporter {

    private static final String JSON_FORMAT = "JSON";

    @Override
    public String getFormat() {
        return JSON_FORMAT;
    }

    @Override
    public void exportData(Crac crac, OutputStream outputStream) {
        exportData(crac, outputStream, flowCnec -> true, networkAction -> true);
    }

    /**
     * Exports only a part of the flow CNECs and of the network actions of the CRAC. Every flow CNEC a usage rule of an
     * exported network action refers to must be exported: the file could not be imported otherwise.
     *
     * @param flowCnecFilter      tells whether a flow CNEC is exported
     * @param networkActionFilter tells whether a network action is exported
     */
    public void exportData(Crac crac, OutputStream outputStream, Predicate<FlowCnec> flowCnecFilter, Predicate<NetworkAction> networkActionFilter) {
        Objects.requireNonNull(flowCnecFilter);
        Objects.requireNonNull(networkActionFilter);
        try {
            ObjectMapper objectMapper = createObjectMapper();
            objectMapper.setSerializationInclusion(JsonInclude.Include.NON_NULL);
            SimpleModule module = new CracJsonSerializerModule();
            objectMapper.registerModule(module);
            ObjectWriter writer = objectMapper.writerWithDefaultPrettyPrinter()
                .withAttribute(CracSerializer.FLOW_CNEC_FILTER_ATTRIBUTE, flowCnecFilter)
                .withAttribute(CracSerializer.NETWORK_ACTION_FILTER_ATTRIBUTE, networkActionFilter);
            writer.writeValue(outputStream, crac);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
