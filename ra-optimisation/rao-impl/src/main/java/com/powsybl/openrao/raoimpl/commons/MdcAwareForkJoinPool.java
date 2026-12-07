/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.commons;

import java.util.concurrent.Callable;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;

import static com.powsybl.openrao.raoimpl.commons.MCDContextWrapper.wrapWithMdcContext;

/**
 * A pool of threads running computations in parallel on the same network (which is neither copied nor modified).
 * It transfers the MDC context of the caller to the threads of the pool, so that the extra-fields created by the
 * application are propagated to their logs.
 *
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
public class MdcAwareForkJoinPool extends ForkJoinPool {

    public MdcAwareForkJoinPool(int parallelism) {
        super(Math.max(1, parallelism));
    }

    // Must configure the same way different methods from ForkJoinPool when needed
    @Override
    public ForkJoinTask<?> submit(Runnable task) {
        return super.submit(wrapWithMdcContext(task));
    }

    @Override
    public <T> ForkJoinTask<T> submit(Callable<T> task) {
        return super.submit(wrapWithMdcContext(task));
    }
}
