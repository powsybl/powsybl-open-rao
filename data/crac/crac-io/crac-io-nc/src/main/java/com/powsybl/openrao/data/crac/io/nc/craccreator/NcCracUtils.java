/*
 * Copyright (c) 2023, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.io.nc.craccreator;

import com.powsybl.iidm.network.Branch;
import com.powsybl.iidm.network.CurrentLimits;
import com.powsybl.iidm.network.LoadingLimits;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.OperationalLimitsGroup;
import com.powsybl.iidm.network.TwoSides;
import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.commons.TsoEICode;
import com.powsybl.openrao.data.crac.io.commons.OpenRaoImportException;
import com.powsybl.openrao.data.crac.io.commons.api.ImportStatus;
import com.powsybl.openrao.data.crac.io.nc.craccreator.constants.NcConstants;
import com.powsybl.openrao.data.crac.io.nc.craccreator.constants.NcKeyword;
import com.powsybl.openrao.data.crac.io.nc.craccreator.constants.OverridingObjectsFields;
import com.powsybl.openrao.data.crac.io.nc.craccreator.constants.PropertyReference;
import com.powsybl.triplestore.api.PropertyBag;
import com.powsybl.triplestore.api.PropertyBags;

import java.time.DateTimeException;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * @author Jean-Pierre Arnould {@literal <jean-pierre.arnould at rte-france.com>}
 */
public final class NcCracUtils {

    private NcCracUtils() {

    }

    public static String getUniqueName(String prefixUrl, String suffix) {
        return getTsoNameFromUrl(prefixUrl).map(tsoName -> tsoName.concat("_").concat(suffix)).orElse(suffix);
    }

    public static Optional<String> createElementName(String nativeElementName, String tsoNameUrl) {
        if (nativeElementName != null) {
            if (tsoNameUrl != null) {
                return Optional.of(getUniqueName(tsoNameUrl, nativeElementName));
            }
            return Optional.of(nativeElementName);
        } else {
            return Optional.empty();
        }
    }

    public static boolean isValidInterval(OffsetDateTime dateTime, String startTime, String endTime) {
        if (Objects.isNull(dateTime) || Objects.isNull(startTime) || Objects.isNull(endTime)) {
            return false;
        }
        try {
            OffsetDateTime startDateTime = OffsetDateTime.parse(startTime);
            OffsetDateTime endDateTime = OffsetDateTime.parse(endTime);
            return !dateTime.isBefore(startDateTime) && !dateTime.isAfter(endDateTime);
        } catch (DateTimeParseException e) {
            return false;
        }
    }

    public static int convertDurationToSeconds(String duration) {
        Pattern removeYearAndMonthPattern = Pattern.compile("P(?:0Y)?(?:0M)?(\\d+D)?(T(?:\\d+H)?(?:\\d+M)?(?:\\d+S)?)?");
        Matcher matcher = removeYearAndMonthPattern.matcher(duration);
        String durationWithoutYearAndMonth;
        if (matcher.matches()) {
            durationWithoutYearAndMonth = "P" + (matcher.group(1) == null ? "" : matcher.group(1)) + (matcher.group(2) == null ? "" : matcher.group(2));
        } else {
            durationWithoutYearAndMonth = duration;
        }

        try {
            return (int) java.time.Duration.parse(durationWithoutYearAndMonth).get(ChronoUnit.SECONDS);
        } catch (DateTimeException dateTimeException) {
            throw new OpenRaoException("Error occurred while converting time to implement to seconds for duration: " + durationWithoutYearAndMonth);
        }
    }

    public static void checkPropertyReference(String remedialActionId, String gridStateAlterationType, PropertyReference expectedPropertyReference, String actualPropertyReference) {
        if (!expectedPropertyReference.matches(actualPropertyReference)) {
            throw new OpenRaoImportException(
                ImportStatus.INCONSISTENCY_IN_DATA,
                String.format("Remedial action %s will not be imported because %s must have a property reference with %s value, but it was: %s",
                    remedialActionId, gridStateAlterationType, expectedPropertyReference, actualPropertyReference)
            );
        }
    }

    public static boolean checkProfileValidityInterval(PropertyBag propertyBag, OffsetDateTime importTimestamp) {
        String startTime = propertyBag.get(NcConstants.REQUEST_HEADER_START_DATE);
        String endTime = propertyBag.get(NcConstants.REQUEST_HEADER_END_DATE);
        return isValidInterval(importTimestamp, startTime, endTime);
    }

    public static boolean checkProfileKeyword(PropertyBag propertyBag, NcKeyword ncKeyword) {
        String keyword = propertyBag.get(NcConstants.REQUEST_HEADER_KEYWORD);
        return ncKeyword.toString().equals(keyword);
    }

    public static Set<String> addFileToSet(Map<String, Set<String>> map, String contextName, String keyword) {
        Set<String> returnSet = map.getOrDefault(keyword, new HashSet<>());
        returnSet.add(contextName);
        return returnSet;
    }

    public static PropertyBags overrideData(PropertyBags propertyBags, Map<String, String> dataMap, OverridingObjectsFields overridingObjectsFields) {
        for (PropertyBag propertyBag : propertyBags) {
            String id = propertyBag.getId(overridingObjectsFields.getObjectName());
            String data = dataMap.get(id);
            if (data != null) {
                propertyBag.put(overridingObjectsFields.getInitialFieldName(), data);
            }
        }
        return propertyBags;
    }

    public static String getEicFromUrl(String url) {
        Pattern referencedataEicPattern = Pattern.compile("http://energy.referencedata.eu/EIC/([A-Z0-9_+\\-]{16})");
        Matcher referencedataMatcher = referencedataEicPattern.matcher(url);
        if (referencedataMatcher.find()) {
            return referencedataMatcher.group(1);
        }
        Pattern entsoeEicPattern = Pattern.compile("http://entsoe.eu/#_(.*)");
        Matcher entsoeMatcher = entsoeEicPattern.matcher(url);
        return entsoeMatcher.find() ? entsoeMatcher.group(1) : null;
    }

    public static Optional<String> getTsoNameFromUrl(String url) {
        return TsoEICode.fromEICode(getEicFromUrl(url)).map(TsoEICode::getDisplayName);
    }

    public static String safeGetOperator(String url) {
        return url == null ? null : getTsoNameFromUrl(url).orElse(getEicFromUrl(url));
    }

    public static Map<String, CurrentLimitData> mapCurrentLimitsToBranches(Network network) {
        Map<String, CurrentLimitData> branchPerLimit = new HashMap<>();
        for (Branch<?> branch : network.getBranches()) {
            for (TwoSides twoSides : TwoSides.values()) {
                for (String operationalLimitGroupId : branch.getAllSelectedOperationalLimitsGroupIds(twoSides)) {
                    OperationalLimitsGroup group = twoSides == TwoSides.ONE
                        ? branch.getOperationalLimitsGroup1(operationalLimitGroupId).orElseThrow()
                        : branch.getOperationalLimitsGroup2(operationalLimitGroupId).orElseThrow();
                    Optional<CurrentLimits> currentLimits = group.getCurrentLimits();
                    if (currentLimits.isPresent()) {
                        String patlId = group.getProperty("CGMES.OperationalLimit_CurrentLimit_patl", null);
                        if (patlId != null) {
                            branchPerLimit.put(patlId, new CurrentLimitData(patlId, branch.getId(), twoSides, Integer.MAX_VALUE, currentLimits.get().getPermanentLimit()));
                        }
                        for (LoadingLimits.TemporaryLimit tatl : currentLimits.get().getTemporaryLimits()) {
                            String tatlId = group.getProperty("CGMES.OperationalLimit_CurrentLimit_tatl_" + tatl.getAcceptableDuration(), null);
                            if (tatlId != null) {
                                branchPerLimit.put(tatlId, new CurrentLimitData(tatlId, branch.getId(), twoSides, tatl.getAcceptableDuration(), tatl.getValue()));
                            }
                        }
                    }
                }
            }
        }
        return branchPerLimit;
    }

    public record CurrentLimitData(String limitId, String branchId, TwoSides twoSides, int acceptableDuration, double value) {
    }

    public static <T, K> Map<K, Set<T>> aggregateOn(Set<T> objects, Function<T, K> on) {
        Map<K, Set<T>> ncObjectsPerAttribute = new HashMap<>();
        for (T ncObject : objects) {
            K attributeValue = on.apply(ncObject);
            ncObjectsPerAttribute.computeIfAbsent(attributeValue, k -> new HashSet<>()).add(ncObject);
        }
        return ncObjectsPerAttribute;
    }
}
