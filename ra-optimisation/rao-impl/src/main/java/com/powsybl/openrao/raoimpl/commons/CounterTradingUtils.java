/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.commons;

import com.powsybl.iidm.modification.scalable.GeneratorScalable;
import com.powsybl.iidm.modification.scalable.ProportionalScalable;
import com.powsybl.iidm.modification.scalable.Scalable;
import com.powsybl.iidm.network.Country;
import com.powsybl.iidm.network.Generator;
import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.Substation;
import com.powsybl.openrao.commons.OpenRaoException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * @author Guillaume Verger {@literal <guillaume.verger at artelys.com>}
 */
public final class CounterTradingUtils {

    private CounterTradingUtils() {
    }

    /*
    this method is just used here in the default computation of proportional shares
    to reproduce the behaviour currently used in powsybl-entsoe
    The reason is essentially to avoid division by 0.
     */
    private static double pseudoTargetP(Generator generator) {
        return Math.max(1e-5, Math.abs(generator.getTargetP()));
    }

    /*
    this method is just used here in the default computation of proportional shares
    to reproduce the behaviour currently used in powsybl-entsoe.
    */
    public static Map<String, Double> computeProportionalShares(String areaId, Network network) {
        Objects.requireNonNull(network);
        Country country = toCountry(areaId);

        List<Generator> generators = network.getGeneratorStream()
                .filter(g -> g.getTerminal().getVoltageLevel().getSubstation()
                        .flatMap(Substation::getCountry)
                        .filter(country::equals)
                        .isPresent())
                .filter(g -> g.getTerminal().isConnected()
                        && g.getTerminal().getBusView().getBus() != null
                        && g.getTerminal().getBusView().getBus().isInMainSynchronousComponent())
                .toList();
        double totalP = generators.stream().mapToDouble(CounterTradingUtils::pseudoTargetP).sum();

        Map<String, Double> shares = new LinkedHashMap<>();
        generators.forEach(g -> shares.put(g.getId(), pseudoTargetP(g) / totalP));
        return shares;
    }

    /**
     * Converts the proportional scalable of an area into GLSK weights by generator id, summing to 1.
     */
    static Map<String, Double> toProportionalWeights(String areaId, Scalable scalable) {
        if (!(scalable instanceof ProportionalScalable proportionalScalable)) {
            throw unsupportedScalable(areaId, scalable);
        }
        Map<String, Double> weights = new LinkedHashMap<>();
        addProportionalWeights(areaId, proportionalScalable, 1.0, weights);
        return weights;
    }

    private static void addProportionalWeights(String areaId, ProportionalScalable proportionalScalable, double parentShare, Map<String, Double> weights) {
        List<Scalable> children = proportionalScalable.getScalables();
        List<Double> percentages = proportionalScalable.getPercentages();
        for (int i = 0; i < children.size(); i++) {
            Scalable child = children.get(i);
            double share = parentShare * percentages.get(i) / 100;
            if (child instanceof GeneratorScalable generatorScalable) {
                String generatorId = generatorScalable.getId();
                weights.put(generatorId, weights.getOrDefault(generatorId, 0.0) + share);
            } else if (child instanceof ProportionalScalable nestedScalable) {
                addProportionalWeights(areaId, nestedScalable, share, weights);
            } else {
                throw unsupportedScalable(areaId, child);
            }
        }
    }

    private static OpenRaoException unsupportedScalable(String areaId, Scalable scalable) {
        String type = scalable == null ? "null" : scalable.getClass().getSimpleName();
        return new OpenRaoException("Counter-trade GLSK of area " + areaId + ": scalable type " + type + " is not supported in a proportional GLSK");
    }

    /**
     * the connectedAreas are defined on Countries. Thus, the Counter trade actions are between Countries as well
     */
    private static Country toCountry(String areaId) {
        try {
            return Country.valueOf(areaId);
        } catch (IllegalArgumentException e) {
            throw new OpenRaoException("Area " + areaId + " is not a country code");
        }
    }
}
