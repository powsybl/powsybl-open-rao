/*
 * Copyright (c) 2021, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.raoresult.io.json.deserializers;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.powsybl.commons.extensions.Extension;
import com.powsybl.commons.json.JsonUtil;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.commons.Version;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.raoresult.api.RaoResult;
import com.powsybl.openrao.data.raoresult.impl.RaoResultImpl;
import com.powsybl.openrao.data.raoresult.io.json.RaoResultJsonConstants;
import com.powsybl.openrao.data.raoresult.io.json.RaoResultJsonUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static com.powsybl.openrao.data.raoresult.io.json.RaoResultJsonConstants.INFO;
import static com.powsybl.openrao.data.raoresult.io.json.RaoResultJsonConstants.RAO_RESULT_IO_VERSION;
import static com.powsybl.openrao.data.raoresult.io.json.RaoResultJsonConstants.RAO_RESULT_TYPE;
import static com.powsybl.openrao.data.raoresult.io.json.RaoResultJsonConstants.REMEDIAL_ACTION_ACTIVATIONS;
import static com.powsybl.openrao.data.raoresult.io.json.RaoResultJsonConstants.SECURE;
import static com.powsybl.openrao.data.raoresult.io.json.RaoResultJsonConstants.VERSION;

/**
 * @author Baptiste Seguinot {@literal <baptiste.seguinot at rte-france.com>}
 */
public class RaoResultDeserializer extends JsonDeserializer<RaoResult> {

    private static final Logger LOGGER = LoggerFactory.getLogger(RaoResultDeserializer.class);
    private static final Version CURRENT_VERSION = Version.parse(RAO_RESULT_IO_VERSION);

    private Crac crac;

    private final boolean checkHeaderOnly;

    public RaoResultDeserializer(boolean checkHeaderOnly) {
        this.checkHeaderOnly = checkHeaderOnly;
    }

    public RaoResultDeserializer(Crac crac) {
        this.crac = crac;
        this.checkHeaderOnly = false;
    }

    @Override
    public RaoResult deserialize(JsonParser jsonParser, DeserializationContext deserializationContext) throws IOException {

        List<Extension<RaoResult>> extensions = new ArrayList<>();

        Version version = isValid(jsonParser);
        if (version.major() != 2) {
            throw new OpenRaoException(String.format("Cannot deserialize RaoResult: unexpected version %s (only >= 2.0 versions supported)", version));
        }

        if (checkHeaderOnly) {
            return null;
        }

        RaoResultImpl extensionHolder = RaoResultImpl.builder(crac).build(); // used to deserialize extensions
        RaoResultImpl.RaoResultImplBuilder raoResultBuilder = RaoResultImpl.builder(crac);

        while (jsonParser.nextToken() != JsonToken.END_OBJECT) {
            switch (jsonParser.currentName()) {
                case INFO:
                    // no need to import this
                    jsonParser.nextToken();
                    break;

                case SECURE:
                    jsonParser.nextToken();
                    RaoResultJsonConstants.deserializeSecurityStatus(raoResultBuilder, jsonParser);
                    break;

                case REMEDIAL_ACTION_ACTIVATIONS:
                    jsonParser.nextToken();
                    RemedialActionActivationsDeserializer.deserialize(jsonParser, raoResultBuilder, crac);
                    break;

                case "extensions":
                    jsonParser.nextToken();
                    deserializationContext.setAttribute("crac", crac);
                    extensions = JsonUtil.updateExtensions(jsonParser, deserializationContext, RaoResultJsonUtils.getExtensionSerializers(), extensionHolder);
                    break;
                default:
                    throw new OpenRaoException(String.format("Cannot deserialize RaoResult: unexpected field (%s)", jsonParser.currentName()));
            }
        }

        RaoResult raoResult = raoResultBuilder.build();

        extensions.addAll(extensionHolder.getExtensions());
        extensions.forEach(extension -> extensionHolder.removeExtension((Class) extension.getClass()));
        extensions.forEach(extension -> raoResult.addExtension((Class) extension.getClass(), extension));
        return raoResult;
    }

    public static Version isValid(JsonParser jsonParser) throws IOException {
        String firstFieldName = jsonParser.nextFieldName();
        if (firstFieldName == null) {
            throw new OpenRaoException("The document is empty: it is not a valid RAO result");
        }

        if (!jsonParser.nextTextValue().equals(RAO_RESULT_TYPE)) {
            throw new OpenRaoException(String.format("type of document must be %s", RAO_RESULT_TYPE));
        }
        if (!jsonParser.nextFieldName().equals(VERSION)) {
            throw new OpenRaoException(String.format("%s must contain a version in its second field", RAO_RESULT_TYPE));
        }

        Version jsonFileVersion = Version.parse(jsonParser.nextTextValue());
        checkVersion(jsonFileVersion);
        return jsonFileVersion;
    }

    private static void checkVersion(Version raoResultVersion) {

        if (raoResultVersion.major() < 2) {
            throw new OpenRaoException(String.format("Cannot deserialize RaoResult: unexpected version %s (only >= 2.0 versions supported)", raoResultVersion));
        }

        if (CURRENT_VERSION.major() < raoResultVersion.major()) {
            throw new OpenRaoException(String.format("RAO-result importer %s cannot handle json RAO-result version %s, consider upgrading open-rao version", RAO_RESULT_IO_VERSION, raoResultVersion));
        }

        if (CURRENT_VERSION.minor() < raoResultVersion.minor()) {
            LOGGER.warn("RAO-result importer {} might not be compatible with json RAO-result version {}, consider upgrading open-rao version", RAO_RESULT_IO_VERSION, raoResultVersion);
        }

        // otherwise, all is good !
    }
}
