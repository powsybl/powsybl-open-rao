/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.io.nc.craccreator;

import com.powsybl.openrao.commons.Version;
import com.powsybl.openrao.commons.logs.OpenRaoLoggerProvider;
import com.powsybl.openrao.data.crac.io.nc.craccreator.constants.NcKeyword;
import com.powsybl.triplestore.api.PropertyBag;

import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * TODO: update SPARQL queries to make keyword, startDate and conformsTo mandatory
 *
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
public final class HeaderChecker {

    private static final Version MIN_VERSION = new Version(2, 2);
    private static final Version MAX_VERSION = new Version(2, 5);
    private static final Pattern VERSION_PATTERN_OLD = Pattern.compile("http://entsoe\\.eu/ns/CIM/(?<name>[A-Za-z]+)-EU/(?<version>[1-9]\\d*\\.[0-9]+)");
    private static final Pattern VERSION_PATTERN_NEW = Pattern.compile("https://ap\\.cim4\\.eu/(?<name>[A-Za-z]+)/(?<version>[1-9]\\d*\\.[0-9]+)");

    private HeaderChecker() {
    }

    public static ProfileMetadata checkHeader(PropertyBag propertyBag, String fileName, OffsetDateTime timestamp) {
        // 1. Retrieve keyword
        NcKeyword keyword = NcKeyword.find(propertyBag.get("keyword"));
        if (keyword == null) {
            OpenRaoLoggerProvider.BUSINESS_WARNS.warn("[NC Importer] File {} ignored because its keyword {} does not match any supported NC keyword.", fileName, propertyBag.get("keyword"));
            return ProfileMetadata.invalid(fileName);
        }

        // 2. Retrieve version
        String conformsTo = propertyBag.get("conformsTo");
        Matcher matcherOld = null;
        Matcher matcherNew = null;
        if (conformsTo != null) {
            for (String candidate : conformsTo.split("\\|")) {
                Matcher candidateMatcherOld = VERSION_PATTERN_OLD.matcher(candidate);
                Matcher candidateMatcherNew = VERSION_PATTERN_NEW.matcher(candidate);
                if (candidateMatcherOld.matches() || candidateMatcherNew.matches()) {
                    matcherOld = candidateMatcherOld;
                    matcherNew = candidateMatcherNew;
                    break;
                }
            }
        }
        if (matcherOld == null) {
            // no candidate matched; keep matchers against the whole (possibly empty) string so downstream checks fail consistently
            matcherOld = VERSION_PATTERN_OLD.matcher(conformsTo == null ? "" : conformsTo);
            matcherNew = VERSION_PATTERN_NEW.matcher(conformsTo == null ? "" : conformsTo);
        }
        // the following only holds for true NC profiles
        if (keyword != NcKeyword.CGMES) {
            if (!matcherOld.matches() && !matcherNew.matches()) {
                OpenRaoLoggerProvider.BUSINESS_WARNS.warn("[NC Importer] File {} ignored because its `conformTo` {} does not conform to a known NC profile.", fileName, conformsTo);
                return ProfileMetadata.invalid(fileName);
            }
            String profileName = matcherOld.matches() ? matcherOld.group("name") : matcherNew.group("name");
            if (!keyword.getFullName().equals(profileName)) {
                OpenRaoLoggerProvider.BUSINESS_WARNS.warn("[NC Importer] File {} ignored because its keyword {} is not consistent with the declared type (expected {}, got {}).",
                    fileName, keyword.toString(), keyword.getFullName(), profileName);
                return ProfileMetadata.invalid(fileName);
            }
        }
        Version profileVersion = matcherOld.matches() ? Version.parse(matcherOld.group("version")) : Version.parse(matcherNew.group("version"));

        // the following only holds for true NC profiles
        if (keyword != NcKeyword.CGMES) {
            if (MIN_VERSION.compareTo(profileVersion) > 0) {
                OpenRaoLoggerProvider.BUSINESS_WARNS.warn("[NC Importer] File {} ignored because its version {} is not supported by OpenRAO (minimum supported version is {}).",
                    fileName, profileVersion, MIN_VERSION);
                return ProfileMetadata.invalid(fileName);
            }
            if (MAX_VERSION.compareTo(profileVersion) < 0) {
                OpenRaoLoggerProvider.BUSINESS_WARNS.warn("[NC Importer] File {} ignored because its version {} is not supported by OpenRAO (maximum supported version is {}).",
                    fileName, profileVersion, MAX_VERSION);
                return ProfileMetadata.invalid(fileName);
            }
        }

        // 3. Check timewise validity
        OffsetDateTime startTimestamp = parseDateTime(propertyBag.get("startDate"), OffsetDateTime.MIN);
        if (startTimestamp == null) {
            OpenRaoLoggerProvider.BUSINESS_WARNS.warn("[NC Importer] File {} ignored because its validity start date is invalid.", fileName);
            return ProfileMetadata.invalid(fileName);
        }
        if (startTimestamp.isAfter(timestamp)) {
            OpenRaoLoggerProvider.BUSINESS_WARNS.warn("[NC Importer] File {} ignored because its validity start date {} is posterior to the import timestamp.", fileName, startTimestamp);
            return ProfileMetadata.invalid(fileName);
        }
        OffsetDateTime endTimestamp = parseDateTime(propertyBag.get("endDate"), OffsetDateTime.MAX);
        if (endTimestamp == null) {
            OpenRaoLoggerProvider.BUSINESS_WARNS.warn("[NC Importer] File {} ignored because its validity end date is invalid.", fileName);
            return ProfileMetadata.invalid(fileName);
        }
        if (endTimestamp.isBefore(timestamp)) {
            OpenRaoLoggerProvider.BUSINESS_WARNS.warn("[NC Importer] File {} ignored because its validity end date {} is anterior to the import timestamp.", fileName, endTimestamp);
            return ProfileMetadata.invalid(fileName);
        }

        return ProfileMetadata.valid(fileName, keyword, profileVersion, startTimestamp, endTimestamp);
    }

    private static OffsetDateTime parseDateTime(String dateTime, OffsetDateTime defaultValue) {
        if (dateTime == null) {
            return defaultValue;
        }
        try {
            return OffsetDateTime.parse(dateTime);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
