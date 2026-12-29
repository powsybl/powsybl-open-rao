/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.io.nc.craccreator.remedialaction;

import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.Load;
import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.commons.Version;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.rangeaction.RedispatchingRangeActionAdder;
import com.powsybl.openrao.data.crac.api.rangeaction.VariationDirection;
import com.powsybl.openrao.data.crac.io.commons.OpenRaoImportException;
import com.powsybl.openrao.data.crac.io.nc.NcCrac;
import com.powsybl.openrao.data.crac.io.nc.craccreator.NcCracUtils;
import com.powsybl.openrao.data.crac.io.nc.craccreator.constants.MarketRegulationDirectionKind;
import com.powsybl.openrao.data.crac.io.nc.craccreator.constants.PowerShiftKeyKind;
import com.powsybl.openrao.data.crac.io.nc.craccreator.constants.ShiftMethodKind;
import com.powsybl.openrao.data.crac.io.nc.objects.*;
import com.powsybl.openrao.data.crac.io.nc.parameters.NcCracCreationParameters;
import org.jspecify.annotations.NonNull;

import java.time.OffsetDateTime;
import java.util.*;

import static com.powsybl.openrao.data.crac.io.commons.api.ImportStatus.INCONSISTENCY_IN_DATA;
import static com.powsybl.openrao.data.crac.io.commons.api.ImportStatus.NOT_YET_HANDLED_BY_OPEN_RAO;
import static com.powsybl.openrao.data.crac.io.commons.iidm.IidmInjectionHelper.isGeneratorOrLoadConnected;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
public class RedispatchingActionCreator {

    private final Crac crac;
    private final Network network;
    private static NcCracCreationParameters ncCracCreationParameters = null;

    public RedispatchingActionCreator(Crac crac, Network network, NcCracCreationParameters ncParameters) {
        this.crac = crac;
        this.network = network;
        this.ncCracCreationParameters = ncParameters;
    }

    public RedispatchingRangeActionAdder getRedispatchingActionAdder(RedispatchRemedialAction redispatchRemedialAction,
                                                                     NcCrac nativeCrac,
                                                                     List<String> alterations) {

        Map<String, Set<PowerBidSchedule>> linkedPowerBidSchedulesWithRa = NcCracUtils.aggregateOn(nativeCrac.getPowerBidSchedules(), PowerBidSchedule::powerRemedialAction);
        Map<String, Set<PowerBidScheduleTimePoint>> linkedPowerBidScheduleTimePointWithPowerBidSchedule =
            NcCracUtils.aggregateOn(nativeCrac.getPowerBidScheduleTimePoints(), PowerBidScheduleTimePoint::powerBidSchedule);
        String remedialActionId = redispatchRemedialAction.mrid();

        RedispatchingRangeActionAdder redispatchingRangeActionAdder = crac.newRedispatchingRangeAction().withId(remedialActionId).withName(redispatchRemedialAction.name());
        redispatchingRangeActionAdder.withInitialSetpoint(0.);

        addCostAndRange(remedialActionId,
            redispatchingRangeActionAdder,
            linkedPowerBidSchedulesWithRa.get(remedialActionId),
            linkedPowerBidScheduleTimePointWithPowerBidSchedule,
            ncCracCreationParameters.getTimestamp(),
            alterations);

        if (nativeCrac.getRaAndSisVersion().compareTo(Version.parse("2.5")) >= 0) {

            Map<String, Set<PowerShiftKeyStrategy>> linkedPowerShiftKeyStrategiesWithRa =
                NcCracUtils.aggregateOn(nativeCrac.getPowerShiftKeyStrategies(), PowerShiftKeyStrategy::powerRemedialAction);
            Map<String, Set<PowerShiftKeyDistribution>> linkedPskDistributionWithPskStrategies =
                NcCracUtils.aggregateOn(nativeCrac.getPowerShiftKeyDistributions(), PowerShiftKeyDistribution::powerShiftKeyStrategy);
            Map<String, Set<PowerShiftKeySchedule>> linkedPowerShiftKeySchedulesWithMrid =
                NcCracUtils.aggregateOn(nativeCrac.getPowerShiftKeySchedules(), PowerShiftKeySchedule::mrid);
            Map<String, Set<ParticipationFactorTimePoint>> linkedParticipationFactorTimePointsWithPskSchedule =
                NcCracUtils.aggregateOn(nativeCrac.getParticipationFactorTimePoints(), ParticipationFactorTimePoint::powerShiftKeySchedule);

            addNetworkElementAndDistributionKeyV25OrAbove(remedialActionId,
                linkedPowerShiftKeyStrategiesWithRa.get(remedialActionId),
                linkedPskDistributionWithPskStrategies,
                linkedPowerShiftKeySchedulesWithMrid,
                linkedParticipationFactorTimePointsWithPskSchedule,
                ncCracCreationParameters.getTimestamp(),
                redispatchingRangeActionAdder,
                network,
                alterations);

        } else {

            Map<String, Set<GlskBidActionDistribution>> glskBidActionDistributionWithPowerBidSchedule =
                NcCracUtils.aggregateOn(nativeCrac.getGlskBidActionDistributions(), GlskBidActionDistribution::powerBidSchedule);
            Map<String, Set<GlskSchedule>> glskScheduleWithMrid = NcCracUtils.aggregateOn(nativeCrac.getGlskSchedules(), GlskSchedule::mrid);
            Map<String, Set<ParticipationFactorTimePoint>> linkedParticipationFactorTimePointsWithGslkSchedule =
                NcCracUtils.aggregateOn(nativeCrac.getParticipationFactorTimePoints(), ParticipationFactorTimePoint::glskSchedule);
            addNetworkElementAndDistributionKeyV24OrBelow(redispatchRemedialAction,
                redispatchingRangeActionAdder,
                linkedPowerBidSchedulesWithRa.get(remedialActionId),
                glskBidActionDistributionWithPowerBidSchedule,
                glskScheduleWithMrid,
                linkedParticipationFactorTimePointsWithGslkSchedule,
                network,
                alterations
            );
        }

        return redispatchingRangeActionAdder;
    }

    private static void addCostAndRange(String remedialActionId,
                                        RedispatchingRangeActionAdder redispatchingRangeActionAdder,
                                        Set<PowerBidSchedule> powerBidSchedules,
                                        Map<String, Set<PowerBidScheduleTimePoint>> linkedPowerBidScheduleTimePointWithPowerBidSchedule,
                                        OffsetDateTime dateTime,
                                        List<String> alterations) {
        List<PowerBidSchedule> bidSchedules = validatePowerBidSchedules(remedialActionId, powerBidSchedules, alterations);
        Map<VariationDirection, PowerBidScheduleTimePoint> timePointsByDirection = new HashMap<>();
        for (PowerBidSchedule bidSchedule : bidSchedules) {
            redispatchingRangeActionAdder.withActivationCost(bidSchedule.activationCost());
            // TODO: check that currency is euros ? convert if not the case ? check that all the actions' cost are given in same currency ?
            VariationDirection direction = getVariationDirection(remedialActionId, bidSchedule);
            PowerBidScheduleTimePoint timePoint = getPowerBidScheduleTimePoint(
                remedialActionId, bidSchedule, linkedPowerBidScheduleTimePointWithPowerBidSchedule, dateTime, alterations);
            timePointsByDirection.put(direction, timePoint);
        }

        addRange(remedialActionId, redispatchingRangeActionAdder, timePointsByDirection);
    }

    // TODO: addNetworkElementAndDistributionKeyV22 and addNetworkElementAndDistributionKeyV25 are actually really similar
    // try later to find a cleaner way to handle this
    private static void addNetworkElementAndDistributionKeyV24OrBelow(RedispatchRemedialAction redispatchRemedialAction,
                                                                      RedispatchingRangeActionAdder redispatchingRangeActionAdder,
                                                                      Set<PowerBidSchedule> powerBidSchedules,
                                                                      Map<String, Set<GlskBidActionDistribution>> glskBidActionDistributionWithPowerBidSchedule,
                                                                      Map<String, Set<GlskSchedule>> glskScheduleWithMrid,
                                                                      Map<String, Set<ParticipationFactorTimePoint>> linkedParticipationFactorTimePointsWithGslkSchedule,
                                                                      Network network,
                                                                      List<String> alterations) {

        List<PowerBidSchedule> powerBidSchedulesList = validatePowerBidSchedules(redispatchRemedialAction.mrid(), powerBidSchedules, alterations);

        List<Map<String, Double>> participationFactorPerGeneratorUnitList = new ArrayList<>();
        for (PowerBidSchedule powerBidSchedule : powerBidSchedulesList) {
            String powerBidScheduleMrid = powerBidSchedule.mrid();
            Set<GlskBidActionDistribution> glskBidActionDistributions = glskBidActionDistributionWithPowerBidSchedule.get(powerBidScheduleMrid);
            if (glskBidActionDistributions == null || glskBidActionDistributions.isEmpty()) {
                throw new OpenRaoImportException(
                    INCONSISTENCY_IN_DATA,
                    String.format("Redispatching action %s will not be imported because no glskBidActionDistributions were found",
                        redispatchRemedialAction.mrid())
                );
            }
            Map<String, Double> participationFactorPerGeneratorUnit = new HashMap<>();
            for (GlskBidActionDistribution glskBidActionDistribution : glskBidActionDistributions) {
                String glskScheduleId = glskBidActionDistribution.gslkSchedule();

                GlskSchedule glskSchedule = getSingleElement(
                    glskScheduleWithMrid == null ? null : glskScheduleWithMrid.get(glskScheduleId),
                    String.format("Redispatching action %s will not be imported because no glsk schedule found with id %s",
                        redispatchRemedialAction.mrid(), glskScheduleId),
                    String.format("Redispatching action %s will not be imported because more than one glsk schedule found with id %s",
                        redispatchRemedialAction.mrid(), glskScheduleId)
                );

                if (!linkedParticipationFactorTimePointsWithGslkSchedule.containsKey(glskScheduleId)) {
                    throw new OpenRaoImportException(
                        INCONSISTENCY_IN_DATA,
                        String.format("Redispatching action %s will not be imported because no participationFactorTimePoint found for glskSchedule %s",
                            redispatchRemedialAction.mrid(), glskSchedule.mrid())
                    );
                }

                double participationFactor = getParticipationFactor(
                    redispatchRemedialAction.mrid(),
                    linkedParticipationFactorTimePointsWithGslkSchedule.get(glskScheduleId),
                    ncCracCreationParameters.getTimestamp(),
                    glskSchedule.mrid()
                );
                String generatorId = getGeneratorIdsFromGeneratingUnit(redispatchRemedialAction.mrid(), network, glskSchedule.generatingUnit());
                participationFactorPerGeneratorUnit.put(generatorId, participationFactor);
            }
            participationFactorPerGeneratorUnitList.add(participationFactorPerGeneratorUnit);
        }

        addDistributionKeys(redispatchRemedialAction.mrid(), participationFactorPerGeneratorUnitList, redispatchingRangeActionAdder);
    }

    private static void addDistributionKeys(String remedialActionId,
                                            List<Map<String, Double>> participationFactorPerGeneratorUnitList,
                                            RedispatchingRangeActionAdder redispatchingRangeActionAdder) {

        //Check coherence
        if (new HashSet<>(participationFactorPerGeneratorUnitList).size() != 1) {
            throw new OpenRaoImportException(
                INCONSISTENCY_IN_DATA,
                String.format("Redispatching action %s will not be imported because the power bid are not declared on the same generator with the same distribution key",
                    remedialActionId)
            );
        }

        double total = participationFactorPerGeneratorUnitList.get(0).values().stream().mapToDouble(Double::doubleValue).sum();
        participationFactorPerGeneratorUnitList.get(0).forEach((generatorId, participationFactor) -> {
            if (Double.isFinite(participationFactor / total) && participationFactor != 0d) {
                redispatchingRangeActionAdder.withNetworkElementAndKey(participationFactor / total, generatorId);
            } else {
                throw new OpenRaoImportException(
                    INCONSISTENCY_IN_DATA,
                    String.format("Redispatching action %s will not be imported because distribution key is null",
                        remedialActionId)
                );
            }
        });
    }

    private static void addNetworkElementAndDistributionKeyV25OrAbove(String remedialActionId,
                                                                      Set<PowerShiftKeyStrategy> linkedPowerShiftKeyStrategies,
                                                                      Map<String, Set<PowerShiftKeyDistribution>> linkedPskDistributionWithPskStrategies,
                                                                      Map<String, Set<PowerShiftKeySchedule>> linkedPowerShiftKeySchedulesWithMrid,
                                                                      Map<String, Set<ParticipationFactorTimePoint>> linkedParticipationFactorTimePointsWithPskSchedule,
                                                                      OffsetDateTime dateTime,
                                                                      RedispatchingRangeActionAdder redispatchingRangeActionAdder,
                                                                      Network network,
                                                                      List<String> alterations) {

        PowerShiftKeyStrategy powerShiftKeyStrategy = getSingleElement(
            linkedPowerShiftKeyStrategies,
            String.format("Redispatching action %s will not be imported because no power shift strategy were found",
                remedialActionId),
            String.format("Redispatching action %s will not be imported because more than one power shift strategy were found",
                remedialActionId)
        );

        String powerShiftKeyStrategyId = powerShiftKeyStrategy.mrid();

        if (powerShiftKeyStrategy.method() == null) {
            alterations.add(
                String.format("Power shift key strategy %s's method was set to shared", powerShiftKeyStrategyId)
            );

        } else if (!ShiftMethodKind.SHARED.matches(powerShiftKeyStrategy.method())) {
            throw new OpenRaoImportException(
                NOT_YET_HANDLED_BY_OPEN_RAO,
                String.format("Redispatching action %s's power shift key strategy method %s is not supported",
                    remedialActionId, powerShiftKeyStrategy.method())
            );
        }

        if (powerShiftKeyStrategy.powerShiftKey() == null) {
            alterations.add(
                String.format("Power shift key strategy %s's kind was set to explicitDistribution", powerShiftKeyStrategyId)
            );
        } else if (!PowerShiftKeyKind.EXPLICIT_DISTRIBUTION.matches(powerShiftKeyStrategy.powerShiftKey())) {
            throw new OpenRaoImportException(
                NOT_YET_HANDLED_BY_OPEN_RAO,
                String.format("Redispatching action %s's power shift key strategy kind %s is not supported",
                    remedialActionId, powerShiftKeyStrategy.powerShiftKey())
            );
        }

        // Find the associated powerShiftKeyDistribution to the powerShiftKeyStrategy
        Set<PowerShiftKeyDistribution> powerShiftKeyDistributionSet = linkedPskDistributionWithPskStrategies.get(powerShiftKeyStrategyId);
        Map<String, Double> participationFactorPerGeneratorUnit = new HashMap<>();

        for (PowerShiftKeyDistribution powerShiftKeyDistribution : powerShiftKeyDistributionSet) {
            // One power shift key distribution object per generator unit

            // Shift key schedule associated to the power shift key distribution
            String powerShiftKeyScheduleId = powerShiftKeyDistribution.powerShiftKeySchedule();

            PowerShiftKeySchedule powerShiftKeySchedule = getSingleElement(
                linkedPowerShiftKeySchedulesWithMrid == null ? null : linkedPowerShiftKeySchedulesWithMrid.get(powerShiftKeyScheduleId),
                String.format("Redispatching action %s will not be imported because no power shift key schedule found with id %s",
                    remedialActionId, powerShiftKeyStrategyId),
                String.format("Redispatching action %s will not be imported because more than one power shift key schedule found with id %s",
                    remedialActionId, powerShiftKeyScheduleId)
            );
            String generatingUnitId = powerShiftKeySchedule.generatingUnit();
            String generatorId = getGeneratorIdsFromGeneratingUnit(remedialActionId, network, generatingUnitId);

            if (!linkedParticipationFactorTimePointsWithPskSchedule.containsKey(powerShiftKeySchedule.mrid())) {
                throw new OpenRaoImportException(
                    INCONSISTENCY_IN_DATA,
                    String.format("Redispatching action %s will not be imported because no participationFactorTimePoint found for powerShiftKeySchedule %s",
                        remedialActionId, powerShiftKeySchedule.mrid())
                );
            }

            double participationFactor = getParticipationFactor(
                remedialActionId,
                linkedParticipationFactorTimePointsWithPskSchedule.get(powerShiftKeySchedule.mrid()),
                dateTime,
                powerShiftKeySchedule.mrid()
            );
            participationFactorPerGeneratorUnit.put(generatorId, participationFactor);
        }

        addDistributionKeys(remedialActionId, List.of(participationFactorPerGeneratorUnit), redispatchingRangeActionAdder);
    }

    private static @NonNull String getGeneratorIdsFromGeneratingUnit(String remedialActionId, Network network, String generatingUnitId) {
        Set<String> generatorIds = new HashSet<>();

        if (network.getIdentifiable(generatingUnitId) instanceof Generator || network.getIdentifiable(generatingUnitId) instanceof Load) {
            generatorIds.add(generatingUnitId);
        } else {
            network.getGenerators().forEach(generator -> {
                if (generator.getProperty("CGMES.GeneratingUnit") != null && generator.getProperty("CGMES.GeneratingUnit").equals(generatingUnitId)) {
                    generatorIds.add(generator.getId());
                }
            });
        }

        String generatorId = getSingleElement(
            generatorIds,
            String.format("Redispatching action %s will not be imported because no generator found for generating unit %s",
                remedialActionId, generatingUnitId),
            String.format("Redispatching action %s will not be imported because more than one generator found for generating unit %s",
                remedialActionId, generatingUnitId)
        );

        if (!isGeneratorOrLoadConnected(network, generatorId)) {
            throw new OpenRaoImportException(
                INCONSISTENCY_IN_DATA,
                String.format("Redispatching action %s will not be imported because it uses disconnected generator(s)/load(s): %s.",
                    remedialActionId, generatorId)
            );
        }
        return generatorId;
    }

    private static double getParticipationFactor(String remedialActionId, Set<ParticipationFactorTimePoint> participationFactorTimePoints, OffsetDateTime dateTime, String id) {
        //TODO: authorize once we support intertemporal
        // We can have several participationFactorTimePoints for same powerShiftKeySchedule (one per time point)
        Map<OffsetDateTime, Set<ParticipationFactorTimePoint>> linkedParticipationFactorTimePointWithDateTime =
            NcCracUtils.aggregateOn(participationFactorTimePoints, ParticipationFactorTimePoint::atTime);

        Set<ParticipationFactorTimePoint> participationFactorTimePointsSet = linkedParticipationFactorTimePointWithDateTime.get(dateTime);

        if (participationFactorTimePointsSet == null || participationFactorTimePointsSet.isEmpty()) {
            participationFactorTimePointsSet = linkedParticipationFactorTimePointWithDateTime.get(dateTime.minusMinutes(30));
        }

        if (participationFactorTimePointsSet == null || participationFactorTimePointsSet.isEmpty()) { // Consider that if participationTimePoint has no atTime atttribute it's always available
            participationFactorTimePointsSet = linkedParticipationFactorTimePointWithDateTime.get(null);
        }

        ParticipationFactorTimePoint participationFactorTimePoint = getSingleElement(
            participationFactorTimePointsSet,
            String.format("Redispatching action %s will not be imported because no participationFactorTimePoint found for powerShiftKeySchedule/GLSKSchedule %s at datetime %s",
                remedialActionId, id, dateTime),
            String.format("Redispatching action %s will not be imported because more than one participationFactorTimePoint found for powerShiftKeySchedule/GLSKSchedule %s at datetime %s",
                remedialActionId, id, dateTime)
        );
        double participationFactor = participationFactorTimePoint.participationFactor();

        return participationFactor;
    }

    private static <T> T getSingleElement(Set<T> elements, String noElementsErrorMessage, String multipleElementsErrorMessage) {
        if (elements == null || elements.isEmpty()) {
            throw new OpenRaoImportException(INCONSISTENCY_IN_DATA, noElementsErrorMessage);
        }
        if (elements.size() > 1) {
            throw new OpenRaoImportException(INCONSISTENCY_IN_DATA, multipleElementsErrorMessage);
        }
        return elements.iterator().next();
    }

    private static List<PowerBidSchedule> validatePowerBidSchedules(String remedialActionId,
                                                                    Set<PowerBidSchedule> powerBidSchedules,
                                                                    List<String> alterations) {
        if (powerBidSchedules == null || powerBidSchedules.isEmpty()) {
            throw new OpenRaoImportException(
                INCONSISTENCY_IN_DATA,
                String.format("Redispatching action %s will not be imported because it has no power bid schedule", remedialActionId)
            );
        }

        List<PowerBidSchedule> bidSchedules = List.copyOf(powerBidSchedules);
        boolean hasUpAndDownBidsWithSameActivationCost = hasUpAndDownBidsWithSameActivationCost(bidSchedules);
        if (bidSchedules.size() > 1 && !hasUpAndDownBidsWithSameActivationCost) {
            throw new OpenRaoImportException(
                INCONSISTENCY_IN_DATA,
                String.format("Redispatching action %s will not be imported because it has %d power bid schedule defined",
                    remedialActionId, bidSchedules.size())
            );
        }

        if (hasUpAndDownBidsWithSameActivationCost) {
            alterations.add(String.format("Redispatching action %s has an upward and downward bid with same activation cost", remedialActionId));
        }
        return bidSchedules;
    }

    private static VariationDirection getVariationDirection(String remedialActionId, PowerBidSchedule powerBidSchedule) {
        if (MarketRegulationDirectionKind.UP.matches(powerBidSchedule.direction())) {
            return VariationDirection.UP;
        }
        if (MarketRegulationDirectionKind.DOWN.matches(powerBidSchedule.direction())) {
            return VariationDirection.DOWN;
        }
        throw new OpenRaoImportException(
            INCONSISTENCY_IN_DATA,
            String.format("Redispatching action %s will not be imported because its market regulation direction %s is not supported",
                remedialActionId, powerBidSchedule.direction() == null ? null : powerBidSchedule.direction().toString())
        );
    }

    private static PowerBidScheduleTimePoint getPowerBidScheduleTimePoint(String remedialActionId,
                                                                          PowerBidSchedule powerBidSchedule,
                                                                          Map<String, Set<PowerBidScheduleTimePoint>> linkedPowerBidScheduleTimePointWithPowerBidSchedule,
                                                                          OffsetDateTime dateTime,
                                                                          List<String> alterations) {
        if (linkedPowerBidScheduleTimePointWithPowerBidSchedule == null ||
            !linkedPowerBidScheduleTimePointWithPowerBidSchedule.containsKey(powerBidSchedule.mrid())) {
            throw new OpenRaoImportException(
                INCONSISTENCY_IN_DATA,
                String.format("Redispatching action %s will not be imported because it has no power bid schedule time point", remedialActionId)
            );
        }

        Map<OffsetDateTime, Set<PowerBidScheduleTimePoint>> timePointsByDateTime = NcCracUtils.aggregateOn(
            linkedPowerBidScheduleTimePointWithPowerBidSchedule.get(powerBidSchedule.mrid()), PowerBidScheduleTimePoint::atTime);
        Set<PowerBidScheduleTimePoint> availableTimePoints = timePointsByDateTime.get(dateTime);
        if (availableTimePoints == null || availableTimePoints.isEmpty()) {
            OffsetDateTime previousDateTime = dateTime.minusMinutes(30);
            availableTimePoints = timePointsByDateTime.get(previousDateTime);
            if (availableTimePoints != null) {
                alterations.add(String.format("Redispatching action %s has no power bid schedule available for datetime %s, using the one available for datetime %s",
                    remedialActionId, dateTime, previousDateTime));
            }
        }
        if (availableTimePoints == null || availableTimePoints.isEmpty()) {
            availableTimePoints = timePointsByDateTime.get(null);
        }

        // TODO: negative price
        return getSingleElement(
            availableTimePoints,
            String.format("Redispatching action %s will not be imported because it has no power bid schedule time points", remedialActionId),
            String.format("Redispatching action %s will not be imported because it has multiple power bid schedule time points", remedialActionId)
        );
    }

    private static void addRange(String remedialActionId,
                                 RedispatchingRangeActionAdder redispatchingRangeActionAdder,
                                 Map<VariationDirection, PowerBidScheduleTimePoint> timePointsByDirection) {
        double max = getLimit(remedialActionId, redispatchingRangeActionAdder, timePointsByDirection.get(VariationDirection.UP), VariationDirection.UP);
        double min = getLimit(remedialActionId, redispatchingRangeActionAdder, timePointsByDirection.get(VariationDirection.DOWN), VariationDirection.DOWN);
        if (timePointsByDirection.containsKey(VariationDirection.DOWN) && min > 0) {
            //TODO: this is ugly, we should impose a convention at the NCP creation
            min = -min;
        }

        if (min < max) {
            redispatchingRangeActionAdder.newRange().withMin(min).withMax(max).add();
        } else {
            throw new OpenRaoImportException(
                INCONSISTENCY_IN_DATA,
                String.format("Redispatching action %s will not be imported because it min %f and max %f are equal", remedialActionId, min, max)
            );
        }
    }

    private static double getLimit(String remedialActionId,
                                   RedispatchingRangeActionAdder redispatchingRangeActionAdder,
                                   PowerBidScheduleTimePoint timePoint,
                                   VariationDirection direction) {
        if (timePoint == null) {
            return 0.;
        }
        redispatchingRangeActionAdder.withVariationCost(timePoint.price(), direction);
        Double limit = timePoint.p();
        if (limit == null) {
            throw new OpenRaoImportException(
                INCONSISTENCY_IN_DATA,
                String.format("Redispatching action %s will not be imported because it has no p limit", remedialActionId)
            );
        }
        return limit;
    }

    private static boolean areOppositeDirections(PowerBidSchedule first, PowerBidSchedule second) {
        return MarketRegulationDirectionKind.UP.matches(first.direction()) && MarketRegulationDirectionKind.DOWN.matches(second.direction()) ||
            MarketRegulationDirectionKind.DOWN.matches(first.direction()) && MarketRegulationDirectionKind.UP.matches(second.direction());
    }

    private static boolean hasUpAndDownBidsWithSameActivationCost(List<PowerBidSchedule> powerBidSchedules) {
        return powerBidSchedules.size() == 2 &&
            areOppositeDirections(powerBidSchedules.get(0), powerBidSchedules.get(1)) &&
            Objects.equals(powerBidSchedules.get(0).activationCost(), powerBidSchedules.get(1).activationCost());
    }
}
