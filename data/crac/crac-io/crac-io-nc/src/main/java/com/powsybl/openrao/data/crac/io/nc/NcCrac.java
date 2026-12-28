/*
 * Copyright (c) 2023, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.io.nc;

import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.commons.Version;
import com.powsybl.openrao.commons.logs.OpenRaoLoggerProvider;
import com.powsybl.openrao.data.crac.io.nc.craccreator.HeaderChecker;
import com.powsybl.openrao.data.crac.io.nc.craccreator.NcCracUtils;
import com.powsybl.openrao.data.crac.io.nc.craccreator.NcPropertyBagsConverter;
import com.powsybl.openrao.data.crac.io.nc.craccreator.ProfileMetadata;
import com.powsybl.openrao.data.crac.io.nc.craccreator.constants.HeaderType;
import com.powsybl.openrao.data.crac.io.nc.craccreator.constants.NcConstants;
import com.powsybl.openrao.data.crac.io.nc.craccreator.constants.NcKeyword;
import com.powsybl.openrao.data.crac.io.nc.craccreator.constants.OverridingObjectsFields;
import com.powsybl.openrao.data.crac.io.nc.objects.*;
import com.powsybl.triplestore.api.PropertyBag;
import com.powsybl.triplestore.api.PropertyBags;
import com.powsybl.triplestore.api.QueryCatalog;
import com.powsybl.triplestore.api.TripleStore;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static com.powsybl.openrao.data.crac.io.nc.craccreator.constants.NcConstants.SPARQL_FILE_NC_PROFILE;

/**
 * @author Jean-Pierre Arnould {@literal <jean-pierre.arnould at rte-france.com>}
 */
public class NcCrac {

    private final TripleStore tripleStoreNcCrac;

    private final QueryCatalog queryCatalogNcCrac;

    private Map<String, Set<String>> keywordMap = new HashMap<>();
    private Map<String, Map<String, String>> namespaceMap;
    private Map<String, ProfileMetadata> profileMetadataMap = new HashMap<>();
    private Map<String, String> overridingData;
    private OffsetDateTime importTimestamp;
    private Version raAndSisVersion;

    public NcCrac(TripleStore tripleStoreNcCrac, Map<String, Map<String, String>> namespaceMap, OffsetDateTime importTimestamp) {
        this.tripleStoreNcCrac = tripleStoreNcCrac;
        this.importTimestamp = importTimestamp;
        this.namespaceMap = namespaceMap;
        this.queryCatalogNcCrac = new QueryCatalog(SPARQL_FILE_NC_PROFILE); // TODO: we should only have on nc.sparql file
        clearIrrelevantContextsAndPopulateProfileMetadataMap();
        populateKeywordMap();
        setRAandSisVersion();
        this.namespaceMap = namespaceMap;
        setOverridingData(importTimestamp);
    }

    private void setRAandSisVersion() {
        // All the RemedialAction profile and SIS profile need to be the same version
        Set<String> raAndSisProfiles = new HashSet<>();
        raAndSisProfiles.addAll(keywordMap.getOrDefault(NcKeyword.REMEDIAL_ACTION.toString(), Collections.emptySet()));
        raAndSisProfiles.addAll(keywordMap.getOrDefault(NcKeyword.STATE_INSTRUCTION_SCHEDULE.toString(), Collections.emptySet()));

        Set<Version> profileVersions = raAndSisProfiles.stream()
            .map(profileMetadataMap::get)
            .filter(Objects::nonNull)
            .map(ProfileMetadata::version)
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());

        if (profileVersions.size() > 1) {
            throw new OpenRaoException("Remedial Action and State Instruction Schedule profiles must have the same NC version");
        }

        if (!profileVersions.isEmpty()) {
            this.raAndSisVersion = profileVersions.stream().findFirst().orElseThrow();
        }

    }

    public Version getRaAndSisVersion() {
        return raAndSisVersion;
    }

    public Map<String, Map<String, String>> getNamespaceMap() {
        return namespaceMap;
    }

    public void clearContext(String context) {
        tripleStoreNcCrac.clear(context);
    }

    private Set<String> getContextNamesToRequest(NcKeyword keyword) {
        return keywordMap.getOrDefault(keyword.toString(), Collections.emptySet());
    }

    public Map<String, PropertyBags> getHeaders() {
        Map<String, PropertyBags> returnMap = new HashMap<>();
        tripleStoreNcCrac.contextNames().forEach(context -> returnMap.put(context, queryTripleStore(NcConstants.REQUEST_HEADER, Set.of(context))));
        return returnMap;
    }

    public PropertyBags getPropertyBags(NcKeyword keyword, String... queries) {
        Set<String> namesToRequest = getContextNamesToRequest(keyword);
        if (namesToRequest.isEmpty()) {
            return new PropertyBags();
        }
        return this.queryTripleStore(List.of(queries), namesToRequest);
    }

    public PropertyBags getPropertyBags(NcKeyword keyword, OverridingObjectsFields withOverride, String... queries) {
        return withOverride == null ? getPropertyBags(keyword, queries) : NcCracUtils.overrideData(getPropertyBags(keyword, queries), overridingData, withOverride);
    }

    public Set<Contingency> getContingencies() {
        return new NcPropertyBagsConverter<>(Contingency::fromPropertyBag)
            .convert(getPropertyBags(NcKeyword.CONTINGENCY, OverridingObjectsFields.CONTINGENCY, NcConstants.REQUEST_ORDINARY_CONTINGENCY,
                                     NcConstants.REQUEST_EXCEPTIONAL_CONTINGENCY, NcConstants.REQUEST_OUT_OF_RANGE_CONTINGENCY));
    }

    public Set<ContingencyEquipment> getContingencyEquipments() {
        return new NcPropertyBagsConverter<>(ContingencyEquipment::fromPropertyBag)
            .convert(getPropertyBags(NcKeyword.CONTINGENCY, NcConstants.REQUEST_CONTINGENCY_EQUIPMENT));
    }

    public Set<AssessedElement> getAssessedElements() {
        return new NcPropertyBagsConverter<>(AssessedElement::fromPropertyBag)
            .convert(getPropertyBags(NcKeyword.ASSESSED_ELEMENT, OverridingObjectsFields.ASSESSED_ELEMENT, NcConstants.REQUEST_ASSESSED_ELEMENT));
    }

    public Set<AssessedElementWithContingency> getAssessedElementWithContingencies() {
        return new NcPropertyBagsConverter<>(AssessedElementWithContingency::fromPropertyBag)
            .convert(getPropertyBags(NcKeyword.ASSESSED_ELEMENT, OverridingObjectsFields.ASSESSED_ELEMENT_WITH_CONTINGENCY, NcConstants.REQUEST_ASSESSED_ELEMENT_WITH_CONTINGENCY));
    }

    public Set<AssessedElementWithRemedialAction> getAssessedElementWithRemedialActions() {
        return new NcPropertyBagsConverter<>(AssessedElementWithRemedialAction::fromPropertyBag)
            .convert(getPropertyBags(NcKeyword.ASSESSED_ELEMENT, OverridingObjectsFields.ASSESSED_ELEMENT_WITH_REMEDIAL_ACTION, NcConstants.REQUEST_ASSESSED_ELEMENT_WITH_REMEDIAL_ACTION));
    }

    public Set<VoltageLimit> getVoltageLimits() {
        return new NcPropertyBagsConverter<>(VoltageLimit::fromPropertyBag)
            .convert(getPropertyBags(NcKeyword.CGMES, OverridingObjectsFields.VOLTAGE_LIMIT, NcConstants.REQUEST_VOLTAGE_LIMIT));
    }

    public Set<VoltageAngleLimit> getVoltageAngleLimits() {
        return new NcPropertyBagsConverter<>(VoltageAngleLimit::fromPropertyBag)
            .convert(getPropertyBags(NcKeyword.EQUIPMENT_RELIABILITY, OverridingObjectsFields.VOLTAGE_ANGLE_LIMIT, NcConstants.REQUEST_VOLTAGE_ANGLE_LIMIT));
    }

    public Set<GridStateAlterationRemedialAction> getGridStateAlterationRemedialActions() {
        return new NcPropertyBagsConverter<>(GridStateAlterationRemedialAction::fromPropertyBag)
            .convert(getPropertyBags(NcKeyword.REMEDIAL_ACTION, OverridingObjectsFields.GRID_STATE_ALTERATION_REMEDIAL_ACTION, NcConstants.GRID_STATE_ALTERATION_REMEDIAL_ACTION));
    }

    /**
     * Reads the CountertradeRemedialActions from the RA profile and completes them with the data of the SIS and SSI profiles.
     * <p>
     * The CountertradeRemedialActions are retrieved as follows:
     * <ol>
     *     <li>Read the CountertradeRemedialActions from the RA profile.</li>
     *     <li>Read the RemedialActionDependencies from the RA profile whose RemedialAction is one of these
     *     CountertradeRemedialActions. Their {@code normalEnabled} field is already overridden by the SSI
     *     {@code enabled} field, so disabled dependencies are ignored.</li>
     *     <li>Read the RemedialActionGroups from the RA profile linked to a CountertradeRemedialAction through
     *     these dependencies.</li>
     *     <li>Read the CountertradeRemedialActions from the SSI profile.</li>
     *     <li>Read the RemedialActionGroups from the SSI profile whose mRID matches one of the groups found in step 3.</li>
     *     <li>Read the AvailabilityTimePoints from the SIS profile that apply at the import timestamp (see
     *     {@link #getSisAvailabilityTimePoints(Set)}).</li>
     *     <li>Complete each CountertradeRemedialAction of the RA profile with its SIS and SSI data:
     *         <ul>
     *             <li>the availability of the SIS AvailabilityTimePoint, if it has one, replaces the RA profile one;</li>
     *             <li>the values set on the CountertradeRemedialAction itself in the SSI profile (maximum regulating
     *             up/down and availability override) replace the RA and SIS profiles ones;</li>
     *             <li>the values set on the linked RemedialActionGroup in the SSI profile (maximum regulating
     *             up/down) are stored in separate fields, so that the creator can check their consistency with
     *             the CountertradeRemedialAction ones.</li>
     *         </ul>
     *     </li>
     * </ol>
     *
     * @return the CountertradeRemedialActions of the RA profile, completed with the SIS and SSI data
     */
    public Set<CountertradeRemedialAction> getCountertradeRemedialActions() {
        PropertyBags raProps = getPropertyBags(NcKeyword.REMEDIAL_ACTION, NcConstants.COUNTERTRADE_REMEDIAL_ACTION);
        Set<String> countertradeIds = raProps.stream()
            .map(raPb -> raPb.getId(NcConstants.COUNTERTRADE_REMEDIAL_ACTION))
            .collect(Collectors.toSet());

        Map<String, String> groupIdByCountertradeId = new HashMap<>();
        for (RemedialActionDependency dependency : getRemedialActionDependencies()) {
            if (dependency.normalEnabled() && countertradeIds.contains(dependency.remedialAction()) && dependency.dependingRemedialActionGroup() != null) {
                groupIdByCountertradeId.put(dependency.remedialAction(), dependency.dependingRemedialActionGroup());
            }
        }

        Set<String> countertradeGroupIds = getRemedialActionGroups().stream()
            .map(RemedialActionGroup::mrid)
            .filter(groupIdByCountertradeId::containsValue)
            .collect(Collectors.toSet());

        Map<String, PropertyBag> ssiCountertradeById = new HashMap<>();
        for (PropertyBag ssiPb : getPropertyBags(NcKeyword.STEADY_STATE_INSTRUCTION, NcConstants.COUNTERTRADE_REMEDIAL_ACTION_OVERRIDING)) {
            ssiCountertradeById.put(ssiPb.getId(NcConstants.COUNTERTRADE_REMEDIAL_ACTION), ssiPb);
        }

        Map<String, PropertyBag> ssiGroupById = new HashMap<>();
        for (PropertyBag ssiPb : getPropertyBags(NcKeyword.STEADY_STATE_INSTRUCTION, NcConstants.REMEDIAL_ACTION_GROUP_OVERRIDING)) {
            String groupId = ssiPb.getId(NcConstants.REQUEST_REMEDIAL_ACTION_GROUP);
            if (countertradeGroupIds.contains(groupId)) {
                ssiGroupById.put(groupId, ssiPb);
            }
        }

        Map<String, PropertyBag> sisTimePointByCountertradeId = getSisAvailabilityTimePoints(countertradeIds);

        for (PropertyBag raPb : raProps) {
            String id = raPb.getId(NcConstants.COUNTERTRADE_REMEDIAL_ACTION);

            PropertyBag sisTimePointPb = sisTimePointByCountertradeId.get(id);
            if (sisTimePointPb != null) {
                copyIfPresent(sisTimePointPb, raPb, NcConstants.OVERRIDE_AVAILABLE, NcConstants.NORMAL_AVAILABLE);
            }

            PropertyBag ssiCountertradePb = ssiCountertradeById.get(id);
            if (ssiCountertradePb != null) {
                copyIfPresent(ssiCountertradePb, raPb, NcConstants.MAX_REGULATING_UP, NcConstants.MAX_REGULATING_UP);
                copyIfPresent(ssiCountertradePb, raPb, NcConstants.MAX_REGULATING_DOWN, NcConstants.MAX_REGULATING_DOWN);
                copyIfPresent(ssiCountertradePb, raPb, NcConstants.OVERRIDE_AVAILABLE, NcConstants.NORMAL_AVAILABLE);
            }

            PropertyBag ssiGroupPb = ssiGroupById.get(groupIdByCountertradeId.get(id));
            if (ssiGroupPb != null) {
                copyIfPresent(ssiGroupPb, raPb, NcConstants.GROUP_MAX_REGULATING_UP, NcConstants.GROUP_MAX_REGULATING_UP);
                copyIfPresent(ssiGroupPb, raPb, NcConstants.GROUP_MAX_REGULATING_DOWN, NcConstants.GROUP_MAX_REGULATING_DOWN);
            }
        }

        return new NcPropertyBagsConverter<>(CountertradeRemedialAction::fromPropertyBag).convert(raProps);
    }

    public Set<RedispatchRemedialAction> getRedispatchRemedialActions() {
        PropertyBags raProps = getPropertyBags(NcKeyword.REMEDIAL_ACTION, NcConstants.REDISPATCH_REMEDIAL_ACTION);
        return new NcPropertyBagsConverter<>(RedispatchRemedialAction::fromPropertyBag).convert(raProps);
    }

    public Set<PowerShiftKeyStrategy> getPowerShiftKeyStrategies() {
        PropertyBags raProps = getPropertyBags(NcKeyword.REMEDIAL_ACTION, NcConstants.POWER_SHIFT_KEY_STRATEGY);
        return new NcPropertyBagsConverter<>(PowerShiftKeyStrategy::fromPropertyBag).convert(raProps);
    }

    public Set<PowerShiftKeyDistribution> getPowerShiftKeyDistributions() {
        PropertyBags raProps = getPropertyBags(NcKeyword.STATE_INSTRUCTION_SCHEDULE, NcConstants.POWER_SHIFT_KEY_DISTRIBUTION);
        return new NcPropertyBagsConverter<>(PowerShiftKeyDistribution::fromPropertyBag).convert(raProps);
    }

    public Set<PowerShiftKeySchedule> getPowerShiftKeySchedules() {
        PropertyBags raProps = getPropertyBags(NcKeyword.STATE_INSTRUCTION_SCHEDULE, NcConstants.POWER_SHIFT_KEY_SCHEDULE);
        return new NcPropertyBagsConverter<>(PowerShiftKeySchedule::fromPropertyBag).convert(raProps);
    }

    public Set<ParticipationFactorTimePoint> getParticipationFactorTimePoints() {
        PropertyBags raProps = getPropertyBags(NcKeyword.STATE_INSTRUCTION_SCHEDULE, NcConstants.PARTICIPATION_FACTOR_TIME_POINT);
        return new NcPropertyBagsConverter<>(ParticipationFactorTimePoint::fromPropertyBag).convert(raProps);
    }

    public Set<GlskSchedule> getGlskSchedules() {
        PropertyBags raProps = getPropertyBags(NcKeyword.STATE_INSTRUCTION_SCHEDULE, NcConstants.GLSK_SCHEDULE);
        return new NcPropertyBagsConverter<>(GlskSchedule::fromPropertyBag).convert(raProps);
    }

    public Set<GlskBidActionDistribution> getGlskBidActionDistributions() {
        PropertyBags raProps = getPropertyBags(NcKeyword.STATE_INSTRUCTION_SCHEDULE, NcConstants.GLSK_BID_ACTION_DISTRIBUTION);
        return new NcPropertyBagsConverter<>(GlskBidActionDistribution::fromPropertyBag).convert(raProps);
    }

    public Set<PowerBidSchedule> getPowerBidSchedules() {
        PropertyBags raProps = getPropertyBags(NcKeyword.STATE_INSTRUCTION_SCHEDULE, NcConstants.POWER_BID_SCHEDULE);
        return new NcPropertyBagsConverter<>(PowerBidSchedule::fromPropertyBag).convert(raProps);
    }

    public Set<PowerBidScheduleTimePoint> getPowerBidScheduleTimePoints() {
        PropertyBags raProps = getPropertyBags(NcKeyword.STATE_INSTRUCTION_SCHEDULE, NcConstants.POWER_BID_SCHEDULE_TIME_POINT);
        return new NcPropertyBagsConverter<>(PowerBidScheduleTimePoint::fromPropertyBag).convert(raProps);
    }

    private static void copyIfPresent(PropertyBag source, PropertyBag target, String sourceField, String targetField) {
        String value = source.get(sourceField);
        if (value != null) {
            target.put(targetField, value);
        }
    }

    /**
     * Reads, for each of the given remedial actions, the SIS AvailabilityTimePoint that applies at the import timestamp.
     * <p>
     * Only the "next" interpolation is supported: the applicable time point is the first one of the remedial action's
     * GenericAvailableSchedule whose {@code atTime} is not before the import timestamp. GenericAvailableSchedules with
     * another interpolation kind are ignored with a warning. If several GenericAvailableSchedules with the "next"
     * interpolation are defined for a remedial action, only the one with the smallest id is read, with a warning.
     * The SIS profile is also ignored for a remedial action, with a warning, if its GenericAvailableSchedule has no
     * AvailabilityTimePoint at or after the import timestamp.
     *
     * @param remedialActionIds ids of the remedial actions whose availability is read
     * @return the applicable AvailabilityTimePoint of each remedial action, by remedial action id
     */
    private Map<String, PropertyBag> getSisAvailabilityTimePoints(Set<String> remedialActionIds) {
        Map<String, List<PropertyBag>> schedulesByRemedialActionId = new HashMap<>();
        for (PropertyBag schedulePb : getPropertyBags(NcKeyword.STATE_INSTRUCTION_SCHEDULE, NcConstants.GENERIC_AVAILABLE_SCHEDULE)) {
            String remedialActionId = schedulePb.getId(NcConstants.REQUEST_REMEDIAL_ACTION);
            if (remedialActionIds.contains(remedialActionId)) {
                schedulesByRemedialActionId.computeIfAbsent(remedialActionId, id -> new ArrayList<>()).add(schedulePb);
            }
        }

        // For each schedule, keep the first time point that is not before the import timestamp
        Map<String, PropertyBag> nextTimePointByScheduleId = new HashMap<>();
        for (PropertyBag timePointPb : getPropertyBags(NcKeyword.STATE_INSTRUCTION_SCHEDULE, NcConstants.AVAILABILITY_TIME_POINT)) {
            if (!getAtTime(timePointPb).isBefore(importTimestamp)) {
                nextTimePointByScheduleId.merge(timePointPb.getId(NcConstants.GENERIC_AVAILABLE_SCHEDULE), timePointPb,
                    (timePointPb1, timePointPb2) -> getAtTime(timePointPb2).isBefore(getAtTime(timePointPb1)) ? timePointPb2 : timePointPb1);
            }
        }

        Map<String, PropertyBag> timePointByRemedialActionId = new HashMap<>();
        for (Map.Entry<String, List<PropertyBag>> entry : schedulesByRemedialActionId.entrySet()) {
            String remedialActionId = entry.getKey();
            List<PropertyBag> nextSchedulePbs = new ArrayList<>();
            for (PropertyBag schedulePb : entry.getValue()) {
                String interpolationKind = schedulePb.get(NcConstants.INTERPOLATION_KIND);
                if (NcConstants.isNextInterpolationKind(interpolationKind)) {
                    nextSchedulePbs.add(schedulePb);
                } else {
                    OpenRaoLoggerProvider.BUSINESS_WARNS.warn(String.format(
                        "Remedial action %s: the GenericAvailableSchedule %s of the SIS profile will be ignored because its interpolation kind %s is not supported, only %s is.",
                        remedialActionId, schedulePb.getId(NcConstants.GENERIC_AVAILABLE_SCHEDULE), interpolationKind, NcConstants.NEXT_INTERPOLATION_KIND));
                }
            }
            if (nextSchedulePbs.isEmpty()) {
                continue;
            }
            // Only one schedule is read, the one with the smallest id so that the choice does not depend on the reading order
            nextSchedulePbs.sort(Comparator.comparing((PropertyBag schedulePb) -> schedulePb.getId(NcConstants.GENERIC_AVAILABLE_SCHEDULE)));
            String scheduleId = nextSchedulePbs.getFirst().getId(NcConstants.GENERIC_AVAILABLE_SCHEDULE);
            if (nextSchedulePbs.size() > 1) {
                OpenRaoLoggerProvider.BUSINESS_WARNS.warn(String.format(
                    "Remedial action %s: several GenericAvailableSchedules with the %s interpolation kind are defined in the SIS profile, only %s will be used.",
                    remedialActionId, NcConstants.NEXT_INTERPOLATION_KIND, scheduleId));
            }
            PropertyBag timePointPb = nextTimePointByScheduleId.get(scheduleId);
            if (timePointPb == null) {
                OpenRaoLoggerProvider.BUSINESS_WARNS.warn(String.format(
                    "Remedial action %s: the GenericAvailableSchedule %s of the SIS profile will be ignored because it has no AvailabilityTimePoint at or after the import timestamp %s.",
                    remedialActionId, scheduleId, importTimestamp));
                continue;
            }
            timePointByRemedialActionId.put(remedialActionId, timePointPb);
        }
        return timePointByRemedialActionId;
    }

    private static OffsetDateTime getAtTime(PropertyBag timePointPb) {
        return OffsetDateTime.parse(timePointPb.get(NcConstants.AT_TIME));
    }

    public Set<TopologyAction> getTopologyActions() {
        return new NcPropertyBagsConverter<>(TopologyAction::fromPropertyBag)
            .convert(getPropertyBags(NcKeyword.REMEDIAL_ACTION, OverridingObjectsFields.TOPOLOGY_ACTION, NcConstants.TOPOLOGY_ACTION));
    }

    public Set<RotatingMachineAction> getRotatingMachineActions() {
        return new NcPropertyBagsConverter<>(RotatingMachineAction::fromPropertyBag)
            .convert(getPropertyBags(NcKeyword.REMEDIAL_ACTION, OverridingObjectsFields.ROTATING_MACHINE_ACTION, NcConstants.ROTATING_MACHINE_ACTION));
    }

    public Set<ShuntCompensatorModification> getShuntCompensatorModifications() {
        return new NcPropertyBagsConverter<>(ShuntCompensatorModification::fromPropertyBag)
            .convert(getPropertyBags(NcKeyword.REMEDIAL_ACTION, OverridingObjectsFields.SHUNT_COMPENSATOR_MODIFICATION, NcConstants.SHUNT_COMPENSATOR_MODIFICATION));
    }

    public Set<TapPositionAction> getTapPositionActions() {
        return new NcPropertyBagsConverter<>(TapPositionAction::fromPropertyBag)
            .convert(getPropertyBags(NcKeyword.REMEDIAL_ACTION, OverridingObjectsFields.TAP_POSITION_ACTION, NcConstants.TAP_POSITION_ACTION));
    }

    public Set<EquivalentInjectionAction> getEquivalentInjectionActions() {
        return new NcPropertyBagsConverter<>(EquivalentInjectionAction::fromPropertyBag)
            .convert(getPropertyBags(NcKeyword.REMEDIAL_ACTION, OverridingObjectsFields.EQUIVALENT_INJECTION_ACTION, NcConstants.EQUIVALENT_INJECTION_ACTION));
    }

    public Set<StaticPropertyRange> getStaticPropertyRanges() {
        return new NcPropertyBagsConverter<>(StaticPropertyRange::fromPropertyBag)
            .convert(getPropertyBags(NcKeyword.REMEDIAL_ACTION, OverridingObjectsFields.STATIC_PROPERTY_RANGE, NcConstants.STATIC_PROPERTY_RANGE));
    }

    public Set<ContingencyWithRemedialAction> getContingencyWithRemedialActions() {
        return new NcPropertyBagsConverter<>(ContingencyWithRemedialAction::fromPropertyBag)
            .convert(getPropertyBags(NcKeyword.REMEDIAL_ACTION, OverridingObjectsFields.CONTINGENCY_WITH_REMEDIAL_ACTION, NcConstants.REQUEST_CONTINGENCY_WITH_REMEDIAL_ACTION));
    }

    public Set<RemedialActionGroup> getRemedialActionGroups() {
        return new NcPropertyBagsConverter<>(RemedialActionGroup::fromPropertyBag)
            .convert(getPropertyBags(NcKeyword.REMEDIAL_ACTION, NcConstants.REQUEST_REMEDIAL_ACTION_GROUP));

    }

    public Set<RemedialActionDependency> getRemedialActionDependencies() {
        return new NcPropertyBagsConverter<>(RemedialActionDependency::fromPropertyBag)
            .convert(getPropertyBags(NcKeyword.REMEDIAL_ACTION, OverridingObjectsFields.SCHEME_REMEDIAL_ACTION_DEPENDENCY, NcConstants.REQUEST_REMEDIAL_ACTION_DEPENDENCY));
    }

    private void setOverridingData(OffsetDateTime importTimestamp) {
        overridingData = new HashMap<>();
        for (OverridingObjectsFields overridingObject : OverridingObjectsFields.values()) {
            addDataFromTripleStoreToMap(
                overridingData,
                overridingObject.getRequestName(),
                overridingObject.getObjectName(),
                overridingObject.getOverridedFieldName(),
                overridingObject.getHeaderType(),
                importTimestamp
            );
        }
    }

    private void addDataFromTripleStoreToMap(Map<String, String> dataMap,
                                             String queryName,
                                             String queryObjectName,
                                             String queryFieldName,
                                             HeaderType headerType,
                                             OffsetDateTime importTimestamp) {
        PropertyBags propertyBagsResult = queryTripleStore(queryName, tripleStoreNcCrac.contextNames());
        for (PropertyBag propertyBag : propertyBagsResult) {
            if (HeaderType.START_END_DATE.equals(headerType)) {
                if (NcCracUtils.checkProfileKeyword(propertyBag, NcKeyword.STEADY_STATE_INSTRUCTION) && NcCracUtils.checkProfileValidityInterval(propertyBag, importTimestamp)) {
                    String id = propertyBag.getId(queryObjectName);
                    String overridedValue = propertyBag.get(queryFieldName);
                    dataMap.put(id, overridedValue);
                }
            } else {
                if (NcCracUtils.checkProfileKeyword(propertyBag, NcKeyword.STEADY_STATE_HYPOTHESIS)) {
                    OffsetDateTime scenarioTime = OffsetDateTime.parse(propertyBag.get(NcConstants.SCENARIO_TIME));
                    if (importTimestamp.isEqual(scenarioTime)) {
                        String id = propertyBag.getId(queryObjectName);
                        String overridedValue = propertyBag.get(queryFieldName);
                        dataMap.put(id, overridedValue);
                    }
                }
            }

        }
    }

    private PropertyBags queryTripleStore(List<String> queryKeys, Set<String> contexts) {
        PropertyBags mergedPropertyBags = new PropertyBags();
        for (String queryKey : queryKeys) {
            mergedPropertyBags.addAll(queryTripleStore(queryKey, contexts));
        }
        return mergedPropertyBags;
    }

    /**
     * execute query on the whole tripleStore or on each context included in the set
     *
     * @param queryKey : query name in the sparql file
     * @param contexts : list of contexts where the query will be executed (if empty, the query is executed on the whole tripleStore
     */
    private PropertyBags queryTripleStore(String queryKey, Set<String> contexts) {
        String query = queryCatalogNcCrac.get(queryKey);
        if (query == null) {
            OpenRaoLoggerProvider.TECHNICAL_LOGS.warn("Query [{}] not found in catalog", queryKey);
            return new PropertyBags();
        }

        if (contexts.isEmpty()) {
            OpenRaoLoggerProvider.TECHNICAL_LOGS.warn("No file to query");
            return new PropertyBags();
        }

        PropertyBags multiContextsPropertyBags = new PropertyBags();
        for (String context : contexts) {
            String contextQuery = String.format(query, context);
            Matcher namespaceMatcher = Pattern.compile("<NAMESPACE_([^>]+)>").matcher(contextQuery);
            Map<String, String> profileNamespaces = namespaceMap.getOrDefault(context.substring(context.indexOf("contexts:") + "contexts:".length()), Collections.emptyMap());
            boolean missingNamespace = false;
            while (namespaceMatcher.find()) {
                String prefix = namespaceMatcher.group(1);
                String namespace = profileNamespaces.get(prefix);
                if (namespace == null) {
                    OpenRaoLoggerProvider.TECHNICAL_LOGS.warn("Namespace {} not found for NC profile {}, query {} will be skipped", prefix, context, queryKey);
                    missingNamespace = true;
                    break;
                }
                contextQuery = contextQuery.replace("<NAMESPACE_" + prefix + ">", "<" + namespace + ">");
            }
            if (missingNamespace) {
                continue;
            }
            multiContextsPropertyBags.addAll(tripleStoreNcCrac.query(contextQuery));
        }
        return multiContextsPropertyBags;
    }

    private void clearIrrelevantContextsAndPopulateProfileMetadataMap() {
        Map<String, PropertyBags> headers = getHeaders();
        headers.forEach((contextName, properties) -> {
            if (!properties.isEmpty()) {
                PropertyBag property = properties.getFirst();
                ProfileMetadata profileMetadata = HeaderChecker.checkHeader(property, contextName, importTimestamp);
                if (!profileMetadata.isValid()) {
                    clearContext(contextName);
                }
                this.profileMetadataMap.put(contextName, profileMetadata);
            } else {
                OpenRaoLoggerProvider.TECHNICAL_LOGS.warn("No header found for context {}", contextName);
            }
        });
    }

    private void populateKeywordMap() {
        tripleStoreNcCrac.contextNames().forEach(
            contextName -> {
                if (profileMetadataMap.containsKey(contextName)) {
                    ProfileMetadata profileMetadata = profileMetadataMap.get(contextName);
                    if (profileMetadata.isValid() && profileMetadata.ncKeyword() != null) {
                        this.keywordMap.computeIfAbsent(profileMetadata.ncKeyword().toString(), keyword -> new java.util.HashSet<>())
                            .add(profileMetadata.fileName());
                    }
                } else {
                    this.keywordMap.computeIfAbsent(NcKeyword.CGMES.toString(), keyword -> new java.util.HashSet<>())
                        .add(contextName);
                }
            }
        );
    }
}
