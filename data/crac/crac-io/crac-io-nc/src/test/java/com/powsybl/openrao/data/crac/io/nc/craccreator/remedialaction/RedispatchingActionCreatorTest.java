/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.io.nc.craccreator.remedialaction;

import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.Terminal;
import com.powsybl.openrao.commons.Version;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.CracFactory;
import com.powsybl.openrao.data.crac.api.rangeaction.RedispatchingRangeAction;
import com.powsybl.openrao.data.crac.api.rangeaction.VariationDirection;
import com.powsybl.openrao.data.crac.io.commons.OpenRaoImportException;
import com.powsybl.openrao.data.crac.io.nc.NcCrac;
import com.powsybl.openrao.data.crac.io.nc.craccreator.constants.MarketRegulationDirectionKind;
import com.powsybl.openrao.data.crac.io.nc.craccreator.constants.PowerShiftKeyKind;
import com.powsybl.openrao.data.crac.io.nc.craccreator.constants.ShiftMethodKind;
import com.powsybl.openrao.data.crac.io.nc.objects.*;
import com.powsybl.openrao.data.crac.io.nc.parameters.NcCracCreationParameters;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RedispatchingActionCreatorTest {

    private static final String REMEDIAL_ACTION_ID = "redispatch";
    private static final String GENERATOR_ID = "generator";
    private static final OffsetDateTime TIMESTAMP = OffsetDateTime.parse("2025-01-01T00:00:00Z");

    @Test
    void createsAndAddsV24RedispatchingRangeAction() {
        assertActionIsWellDefined(createRedispatchingRangeAction(Version.parse("2.4")));
    }

    @Test
    void createsAndAddsV25RedispatchingRangeAction() {
        assertActionIsWellDefined(createRedispatchingRangeAction(Version.parse("2.5")));
    }

    @Test
    void createsAndAddsWithNegativeOrPositiveMinValue() {
        RedispatchingRangeAction action = createRedispatchingRangeAction(Version.parse("2.4"), (nativeCrac, network) -> {
            Mockito.when(nativeCrac.getPowerBidSchedules()).thenReturn(Set.of(
                powerBid("power-bid", MarketRegulationDirectionKind.DOWN.toString(), 5d)));
            Mockito.when(nativeCrac.getPowerBidScheduleTimePoints()).thenReturn(Set.of(
                new PowerBidScheduleTimePoint("power-bid-time-point-down", TIMESTAMP, "power-bid", -20d, 40d)));
        });
        assertEquals(-20d, action.getMinAdmissibleSetpoint(0));

        action = createRedispatchingRangeAction(Version.parse("2.4"), (nativeCrac, network) -> {
            Mockito.when(nativeCrac.getPowerBidSchedules()).thenReturn(Set.of(
                powerBid("power-bid", MarketRegulationDirectionKind.DOWN.toString(), 5d)));
            Mockito.when(nativeCrac.getPowerBidScheduleTimePoints()).thenReturn(Set.of(
                new PowerBidScheduleTimePoint("power-bid-time-point-down", TIMESTAMP, "power-bid", 20d, 40d)));
        });
        assertEquals(-20d, action.getMinAdmissibleSetpoint(0));
    }

    @Test
    void rejectRedispatchingRangeActionWithUpAndDownBidsButOnDifferentGenerator() {
        // for one redispatchRemedialAction -> two powerBidSchedule are declared -> one up bid and one down bid with the same activation cost
        // The generator/distributioKey map are not the same in the two bids -> the redispatching action should NOT be created

        assertImportFailure(Version.parse("2.4"),
            "Redispatching action redispatch will not be imported because the power bid are not declared on the same generator with the same distribution key",
            (nativeCrac, network) -> {
                Mockito.when(nativeCrac.getPowerBidSchedules()).thenReturn(Set.of(
                    powerBid("power-bid-up", MarketRegulationDirectionKind.UP.toString(), 5.),
                    powerBid("power-bid-down", MarketRegulationDirectionKind.DOWN.toString(), 5.)));
                Mockito.when(nativeCrac.getPowerBidScheduleTimePoints()).thenReturn(Set.of(
                    new PowerBidScheduleTimePoint("power-bid-time-point-up", TIMESTAMP, "power-bid-up", 10d, 20d),
                    new PowerBidScheduleTimePoint("power-bid-time-point-down", TIMESTAMP, "power-bid-down", 10d, 40d)));
                Mockito.when(nativeCrac.getGlskBidActionDistributions()).thenReturn(Set.of(
                    new GlskBidActionDistribution("distribution", "glsk-schedule-up", "power-bid-up", null),
                    new GlskBidActionDistribution("distribution", "glsk-schedule-down", "power-bid-down", null)));
                Mockito.when(nativeCrac.getGlskSchedules()).thenReturn(Set.of(
                    new GlskSchedule("glsk-schedule-up", null, GENERATOR_ID),
                    new GlskSchedule("glsk-schedule-down", null, "generator2")));
                Mockito.when(nativeCrac.getParticipationFactorTimePoints()).thenReturn(Set.of(
                    new ParticipationFactorTimePoint("participation-factor-up", null, TIMESTAMP, 1d, "glsk-schedule-up"),
                    new ParticipationFactorTimePoint("participation-factor-down", null, TIMESTAMP, 1d, "glsk-schedule-down")));
                mockGenerator(network, "generator2");
            }
        );
    }

    @Test
    void createsAndAddsRedispatchingRangeActionWithUpAndDownBids() {
        // for one redispatchRemedialAction -> two powerBidSchedule are declared -> one up bid and one down bid with the same activation cost
        // The generator/distributioKey map are the same in the two bids -> the redispatching action should be created

        RedispatchingRangeAction action = createRedispatchingRangeAction(Version.parse("2.4"), (nativeCrac, network) -> {
            Mockito.when(nativeCrac.getPowerBidSchedules()).thenReturn(Set.of(
                powerBid("power-bid-up", MarketRegulationDirectionKind.UP.toString(), 5d),
                powerBid("power-bid-down", MarketRegulationDirectionKind.DOWN.toString(), 5d)));
            Mockito.when(nativeCrac.getPowerBidScheduleTimePoints()).thenReturn(Set.of(
                new PowerBidScheduleTimePoint("power-bid-time-point-up", TIMESTAMP, "power-bid-up", 10d, 20d),
                new PowerBidScheduleTimePoint("power-bid-time-point-down", TIMESTAMP, "power-bid-down", 20d, 40d)));
            Mockito.when(nativeCrac.getGlskBidActionDistributions()).thenReturn(Set.of(
                new GlskBidActionDistribution("distribution", "glsk-schedule-up", "power-bid-up", null),
                new GlskBidActionDistribution("distribution", "glsk-schedule-down", "power-bid-down", null)
            ));
            Mockito.when(nativeCrac.getGlskSchedules()).thenReturn(Set.of(
                new GlskSchedule("glsk-schedule-up", null, GENERATOR_ID),
                new GlskSchedule("glsk-schedule-down", null, GENERATOR_ID)
            ));
            Mockito.when(nativeCrac.getParticipationFactorTimePoints()).thenReturn(Set.of(
                new ParticipationFactorTimePoint("participation-factor-up", null, TIMESTAMP, 1d, "glsk-schedule-up"),
                new ParticipationFactorTimePoint("participation-factor-down", null, TIMESTAMP, 1d, "glsk-schedule-down")
            ));
        });
        assertEquals(REMEDIAL_ACTION_ID, action.getId());
        assertEquals(Map.of(GENERATOR_ID, 1d), action.getInjectionDistributionKeysIds());
        assertEquals(5d, action.getActivationCost().get());
        assertEquals(20d, action.getVariationCost(VariationDirection.UP).get());
        assertEquals(40d, action.getVariationCost(VariationDirection.DOWN).get());
        assertEquals(-20d, action.getMinAdmissibleSetpoint(0d));
        assertEquals(10d, action.getMaxAdmissibleSetpoint(0d));

    }

    @Test
    void computesDistributionKeysFromParticipationFactors() {
        RedispatchingRangeAction action = createRedispatchingRangeAction(Version.parse("2.5"), (nativeCrac, network) -> {
            Mockito.when(nativeCrac.getPowerShiftKeyDistributions()).thenReturn(Set.of(
                new PowerShiftKeyDistribution("distribution-1", "power-shift-key-schedule-1", "strategy"),
                new PowerShiftKeyDistribution("distribution-2", "power-shift-key-schedule-2", "strategy")));
            Mockito.when(nativeCrac.getPowerShiftKeySchedules()).thenReturn(Set.of(
                new PowerShiftKeySchedule("power-shift-key-schedule-1", null, "generator-1"),
                new PowerShiftKeySchedule("power-shift-key-schedule-2", null, "generator-2")));
            Mockito.when(nativeCrac.getParticipationFactorTimePoints()).thenReturn(Set.of(
                new ParticipationFactorTimePoint("participation-factor-1", "power-shift-key-schedule-1", TIMESTAMP, 2d, null),
                new ParticipationFactorTimePoint("participation-factor-2", "power-shift-key-schedule-2", TIMESTAMP, 3d, null)));
            mockGenerator(network, "generator-1");
            mockGenerator(network, "generator-2");
        });

        assertEquals(Map.of("generator-1", 0.4d, "generator-2", 0.6d), action.getInjectionDistributionKeysIds());
    }

    @Test
    void testSeveralPowerShiftKeyStrategy() {
        assertImportFailure(Version.parse("2.5"), "Redispatching action redispatch will not be imported because more than one power shift strategy were found", (nativeCrac, network) -> {
            Mockito.when(nativeCrac.getPowerShiftKeyStrategies()).thenReturn(Set.of(
                new PowerShiftKeyStrategy("strategy", REMEDIAL_ACTION_ID, ShiftMethodKind.SHARED.toString(), PowerShiftKeyKind.EXPLICIT_DISTRIBUTION.toString()),
                new PowerShiftKeyStrategy("strategy-2", REMEDIAL_ACTION_ID, ShiftMethodKind.SHARED.toString(), PowerShiftKeyKind.EXPLICIT_DISTRIBUTION.toString()))
            );
            Mockito.when(nativeCrac.getPowerShiftKeyDistributions()).thenReturn(Set.of(
                new PowerShiftKeyDistribution("distribution-1", "power-shift-key-schedule-1", "strategy"),
                new PowerShiftKeyDistribution("distribution-2", "power-shift-key-schedule-2", "strategy-2")));
            Mockito.when(nativeCrac.getPowerShiftKeySchedules()).thenReturn(Set.of(
                new PowerShiftKeySchedule("power-shift-key-schedule-1", null, "generator-1"),
                new PowerShiftKeySchedule("power-shift-key-schedule-2", null, "generator-2")));
            Mockito.when(nativeCrac.getParticipationFactorTimePoints()).thenReturn(Set.of(
                new ParticipationFactorTimePoint("participation-factor-1", "power-shift-key-schedule-1", TIMESTAMP, 2d, null),
                new ParticipationFactorTimePoint("participation-factor-2", "power-shift-key-schedule-2", TIMESTAMP, 3d, null)));
            mockGenerator(network, "generator-1");
            mockGenerator(network, "generator-2");
        });
    }

    @Test
    void rejectsMissingPowerBidSchedule() {
        assertImportFailure(Version.parse("2.4"), "Redispatching action redispatch will not be imported because it has no power bid schedule",
            (nativeCrac, network) -> Mockito.when(nativeCrac.getPowerBidSchedules()).thenReturn(Set.of()));
    }

    @Test
    void rejectsMultiplePowerBidSchedules() {
        assertImportFailure(Version.parse("2.4"), "Redispatching action redispatch will not be imported because it has 2 power bid schedule defined",
            (nativeCrac, network) -> Mockito.when(nativeCrac.getPowerBidSchedules()).thenReturn(Set.of(
                powerBid("power-bid-up", MarketRegulationDirectionKind.UP.toString(), 5d),
                powerBid("power-bid-down", MarketRegulationDirectionKind.DOWN.toString(), 6d))));

        assertImportFailure(Version.parse("2.4"), "Redispatching action redispatch will not be imported because it has 2 power bid schedule defined",
            (nativeCrac, network) -> Mockito.when(nativeCrac.getPowerBidSchedules()).thenReturn(Set.of(
                powerBid("power-bid-up", MarketRegulationDirectionKind.UP.toString(), 5d),
                powerBid("power-bid-down", MarketRegulationDirectionKind.UP.toString(), 5d))));
    }

    @Test
    void rejectsUnsupportedMarketRegulationDirection() {
        assertImportFailure(Version.parse("2.4"), "Redispatching action redispatch will not be imported because its market regulation direction unsupported is not supported",
            (nativeCrac, network) -> Mockito.when(nativeCrac.getPowerBidSchedules()).thenReturn(Set.of(powerBid("power-bid", "unsupported", 5d))));
    }

    @Test
    void rejectsMissingPowerBidScheduleTimePointLink() {
        assertImportFailure(Version.parse("2.4"), "Redispatching action redispatch will not be imported because it has no power bid schedule time point",
            (nativeCrac, network) -> Mockito.when(nativeCrac.getPowerBidScheduleTimePoints()).thenReturn(Set.of()));
    }

    @Test
    void rejectsMissingPowerBidScheduleTimePointAtTimestamp() {
        assertImportFailure(Version.parse("2.4"), "Redispatching action redispatch will not be imported because it has no power bid schedule time points",
            (nativeCrac, network) -> Mockito.when(nativeCrac.getPowerBidScheduleTimePoints()).thenReturn(Set.of(
                new PowerBidScheduleTimePoint("power-bid-time-point", TIMESTAMP.plusHours(1), "power-bid", 10d, 20d))));
    }

    @Test
    void rejectsMultiplePowerBidScheduleTimePointsAtTimestamp() {
        assertImportFailure(Version.parse("2.4"), "Redispatching action redispatch will not be imported because it has multiple power bid schedule time points",
            (nativeCrac, network) -> Mockito.when(nativeCrac.getPowerBidScheduleTimePoints()).thenReturn(Set.of(
                new PowerBidScheduleTimePoint("power-bid-time-point-1", TIMESTAMP, "power-bid", 10d, 20d),
                new PowerBidScheduleTimePoint("power-bid-time-point-2", TIMESTAMP, "power-bid", 11d, 21d))));
    }

    @Test
    void rejectsMissingPowerLimit() {
        assertImportFailure(Version.parse("2.4"), "Redispatching action redispatch will not be imported because it has no p limit",
            (nativeCrac, network) -> Mockito.when(nativeCrac.getPowerBidScheduleTimePoints()).thenReturn(Set.of(
                new PowerBidScheduleTimePoint("power-bid-time-point", TIMESTAMP, "power-bid", null, 10d))));

        assertImportFailure(Version.parse("2.4"), "Redispatching action redispatch will not be imported because it has no p limit",
            (nativeCrac, network) -> {
                Mockito.when(nativeCrac.getPowerBidScheduleTimePoints()).thenReturn(Set.of(
                    new PowerBidScheduleTimePoint("power-bid-time-point", TIMESTAMP, "power-bid", null, 10d)));
                Mockito.when(nativeCrac.getPowerBidSchedules()).thenReturn(Set.of(
                    new PowerBidSchedule("power-bid", REMEDIAL_ACTION_ID, MarketRegulationDirectionKind.DOWN.toString(), 5d)));
            });
    }

    @Test
    void rejectsMissingGlskBidActionDistribution() {
        assertImportFailure(Version.parse("2.4"), "Redispatching action redispatch will not be imported because no glskBidActionDistributions were found",
            (nativeCrac, network) -> Mockito.when(nativeCrac.getGlskBidActionDistributions()).thenReturn(Set.of()));
    }

    @Test
    void rejectsMissingGlskSchedule() {
        assertImportFailure(Version.parse("2.4"), "Redispatching action redispatch will not be imported because no glsk schedule found with id glsk-schedule",
            (nativeCrac, network) -> Mockito.when(nativeCrac.getGlskSchedules()).thenReturn(Set.of(new GlskSchedule("glsk-schedule-2", null, GENERATOR_ID))));
    }

    @Test
    void rejectsMissingParticipationFactorTimePoint() {
        assertImportFailure(Version.parse("2.4"), "Redispatching action redispatch will not be imported because no participationFactorTimePoint found for glskSchedule glsk-schedule",
            (nativeCrac, network) -> Mockito.when(nativeCrac.getParticipationFactorTimePoints()).thenReturn(Set.of()));
    }

    @Test
    void rejectsMissingPowerShiftKeyStrategy() {
        assertImportFailure(Version.parse("2.5"), "Redispatching action redispatch will not be imported because no power shift strategy were found",
            (nativeCrac, network) -> Mockito.when(nativeCrac.getPowerShiftKeyStrategies()).thenReturn(Set.of()));
    }

    @Test
    void rejectsPowerShiftKeyStrategyWithWrongMethod() {
        assertImportFailure(Version.parse("2.5"), "Redispatching action redispatch's power shift key strategy method wrongMethod is not supported",
            (nativeCrac, network) -> Mockito.when(nativeCrac.getPowerShiftKeyStrategies()).thenReturn(Set.of(
                new PowerShiftKeyStrategy("strategy", REMEDIAL_ACTION_ID,
                    "wrongMethod", PowerShiftKeyKind.EXPLICIT_DISTRIBUTION.toString())
            )));
    }

    @Test
    void rejectsPowerShiftKeyStrategyWithWrongKind() {
        assertImportFailure(Version.parse("2.5"), "Redispatching action redispatch's power shift key strategy kind wrongKind is not supported",
            (nativeCrac, network) -> Mockito.when(nativeCrac.getPowerShiftKeyStrategies()).thenReturn(Set.of(
                new PowerShiftKeyStrategy("strategy", REMEDIAL_ACTION_ID,
                    ShiftMethodKind.SHARED.toString(), "wrongKind")
            )));
    }

    @Test
    void rejectsMissingPowerShiftKeySchedule() {
        assertImportFailure(Version.parse("2.5"), "Redispatching action redispatch will not be imported because no power shift key schedule found with id strategy",
            (nativeCrac, network) -> Mockito.when(nativeCrac.getPowerShiftKeySchedules()).thenReturn(Set.of()));
    }

    @Test
    void rejectsMissingGeneratorForGeneratingUnit() {
        assertImportFailure(Version.parse("2.5"), "Redispatching action redispatch will not be imported because no generator found for generating unit missing-generator",
            (nativeCrac, network) -> {
                Mockito.when(nativeCrac.getPowerShiftKeySchedules()).thenReturn(Set.of(
                    new PowerShiftKeySchedule("power-shift-key-schedule", null, "missing-generator")));
                Mockito.when(network.getIdentifiable("missing-generator")).thenReturn(null);
            });
    }

    @Test
    void rejectsDisconnectedGeneratorForBothNcVersions() {
        String expectedMessage = "Redispatching action redispatch will not be imported because it uses disconnected generator(s)/load(s): generator.";
        NativeCracConfigurer disconnectGenerator = (nativeCrac, network) -> {
            Mockito.when(network.getGenerator(GENERATOR_ID).getTerminal().isConnected()).thenReturn(false);
        };

        assertImportFailure(Version.parse("2.4"), expectedMessage, disconnectGenerator);
        assertImportFailure(Version.parse("2.5"), expectedMessage, disconnectGenerator);
    }

    @Test
    void rejectsMissingPowerShiftKeyParticipationFactorTimePoint() {
        assertImportFailure(Version.parse("2.5"), "Redispatching action redispatch will not be imported because no " +
                "participationFactorTimePoint found for powerShiftKeySchedule power-shift-key-schedule",
            (nativeCrac, network) -> Mockito.when(nativeCrac.getParticipationFactorTimePoints()).thenReturn(Set.of()));
    }

    @Test
    void rejectsMissingParticipationFactorAtTimestamp() {
        assertImportFailure(Version.parse("2.5"),
            "Redispatching action redispatch will not be imported because no participationFactorTimePoint" +
                " found for powerShiftKeySchedule/GLSKSchedule power-shift-key-schedule at datetime 2025-01-01T00:00Z",
            (nativeCrac, network) -> Mockito.when(nativeCrac.getParticipationFactorTimePoints()).thenReturn(Set.of(
                new ParticipationFactorTimePoint("participation-factor", "power-shift-key-schedule", TIMESTAMP.plusHours(1), 1d, null))));
    }

    @Test
    void rejectsZeroParticipationFactor() {
        assertImportFailure(Version.parse("2.5"), "Redispatching action redispatch will not be imported because distribution key is null",
            (nativeCrac, network) -> Mockito.when(nativeCrac.getParticipationFactorTimePoints()).thenReturn(Set.of(
                new ParticipationFactorTimePoint("participation-factor", "power-shift-key-schedule", TIMESTAMP, 0d, null))));
    }

    private static RedispatchingRangeAction createRedispatchingRangeAction(Version version) {
        return createRedispatchingRangeAction(version, (nativeCrac, network) -> { });
    }

    private static void assertImportFailure(Version version, String expectedMessage, NativeCracConfigurer configurer) {
        OpenRaoImportException exception = assertThrows(OpenRaoImportException.class,
            () -> createRedispatchingRangeAction(version, configurer));
        assertEquals(expectedMessage, exception.getMessage());
    }

    private static RedispatchingRangeAction createRedispatchingRangeAction(Version version, NativeCracConfigurer configurer) {
        Crac crac = CracFactory.findDefault().create("crac", "crac", TIMESTAMP);
        Network network = Mockito.mock(Network.class);
        mockGenerator(network, GENERATOR_ID);

        NcCrac nativeCrac = Mockito.mock(NcCrac.class);
        Mockito.when(nativeCrac.getRaAndSisVersion()).thenReturn(version);
        Mockito.when(nativeCrac.getPowerBidSchedules()).thenReturn(Set.of(
            new PowerBidSchedule("power-bid", REMEDIAL_ACTION_ID, MarketRegulationDirectionKind.UP.toString(), 5d)
        ));
        Mockito.when(nativeCrac.getPowerBidScheduleTimePoints()).thenReturn(Set.of(
            new PowerBidScheduleTimePoint("power-bid-time-point", TIMESTAMP, "power-bid", 10d, 20d)
        ));

        if (version.equals(Version.parse("2.5"))) {
            Mockito.when(nativeCrac.getPowerShiftKeyStrategies()).thenReturn(Set.of(
                new PowerShiftKeyStrategy("strategy", REMEDIAL_ACTION_ID,
                    ShiftMethodKind.SHARED.toString(), PowerShiftKeyKind.EXPLICIT_DISTRIBUTION.toString())
            ));
            Mockito.when(nativeCrac.getPowerShiftKeyDistributions()).thenReturn(Set.of(
                new PowerShiftKeyDistribution("distribution", "power-shift-key-schedule", "strategy")
            ));
            Mockito.when(nativeCrac.getPowerShiftKeySchedules()).thenReturn(Set.of(
                new PowerShiftKeySchedule("power-shift-key-schedule", null, GENERATOR_ID)
            ));
            Mockito.when(nativeCrac.getParticipationFactorTimePoints()).thenReturn(Set.of(
                new ParticipationFactorTimePoint("participation-factor", "power-shift-key-schedule", TIMESTAMP, 1d, null)
            ));
        } else {
            Mockito.when(nativeCrac.getGlskBidActionDistributions()).thenReturn(Set.of(
                new GlskBidActionDistribution("distribution", "glsk-schedule", "power-bid", null)
            ));
            Mockito.when(nativeCrac.getGlskSchedules()).thenReturn(Set.of(
                new GlskSchedule("glsk-schedule", null, GENERATOR_ID)
            ));
            Mockito.when(nativeCrac.getParticipationFactorTimePoints()).thenReturn(Set.of(
                new ParticipationFactorTimePoint("participation-factor", null, TIMESTAMP, 1d, "glsk-schedule")
            ));
        }

        configurer.configure(nativeCrac, network);

        NcCracCreationParameters ncParameters = new NcCracCreationParameters();
        ncParameters.setTimestamp(TIMESTAMP);
        RedispatchingActionCreator creator = new RedispatchingActionCreator(crac, network, ncParameters);
        return creator.getRedispatchingActionAdder(
            new RedispatchRemedialAction(REMEDIAL_ACTION_ID, "Redispatch", null, null, true, null, false),
            nativeCrac,
            new ArrayList<>()
        ).add();
    }

    private static PowerBidSchedule powerBid(String id, String direction, double activationCost) {
        return new PowerBidSchedule(id, REMEDIAL_ACTION_ID, direction, activationCost);
    }

    private static Generator mockGenerator(Network network, String generatorId) {
        Generator generator = Mockito.mock(Generator.class);
        Terminal terminal = Mockito.mock(Terminal.class);
        Mockito.when(terminal.isConnected()).thenReturn(true);
        Mockito.when(generator.getTerminal()).thenReturn(terminal);
        Mockito.doReturn(generator).when(network).getIdentifiable(generatorId);
        Mockito.when(network.getGenerator(generatorId)).thenReturn(generator);
        return generator;
    }

    @FunctionalInterface
    private interface NativeCracConfigurer {
        void configure(NcCrac nativeCrac, Network network);
    }

    private static void assertActionIsWellDefined(RedispatchingRangeAction action) {
        assertEquals(REMEDIAL_ACTION_ID, action.getId());
        assertEquals(Map.of(GENERATOR_ID, 1d), action.getInjectionDistributionKeysIds());
        assertEquals(5d, action.getActivationCost().get());
        assertEquals(20d, action.getVariationCost(VariationDirection.UP).get());
        assertEquals(0d, action.getMinAdmissibleSetpoint(0d));
        assertEquals(10d, action.getMaxAdmissibleSetpoint(0d));
    }
}
