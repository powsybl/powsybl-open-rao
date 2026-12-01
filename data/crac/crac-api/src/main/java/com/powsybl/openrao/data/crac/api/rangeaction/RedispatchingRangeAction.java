/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.api.rangeaction;

import java.util.Map;

/**
 * A range action that changes the active power of injections from their initial powers.
 * The setpoint is a shared redispatching delta, distributed according to the injection keys.
 */
public interface RedispatchingRangeAction extends StandardRangeAction<RedispatchingRangeAction> {

    Map<String, Double> getInjectionDistributionKeysIds();

    /**
     * Get initial active powers in generator convention, independently of distribution keys.
     */
    Map<String, Double> getInitialPowers();

    RedispatchingMethod getRedispatchingMethod();
}
