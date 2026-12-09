/*
 * Copyright (c) 2020, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.impl;

import com.powsybl.openrao.data.crac.api.State;
import com.powsybl.openrao.data.crac.api.cnec.Cnec;

import java.util.Set;

/**
 * @author Joris Mancini {@literal <joris.mancini at rte-france.com>}
 */
public abstract class AbstractCnec<I extends Cnec<I>> extends AbstractIdentifiable<I> implements Cnec<I> {

    protected final Set<String> networkElementsIds;
    protected final State state;
    protected boolean optimized;
    protected boolean monitored;
    protected final String operator;
    protected final String border;
    protected double reliabilityMargin = 0;
    // computed once (see hashCode); racy single-check: the value is deterministic
    private int hashCode;
    private boolean hashCodeComputed;

    protected AbstractCnec(String id,
                           String name,
                           Set<String> networkElementsIds,
                           String operator,
                           String border,
                           State state,
                           boolean optimized,
                           boolean monitored,
                           double reliabilityMargin) {
        super(id, name);
        this.networkElementsIds = networkElementsIds;
        this.operator = operator;
        this.border = border;
        this.state = state;
        this.optimized = optimized;
        this.monitored = monitored;
        this.reliabilityMargin = reliabilityMargin;
    }

    @Override
    public final State getState() {
        return state;
    }

    @Override
    public final Set<String> getNetworkElementsIds() {
        return networkElementsIds;
    }

    @Override
    public boolean isOptimized() {
        return optimized;
    }

    @Override
    @Deprecated (since = "3.0.0")
    public void setOptimized(boolean optimized) {
        this.optimized = optimized;
    }

    @Override
    public boolean isMonitored() {
        return monitored;
    }

    @Override
    @Deprecated (since = "3.0.0")
    public void setMonitored(boolean monitored) {
        this.monitored = monitored;
    }

    @Override
    public String getOperator() {
        return this.operator;
    }

    @Override
    public String getBorder() {
        return border;
    }

    @Override
    public double getReliabilityMargin() {
        return reliabilityMargin;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        AbstractCnec<?> cnec = (AbstractCnec<?>) o;
        return super.equals(cnec)
            && getNetworkElementsIds().equals(cnec.getNetworkElementsIds())
            && state.equals(cnec.getState())
            && optimized == cnec.isOptimized()
            && monitored == cnec.isMonitored()
            && reliabilityMargin == cnec.getReliabilityMargin();
    }

    @Override
    public int hashCode() {
        // computed once: CNECs are keys of many maps, and what their hash code depends on does not change
        if (!hashCodeComputed) {
            int result = super.hashCode();
            result = 31 * result + getNetworkElementsIds().hashCode();
            result = 31 * result + state.hashCode();
            result = 31 * result + Double.hashCode(reliabilityMargin);
            hashCode = result;
            hashCodeComputed = true;
        }
        return hashCode;
    }
}
