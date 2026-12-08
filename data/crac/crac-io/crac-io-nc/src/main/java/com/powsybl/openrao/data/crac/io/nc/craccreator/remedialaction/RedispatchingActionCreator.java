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
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.rangeaction.RedispatchingRangeActionAdder;
import com.powsybl.openrao.data.crac.api.rangeaction.VariationDirection;
import com.powsybl.openrao.data.crac.io.commons.OpenRaoImportException;
import com.powsybl.openrao.data.crac.io.nc.NcCrac;
import com.powsybl.openrao.data.crac.io.nc.craccreator.NcCracUtils;
import com.powsybl.openrao.data.crac.io.nc.craccreator.constants.MarketRegulationDirectionKind;
import com.powsybl.openrao.data.crac.io.nc.craccreator.constants.NcVersion;
import com.powsybl.openrao.data.crac.io.nc.craccreator.constants.PowerShiftKeyKind;
import com.powsybl.openrao.data.crac.io.nc.craccreator.constants.ShiftMethodKind;
import com.powsybl.openrao.data.crac.io.nc.objects.*;
import com.powsybl.openrao.data.crac.io.nc.parameters.NcCracCreationParameters;
import org.jspecify.annotations.NonNull;

import java.time.OffsetDateTime;
import java.util.*;

import static com.powsybl.openrao.data.crac.io.commons.api.ImportStatus.INCONSISTENCY_IN_DATA;
import static com.powsybl.openrao.data.crac.io.commons.api.ImportStatus.NOT_YET_HANDLED_BY_OPEN_RAO;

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

        RedispatchingRangeActionAdder redispatchingRangeActionAdder;
        Map<String, Set<PowerBidSchedule>> linkedPowerBidSchedulesWithRa = NcCracUtils.aggregateOn(nativeCrac.getPowerBidSchedules(), PowerBidSchedule::powerRemedialAction);
        Map<String, Set<PowerBidScheduleTimePoint>> linkedPowerBidScheduleTimePointWithPowerBidSchedule = NcCracUtils.aggregateOn(nativeCrac.getPowerBidScheduleTimePoints(), PowerBidScheduleTimePoint::powerBidSchedule);
        String remedialActionId = redispatchRemedialAction.mrid();
        if (nativeCrac.getVersion().equals(NcVersion.V25)) {

            Map<String, Set<PowerShiftKeyStrategy>> linkedPowerShiftKeyStrategiesWithRa = NcCracUtils.aggregateOn(nativeCrac.getPowerShiftKeyStrategies(), PowerShiftKeyStrategy::powerRemedialAction);
            Map<String, Set<PowerShiftKeyDistribution>> linkedPskDistributionWithPskStrategies = NcCracUtils.aggregateOn(nativeCrac.getPowerShiftKeyDistributions(), PowerShiftKeyDistribution::powerShiftKeyStrategy);
            Map<String, Set<PowerShiftKeySchedule>> linkedPowerShiftKeySchedulesWithMrid = NcCracUtils.aggregateOn(nativeCrac.getPowerShiftKeySchedules(), PowerShiftKeySchedule::mrid);
            Map<String, Set<ParticipationFactorTimePoint>> linkedParticipationFactorTimePointsWithPskSchedule = NcCracUtils.aggregateOn(nativeCrac.getParticipationFactorTimePoints(), ParticipationFactorTimePoint::powerShiftKeySchedule);

            redispatchingRangeActionAdder = getRedispatchingActionAdderV25(
                redispatchRemedialAction,
                remedialActionId,
                linkedPowerShiftKeyStrategiesWithRa.get(remedialActionId),
                linkedPskDistributionWithPskStrategies,
                linkedPowerShiftKeySchedulesWithMrid,
                linkedParticipationFactorTimePointsWithPskSchedule,
                linkedPowerBidSchedulesWithRa.get(remedialActionId),
                linkedPowerBidScheduleTimePointWithPowerBidSchedule,
                alterations);
        } else {

            Map<String, Set<GlskBidActionDistribution>> glskBidActionDistributionWithPowerBidSchedule = NcCracUtils.aggregateOn(nativeCrac.getGlskBidActionDistributions(), GlskBidActionDistribution::powerBidSchedule);
            Map<String, Set<GlskSchedule>> glskScheduleWithMrid = NcCracUtils.aggregateOn(nativeCrac.getGlskSchedules(), GlskSchedule::mrid);
            Map<String, Set<ParticipationFactorTimePoint>> linkedParticipationFactorTimePointsWithGslkSchedule = NcCracUtils.aggregateOn(nativeCrac.getParticipationFactorTimePoints(), ParticipationFactorTimePoint::glskSchedule);
            redispatchingRangeActionAdder = getRedispatchingActionAdderV22(
                redispatchRemedialAction,
                linkedPowerBidSchedulesWithRa.get(remedialActionId),
                linkedPowerBidScheduleTimePointWithPowerBidSchedule,
                glskBidActionDistributionWithPowerBidSchedule,
                glskScheduleWithMrid,
                linkedParticipationFactorTimePointsWithGslkSchedule,
                remedialActionId,
                network
            );
        }

        return redispatchingRangeActionAdder;
    }

    public RedispatchingRangeActionAdder getRedispatchingActionAdderV22(RedispatchRemedialAction redispatchRemedialAction,
                                                                        Set<PowerBidSchedule> powerBidSchedules,
                                                                        Map<String, Set<PowerBidScheduleTimePoint>> linkedPowerBidScheduleTimePointWithPowerBidSchedule,
                                                                        Map<String, Set<GlskBidActionDistribution>> glskBidActionDistributionWithPowerBidSchedule,
                                                                        Map<String, Set<GlskSchedule>> glskScheduleWithMrid,
                                                                        Map<String, Set<ParticipationFactorTimePoint>> linkedParticipationFactorTimePointsWithGslkSchedule,
                                                                        String remedialActionId,
                                                                        Network network) {

        RedispatchingRangeActionAdder redispatchingRangeActionAdder = crac.newRedispatchingRangeAction().withId(remedialActionId).withName(redispatchRemedialAction.name());
        addNetworkElementAndDistributionKeyV22(redispatchRemedialAction,
            redispatchingRangeActionAdder,
            powerBidSchedules,
            glskBidActionDistributionWithPowerBidSchedule,
            glskScheduleWithMrid,
            linkedParticipationFactorTimePointsWithGslkSchedule,
            network
        );
        addCostAndRange(remedialActionId,
            redispatchingRangeActionAdder,
            powerBidSchedules,
            linkedPowerBidScheduleTimePointWithPowerBidSchedule,
            ncCracCreationParameters.getTimestamp());

        redispatchingRangeActionAdder.withInitialSetpoint(0.);

        return redispatchingRangeActionAdder;
    }

    public RedispatchingRangeActionAdder getRedispatchingActionAdderV25(RedispatchRemedialAction redispatchRemedialAction,
                                                                     String remedialActionId,
                                                                     Set<PowerShiftKeyStrategy> linkedPowerShiftKeyStrategies,
                                                                     Map<String, Set<PowerShiftKeyDistribution>> linkedPskDistributionWithPskStrategies,
                                                                     Map<String, Set<PowerShiftKeySchedule>> linkedPowerShiftKeySchedulesWithMrid,
                                                                     Map<String, Set<ParticipationFactorTimePoint>> linkedParticipationFactorTimePointsWithPskSchedule,
                                                                     Set<PowerBidSchedule> powerBidSchedules,
                                                                     Map<String, Set<PowerBidScheduleTimePoint>> linkedPowerBidScheduleTimePointWithPowerBidSchedule,
                                                                     List<String> alterations) {

        RedispatchingRangeActionAdder redispatchingRangeActionAdder = crac.newRedispatchingRangeAction().withId(remedialActionId).withName(redispatchRemedialAction.name());

        addNetworkElementAndDistributionKeyV25(remedialActionId,
            linkedPowerShiftKeyStrategies,
            linkedPskDistributionWithPskStrategies,
            linkedPowerShiftKeySchedulesWithMrid,
            linkedParticipationFactorTimePointsWithPskSchedule,
            ncCracCreationParameters.getTimestamp(),
            redispatchingRangeActionAdder,
            network,
            alterations);

        addCostAndRange(remedialActionId,
            redispatchingRangeActionAdder,
            powerBidSchedules,
            linkedPowerBidScheduleTimePointWithPowerBidSchedule,
            ncCracCreationParameters.getTimestamp());

        redispatchingRangeActionAdder.withInitialSetpoint(0.);

        return redispatchingRangeActionAdder;
    }

    private static void addCostAndRange(String remedialActionId,
                                        RedispatchingRangeActionAdder redispatchingRangeActionAdder,
                                        Set<PowerBidSchedule> powerBidSchedules,
                                        Map<String, Set<PowerBidScheduleTimePoint>> linkedPowerBidScheduleTimePointWithPowerBidSchedule,
                                        OffsetDateTime dateTime) {

        if (powerBidSchedules == null || powerBidSchedules.isEmpty()) {
            throw new OpenRaoImportException(
                INCONSISTENCY_IN_DATA,
                String.format("Redispatching action %s will not be imported because it has no power bid schedule", remedialActionId)
            );
        }

        List<PowerBidSchedule> powerBidSchedulesList = List.copyOf(powerBidSchedules);

        // redispatching action -> several bid -> the price is bid wise not redispatching action wise
        // redispatching action with an upward and downward bid is okay
        if (powerBidSchedules.size() > 1 &&
            !(powerBidSchedules.size() == 2 && powerBidSchedulesList.get(0).direction() != powerBidSchedulesList.get(1).direction() && powerBidSchedulesList.get(0).activationCost() == powerBidSchedulesList.get(1).activationCost())
        ) {
            throw new OpenRaoImportException(
                INCONSISTENCY_IN_DATA,
                String.format("Redispatching action %s will not be imported because it has more than one power bid schedule defined",
                    remedialActionId)
            );
        }

        powerBidSchedules.forEach(powerBidSchedule -> {
            redispatchingRangeActionAdder.withActivationCost(powerBidSchedule.activationCost());

            VariationDirection variationDirection;
            if (MarketRegulationDirectionKind.UP.matches(powerBidSchedule.direction())) {
                variationDirection = VariationDirection.UP;
            } else if (MarketRegulationDirectionKind.DOWN.matches(powerBidSchedule.direction())) {
                variationDirection = VariationDirection.DOWN;
            } else {
                throw new OpenRaoImportException(
                    INCONSISTENCY_IN_DATA,
                    String.format("Redispatching action %s will not be imported because its market regulation direction %s is not supported",
                        remedialActionId, powerBidSchedule.direction() == null ? null: powerBidSchedule.direction().toString())
                );
            }

            // TODO: check that currency is euros ? convert if not the case ? check that all the actions' cost are given in same currency ?

            if (linkedPowerBidScheduleTimePointWithPowerBidSchedule == null || !linkedPowerBidScheduleTimePointWithPowerBidSchedule.containsKey(powerBidSchedule.mrid())) {
                throw new OpenRaoImportException(
                    INCONSISTENCY_IN_DATA,
                    String.format("Redispatching action %s will not be imported because it has no power bid schedule time point", remedialActionId)
                );
            }

            Map<OffsetDateTime, Set<PowerBidScheduleTimePoint>> powerBidScheduleTimePointPerOffsetDatetime = NcCracUtils.aggregateOn(
                linkedPowerBidScheduleTimePointWithPowerBidSchedule.get(powerBidSchedule.mrid()),
                PowerBidScheduleTimePoint::atTime
            );
            Set<PowerBidScheduleTimePoint> powerBidScheduleTimePointAvailableForDatetime = powerBidScheduleTimePointPerOffsetDatetime.get(dateTime);

            //TODO: this is a random convention for now, we should find a better way to handle this
            if (powerBidScheduleTimePointAvailableForDatetime == null || powerBidScheduleTimePointAvailableForDatetime.isEmpty()) {
                powerBidScheduleTimePointAvailableForDatetime = powerBidScheduleTimePointPerOffsetDatetime.get(dateTime.minusMinutes(30));
            }

            if (powerBidScheduleTimePointAvailableForDatetime == null || powerBidScheduleTimePointAvailableForDatetime.isEmpty()) {
                powerBidScheduleTimePointAvailableForDatetime = powerBidScheduleTimePointPerOffsetDatetime.get(null);
            }

            if (powerBidScheduleTimePointAvailableForDatetime == null || powerBidScheduleTimePointAvailableForDatetime.isEmpty()) {
                throw new OpenRaoImportException(
                    INCONSISTENCY_IN_DATA,
                    String.format("Redispatching action %s will not be imported because it has no power bid schedule time points", remedialActionId)
                );
            }

            if (powerBidScheduleTimePointAvailableForDatetime.size() > 1) {
                throw new OpenRaoImportException(
                    INCONSISTENCY_IN_DATA,
                    String.format("Redispatching action %s will not be imported because it has multiple power bid schedule time points", remedialActionId)
                );
            }

            PowerBidScheduleTimePoint powerBidScheduleTimePoint = powerBidScheduleTimePointAvailableForDatetime.iterator().next();

            // TODO: negative price
            redispatchingRangeActionAdder.withVariationCost(powerBidScheduleTimePoint.price(), variationDirection);

            Double p = powerBidScheduleTimePoint.p();
            if (p == null) {
                throw new OpenRaoImportException(
                    INCONSISTENCY_IN_DATA,
                    String.format("Redispatching action %s will not be imported because it has no p limit", remedialActionId)
                );
            }

            if (p > 0) {
                redispatchingRangeActionAdder.newRange()
                    .withMin(0)
                    .withMax(p)
                    .add();
            } else {
                redispatchingRangeActionAdder.newRange()
                    .withMin(p)
                    .withMax(0)
                    .add();
            }
        });
    }

    private static void addNetworkElementAndDistributionKeyV22(RedispatchRemedialAction redispatchRemedialAction,
                                                               RedispatchingRangeActionAdder redispatchingRangeActionAdder,
                                                               Set<PowerBidSchedule> powerBidSchedules,
                                                               Map<String, Set<GlskBidActionDistribution>> glskBidActionDistributionWithPowerBidSchedule,
                                                               Map<String, Set<GlskSchedule>> glskScheduleWithMrid,
                                                               Map<String, Set<ParticipationFactorTimePoint>> linkedParticipationFactorTimePointsWithGslkSchedule,
                                                               Network network) {

        if (powerBidSchedules == null || powerBidSchedules.isEmpty()) {
            throw new OpenRaoImportException(
                INCONSISTENCY_IN_DATA,
                String.format("Redispatching action %s will not be imported because no powerBidSchedules were found",
                    redispatchRemedialAction.mrid())
            );
        }

        powerBidSchedules.forEach(powerBidSchedule -> {
            String powerBidScheduleMrid = powerBidSchedule.mrid();
            Set<GlskBidActionDistribution> glskBidActionDistributions = glskBidActionDistributionWithPowerBidSchedule.get(powerBidScheduleMrid);
            if (glskBidActionDistributions == null) {
                throw new OpenRaoImportException(
                    INCONSISTENCY_IN_DATA,
                    String.format("Redispatching action %s will not be imported because no glskBidActionDistributions were found",
                        redispatchRemedialAction.mrid())
                );
            }
            Map<String, Double> participationFactorPerGeneratorUnit = new HashMap<>();
            glskBidActionDistributions.forEach(glskBidActionDistribution -> {
                String gslkScheduleId = glskBidActionDistribution.gslkSchedule();
                GlskSchedule glskSchedule = glskScheduleWithMrid.get(gslkScheduleId).iterator().next();
                double participationFactor = getParticipationFactor(redispatchRemedialAction.mrid(), linkedParticipationFactorTimePointsWithGslkSchedule, ncCracCreationParameters.getTimestamp(), glskSchedule.mrid());
                Set<String> generatorIds = getGeneratorIdsFromGeneratingUnit(redispatchRemedialAction.mrid(), network, glskSchedule.generatingUnit());
                participationFactorPerGeneratorUnit.put(generatorIds.iterator().next(), participationFactor);
            });

            double total = participationFactorPerGeneratorUnit.values().stream().mapToDouble(Double::doubleValue).sum();
            participationFactorPerGeneratorUnit.forEach((generatorId, participationFactor) -> {
                if (Double.isFinite(participationFactor / total) && participationFactor != 0d) {
                    redispatchingRangeActionAdder.withNetworkElementAndKey(participationFactor / total, generatorId);
                } else {
                    throw new OpenRaoImportException(
                        INCONSISTENCY_IN_DATA,
                        String.format("Redispatching action %s will not be imported because distribution key is null",
                            redispatchRemedialAction.mrid())
                    );
                }
            });
        });
    }

    private static void addNetworkElementAndDistributionKeyV25(String remedialActionId,
                                                            Set<PowerShiftKeyStrategy> linkedPowerShiftKeyStrategies,
                                                            Map<String, Set<PowerShiftKeyDistribution>> linkedPskDistributionWithPskStrategies,
                                                            Map<String, Set<PowerShiftKeySchedule>> linkedPowerShiftKeySchedulesWithMrid,
                                                            Map<String, Set<ParticipationFactorTimePoint>> linkedParticipationFactorTimePointsWithPskSchedule,
                                                            OffsetDateTime dateTime,
                                                            RedispatchingRangeActionAdder redispatchingRangeActionAdder,
                                                            Network network,
                                                            List<String> alterations) {
        if (linkedPowerShiftKeyStrategies == null || linkedPowerShiftKeyStrategies.isEmpty()) {
            throw new OpenRaoImportException(
                INCONSISTENCY_IN_DATA,
                String.format("Redispatching action %s will not be imported because no power shift strategy were found",
                    remedialActionId)
            );
        }

        // For all the power shift key strategy that are linked to the redispatch action
        for (PowerShiftKeyStrategy powerShiftKeyStrategy : linkedPowerShiftKeyStrategies) {

            String powerShiftKeyStrategyId = powerShiftKeyStrategy.mrid();

            if (powerShiftKeyStrategy.method() == null) {
                alterations.add(
                    String.format("Power shift key strategy %s's method was set to shared", powerShiftKeyStrategyId)
                );

            } else if (!ShiftMethodKind.SHARED.matches(powerShiftKeyStrategy.method())) {
                throw new OpenRaoImportException(
                    NOT_YET_HANDLED_BY_OPEN_RAO,
                    String.format("Power shift key strategy method = %s",
                        powerShiftKeyStrategy.method())
                );
            }

            if (powerShiftKeyStrategy.method() == null) {
                alterations.add(
                    String.format("Power shift key strategy %s's kind was set to explicitDistribution", powerShiftKeyStrategyId)
                );
            } else if (!PowerShiftKeyKind.EXPLICIT_DISTRIBUTION.matches(powerShiftKeyStrategy.powerShiftKey())) {
                throw new OpenRaoImportException(
                    NOT_YET_HANDLED_BY_OPEN_RAO,
                    String.format("Power shift key strategy kind = %s",
                        powerShiftKeyStrategy.powerShiftKey())
                );
            }

            // Find the associated powerShiftKeyDistribution to the powerShiftKeyStrategy
            Set<PowerShiftKeyDistribution> powerShiftKeyDistributionSet = linkedPskDistributionWithPskStrategies.get(powerShiftKeyStrategyId);
            Map<String, Double> participationFactorPerGeneratorUnit = new HashMap<>();

            for (PowerShiftKeyDistribution powerShiftKeyDistribution : powerShiftKeyDistributionSet) {
                // One power shift key distribution object per generator unit

                // Shift key schedule associated to the power shift key distribution
                String powerShiftKeyScheduleId = powerShiftKeyDistribution.powerShiftKeySchedule();

                if (linkedPowerShiftKeySchedulesWithMrid == null || !linkedPowerShiftKeySchedulesWithMrid.containsKey(powerShiftKeyScheduleId)) {
                    throw new OpenRaoImportException(
                        INCONSISTENCY_IN_DATA,
                        String.format("Redispatching action %s will not be imported because no power shift key schedule found for power shift key strategy %s",
                            remedialActionId, powerShiftKeyStrategyId)
                    );
                }

                if (linkedPowerShiftKeySchedulesWithMrid.get(powerShiftKeyScheduleId).size() > 1) {
                    throw new OpenRaoImportException(
                        INCONSISTENCY_IN_DATA,
                        String.format("Redispatching action %s will not be imported because more than one power shift key schedule found with id %s",
                            remedialActionId, powerShiftKeyScheduleId)
                    );
                }

                PowerShiftKeySchedule powerShiftKeySchedule = linkedPowerShiftKeySchedulesWithMrid.get(powerShiftKeyScheduleId).iterator().next();
                String generatingUnitId = powerShiftKeySchedule.generatingUnit();
                Set<String> generatorIds = getGeneratorIdsFromGeneratingUnit(remedialActionId, network, generatingUnitId);

                if (!linkedParticipationFactorTimePointsWithPskSchedule.containsKey(powerShiftKeySchedule.mrid())) {
                    throw new OpenRaoImportException(
                        INCONSISTENCY_IN_DATA,
                        String.format("Redispatching action %s will not be imported because no participationFactorTimePoint found for powerShiftKeySchedule %s",
                            remedialActionId, powerShiftKeySchedule.mrid())
                    );
                }

                double participationFactor = getParticipationFactor(remedialActionId, linkedParticipationFactorTimePointsWithPskSchedule, dateTime, powerShiftKeySchedule.mrid());

                participationFactorPerGeneratorUnit.put(generatorIds.iterator().next(), participationFactor);
            }

            double total = participationFactorPerGeneratorUnit.values().stream().mapToDouble(Double::doubleValue).sum();
            participationFactorPerGeneratorUnit.forEach((generatorId, participationFactor) -> {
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
    }

    private static @NonNull Set<String> getGeneratorIdsFromGeneratingUnit(String remedialActionId, Network network, String generatingUnitId) {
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

        if (generatorIds.isEmpty()) {
            throw new OpenRaoImportException(
                INCONSISTENCY_IN_DATA,
                String.format("Redispatching action %s will not be imported because no generator found for generating unit %s",
                    remedialActionId, generatingUnitId)
            );
        }
        return generatorIds;
    }

    private static double getParticipationFactor(String remedialActionId, Map<String, Set<ParticipationFactorTimePoint>> linkedParticipationFactorTimePointsWithPskSchedule, OffsetDateTime dateTime, String id) {
        Set<ParticipationFactorTimePoint> participationFactorTimePoints = linkedParticipationFactorTimePointsWithPskSchedule.get(id);
        //TODO: authorize once we support intertemporal
        // We can have several participationFactorTimePoints for same powerShiftKeySchedule (one per time point)
        Map<OffsetDateTime, Set<ParticipationFactorTimePoint>> linkedParticipationFactorTimePointWithDateTime = NcCracUtils.aggregateOn(participationFactorTimePoints, ParticipationFactorTimePoint::atTime);

        Set<ParticipationFactorTimePoint> participationFactorTimePointsSet = linkedParticipationFactorTimePointWithDateTime.get(dateTime);

        if (participationFactorTimePointsSet == null || participationFactorTimePointsSet.isEmpty()) {
            participationFactorTimePointsSet = linkedParticipationFactorTimePointWithDateTime.get(dateTime.minusMinutes(30));
        }

        if (participationFactorTimePointsSet == null || participationFactorTimePointsSet.isEmpty()) { // Consider that if participationTimePoint has no atTime atttribute it's always available
            participationFactorTimePointsSet = linkedParticipationFactorTimePointWithDateTime.get(null);
        }

        if (participationFactorTimePointsSet == null || participationFactorTimePointsSet.isEmpty()) {
            throw new OpenRaoImportException(
                INCONSISTENCY_IN_DATA,
                String.format("Redispatching action %s will not be imported because no participationFactorTimePoint found for powerShiftKeySchedule %s at datetime %s",
                    remedialActionId, id, dateTime)
            );
        }

        if (participationFactorTimePointsSet.size() > 1) {
            throw new OpenRaoImportException(
                INCONSISTENCY_IN_DATA,
                String.format("Redispatching action %s will not be imported because more than one participationFactorTimePoint found for powerShiftKeySchedule %s at datetime %s",
                    remedialActionId, id, dateTime)
            );
        }

        ParticipationFactorTimePoint participationFactorTimePoint = participationFactorTimePoints.iterator().next();
        double participationFactor = participationFactorTimePoint.participationFactor();

        return participationFactor;
    }

}
