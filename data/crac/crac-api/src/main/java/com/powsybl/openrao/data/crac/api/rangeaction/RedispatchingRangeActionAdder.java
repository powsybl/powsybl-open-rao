/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.api.rangeaction;

import com.powsybl.openrao.data.crac.api.range.StandardRangeAdder;

/**
 * Adder for {@link RedispatchingRangeAction}.
 */
public interface RedispatchingRangeActionAdder extends StandardRangeActionAdder<RedispatchingRangeActionAdder> {

    RedispatchingRangeActionAdder withNetworkElementAndKey(double key, String networkElementId);

    RedispatchingRangeActionAdder withNetworkElement(String networkElementId);

    RedispatchingRangeActionAdder withInitialPower(String networkElementId, double initialPower);

    RedispatchingRangeActionAdder withVariationDirection(VariationDirection variationDirection);

    StandardRangeAdder<RedispatchingRangeActionAdder> newRange();

    RedispatchingRangeAction add();
}
