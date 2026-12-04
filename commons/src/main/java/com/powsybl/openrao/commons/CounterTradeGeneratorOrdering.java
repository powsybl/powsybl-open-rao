/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.commons;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * @author Enrico Bettiol {@literal <enrico.bettiol at artelys.com>}
 */
public record CounterTradeGeneratorOrdering(
        List<GlskGeneratorAllocation> upwardOrder,
        List<GlskGeneratorAllocation> downwardOrder,
        int upwardLastStage,
        double maxUpwardMagnitude,
        int downwardLastStage,
        double maxDownwardMagnitude,
        Map<String, Double> initialTargetP,
        Set<String> zeroWeightGeneratorIds,
        Set<String> outOfRangeGeneratorIds,
        List<AdjustedTranche> adjustedTranches,
        boolean meritOrder) {

    /** Proportional-GLSK ordering: no adjusted tranche, not merit order. */
    public CounterTradeGeneratorOrdering(List<GlskGeneratorAllocation> upwardOrder,
                                         List<GlskGeneratorAllocation> downwardOrder,
                                         int upwardLastStage,
                                         double maxUpwardMagnitude,
                                         int downwardLastStage,
                                         double maxDownwardMagnitude,
                                         Map<String, Double> initialTargetP,
                                         Set<String> zeroWeightGeneratorIds,
                                         Set<String> outOfRangeGeneratorIds) {
        this(upwardOrder, downwardOrder, upwardLastStage, maxUpwardMagnitude, downwardLastStage, maxDownwardMagnitude,
            initialTargetP, zeroWeightGeneratorIds, outOfRangeGeneratorIds, List.of(), false);
    }

    /** A merit-order tranche cut to the generator's network limits; keptCapacity is 0 when it is dropped. */
    public record AdjustedTranche(MeritOrderTranche tranche, boolean upward, double keptCapacity) { }
}
