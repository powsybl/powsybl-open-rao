/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.io.network;

import com.powsybl.openrao.data.crac.io.commons.api.ElementaryCreationContext;
import com.powsybl.openrao.data.crac.io.commons.api.ImportStatus;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
public final class NetworkCracCreatorElementaryCreationContext implements ElementaryCreationContext {

    private final String nativeObjectId;
    private final String nativeObjectName;
    private final String createdObjectId;
    private final ImportStatus importStatus;
    private final String importDetails;

    private NetworkCracCreatorElementaryCreationContext(final String nativeObjectId,
                                                        final String nativeObjectName,
                                                        final String createdObjectId,
                                                        final ImportStatus importStatus,
                                                        final String importDetails) {
        this.nativeObjectId = nativeObjectId;
        this.nativeObjectName = nativeObjectName;
        this.createdObjectId = createdObjectId;
        this.importStatus = importStatus;
        this.importDetails = importDetails;
    }

    public static NetworkCracCreatorElementaryCreationContext imported(final String nativeObjectId,
                                                                       final String nativeObjectName,
                                                                       final String createdObjectId) {
        return imported(nativeObjectId, nativeObjectName, createdObjectId, "");
    }

    public static NetworkCracCreatorElementaryCreationContext imported(final String nativeObjectId,
                                                                       final String nativeObjectName,
                                                                       final String createdObjectId,
                                                                       final String alterations) {
        return new NetworkCracCreatorElementaryCreationContext(nativeObjectId, nativeObjectName, createdObjectId, ImportStatus.IMPORTED, alterations);
    }

    public static NetworkCracCreatorElementaryCreationContext discarded(final String nativeObjectId,
                                                                        final String nativeObjectName,
                                                                        final ImportStatus importStatus,
                                                                        final String importDetails) {
        return new NetworkCracCreatorElementaryCreationContext(nativeObjectId, nativeObjectName, null, importStatus, importDetails);
    }

    @Override
    public String getNativeObjectId() {
        return nativeObjectId;
    }

    @Override
    public String getNativeObjectName() {
        return nativeObjectName;
    }

    @Override
    public String getCreatedObjectId() {
        return createdObjectId;
    }

    @Override
    public boolean isAltered() {
        return !importDetails.isEmpty();
    }

    @Override
    public ImportStatus getImportStatus() {
        return importStatus;
    }

    @Override
    public String getImportStatusDetail() {
        return importDetails;
    }
}
