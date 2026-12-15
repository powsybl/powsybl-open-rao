/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.io.network;

import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.Injection;
import com.powsybl.iidm.network.Load;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.util.SwitchPredicates;
import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.Instant;
import com.powsybl.openrao.data.crac.api.rangeaction.VariationDirection;
import com.powsybl.openrao.data.crac.io.commons.OpenRaoImportException;
import com.powsybl.openrao.data.crac.io.commons.api.ElementaryCreationContext;
import com.powsybl.openrao.data.crac.io.commons.api.ImportStatus;
import com.powsybl.openrao.data.crac.io.commons.api.StandardElementaryCreationContext;
import com.powsybl.openrao.data.crac.io.network.parameters.InjectionRangeActionCosts;
import com.powsybl.openrao.data.crac.io.network.parameters.RedispatchingRangeActions;

import java.util.Collection;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * @author Peter Mitri {@literal <peter.mitri at rte-france.com>}
 */
class RedispatchingCreator {
    private final Crac crac;
    private final Network network;
    private final RedispatchingRangeActions parameters;
    private final NetworkCracCreationContext creationContext;
    private int nActions = 0;

    RedispatchingCreator(NetworkCracCreationContext creationContext, Network network, RedispatchingRangeActions parameters) {
        this.creationContext = creationContext;
        this.crac = creationContext.getCrac();
        this.network = network;
        this.parameters = parameters;
    }

    void addRedispatchRangeActions() {
        Set<Instant> instants = crac.getSortedInstants().stream().filter(instant -> !instant.isOutage()).collect(Collectors.toSet());
        instants.forEach(instant -> parameters.getInjectionCombinations().forEach((id, injections) -> {
            try {
                addInjectionCombinationActionForInstant(id, injections, instant);
            } catch (OpenRaoImportException e) {
                String injectionsIds = String.join("+", injections.stream().sorted().toList());
                creationContext.addElementaryCreationContext(
                    StandardElementaryCreationContext.notImported(
                        injectionsIds,
                        injectionsIds,
                        e.getImportStatus(),
                        e.getMessage()
                    ),
                    "Redispatching range action",
                    "injections"
                );
            }
        }));
        if (!parameters.includeAllInjections()) {
            return;
        }
        Set<String> injectionsInCombinations = // should be excluded from individual redispatching
            parameters.getInjectionCombinations().values().stream().flatMap(Collection::stream).collect(Collectors.toSet());
        network.getGeneratorStream()
            .filter(generator -> Utils.injectionIsInCountries(generator, parameters.getCountries().orElse(null)))
            .filter(generator -> !injectionsInCombinations.contains(generator.getId()))
            .forEach(generator ->
                instants.stream().filter(instant -> parameters.shouldCreateRedispatchingAction(generator, instant, creationContext))
                    .forEach(instant -> {
                        try {
                            addGeneratorActionForInstant(generator, instant);
                        } catch (OpenRaoImportException e) {
                            creationContext.addElementaryCreationContext(
                                StandardElementaryCreationContext.notImported(
                                    generator.getId(),
                                    generator.getNameOrId(),
                                    e.getImportStatus(),
                                    e.getMessage()
                                ),
                                "Redispatching range action",
                                "generator"
                            );
                        }
                    }));
        network.getLoadStream()
            .filter(load -> Utils.injectionIsInCountries(load, parameters.getCountries().orElse(null)))
            .filter(load -> !injectionsInCombinations.contains(load.getId()))
            .forEach(load ->
                instants.stream().filter(instant -> parameters.shouldCreateRedispatchingAction(load, instant, creationContext))
                    .forEach(instant -> {
                            try {
                                addLoadActionForInstant(load, instant);
                            } catch (OpenRaoImportException e) {
                                creationContext.addElementaryCreationContext(
                                    StandardElementaryCreationContext.notImported(
                                        load.getId(),
                                        load.getNameOrId(),
                                        e.getImportStatus(),
                                        e.getMessage()
                                    ),
                                    "Redispatching range action",
                                    "load"
                                );
                            }
                        }
                    ));
        // TODO add other injections (batteries...)
    }

    private void checkNumberOfActions() {
        nActions++;
        if (nActions == 500) {
            creationContext.getCreationReport().warn("More than 500 redispatching actions have been created. Consider enforcing your filter, otherwise you may run into memory issues.");
        }
    }

    private void addInjectionCombinationActionForInstant(String combinationId, Set<String> injectionIds, Instant instant) {
        Set<Injection<?>> consideredInjections = injectionIds.stream()
            .map(network::getIdentifiable).map(id -> (Injection<?>) id)
            .filter(g -> parameters.shouldCreateRedispatchingAction(g, instant, creationContext))
            .collect(Collectors.toSet());
        if (consideredInjections.contains(null)) {
            throw new OpenRaoImportException(ImportStatus.ELEMENT_NOT_FOUND_IN_NETWORK,
                String.format("Combination '%s' could not be considered because at least one injection could not be found in the network.", combinationId));
        }

        if (consideredInjections.isEmpty()) {
            return;
        }

        Utils.addInjectionRangeAction(
            creationContext,
            consideredInjections,
            "RD_COMBI_" + combinationId,
            instant,
            parameters.getCombinationRange(combinationId, instant),
            false,
            parameters.getCombinationCosts(combinationId, instant), "");

        consideredInjections.forEach(injection -> injection.connect(SwitchPredicates.IS_OPEN));

        checkNumberOfActions();
    }

    private void addGeneratorActionForInstant(Generator generator, Instant instant) {
        // TODO merge preventive & curative RA if ranges are the same?
        // advantage : simpler crac
        // disadvantage : more complex code + we might not see bugs in "detailed" version
        Utils.addInjectionRangeAction(
            creationContext,
            Set.of(generator),
            "RD_GEN_" + generator.getId(),
            instant,
            parameters.getRaRange(generator, instant),
            false,
            parameters.getRaCosts(generator, instant), "");

        // connect the generator
        generator.connect(SwitchPredicates.IS_OPEN);

        checkNumberOfActions();
    }

    // TODO: why not use Utils.addInjectionRangeAction
    private void addLoadActionForInstant(Load load, Instant instant) {
        load.setP0(Math.round(load.getP0()));
        double initialP = load.getP0();
        if (parameters.getRaRange(load, instant).getMin().isEmpty() || parameters.getRaRange(load, instant).getMax().isEmpty()) {
            throw new OpenRaoImportException(
                ImportStatus.INCOMPLETE_DATA,
                String.format(
                    "Could not create range action for load %s at instant %s, because you did not define its min or max value in the parameters.",
                    load.getId(),
                    instant.getId()
                )
            );
        }
        double minP = Math.min(initialP, parameters.getRaRange(load, instant).getMin().orElseThrow());
        double maxP = Math.max(initialP, parameters.getRaRange(load, instant).getMax().orElseThrow());
        InjectionRangeActionCosts costs = parameters.getRaCosts(load, instant);
        String injectionRangeActionId = "RD_LOAD_" + load.getId() + "_" + instant.getId();
        crac.newInjectionRangeAction()
            .withId("RD_LOAD_" + load.getId() + "_" + instant.getId())
            .withNetworkElementAndKey(1.0, load.getId())
            .newRange()
            .withMin(minP)
            .withMax(maxP).add()
            .newOnInstantUsageRule().withInstant(instant.getId()).add()
            .withInitialSetpoint(initialP)
            .withVariationCost(costs.downVariationCost(), VariationDirection.DOWN)
            .withVariationCost(costs.upVariationCost(), VariationDirection.UP)
            .withActivationCost(costs.activationCost())
            .add();

        ElementaryCreationContext elementaryCreationContext = StandardElementaryCreationContext.imported(
            load.getId(), load.getNameOrId(), injectionRangeActionId, false, "");
        creationContext.addElementaryCreationContext(elementaryCreationContext, "Injection range action", "load");
        creationContext.addInjectionUsedInAction(instant, load.getId());

        // connect the load
        load.connect(SwitchPredicates.IS_OPEN);

        checkNumberOfActions();
    }
}
