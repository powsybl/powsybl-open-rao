/*
 * Copyright (c) 2023, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.io.nc.craccreator.constants;

import java.util.List;

/**
 * @author Jean-Pierre Arnould {@literal <jean-pierre.arnould at rte-france.com>}
 */
public final class NcConstants {

    public static final String PREVENTIVE_INSTANT = "preventive";
    public static final String OUTAGE_INSTANT = "outage";
    public static final String AUTO_INSTANT = "auto";

    private NcConstants() {
    }

    /**
     * constants to read rdf files
     */

    public static final String EXTENSION_FILE_NC_PROFILE = "zip";

    /**
     * Regular expression of the namespaces published with NCP version 2.5. Finding one of them in an input file
     * is a signal that the package uses the NCP 2.5 vocabulary (see {@link NcVersion}).
     */
    public static final String NCP25_NAMESPACE_PATTERN = "https://cim4\\.eu/|https://cim\\.ucaiug\\.io/ns";

    /**
     * Regular expression matching a {@code dcterms:conformsTo} (or {@code dct:conformsTo}) header value that
     * references the NCP 2.5 NC vocabulary, e.g. {@code https://cim4.eu/ns/nc/2.4#}.
     */
    public static final String NCP25_CONFORMS_TO_PATTERN = "conformsTo[^>]{0,120}?https://cim4\\.eu/ns/nc";

    /**
     * Regular expression matching a {@code dcterms:conformsTo} (or {@code dct:conformsTo}) header value that
     * references the NCP 2.4 NC vocabulary, e.g. {@code http://entsoe.eu/ns/nc#}.
     */
    public static final String NCP24_CONFORMS_TO_PATTERN = "conformsTo[^>]{0,120}?http://entsoe\\.eu/ns/nc";

    public static final String RDF_BASE_URL = "http://entsoe.eu";

    public static final String TRIPLESTORE_RDF4J_NAME = "rdf4j";

    /**
     * NCP 2.5 vocabulary namespace roots, published with the NCP 2.5 profiles:
     * {@code nc = https://cim4.eu/ns/nc#} and {@code cim = https://cim.ucaiug.io/ns#}.
     * The NCP 2.4 counterparts are {@link #ENTSOE_NS_NC_URL} and {@link #IEC_URL}.
     */
    public static final String NC25_NS_NC_URL = "https://cim4.eu/ns/nc";
    public static final String NC25_CIM_URL = "https://cim.ucaiug.io/ns";
    /**
     * NCP 2.5 CGMES EQ limit type vocabulary. The NCP 2.5 profile RDFS do not pin the CGMES
     * Schema Extension namespace; the official ReliCapGrid NCP 2.5 test data (tag
     * {@code cgmes-3.0_ncp-2.5_tc-2.0}) declares {@code http://entsoe.eu/CIM/SchemaExtension/3/2#},
     * hence {@code 3/2}. To be confirmed on real production NCP 2.5 packages.
     */
    public static final String NC25_ENTSOE_URL = "http://entsoe.eu/CIM/SchemaExtension/3/2#";

    /**
     * constants to access triplestore data
     */

    public static final String SPARQL_FILE_NC_PROFILE = "nc.sparql";

    public static final String SPARQL_FILE_NC_PROFILE_25 = "nc25.sparql";

    /**
     * Gate on the SPARQL read contract: one query set per detected NCP version.
     * The NCP 2.4 set stays byte-identical to the historical {@code nc.sparql}.
     */
    public static String getSparqlFile(NcVersion version) {
        return version == NcVersion.V25 ? SPARQL_FILE_NC_PROFILE_25 : SPARQL_FILE_NC_PROFILE;
    }

    /**
     * constants to request file headers
     */

    public static final String REQUEST_HEADER_START_DATE = "startDate";

    public static final String REQUEST_HEADER_END_DATE = "endDate";

    public static final String REQUEST_HEADER_KEYWORD = "keyword";

    /**
     * requests for contingencies
     */

    public static final String REQUEST_HEADER = "header";

    public static final String REQUEST_CONTINGENCY = "contingency";

    public static final String REQUEST_ORDINARY_CONTINGENCY = "ordinaryContingency";

    public static final String REQUEST_EXCEPTIONAL_CONTINGENCY = "exceptionalContingency";

    public static final String REQUEST_OUT_OF_RANGE_CONTINGENCY = "outOfRangeContingency";

    public static final String REQUEST_CONTINGENCY_EQUIPMENT = "contingencyEquipment";

    public static final String REQUEST_CONTINGENCIES_NAME = "name";

    public static final String REQUEST_CONTINGENCIES_EQUIPMENT_OPERATOR = "idEquipmentOperator";

    public static final String REQUEST_CONTINGENCIES_EQUIPMENT_ID = "contingencyEquipmentId";

    public static final String REQUEST_CONTINGENCIES_NORMAL_MUST_STUDY = "normalMustStudy";

    public static final String REQUEST_CONTINGENCIES_OVERRIDE_MUST_STUDY = "mustStudy";

    public static final String REQUEST_CONTINGENCIES_CONTINGENT_STATUS = "contingentStatus";

    public static final String OUT_OF_SERVICE_CONTINGENT_STATUS = "http://iec.ch/TC57/CIM100#ContingencyEquipmentStatusKind.outOfService";

    public static final String OUT_OF_SERVICE_CONTINGENT_STATUS_25 = NC25_CIM_URL + "#ContingencyEquipmentStatusKind.outOfService";

    public static boolean isOutOfServiceContingentStatus(String status) {
        return OUT_OF_SERVICE_CONTINGENT_STATUS.equals(status) || OUT_OF_SERVICE_CONTINGENT_STATUS_25.equals(status);
    }

    /**
     * remedial actions
     */

    public static final String REMEDIAL_ACTION_NAME = "name";
    public static final String REMEDIAL_ACTION_SCHEME = "remedialActionScheme";
    public static final String NORMAL_ARMED = "normalArmed";
    public static final String OVERRIDE_ARMED = "armed";
    public static final String DEPENDING_REMEDIAL_ACTION_GROUP = "dependingRemedialActionGroup";
    public static final String GRID_STATE_ALTERATION_COLLECTION = "gridStateAlterationCollection";
    public static final String GRID_STATE_ALTERATION_REMEDIAL_ACTION = "gridStateAlterationRemedialAction";
    public static final String COUNTERTRADE_REMEDIAL_ACTION = "countertradeRemedialAction";
    public static final String COUNTERTRADE_REMEDIAL_ACTION_OVERRIDING = "countertradeRemedialActionOverriding";
    public static final String REDISPATCH_REMEDIAL_ACTION = "redispatchRemedialAction";
    // TODO: RD overriding
    public static final String POWER_SHIFT_KEY_STRATEGY = "powerShiftKeyStrategy";
    public static final String POWER_SHIFT_KEY_DISTRIBUTION = "powerShiftKeyDistribution";
    public static final String POWER_SHIFT_KEY_SCHEDULE = "powerShiftKeySchedule";
    public static final String POWER_REMEDIAL_ACTION = "powerRemedialAction";
    public static final String GLSK_SCHEDULE = "glskSchedule";
    public static final String GLSK_BID_ACTION_DISTRIBUTION = "glskBidActionDistribution";
    public static final String SHARING_METHOD = "sharingMethod";
    public static final String METHOD = "method";
    public static final String POWER_SHIFT_KEY = "powerShiftKey";
    public static final String GENERATING_UNIT = "generatingUnit";
    public static final String PARTICIPATION_FACTOR = "participationFactor";
    public static final String PARTICIPATION_FACTOR_TIME_POINT = "participationFactorTimePoint";
    public static final String POWER_BID_SCHEDULE = "powerBidSchedule";
    public static final String POWER_BID_SCHEDULE_TIME_POINT = "powerBidScheduleTimePoint";
    public static final String DIRECTION = "direction";
    public static final String ACTIVATION_COST = "activationCost";
    public static final String P = "p";
    public static final String PRICE = "price";
    public static final String REMEDIAL_ACTION_GROUP_OVERRIDING = "remedialActionGroupOverriding";
    public static final String GRID_STATE_ALTERATION = "gridStateAlteration";
    public static final String TOPOLOGY_ACTION = "topologyAction";
    public static final String ROTATING_MACHINE_ACTION = "rotatingMachineAction";
    public static final String TAP_POSITION_ACTION = "tapPositionAction";
    public static final String EQUIVALENT_INJECTION_ACTION = "equivalentInjectionAction";
    public static final String STATIC_PROPERTY_RANGE = "staticPropertyRange";
    public static final String REQUEST_CONTINGENCY_WITH_REMEDIAL_ACTION = "contingencyWithRemedialAction";
    public static final String TIME_TO_IMPLEMENT = "timeToImplement";
    public static final String TSO = "tso";
    public static final String NORMAL_AVAILABLE = "normalAvailable";
    public static final String OVERRIDE_AVAILABLE = "available";
    public static final String KIND = "kind";
    public static final String COMBINATION_CONSTRAINT_KIND = "combinationConstraintKind";
    public static final String SWITCH = "switchId";
    public static final String EQUIVALENT_INJECTION = "equivalentInjectionId";
    public static final String NORMAL_ENABLED = "normalEnabled";
    public static final String OVERRIDE_ENABLED = "enabled";
    public static final String GRID_ALTERATION_PROPERTY_REFERENCE = "propertyReference";
    public static final String SHUNT_COMPENSATOR_MODIFICATION = "shuntCompensatorModification";
    public static final String SHUNT_COMPENSATOR_ID = "shuntCompensatorId";
    public static final String REQUEST_SCHEME_REMEDIAL_ACTION = "schemeRemedialAction";
    public static final String REQUEST_REMEDIAL_ACTION_GROUP = "remedialActionGroup";
    public static final String REQUEST_REMEDIAL_ACTION_DEPENDENCY = "remedialActionDependency";
    public static final String ROTATING_MACHINE = "rotatingMachineId";
    public static final String TAP_CHANGER_ID = "tapChangerId";
    public static final String NORMAL_VALUE = "normalValue";
    public static final String OVERRIDE_VALUE = "value";
    public static final String STATIC_PROPERTY_RANGE_VALUE_KIND = "valueKind";
    public static final String STATIC_PROPERTY_RANGE_DIRECTION = "direction";
    public static final String TAP_CHANGER = "tapChanger";
    public static final String POWER_TRANSFORMER = "powerTransformer";
    public static final String REQUEST_TAP_CHANGER = "tapChanger";
    public static final String IS_MANUAL = "isManual";
    public static final String MAX_REGULATING_UP = "countertradeRemedialActionMaxRegulatingUp";
    public static final String MAX_REGULATING_DOWN = "countertradeRemedialActionMaxRegulatingDown";
    public static final String GROUP_MAX_REGULATING_UP = "remedialActionGroupMaxRegulatingUp";
    public static final String GROUP_MAX_REGULATING_DOWN = "remedialActionGroupMaxRegulatingDown";
    public static final String MAX_ECONOMIC_P = "maxEconomicP";
    public static final String MIN_ECONOMIC_P = "minEconomicP";
    public static final String BIDDING_ZONE = "biddingZone";
    public static final String CREATOR = "creator";
    public static final String REMEDIAL_ACTION_SYSTEM_OPERATOR = "remedialActionSystemOperator";
    public static final String GENERIC_AVAILABLE_SCHEDULE = "genericAvailableSchedule";
    public static final String AVAILABILITY_TIME_POINT = "availabilityTimePoint";
    public static final String INTERPOLATION_KIND = "interpolationKind";
    public static final String NEXT_INTERPOLATION_KIND = "http://entsoe.eu/ns/nc#TimeSeriesInterpolationKind.next";

    public static final String NEXT_INTERPOLATION_KIND_25 = NC25_NS_NC_URL + "#TimeSeriesInterpolationKind.next";
    public static final String AT_TIME = "atTime";

    public static boolean isNextInterpolationKind(String interpolationKind) {
        return NEXT_INTERPOLATION_KIND.equals(interpolationKind) || NEXT_INTERPOLATION_KIND_25.equals(interpolationKind);
    }

    /**
     * requests for flow cnec
     */

    public static final String REQUEST_ASSESSED_ELEMENT = "assessedElement";
    public static final String REQUEST_REMEDIAL_ACTION = "remedialAction";
    public static final String REQUEST_GRID_STATE_ALTERATION_REMEDIAL_ACTION = "gridStateAlterationRemedialAction";
    public static final String REQUEST_COUNTERTRADE_REMEDIAL_ACTION = "countertradeRemedialAction";
    public static final String REQUEST_ASSESSED_ELEMENT_WITH_CONTINGENCY = "assessedElementWithContingency";
    public static final String REQUEST_ASSESSED_ELEMENT_WITH_REMEDIAL_ACTION = "assessedElementWithRemedialAction";
    public static final String REQUEST_ASSESSED_ELEMENT_IN_BASE_CASE = "inBaseCase";
    public static final String REQUEST_ASSESSED_ELEMENT_NAME = "name";
    public static final String REQUEST_ASSESSED_ELEMENT_OPERATOR = "assessedSystemOperator";
    public static final String REQUEST_ASSESSED_ELEMENT_OPERATIONAL_LIMIT = "operationalLimit";
    public static final String REQUEST_ASSESSED_ELEMENT_CONDUCTING_EQUIPMENT = "conductingEquipment";
    public static final String REQUEST_ASSESSED_ELEMENT_NORMAL_ENABLED = "normalEnabled";
    public static final String REQUEST_ASSESSED_ELEMENT_IS_COMBINABLE_WITH_CONTINGENCY = "isCombinableWithContingency";
    public static final String REQUEST_ASSESSED_ELEMENT_SCANNED_FOR_REGION = "scannedForRegion";
    public static final String REQUEST_ASSESSED_ELEMENT_SECURED_FOR_REGION = "securedForRegion";
    public static final String REQUEST_FLOW_RELIABILITY_MARGIN = "flowReliabilityMargin";
    public static final String OVERLAPPING_ZONE = "overlappingZone";

    public static final String REQUEST_CURRENT_LIMIT = "currentLimit";
    public static final String REQUEST_VOLTAGE_LIMIT = "voltageLimit";
    public static final String REQUEST_TOPOLOGY_ACTION = "topologyAction";
    public static final String REQUEST_ROTATING_MACHINE_ACTION = "rotatingMachineAction";
    public static final String REQUEST_SHUNT_COMPENSATOR_MODIFICATION = "shuntCompensatorModification";
    public static final String REQUEST_TAP_POSITION_ACTION = "tapPositionAction";
    public static final String REQUEST_OPERATIONAL_LIMIT_VALUE = "value";
    public static final String REQUEST_VOLTAGE_ANGLE_LIMIT_NORMAL_VALUE = "normalValue";
    public static final String REQUEST_OPERATIONAL_LIMIT_TERMINAL = "terminal";
    public static final String REQUEST_OPERATIONAL_LIMIT_EQUIPMENT = "equipment";
    public static final String REQUEST_OPERATIONAL_LIMIT_TYPE = "limitType";
    public static final String REQUEST_OPERATIONAL_LIMIT_DIRECTION = "direction";
    public static final String REQUEST_OPERATIONAL_LIMIT_ACCEPTABLE_DURATION = "acceptableDuration";
    public static final String REQUEST_VOLTAGE_LIMIT_IS_INFINITE_DURATION = "isInfiniteDuration";
    public static final String ENTSOE_NS_NC_URL = "http://entsoe.eu/ns/nc";
    public static final String ENTSOE_NS_NC_V25_URL = "https://cim4.eu/ns/nc";
    public static final List<String> CURRENT_LIMIT_POSSIBLE_ALIASES_BY_TYPE_LEFT = List.of("CGMES.Terminal1", "CGMES.Terminal_Boundary_1");
    public static final List<String> CURRENT_LIMIT_POSSIBLE_ALIASES_BY_TYPE_RIGHT = List.of("CGMES.Terminal2", "CGMES.Terminal_Boundary_2");
    public static final List<String> CURRENT_LIMIT_POSSIBLE_ALIASES_BY_TYPE_TIE_LINE = List.of("CGMES.Terminal1", "CGMES.Terminal_Boundary");
    public static final String IEC_URL = "http://iec.ch/TC57/";
    public static final String ENTSOE_URL = "http://entsoe.eu/CIM/SchemaExtension/3/1#";

    /**
     * requests for angle cnec
     */

    public static final String REQUEST_IS_FLOW_TO_REF_TERMINAL = "isFlowToRefTerminal";
    public static final String REQUEST_VOLTAGE_ANGLE_LIMIT = "voltageAngleLimit";
    public static final String REQUEST_VOLTAGE_ANGLE_LIMIT_TERMINAL_1 = "terminal1";
    public static final String REQUEST_VOLTAGE_ANGLE_LIMIT_TERMINAL_2 = "terminal2";
    public static final String SCENARIO_TIME = "scenarioTime";
}
