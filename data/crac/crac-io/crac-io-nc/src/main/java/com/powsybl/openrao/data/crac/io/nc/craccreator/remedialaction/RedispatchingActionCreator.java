/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.io.nc.craccreator.remedialaction;

import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.rangeaction.RedispatchingRangeActionAdder;
import com.powsybl.openrao.data.crac.api.rangeaction.VariationDirection;
import com.powsybl.openrao.data.crac.io.commons.OpenRaoImportException;
import com.powsybl.openrao.data.crac.io.commons.iidm.IidmInjectionHelper;
import com.powsybl.openrao.data.crac.io.nc.craccreator.constants.MarketRegulationDirectionKind;
import com.powsybl.openrao.data.crac.io.nc.craccreator.constants.PowerShiftKeyKind;
import com.powsybl.openrao.data.crac.io.nc.craccreator.constants.ShiftMethodKind;
import com.powsybl.openrao.data.crac.io.nc.objects.*;
import com.powsybl.openrao.data.crac.io.nc.parameters.NcCracCreationParameters;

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
    private final NcCracCreationParameters ncCracCreationParameters;

    public RedispatchingActionCreator(Crac crac, Network network, NcCracCreationParameters ncParameters) {
        this.crac = crac;
        this.network = network;
        this.ncCracCreationParameters = ncParameters;
    }

    public RedispatchingRangeActionAdder getRedispatchingActionAdder(RedispatchRemedialAction redispatchRemedialAction,
                                                                     String remedialActionId,
                                                                     Set<PowerShiftKeyStrategy> linkedPowerShiftKeyStrategies,
                                                                     Map<String, Set<PowerShiftKeyDistribution>> linkedPskDistributionWithPskStrategies,
                                                                     Map<String, Set<PowerShiftKeySchedule>> linkedPowerShiftKeySchedulesWithMrid,
                                                                     Map<String, Set<ParticipationFactorTimePoint>> linkedParticipationFactorTimePointsWithPskSchedule,
                                                                     Set<PowerBidSchedule> powerBidSchedules,
                                                                     Map<String, Set<PowerBidScheduleTimePoint>> linkedPowerBidScheduleTimePointWithPowerBidSchedule,
                                                                     List<String> alterations) {

        RedispatchingRangeActionAdder redispatchingRangeActionAdder = crac.newRedispatchingRangeAction().withId(remedialActionId).withName(redispatchRemedialAction.name());

        Map<String, Double> distributionKeyPerGeneratorUnit = addNetworkElementAndDistributionKey(remedialActionId,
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

        distributionKeyPerGeneratorUnit.keySet().forEach(networkElementId ->
            redispatchingRangeActionAdder.withInitialPower(networkElementId, IidmInjectionHelper.getInjectionSetpoint(network, networkElementId, 1.))
        );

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

        PowerBidSchedule powerBidSchedule = powerBidSchedules.iterator().next();

        redispatchingRangeActionAdder.withActivationCost(powerBidSchedule.activationCost());

        VariationDirection variationDirection;
        if (MarketRegulationDirectionKind.UP.matches(powerBidSchedule.direction())) {
            variationDirection = VariationDirection.UP;
        } else if (MarketRegulationDirectionKind.DOWN.matches(powerBidSchedule.direction())) {
            variationDirection = VariationDirection.DOWN;
        } else {
            throw new OpenRaoImportException(
                INCONSISTENCY_IN_DATA,
                String.format("Redispatching action %s will not be imported because its market regulation direction %s is not supported", remedialActionId, powerBidSchedule.direction().toString())
            );
        }

        redispatchingRangeActionAdder.withVariationDirection(variationDirection);

        // TODO: check that currency is euros ? convert if not the case ? check that all the actions' cost are given in same currency ?

        if (linkedPowerBidScheduleTimePointWithPowerBidSchedule == null || !linkedPowerBidScheduleTimePointWithPowerBidSchedule.containsKey(powerBidSchedule.mrid())) {
            throw new OpenRaoImportException(
                INCONSISTENCY_IN_DATA,
                String.format("Redispatching action %s will not be imported because it has no power bid schedule time point", remedialActionId)
            );
        }
        // TODO: intertemporal not supported for now, could also just filter to get the correct one...
        if (linkedPowerBidScheduleTimePointWithPowerBidSchedule.get(powerBidSchedule.mrid()).size() > 1) {
            throw new OpenRaoImportException(
                INCONSISTENCY_IN_DATA,
                String.format("Redispatching action %s will not be imported because it has multiple power bid schedule time points", remedialActionId)
            );
        }

        PowerBidScheduleTimePoint powerBidScheduleTimePoint = linkedPowerBidScheduleTimePointWithPowerBidSchedule.get(powerBidSchedule.mrid()).iterator().next();

        // Check bid validity
        if (powerBidScheduleTimePoint.atTime().equals(dateTime)) {
            throw new OpenRaoImportException(
                INCONSISTENCY_IN_DATA,
                String.format("Redispatching action %s will not be imported because powerBidScheduleTimePoint %s is not valid for dateTime %s",
                    remedialActionId, powerBidScheduleTimePoint.mrid(), dateTime)
            );
        }

        redispatchingRangeActionAdder.withVariationCost(powerBidScheduleTimePoint.price(), variationDirection);
        
        double p = powerBidScheduleTimePoint.p();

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

    }

    private static Map<String, Double> addNetworkElementAndDistributionKey(String remedialActionId,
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

        Map<String, Double> distributionKeyPerGeneratorUnit = new HashMap<>();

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

                Set<String> generatorIds = new HashSet<>();

                network.getGenerators().forEach(generator -> {
                    if (generator.getProperty("CGMES.GeneratingUnit") != null && generator.getProperty("CGMES.GeneratingUnit").equals(generatingUnitId)) {
                        generatorIds.add(generator.getId());
                    }
                });

                if (generatorIds.isEmpty()) {
                    throw new OpenRaoImportException(
                        INCONSISTENCY_IN_DATA,
                        String.format("Redispatching action %s will not be imported because no generator found for generating unit %s",
                            remedialActionId, generatingUnitId)
                    );
                }

                if (!linkedParticipationFactorTimePointsWithPskSchedule.containsKey(powerShiftKeySchedule.mrid())) {
                    throw new OpenRaoImportException(
                        INCONSISTENCY_IN_DATA,
                        String.format("Redispatching action %s will not be imported because no participationFactorTimePoint found for powerShiftKeySchedule %s",
                            remedialActionId, powerShiftKeySchedule.mrid())
                    );
                }

                Set<ParticipationFactorTimePoint> participationFactorTimePoints = linkedParticipationFactorTimePointsWithPskSchedule.get(powerShiftKeySchedule.mrid());
                //TODO: authorize once we support intertemporal
                // We can have several participationFactorTimePoints for same powerShiftKeySchedule (one per time point)
                if (participationFactorTimePoints.size() > 1) {
                    throw new OpenRaoImportException(
                        INCONSISTENCY_IN_DATA,
                        String.format("Redispatching action %s will not be imported because more than one participationFactorTimePoint found for powerShiftKeySchedule %s",
                            remedialActionId, powerShiftKeySchedule.mrid())
                    );
                }

                ParticipationFactorTimePoint participationFactorTimePoint = participationFactorTimePoints.iterator().next();
                double participationFactor = participationFactorTimePoint.participationFactor();

                // Check bid validity
                if (participationFactorTimePoint.atTime().equals(dateTime)) {
                    throw new OpenRaoImportException(
                        INCONSISTENCY_IN_DATA,
                        String.format("Redispatching action %s will not be imported because powerShiftKeySchedule %s is not valid for dateTime %s",
                            remedialActionId, powerShiftKeySchedule.mrid(), dateTime)
                    );
                }

                participationFactorPerGeneratorUnit.put(generatorIds.iterator().next(), participationFactor);
            }

            double total = participationFactorPerGeneratorUnit.values().stream().mapToDouble(Double::doubleValue).sum();
            participationFactorPerGeneratorUnit.forEach((generatorId, participationFactor) -> {
                redispatchingRangeActionAdder.withNetworkElementAndKey(participationFactor / total, generatorId);
                distributionKeyPerGeneratorUnit.put(generatorId, participationFactor / total);
            });

        }
        return distributionKeyPerGeneratorUnit;
    }

}
