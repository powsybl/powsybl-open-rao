/*
 * Copyright (c) 2024, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.io.nc.craccreator;

import com.google.auto.service.AutoService;
import com.powsybl.iidm.network.Network;
import com.powsybl.openrao.commons.logs.OpenRaoLoggerProvider;
import com.powsybl.openrao.data.crac.api.CracCreationContext;
import com.powsybl.openrao.data.crac.api.io.Importer;
import com.powsybl.openrao.data.crac.api.parameters.CracCreationParameters;
import com.powsybl.openrao.data.crac.io.nc.NcCrac;
import com.powsybl.openrao.data.crac.io.nc.craccreator.constants.NcConstants;
import com.powsybl.triplestore.api.TripleStore;
import com.powsybl.triplestore.api.TripleStoreFactory;
import org.apache.commons.io.FilenameUtils;

import java.io.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * @author Jean-Pierre Arnould {@literal <jean-pierre.arnould at rte-france.com>}
 */
@AutoService(Importer.class)
public class NcCracImporter implements Importer {

    @Override
    public String getFormat() {
        return "NC";
    }

    /**
     * Default maximum number of entries of a NC zip package, checked to avoid a ddos attack with a malicious zip file.
     * A caller that has to import a larger package (e.g. a full multi-region test package) can raise it
     * through {@link #importNativeCrac(InputStream, int)}.
     */
    public static final int DEFAULT_MAX_NB_ZIP_ENTRIES = 200;

    /**
     * @param inputStream : zip file inputStream
     * @return nc native crac, the tripleStore contains data of every rdf file included in the zip
     */
    NcCrac importNativeCrac(InputStream inputStream) {
        return importNativeCrac(inputStream, DEFAULT_MAX_NB_ZIP_ENTRIES);
    }

    NcCrac importNativeCrac(InputStream inputStream, int maxNbEntries) {
        TripleStore tripleStoreNcProfile = TripleStoreFactory.create(NcConstants.TRIPLESTORE_RDF4J_NAME);
        ZipEntry zipEntry;
        try (ZipInputStream zipInputStream = new ZipInputStream(inputStream)) {
            int countEntries = 0;
            while ((zipEntry = zipInputStream.getNextEntry()) != null && countEntries < maxNbEntries) { //NOSONAR
                countEntries++;
                if (!zipEntry.isDirectory()) {
                    OpenRaoLoggerProvider.TECHNICAL_LOGS.debug("NC crac import: import zip entry {}", zipEntry.getName());
                    try (InputStream entryStream = new FilterInputStream(zipInputStream) {
                        @Override
                        public void close() {
                            // The enclosing importer owns the ZipInputStream.
                        }
                    }) {
                        tripleStoreNcProfile.read(entryStream, NcConstants.RDF_BASE_URL, zipEntry.getName());
                    }
                    zipInputStream.closeEntry();
                }
            }
            if (zipInputStream.getNextEntry() != null) { //NOSONAR
                OpenRaoLoggerProvider.BUSINESS_WARNS.warn("NC crac import: the zip contains more than {} entries, "
                    + "the remaining entries are not imported", maxNbEntries);
            }
        } catch (IOException e) {
            OpenRaoLoggerProvider.TECHNICAL_LOGS.error("NC crac import interrupted, cause : {}", e.getMessage());
        }
        return new NcCrac(tripleStoreNcProfile);
    }

    @Override
    public boolean exists(String filename, InputStream inputStream) {
        if (!FilenameUtils.getExtension(filename).equals(NcConstants.EXTENSION_FILE_NC_PROFILE)) {
            return false;
        }
        TripleStore tripleStoreNcProfile = TripleStoreFactory.create(NcConstants.TRIPLESTORE_RDF4J_NAME);
        tripleStoreNcProfile.read(inputStream, NcConstants.RDF_BASE_URL, "");
        return true;
    }

    @Override
    public CracCreationContext importData(InputStream inputStream, CracCreationParameters cracCreationParameters, Network network) {
        return new NcCracCreator().createCrac(importNativeCrac(inputStream), network, cracCreationParameters);
    }
}
