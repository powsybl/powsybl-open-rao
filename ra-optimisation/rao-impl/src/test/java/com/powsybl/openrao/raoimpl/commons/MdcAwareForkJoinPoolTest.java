/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.raoimpl.commons;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * @author Geoffroy Jamgotchian {@literal <geoffroy.jamgotchian at rte-france.com>}
 */
class MdcAwareForkJoinPoolTest {

    @Test
    void checkMDCIsCopied() throws InterruptedException {
        Logger logger = (Logger) LoggerFactory.getLogger("MDC_LOGGER");
        ListAppender<ILoggingEvent> listAppender = new ListAppender<>();
        listAppender.start();
        logger.addAppender(listAppender);

        MDC.put("extrafield", "value from caller");
        MdcAwareForkJoinPool pool = new MdcAwareForkJoinPool(20);
        for (int i = 0; i < 10; i++) {
            pool.submit(() -> {
                LoggerFactory.getLogger("MDC_LOGGER").info("Hello from forked thread");
            });
            pool.submit((Callable<Object>) () -> {
                LoggerFactory.getLogger("MDC_LOGGER").info("Hello from forked thread");
                return null;
            });
        }
        pool.shutdown();
        assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        MDC.remove("extrafield");

        List<ILoggingEvent> logsList = listAppender.list;
        assertEquals(20, logsList.size());
        for (ILoggingEvent event : logsList) {
            assertEquals("value from caller", event.getMDCPropertyMap().get("extrafield"));
        }
    }
}
