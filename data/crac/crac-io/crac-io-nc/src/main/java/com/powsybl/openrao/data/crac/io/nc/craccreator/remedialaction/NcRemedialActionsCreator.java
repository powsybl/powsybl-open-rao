/*
 * Copyright (c) 2023, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.io.nc.craccreator.remedialaction;

import com.powsybl.action.Action;
import com.powsybl.action.GeneratorAction;
import com.powsybl.action.LoadAction;
import com.powsybl.action.ShuntCompensatorPositionAction;
import com.powsybl.action.SwitchAction;
import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.Instant;
import com.powsybl.openrao.data.crac.api.InstantKind;
import com.powsybl.openrao.data.crac.api.RemedialActionAdder;
import com.powsybl.openrao.data.crac.api.cnec.Cnec;
import com.powsybl.openrao.data.crac.api.networkaction.ActionType;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkAction;
import com.powsybl.openrao.data.crac.api.networkaction.NetworkActionAdder;
import com.powsybl.openrao.data.crac.api.rangeaction.CounterTradeRangeActionAdder;
import com.powsybl.openrao.data.crac.api.rangeaction.InjectionRangeActionAdder;
import com.powsybl.openrao.data.crac.api.usagerule.OnConstraint;
import com.powsybl.openrao.data.crac.api.usagerule.OnContingencyState;
import com.powsybl.openrao.data.crac.api.usagerule.OnInstant;
import com.powsybl.openrao.data.crac.api.usagerule.UsageRule;
import com.powsybl.openrao.data.crac.io.commons.OpenRaoImportException;
import com.powsybl.openrao.data.crac.io.commons.api.ElementaryCreationContext;
import com.powsybl.openrao.data.crac.io.commons.api.ImportStatus;
import com.powsybl.openrao.data.crac.io.commons.api.StandardElementaryCreationContext;
import com.powsybl.openrao.data.crac.io.nc.NcCrac;
import com.powsybl.openrao.data.crac.io.nc.craccreator.NcCracCreationContext;
import com.powsybl.openrao.data.crac.io.nc.craccreator.NcCracUtils;
import com.powsybl.openrao.data.crac.io.nc.craccreator.constants.RemedialActionDependencyKind;
import com.powsybl.openrao.data.crac.io.nc.craccreator.constants.RemedialActionKind;
import com.powsybl.openrao.data.crac.io.nc.objects.AssessedElementWithRemedialAction;
import com.powsybl.openrao.data.crac.io.nc.objects.ContingencyWithRemedialAction;
import com.powsybl.openrao.data.crac.io.nc.objects.CountertradeRemedialAction;
import com.powsybl.openrao.data.crac.io.nc.objects.EquivalentInjectionAction;
import com.powsybl.openrao.data.crac.io.nc.objects.GridStateAlterationRemedialAction;
import com.powsybl.openrao.data.crac.io.nc.objects.NativeRemedialAction;
import com.powsybl.openrao.data.crac.io.nc.objects.RemedialActionDependency;
import com.powsybl.openrao.data.crac.io.nc.objects.RemedialActionGroup;
import com.powsybl.openrao.data.crac.io.nc.objects.TapPositionAction;
import com.powsybl.openrao.data.crac.io.nc.parameters.NcCracCreationParameters;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * @author Mohamed Ben-rejeb {@literal <mohamed.ben-rejeb at rte-france.com>}
 */
public class NcRemedialActionsCreator {
    private static final String ALTERATIONS_SEPARATOR = ", ";
    private final Crac crac;
    private final Map<String, ElementaryCreationContext> contextByRaId = new TreeMap<>();
    private final ElementaryActionsHelper elementaryActionsHelper;
    private final NetworkActionCreator networkActionCreator;
    private final PstRangeActionCreator pstRangeActionCreator;
    private final EquivalentHvdcRangeActionCreator equivalentHvdcRangeActionCreator;
    private final CounterTradingRangeActionCreator counterTradingRangeActionCreator;
    private final RedispatchingActionCreator redispatchingActionCreator;
    private final Set<GridStateAlterationRemedialAction> gridStateAlterationRemedialActions;
    private final Set<CountertradeRemedialAction> countertradeRemedialActions;
    private final Set<RedispatchRemedialAction> redispatchRemedialActions;
    private final Map<String, Set<AssessedElementWithRemedialAction>> linkedAeWithRa;
    private final Map<String, Set<ContingencyWithRemedialAction>> linkedCoWithRa;
    private final Map<String, Set<PowerShiftKeyStrategy>> linkedPowerShiftKeyStrategiesWithRa;
    private final Map<String, Set<PowerShiftKeyDistribution>> linkedPskDistributionWithPskStrategies;
    private final Map<String, Set<PowerShiftKeySchedule>> linkedPowerShiftKeySchedulesWithMrid;
    private final Map<String, Set<ParticipationFactorTimePoint>> linkedParticipationFactorTimePointsWithPskSchedule;
    private final Map<String, Set<PowerBidSchedule>> linkedPowerBidSchedulesWithRa;
    private final Map<String, Set<PowerBidScheduleTimePoint>> linkedPowerBidScheduleTimePointWithPowerBidSchedule;
    private final Map<String, String> groupPerEquivalentHvdcInjection;

    public NcRemedialActionsCreator(Crac crac,
                                    Network network,
                                    NcCrac nativeCrac,
                                    NcCracCreationContext cracCreationContext,
                                    NcCracCreationParameters ncParameters) {
        this.crac = crac;
        this.elementaryActionsHelper = new ElementaryActionsHelper(nativeCrac);
        this.networkActionCreator = new NetworkActionCreator(this.crac, network);
        this.groupPerEquivalentHvdcInjection = findGroupPerEquivalentHvdcInjections();

        this.pstRangeActionCreator = new PstRangeActionCreator(this.crac, network);
        this.equivalentHvdcRangeActionCreator = new EquivalentHvdcRangeActionCreator(this.crac, network);

        this.linkedAeWithRa = NcCracUtils.aggregateOn(nativeCrac.getAssessedElementWithRemedialActions(), AssessedElementWithRemedialAction::remedialAction);
        this.linkedCoWithRa = NcCracUtils.aggregateOn(nativeCrac.getContingencyWithRemedialActions(), ContingencyWithRemedialAction::remedialAction);

        this.counterTradingRangeActionCreator = new CounterTradingRangeActionCreator(this.crac, network, ncParameters);
        this.countertradeRemedialActions = new HashSet<>(nativeCrac.getCountertradeRemedialActions());

        this.redispatchingActionCreator = new RedispatchingActionCreator(this.crac, network, ncParameters);
        this.redispatchRemedialActions = new HashSet<>(nativeCrac.getRedispatchRemedialActions());
        this.linkedPowerShiftKeyStrategiesWithRa = NcCracUtils.aggregateOn(nativeCrac.getPowerShiftKeyStrategies(), PowerShiftKeyStrategy::powerRemedialAction);
        this.linkedPskDistributionWithPskStrategies = NcCracUtils.aggregateOn(nativeCrac.getPowerShiftKeyDistributions(), PowerShiftKeyDistribution::powerShiftKeyStrategy);
        this.linkedPowerShiftKeySchedulesWithMrid = NcCracUtils.aggregateOn(nativeCrac.getPowerShiftKeySchedules(), PowerShiftKeySchedule::mrid);
        this.linkedParticipationFactorTimePointsWithPskSchedule = NcCracUtils.aggregateOn(nativeCrac.getParticipationFactorTimePoints(), ParticipationFactorTimePoint::powerShiftKeySchedule);
        this.linkedPowerBidSchedulesWithRa = NcCracUtils.aggregateOn(nativeCrac.getPowerBidSchedules(), PowerBidSchedule::powerRemedialAction);
        this.linkedPowerBidScheduleTimePointWithPowerBidSchedule = NcCracUtils.aggregateOn(nativeCrac.getPowerBidScheduleTimePoints(), PowerBidScheduleTimePoint::powerBidSchedule);

        this.gridStateAlterationRemedialActions = new HashSet<>(nativeCrac.getGridStateAlterationRemedialActions());

        createRemedialActions(cracCreationContext);

        // standaloneRaIdsImplicatedIntoAGroup contain ids of Ra's depending on a group whether the group is imported or not
        Set<String> standaloneRaIdsImplicatedIntoAGroup = createRemedialActionGroups();
        standaloneRaIdsImplicatedIntoAGroup.forEach(crac::removeRemedialAction);
        standaloneRaIdsImplicatedIntoAGroup.forEach(contextByRaId::remove);
        cracCreationContext.setRemedialActionCreationContexts(new HashSet<>(contextByRaId.values()));
    }

    private void createRemedialActions(NcCracCreationContext cracCreationContext) {

        if (gridStateAlterationRemedialActions != null) {
            gridStateAlterationRemedialActions
                .forEach(action -> addGridStateRemedialAction(action, cracCreationContext.getCnecCreationContexts()));
        }

        if (countertradeRemedialActions != null) {
            countertradeRemedialActions
                .forEach(this::addCountertradeRangeAction);
        }

        if (redispatchRemedialActions != null) {
            redispatchRemedialActions
                    .forEach(redispatchingRangeActionAdder -> addRedispatchRemedialAction(redispatchingRangeActionAdder, cracCreationContext.getCnecCreationContexts()));
        }

    }

    private Map<String, String> findGroupPerEquivalentHvdcInjections() {
        Set<RemedialActionGroup> remedialActionGroups = elementaryActionsHelper.getRemedialActionGroupsPropertyBags();
        Map<String, Set<RemedialActionDependency>> remedialActionDependenciesPerGroup = elementaryActionsHelper.getNativeRemedialActionDependencyPerNativeRemedialActionGroup();
        Map<String, Set<EquivalentInjectionAction>> equivalentInjectionsPerRemedialAction = elementaryActionsHelper.getEquivalentInjectionActions();

        Map<String, String> groupPerEquivalentHvdcInjection = new HashMap<>();

        for (RemedialActionGroup remedialActionGroup : remedialActionGroups) {
            Set<RemedialActionDependency> remedialActionDependencies = remedialActionDependenciesPerGroup.getOrDefault(remedialActionGroup.mrid(), Collections.emptySet());
            for (RemedialActionDependency remedialActionDependency : remedialActionDependencies) {
                // TODO: rework dependency kind
                if (remedialActionDependency.normalEnabled()
                    && RemedialActionDependencyKind.BALANCED.matches(remedialActionDependency.kind())) {
                    String gridStateAlterationRemedialAction = remedialActionDependency.remedialAction();
                    Set<EquivalentInjectionAction> equivalentInjectionActions = equivalentInjectionsPerRemedialAction.getOrDefault(gridStateAlterationRemedialAction, Collections.emptySet());
                    if (equivalentInjectionActions.size() == 1) {
                        groupPerEquivalentHvdcInjection.put(gridStateAlterationRemedialAction, remedialActionGroup.mrid());
                    }
                }
            }
        }

        return groupPerEquivalentHvdcInjection;
    }

    private void addCountertradeRangeAction(CountertradeRemedialAction countertradeRemedialAction) {
        String remedialActionId = countertradeRemedialAction.mrid();

        try {
            if (remedialActionId == null) {
                throw new OpenRaoImportException(ImportStatus.INCOMPLETE_DATA,
                    String.format("Remedial action %s will not be imported because its mRID is missing",
                        countertradeRemedialAction.name()
                    ));
            }
            if (!RemedialActionKind.PREVENTIVE.matches(countertradeRemedialAction.kind())) {
                throw new OpenRaoImportException(ImportStatus.NOT_YET_HANDLED_BY_OPEN_RAO,
                    String.format("Remedial action %s will not be imported because only preventive counter-trading is currently supported by the RAO.",
                        remedialActionId
                    ));
            }

            if (!countertradeRemedialAction.isManual()) {
                throw new OpenRaoImportException(ImportStatus.NOT_FOR_RAO,
                    String.format("Remedial action %s will not be imported because counter-trading cannot be automatic.",
                        remedialActionId)
                );
            }

            List<String> alterations = new ArrayList<>();
            CounterTradeRangeActionAdder counterTradeRangeActionAdder = counterTradingRangeActionCreator.getCounterTradeRangeActionAdder(
                countertradeRemedialAction,
                remedialActionId,
                alterations);

            if (countertradeRemedialAction.name() != null) {
                counterTradeRangeActionAdder.withName(countertradeRemedialAction.name());
            }
            if (countertradeRemedialAction.getTimeToImplementInSeconds() != null) {
                counterTradeRangeActionAdder.withSpeed(countertradeRemedialAction.getTimeToImplementInSeconds());
            }

            addOnInstantUsageRules(remedialActionId, counterTradeRangeActionAdder, crac.getPreventiveInstant());
            counterTradeRangeActionAdder.add();

            saveImportedContext(countertradeRemedialAction, alterations);
        } catch (OpenRaoImportException e) {
            saveNotImportedContext(countertradeRemedialAction.mrid(), e);
        }
    }

    private void addRedispatchRemedialAction(RedispatchRemedialAction redispatchRemedialAction, Set<ElementaryCreationContext> cnecCreationContexts) {
        String raId = redispatchRemedialAction.mrid();
        List<String> alterations = new ArrayList<>();

        try {
            if (raId == null) {
                throw new OpenRaoImportException(ImportStatus.INCOMPLETE_DATA,
                    String.format("Redispatching action %s will not be imported because its mRID is missing",
                        redispatchRemedialAction.name()
                    ));
            }
            if (!redispatchRemedialAction.isManual()) {
                throw new OpenRaoImportException(ImportStatus.NOT_FOR_RAO,
                    String.format("Redispatching action %s will not be imported because it cannot be automatic.",
                        raId)
                );
            }
            InjectionRangeActionAdder redispatchingRangeActionAdder = redispatchingActionCreator.getRedispatchingActionAdder(
                redispatchRemedialAction,
                raId,
                linkedPowerShiftKeyStrategiesWithRa.get(raId),
                linkedPskDistributionWithPskStrategies,
                linkedPowerShiftKeySchedulesWithMrid,
                linkedParticipationFactorTimePointsWithPskSchedule,
                linkedPowerBidSchedulesWithRa.get(raId),
                linkedPowerBidScheduleTimePointWithPowerBidSchedule,
                alterations);

            if (redispatchRemedialAction.name() != null) {
                redispatchingRangeActionAdder.withName(redispatchRemedialAction.name());
            }

            if (redispatchRemedialAction.operator() != null) {
                redispatchingRangeActionAdder.withOperator(NcCracUtils.safeGetOperator(redispatchRemedialAction.operator()));
            }

            addAllUsageRule(redispatchRemedialAction, cnecCreationContexts, redispatchingRangeActionAdder, alterations);

            redispatchingRangeActionAdder.add();
            saveImportedContext(redispatchRemedialAction, alterations);
        } catch (OpenRaoImportException e) {
            saveNotImportedContext(redispatchRemedialAction.mrid(), e);
        }
    }

    private void addAllUsageRule(NativeRemedialAction remedialAction, Set<ElementaryCreationContext> cnecCreationContexts, RemedialActionAdder<?> remedialActionAdder, List<String> alterations) {
        InstantKind instantKind = getInstantKind(remedialAction);
        Set<Instant> instants = crac.getInstants(instantKind);
        instants.forEach(instant -> addUsageRules(
            remedialAction.mrid(),
            linkedAeWithRa.getOrDefault(remedialAction.mrid(), Set.of()),
            linkedCoWithRa.getOrDefault(remedialAction.mrid(), Set.of()),
            cnecCreationContexts,
            remedialActionAdder,
            alterations,
            instant
        ));
    }

    private void addGridStateRemedialAction(GridStateAlterationRemedialAction gridStateAlterationRemedialAction,
                                            Set<ElementaryCreationContext> cnecCreationContexts) {

        List<String> alterations = new ArrayList<>();
        try {
            checkKind(gridStateAlterationRemedialAction);
            if (!gridStateAlterationRemedialAction.normalAvailable()) {
                throw new OpenRaoImportException(
                    ImportStatus.NOT_FOR_RAO,
                    String.format("Remedial action %s will not be imported because it is set as unavailable",
                        gridStateAlterationRemedialAction.mrid())
                );
            }
            RemedialActionType remedialActionType = getRemedialActionType(gridStateAlterationRemedialAction.mrid(), gridStateAlterationRemedialAction.mrid());
            RemedialActionAdder<?> remedialActionAdder;
            if (RemedialActionType.NETWORK_ACTION.equals(remedialActionType)) {
                remedialActionAdder = networkActionCreator.getNetworkActionAdder(
                    elementaryActionsHelper.getTopologyActions(),
                    elementaryActionsHelper.getRotatingMachineActions(),
                    elementaryActionsHelper.getShuntCompensatorModifications(),
                    elementaryActionsHelper.getNativeStaticPropertyRangesPerNativeGridStateAlteration(),
                    gridStateAlterationRemedialAction.mrid(),
                    gridStateAlterationRemedialAction.mrid(),
                    alterations
                );
                fillAndSaveRemedialActionAdderAndContext(
                    cnecCreationContexts,
                    gridStateAlterationRemedialAction,
                    alterations,
                    remedialActionType,
                    remedialActionAdder,
                    gridStateAlterationRemedialAction.getUniqueName()
                );
            } else if (RemedialActionType.PST_RANGE_ACTION.equals(remedialActionType)) {
                if (elementaryActionsHelper.getTapPositionActions().get(gridStateAlterationRemedialAction.mrid()).size() > 1) {
                    // group TapPositionAction's
                    for (TapPositionAction nativeTapPositionAction : elementaryActionsHelper.getTapPositionActions().get(gridStateAlterationRemedialAction.mrid())) {
                        groupTapPositionAction(gridStateAlterationRemedialAction, cnecCreationContexts, nativeTapPositionAction, alterations, remedialActionType);
                    }
                } else {
                    remedialActionAdder = pstRangeActionCreator.getPstRangeActionAdder(
                        false,
                        gridStateAlterationRemedialAction.mrid(),
                        elementaryActionsHelper.getTapPositionActions().get(gridStateAlterationRemedialAction.mrid()).iterator().next(),
                        elementaryActionsHelper.getNativeStaticPropertyRangesPerNativeGridStateAlteration(),
                        gridStateAlterationRemedialAction.mrid()
                    );
                    fillAndSaveRemedialActionAdderAndContext(
                        cnecCreationContexts,
                        gridStateAlterationRemedialAction,
                        alterations,
                        remedialActionType,
                        remedialActionAdder,
                        gridStateAlterationRemedialAction.getUniqueName()
                    );
                }
            } else if (RemedialActionType.HVDC_RANGE_ACTION.equals(remedialActionType)) {
                remedialActionAdder = equivalentHvdcRangeActionCreator.createInjectionRangeActionAdder(
                    gridStateAlterationRemedialAction,
                    elementaryActionsHelper.getEquivalentInjectionActions().get(gridStateAlterationRemedialAction.mrid()),
                    elementaryActionsHelper.getNativeStaticPropertyRangesPerNativeGridStateAlteration(),
                    groupPerEquivalentHvdcInjection.getOrDefault(gridStateAlterationRemedialAction.mrid(), null)
                );
                fillAndSaveRemedialActionAdderAndContext(
                    cnecCreationContexts,
                    gridStateAlterationRemedialAction,
                    alterations,
                    remedialActionType,
                    remedialActionAdder,
                    gridStateAlterationRemedialAction.getUniqueName()
                );
            }

        } catch (OpenRaoImportException e) {
            saveNotImportedContext(gridStateAlterationRemedialAction.mrid(), e);
        }

    }

    private void groupTapPositionAction(GridStateAlterationRemedialAction gridStateAlterationRemedialAction,
                                        Set<ElementaryCreationContext> cnecCreationContexts,
                                        TapPositionAction nativeTapPositionAction,
                                        List<String> alterations, RemedialActionType remedialActionType) {
        RemedialActionAdder<?> remedialActionAdder;
        try {
            remedialActionAdder = pstRangeActionCreator.getPstRangeActionAdder(
                true,
                gridStateAlterationRemedialAction.mrid(),
                nativeTapPositionAction,
                elementaryActionsHelper.getNativeStaticPropertyRangesPerNativeGridStateAlteration(),
                nativeTapPositionAction.mrid()
            );
            fillAndSaveRemedialActionAdderAndContext(
                cnecCreationContexts,
                gridStateAlterationRemedialAction,
                alterations,
                remedialActionType,
                remedialActionAdder,
                createNameFromTapPositionAction(
                    nativeTapPositionAction.mrid(),
                    gridStateAlterationRemedialAction.operator()
                )
            );
        } catch (OpenRaoImportException e) {
            if (e.getImportStatus().equals(ImportStatus.NOT_FOR_RAO)) {
                saveNotImportedContext(nativeTapPositionAction.mrid(), e);
            } else {
                throw e;
            }
        }
    }

    private String createNameFromTapPositionAction(String tapPositionId, String operator) {
        if (operator != null) {
            return NcCracUtils.getTsoNameFromUrl(operator).map(tsoName -> tsoName + "-" + tapPositionId).orElse(tapPositionId);
        } else {
            return tapPositionId;
        }
    }

    private void fillAndSaveRemedialActionAdderAndContext(Set<ElementaryCreationContext> cnecCreationContexts,
                                                          GridStateAlterationRemedialAction gridStateAlterationRemedialAction,
                                                          List<String> alterations,
                                                          RemedialActionType remedialActionType,
                                                          RemedialActionAdder<?> remedialActionAdder,
                                                          String remedialActionName) {

        remedialActionAdder.withName(remedialActionName);
        if (gridStateAlterationRemedialAction.operator() != null) {
            remedialActionAdder.withOperator(NcCracUtils.safeGetOperator(gridStateAlterationRemedialAction.operator()));
        }
        if (gridStateAlterationRemedialAction.getTimeToImplementInSeconds() != null) {
            remedialActionAdder.withSpeed(gridStateAlterationRemedialAction.getTimeToImplementInSeconds());
        } else if (!gridStateAlterationRemedialAction.isManual() && remedialActionType == RemedialActionType.PST_RANGE_ACTION) {
            throw new OpenRaoImportException(
                ImportStatus.INCONSISTENCY_IN_DATA,
                String.format("Remedial action %s will not be imported because an auto PST range action must have a speed defined",
                    gridStateAlterationRemedialAction.mrid())
            );
        }
        addAllUsageRule(gridStateAlterationRemedialAction, cnecCreationContexts, remedialActionAdder, alterations);
        remedialActionAdder.add();
        saveImportedContext(gridStateAlterationRemedialAction, alterations);

    }

    private void saveImportedContext(NativeRemedialAction nativeRemedialAction, List<String> alterations) {
        contextByRaId.put(nativeRemedialAction.mrid(), StandardElementaryCreationContext.imported(
            nativeRemedialAction.mrid(),
            nativeRemedialAction.name(),
            nativeRemedialAction.mrid(),
            !alterations.isEmpty(),
            String.join(ALTERATIONS_SEPARATOR, alterations)
        ));
    }

    private void saveNotImportedContext(String remedialActionId, OpenRaoImportException e) {
        contextByRaId.put(remedialActionId,
            StandardElementaryCreationContext.notImported(remedialActionId, null, e.getImportStatus(), e.getMessage())
        );

    }

    private void addUsageRules(String remedialActionId,
                               Set<AssessedElementWithRemedialAction> linkedAssessedElementWithRemedialActions,
                               Set<ContingencyWithRemedialAction> linkedContingencyWithRemedialActions,
                               Set<ElementaryCreationContext> cnecCreationContexts,
                               RemedialActionAdder<?> remedialActionAdder,
                               List<String> alterations,
                               Instant instant) {
        if (!linkedAssessedElementWithRemedialActions.isEmpty()) {
            addOnConstraintUsageRules(
                remedialActionId,
                linkedAssessedElementWithRemedialActions,
                linkedContingencyWithRemedialActions,
                cnecCreationContexts,
                remedialActionAdder,
                alterations,
                instant
            );
            return;
        }
        if (!linkedContingencyWithRemedialActions.isEmpty()) {
            addOnContingencyStateUsageRules(
                remedialActionId,
                linkedContingencyWithRemedialActions,
                remedialActionAdder,
                alterations,
                instant
            );
            return;
        }
        addOnInstantUsageRules(remedialActionId, remedialActionAdder, instant);
    }

    private void addOnConstraintUsageRules(String remedialActionId,
                                           Set<AssessedElementWithRemedialAction> linkedAssessedElementWithRemedialActions,
                                           Set<ContingencyWithRemedialAction> linkedContingencyWithRemedialActions,
                                           Set<ElementaryCreationContext> cnecCreationContexts,
                                           RemedialActionAdder<?> remedialActionAdder,
                                           List<String> alterations,
                                           Instant instant) {
        Map<String, AssociationStatus> cnecStatusMap = OnConstraintUsageRuleHelper.processCnecsLinkedToRemedialAction(
            crac,
            remedialActionId,
            linkedAssessedElementWithRemedialActions,
            linkedContingencyWithRemedialActions,
            cnecCreationContexts
        );
        cnecStatusMap.forEach((cnecId, cnecStatus) -> {
            if (cnecStatus.isValid()) {
                Cnec<?> cnec = crac.getCnec(cnecId);
                if (isOnConstraintInstantCoherent(cnec.getState().getInstant(), instant)) {
                    remedialActionAdder.newOnConstraintUsageRule()
                        .withInstant(instant.getId())
                        .withCnec(cnecId)
                        .add();
                }
            } else {
                alterations.add(cnecStatus.statusDetails());
            }
        });
    }

    private void addOnContingencyStateUsageRules(String remedialActionId,
                                                 Set<ContingencyWithRemedialAction> linkedContingencyWithRemedialActions,
                                                 RemedialActionAdder<?> remedialActionAdder,
                                                 List<String> alterations,
                                                 Instant instant) {
        Map<String, AssociationStatus> contingencyStatusMap = OnContingencyStateUsageRuleHelper
            .processContingenciesLinkedToRemedialAction(crac, remedialActionId, linkedContingencyWithRemedialActions);
        if (instant.isPreventive() && !linkedContingencyWithRemedialActions.isEmpty()) {
            throw new OpenRaoImportException(
                ImportStatus.INCONSISTENCY_IN_DATA,
                "Remedial action %s will not be imported because it is linked to a contingency but is not curative".formatted(remedialActionId)
            );
        }
        contingencyStatusMap.forEach((contingencyId, contingencyStatus) -> {
            if (contingencyStatus.isValid()) {
                remedialActionAdder.newOnContingencyStateUsageRule()
                    .withInstant(instant.getId())
                    .withContingency(contingencyId)
                    .add();
            } else {
                alterations.add(contingencyStatus.statusDetails());
            }
        });

    }

    private void addOnInstantUsageRules(String remedialActionId, RemedialActionAdder<?> remedialActionAdder, Instant instant) {
        if (instant.isAuto()) {
            throw new OpenRaoImportException(
                ImportStatus.INCONSISTENCY_IN_DATA,
                ("Remedial action %s will not be imported because no contingency or assessed element is linked to the remedial action " +
                    "and this is nor supported for ARAs").formatted(remedialActionId)
            );
        }
        remedialActionAdder.newOnInstantUsageRule().withInstant(instant.getId()).add();
    }

    private static boolean isOnConstraintInstantCoherent(Instant cnecInstant, Instant remedialInstant) {
        return remedialInstant.isAuto() ? cnecInstant.isAuto() : !cnecInstant.comesBefore(remedialInstant);
    }

    private InstantKind getInstantKind(NativeRemedialAction nativeRemedialAction) {
        if (RemedialActionKind.PREVENTIVE.matches(nativeRemedialAction.kind())) {
            return InstantKind.PREVENTIVE;
        }
        if (!nativeRemedialAction.isManual() && !crac.getInstants(InstantKind.AUTO).isEmpty()) {
            return InstantKind.AUTO;
        }
        return InstantKind.CURATIVE;
    }

    private static void checkKind(NativeRemedialAction nativeRemedialAction) {
        if (!RemedialActionKind.CURATIVE.matches(nativeRemedialAction.kind()) && !RemedialActionKind.PREVENTIVE.matches(nativeRemedialAction.kind())) {
            throw new OpenRaoImportException(
                ImportStatus.INCONSISTENCY_IN_DATA,
                String.format("Remedial action %s will not be imported because remedial action must be of curative or preventive kind", nativeRemedialAction.mrid())
            );
        }
        if (RemedialActionKind.PREVENTIVE.matches(nativeRemedialAction.kind()) && !nativeRemedialAction.isManual()) {
            throw new OpenRaoImportException(
                ImportStatus.NOT_YET_HANDLED_BY_OPEN_RAO,
                "OpenRAO does not support preventive automatons, remedial action %s will be ignored".formatted(nativeRemedialAction.mrid())
            );
        }
    }

    private RemedialActionType getRemedialActionType(String remedialActionId, String elementaryActionsAggregatorId) {
        RemedialActionType remedialActionType;
        if (elementaryActionsHelper.getTopologyActions().containsKey(elementaryActionsAggregatorId)) {
            remedialActionType = RemedialActionType.NETWORK_ACTION;
        } else if (elementaryActionsHelper.getRotatingMachineActions().containsKey(elementaryActionsAggregatorId)) {
            remedialActionType = RemedialActionType.NETWORK_ACTION;
        } else if (elementaryActionsHelper.getShuntCompensatorModifications().containsKey(elementaryActionsAggregatorId)) {
            remedialActionType = RemedialActionType.NETWORK_ACTION;
        } else if (elementaryActionsHelper.getTapPositionActions().containsKey(elementaryActionsAggregatorId)) {
            // StaticPropertyRanges not mandatory in case of tapPositionsActions
            remedialActionType = RemedialActionType.PST_RANGE_ACTION;
        } else if (elementaryActionsHelper.getEquivalentInjectionActions().containsKey(elementaryActionsAggregatorId)) {
            remedialActionType = RemedialActionType.HVDC_RANGE_ACTION;
        } else {
            throw new OpenRaoImportException(
                ImportStatus.NOT_FOR_RAO,
                String.format("Remedial action %s will not be imported because it has no elementary action", remedialActionId)
            );
        }
        return remedialActionType;
    }

    enum RemedialActionType {
        HVDC_RANGE_ACTION,
        PST_RANGE_ACTION,
        NETWORK_ACTION
    }

    private Set<String> createRemedialActionGroups() {
        Set<String> standaloneRasImplicatedIntoAGroup = new HashSet<>();
        Map<String, Set<RemedialActionDependency>> remedialActionDependenciesByGroup = elementaryActionsHelper.getNativeRemedialActionDependencyPerNativeRemedialActionGroup();
        // CountertradeRemedialActions only use RemedialActionGroups to retrieve their SSI limits, they are not merged into network actions
        Set<String> countertradeRemedialActionIds = countertradeRemedialActions.stream().map(CountertradeRemedialAction::mrid).collect(Collectors.toSet());
        for (RemedialActionGroup remedialActionGroup : elementaryActionsHelper.getRemedialActionGroupsPropertyBags()) {
            if (!groupPerEquivalentHvdcInjection.containsValue(remedialActionGroup.mrid())) {
                String groupName = remedialActionGroup.name() == null ? remedialActionGroup.mrid() : remedialActionGroup.name();
                try {
                    Set<RemedialActionDependency> dependingEnabledRemedialActions = remedialActionDependenciesByGroup
                        .getOrDefault(remedialActionGroup.mrid(), Set.of())
                        .stream()
                        .filter(RemedialActionDependency::normalEnabled)
                        .filter(remedialActionDependency -> !countertradeRemedialActionIds.contains(remedialActionDependency.remedialAction()))
                        .collect(Collectors.toSet());
                    if (!dependingEnabledRemedialActions.isEmpty()) {
                        RemedialActionDependency refRemedialActionDependency = dependingEnabledRemedialActions.iterator().next();
                        checkKindConsistency(remedialActionGroup, dependingEnabledRemedialActions, refRemedialActionDependency, standaloneRasImplicatedIntoAGroup);

                        NetworkAction refNetworkAction = crac.getNetworkAction(refRemedialActionDependency.remedialAction());
                        checkNetworkActionIsNonNull(remedialActionGroup, refNetworkAction, standaloneRasImplicatedIntoAGroup, dependingEnabledRemedialActions, refRemedialActionDependency);
                        List<UsageRule> onConstraintUsageRules = refNetworkAction.getUsageRules().stream().filter(OnConstraint.class::isInstance).toList();
                        List<UsageRule> onContingencyStateUsageRules = refNetworkAction.getUsageRules().stream().filter(OnContingencyState.class::isInstance).toList();
                        List<UsageRule> onInstantUsageRules = refNetworkAction.getUsageRules().stream().filter(OnInstant.class::isInstance).toList();

                        List<Action> elementaryActions = new ArrayList<>();
                        Set<String> operators = new HashSet<>();
                        dependingEnabledRemedialActions.forEach(remedialActionDependency -> {
                            NetworkAction networkAction = crac.getNetworkAction(remedialActionDependency.remedialAction());
                            checkNetworkActionIsNonNull(remedialActionGroup, networkAction, standaloneRasImplicatedIntoAGroup, dependingEnabledRemedialActions, remedialActionDependency);
                            checkUsageRulesConsistency(remedialActionGroup, networkAction, standaloneRasImplicatedIntoAGroup, dependingEnabledRemedialActions, refNetworkAction);
                            elementaryActions.addAll(crac.getNetworkAction(remedialActionDependency.remedialAction()).getElementaryActions());
                            operators.add(crac.getNetworkAction(remedialActionDependency.remedialAction()).getOperator());
                        });

                        NetworkActionAdder networkActionAdder = crac.newNetworkAction().withId(remedialActionGroup.mrid()).withName(groupName);
                        if (operators.size() == 1) {
                            networkActionAdder.withOperator(operators.iterator().next());
                        }
                        addUsageRulesToGroup(onConstraintUsageRules, onContingencyStateUsageRules, onInstantUsageRules, networkActionAdder);
                        addElementaryActionsToGroup(elementaryActions, networkActionAdder);
                        networkActionAdder.add();
                        contextByRaId.put(
                            remedialActionGroup.mrid(),
                            StandardElementaryCreationContext.imported(
                                remedialActionGroup.mrid(), null, remedialActionGroup.mrid(), true,
                                "The RemedialActionGroup with mRID " + remedialActionGroup.mrid() +
                                    " was turned into a remedial action from the following remedial actions: " + printRaIds(dependingEnabledRemedialActions)
                            )
                        );
                        standaloneRasImplicatedIntoAGroup.addAll(dependingEnabledRemedialActions.stream().map(RemedialActionDependency::remedialAction).collect(Collectors.toSet()));
                    }
                } catch (OpenRaoImportException e) {
                    contextByRaId.put(remedialActionGroup.mrid(), StandardElementaryCreationContext.notImported(remedialActionGroup.mrid(), null, e.getImportStatus(), e.getMessage()));
                }
            }
        }
        return standaloneRasImplicatedIntoAGroup;
    }

    private static void checkKindConsistency(RemedialActionGroup remedialActionGroup,
                                             Set<RemedialActionDependency> dependingEnabledRemedialActions,
                                             RemedialActionDependency refRemedialActionDependency,
                                             Set<String> standaloneRasImplicatedIntoAGroup) {
        if (!dependingEnabledRemedialActions.stream().allMatch(raDependency -> refRemedialActionDependency.kind().equals(raDependency.kind()))) {
            standaloneRasImplicatedIntoAGroup.addAll(dependingEnabledRemedialActions.stream().map(RemedialActionDependency::remedialAction).collect(Collectors.toSet()));
            throw new OpenRaoImportException(
                ImportStatus.INCONSISTENCY_IN_DATA,
                String.format("Remedial action group %s will not be imported because all related RemedialActionDependency must be of the same kind. " +
                        "All RA's depending in that group will be ignored: %s",
                    remedialActionGroup.mrid(), printRaIds(dependingEnabledRemedialActions)
                )
            );
        }
    }

    private static void checkNetworkActionIsNonNull(RemedialActionGroup remedialActionGroup,
                                                    NetworkAction networkAction,
                                                    Set<String> standaloneRasImplicatedIntoAGroup,
                                                    Set<RemedialActionDependency> dependingEnabledRemedialActions,
                                                    RemedialActionDependency remedialActionDependency) {
        if (networkAction == null) {
            standaloneRasImplicatedIntoAGroup.addAll(dependingEnabledRemedialActions.stream().map(RemedialActionDependency::remedialAction).collect(Collectors.toSet()));
            throw new OpenRaoImportException(
                ImportStatus.INCONSISTENCY_IN_DATA,
                String.format("Remedial action group %s will not be imported because the remedial action %s does not exist or not imported. " +
                        "All RA's depending in that group will be ignored: %s",
                    remedialActionGroup.mrid(), remedialActionDependency.remedialAction(), printRaIds(dependingEnabledRemedialActions)
                )
            );
        }
    }

    private static void checkUsageRulesConsistency(RemedialActionGroup remedialActionGroup,
                                                   NetworkAction networkAction,
                                                   Set<String> standaloneRasImplicatedIntoAGroup,
                                                   Set<RemedialActionDependency> dependingEnabledRemedialActions,
                                                   NetworkAction refNetworkAction) {
        if (!refNetworkAction.getUsageRules().equals(networkAction.getUsageRules())) {
            standaloneRasImplicatedIntoAGroup.addAll(dependingEnabledRemedialActions.stream().map(RemedialActionDependency::remedialAction).collect(Collectors.toSet()));
            throw new OpenRaoImportException(
                ImportStatus.INCONSISTENCY_IN_DATA,
                String.format("Remedial action group %s will not be imported because all depending remedial actions " +
                        "must have the same usage rules. All RA's depending in that group will be ignored: %s",
                    remedialActionGroup.mrid(), printRaIds(dependingEnabledRemedialActions))
            );
        }
    }

    private static void addElementaryActionsToGroup(List<Action> elementaryActions, NetworkActionAdder networkActionAdder) {
        for (Action ea : elementaryActions) {
            if (ea instanceof GeneratorAction generatorAction) {
                networkActionAdder.newGeneratorAction()
                    .withNetworkElement(generatorAction.getGeneratorId())
                    .withActivePowerValue(generatorAction.getActivePowerValue().getAsDouble())
                    .add();
            } else if (ea instanceof LoadAction loadAction) {
                networkActionAdder.newLoadAction()
                    .withNetworkElement(loadAction.getLoadId())
                    .withActivePowerValue(loadAction.getActivePowerValue().getAsDouble())
                    .add();
            } else if (ea instanceof ShuntCompensatorPositionAction shuntCompensatorPositionAction) {
                networkActionAdder.newShuntCompensatorPositionAction()
                    .withNetworkElement(shuntCompensatorPositionAction.getShuntCompensatorId())
                    .withSectionCount(shuntCompensatorPositionAction.getSectionCount())
                    .add();
            } else if (ea instanceof SwitchAction switchAction) {
                networkActionAdder.newSwitchAction()
                    .withNetworkElement(switchAction.getSwitchId())
                    .withActionType(switchAction.isOpen() ? ActionType.OPEN : ActionType.CLOSE)
                    .add();
            }
        }
    }

    private static void addUsageRulesToGroup(List<UsageRule> onConstraintUsageRules,
                                             List<UsageRule> onContingencyStateUsageRules,
                                             List<UsageRule> onInstantUsageRules,
                                             NetworkActionAdder networkActionAdder) {
        onConstraintUsageRules.forEach(ur -> {
            OnConstraint<?> onConstraintUsageRule = (OnConstraint<?>) ur;
            networkActionAdder.newOnConstraintUsageRule()
                .withInstant(onConstraintUsageRule.getInstant().getId())
                .withCnec(onConstraintUsageRule.getCnec().getId())
                .add();
        });
        onContingencyStateUsageRules.forEach(ur -> {
            OnContingencyState onContingencyStateUsageRule = (OnContingencyState) ur;
            networkActionAdder.newOnContingencyStateUsageRule()
                .withInstant(onContingencyStateUsageRule.getInstant().getId())
                .withContingency(onContingencyStateUsageRule.getContingency().getId())
                .add();
        });
        onInstantUsageRules.forEach(ur -> {
            OnInstant onInstantUsageRule = (OnInstant) ur;
            networkActionAdder.newOnInstantUsageRule()
                .withInstant(onInstantUsageRule.getInstant().getId())
                .add();
        });

    }

    private static String printRaIds(Set<RemedialActionDependency> dependingEnabledRemedialActions) {
        return dependingEnabledRemedialActions.stream()
            .map(RemedialActionDependency::remedialAction)
            .sorted(String::compareTo)
            .collect(Collectors.joining(", "));
    }
}
