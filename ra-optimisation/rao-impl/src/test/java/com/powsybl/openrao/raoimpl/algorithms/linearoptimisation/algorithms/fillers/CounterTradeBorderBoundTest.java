/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.fillers;

import com.powsybl.openrao.commons.CounterTradeGeneratorOrdering;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Enrico Bettiol {@literal <enrico.bettiol at artelys.com>}
 */
class CounterTradeBorderBoundTest {
    private static CounterTradeGeneratorOrdering ordering(double maxUp, double maxDown) {
        return new CounterTradeGeneratorOrdering(List.of(), List.of(), 0, maxUp, 0, maxDown, Map.of(), Set.of());
    }

    private static void assertBounds(double lb, double ub, CounterTradeAreaBalanceFiller.Bounds bounds) {
        assertEquals(lb, bounds.lb(), 1e-9);
        assertEquals(ub, bounds.ub(), 1e-9);
    }

    @Test
    void positiveExchangeCanOnlyBeReduced() {
        assertBounds(-100., 0., CounterTradeAreaBalanceFiller.exchangeReductionBounds(100.));
    }

    @Test
    void negativeExchangeCanOnlyBeReduced() {
        assertBounds(0., 100., CounterTradeAreaBalanceFiller.exchangeReductionBounds(-100.));
    }

    @Test
    void nullExchangeCannotChange() {
        assertBounds(0., 0., CounterTradeAreaBalanceFiller.exchangeReductionBounds(0.));
    }

    @Test
    void unknownExchangeIsNotBounded() {
        CounterTradeAreaBalanceFiller.Bounds bounds = CounterTradeAreaBalanceFiller.exchangeReductionBounds(Double.NaN);
        assertEquals(Double.NEGATIVE_INFINITY, bounds.lb());
        assertEquals(Double.POSITIVE_INFINITY, bounds.ub());
    }

    @Test
    void reductionOfAPositiveExchangeBoundsTheBorder() {
        assertBounds(-100., 0., CounterTradeAreaBalanceFiller.borderBounds(ordering(300, 300), ordering(300, 300), 100.));
    }

    @Test
    void reductionOfANegativeExchangeBoundsTheBorder() {
        assertBounds(0., 100., CounterTradeAreaBalanceFiller.borderBounds(ordering(300, 300), ordering(300, 300), -100.));
    }

    @Test
    void upwardLimitOfTheFirstAreaRestrictsTheBorder() {
        // first can increase by 50 at most: the border cannot go above 50 even if the exchange could be reduced by 400
        assertBounds(0., 50., CounterTradeAreaBalanceFiller.borderBounds(ordering(50, 300), ordering(300, 300), -400.));
    }

    @Test
    void upwardLimitOfTheSecondAreaRestrictsTheReduction() {
        // second can increase by 20 at most: first can reduce the border by 20 at most
        assertBounds(-20., 0., CounterTradeAreaBalanceFiller.borderBounds(ordering(300, 300), ordering(20, 300), 100.));
    }

    @Test
    void withoutInitialExchangeOnlyTheSetpointLimitsApply() {
        assertBounds(-20., 40., CounterTradeAreaBalanceFiller.borderBounds(ordering(40, 300), ordering(20, 50), Double.NaN));
    }

    @Test
    void noCounterTradeIsAlwaysAdmissible() {
        for (double exchange : new double[] {-500., -1., 0., 1., 500., Double.NaN}) {
            CounterTradeAreaBalanceFiller.Bounds bounds =
                    CounterTradeAreaBalanceFiller.borderBounds(ordering(300, 300), ordering(300, 300), exchange);
            assertTrue(bounds.lb() <= 0. && bounds.ub() >= 0., "0 must stay admissible for an exchange of " + exchange);
        }
    }
}
