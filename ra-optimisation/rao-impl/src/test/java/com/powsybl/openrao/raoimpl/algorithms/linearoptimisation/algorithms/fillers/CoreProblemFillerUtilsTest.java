/*
 * Copyright (c) 2025, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package com.powsybl.openrao.raoimpl.algorithms.linearoptimisation.algorithms.fillers;

import com.powsybl.openrao.commons.OpenRaoException;
import com.powsybl.openrao.data.crac.api.rangeaction.RangeAction;
import com.powsybl.openrao.raoapi.parameters.RangeActionsOptimizationParameters;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * @author Godelaine de Montmorillon {@literal <godelaine.demontmorillon at rte-france.com>}
 */
class CoreProblemFillerUtilsTest {

    @Test
    void testGetRangeActionPenaltyCostUnsupportedType() {
        RangeAction<?> rangeAction = Mockito.mock(RangeAction.class);
        RangeActionsOptimizationParameters rangeActionParameters = Mockito.mock(RangeActionsOptimizationParameters.class);
        OpenRaoException exception = assertThrows(OpenRaoException.class,
            () -> AbstractCoreProblemFiller.getRangeActionPenaltyCost(rangeAction, rangeActionParameters));
        assertEquals("Unexpected type of range action: '" + rangeAction.getClass().getSimpleName() + "'.", exception.getMessage());
    }
}
