/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.io.network;

import com.powsybl.openrao.data.crac.api.Crac;
import com.powsybl.openrao.data.crac.api.CracCreationContext;
import com.powsybl.openrao.data.crac.api.CracCreationReport;
import com.powsybl.openrao.data.crac.api.Instant;
import com.powsybl.openrao.data.crac.io.commons.api.ElementaryCreationContext;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * @author Peter Mitri {@literal <peter.mitri at rte-france.com>}
 */
public class NetworkCracCreationContext implements CracCreationContext {
    private final Crac crac;
    private boolean isCreationSuccessful;
    private final CracCreationReport creationReport;
    private final String networkName;
    private final Map<Instant, Set<String>> injectionsUsedInActions = new HashMap<>();

    private final List<ElementaryCreationContext> elementaryCreationContexts = new ArrayList<>();

    public NetworkCracCreationContext(Crac crac, String networkName) {
        this.crac = crac;
        this.networkName = networkName;
        this.creationReport = new CracCreationReport();
    }

    public void setCreationSuccessful(boolean creationSuccessful) {
        isCreationSuccessful = creationSuccessful;
    }

    void addInjectionUsedInAction(Instant instant, String injectionId) {
        injectionsUsedInActions.computeIfAbsent(instant, k -> new HashSet<>()).add(injectionId);
    }

    boolean isInjectionUsedInAction(Instant instant, String injectionId) {
        return injectionsUsedInActions.containsKey(instant) && injectionsUsedInActions.get(instant).contains(injectionId);
    }

    @Override
    public boolean isCreationSuccessful() {
        return isCreationSuccessful;
    }

    @Override
    public Crac getCrac() {
        return crac;
    }

    @Override
    public OffsetDateTime getTimeStamp() {
        return crac.getTimestamp().orElseThrow();
    }

    @Override
    public String getNetworkName() {
        return networkName;
    }

    @Override
    public CracCreationReport getCreationReport() {
        return creationReport;
    }

    public List<ElementaryCreationContext> getElementaryCreationContexts() {
        return new ArrayList<>(elementaryCreationContexts);
    }

    void addElementaryCreationContext(final ElementaryCreationContext elementaryCreationContext,
                                      final String importedObjectType,
                                      final String nativeObjectType) {
        this.elementaryCreationContexts.add(elementaryCreationContext);
        // currently, the creation can only be successful
        String nativeObjectDisplay = elementaryCreationContext.getNativeObjectId().equals(elementaryCreationContext.getNativeObjectName())
            ? elementaryCreationContext.getNativeObjectId()
            : elementaryCreationContext.getNativeObjectName() + " (id: " + elementaryCreationContext.getNativeObjectId() + ")";
        if (elementaryCreationContext.isImported()) {
            String alterations = elementaryCreationContext.isAltered()
                ? " Alterations: " + elementaryCreationContext.getImportStatusDetail()
                : "";
            Consumer<String> displayer = elementaryCreationContext.isAltered()
                ? (creationReport::altered)
                : (creationReport::added);
            displayer.accept(
                String.format(
                    "%s %s created from %s %s.%s",
                    importedObjectType,
                    elementaryCreationContext.getCreatedObjectId(),
                    nativeObjectType,
                    nativeObjectDisplay,
                    alterations
                )
            );
        } else {
            creationReport.removed(
                String.format(
                    "[%s] %s not created from %s %s. Reason was: %s",
                    elementaryCreationContext.getImportStatus(),
                    importedObjectType,
                    nativeObjectType,
                    nativeObjectDisplay,
                    elementaryCreationContext.getImportStatusDetail()
                )
            );
        }
    }

}
