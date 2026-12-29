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
import com.powsybl.openrao.data.crac.io.nc.parameters.NcCracCreationParameters;
import com.powsybl.triplestore.api.TripleStore;
import com.powsybl.triplestore.api.TripleStoreFactory;
import org.apache.commons.io.FilenameUtils;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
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
     * through .
     */
    public static final int DEFAULT_MAX_NB_ZIP_ENTRIES = 200;

    /**
     * @param inputStream : zip file inputStream
     * @return nc native crac, the tripleStore contains data of every rdf file included in the zip
     */
    NcCrac importNativeCrac(InputStream inputStream, OffsetDateTime importTimestamp) {
        return importNativeCrac(inputStream, DEFAULT_MAX_NB_ZIP_ENTRIES, importTimestamp);
    }

    Map<String, Map<String, String>> readZipFolder(InputStream inputStream, int maxNbEntries, TripleStore tripleStoreNcProfile) {
        Map<String, Map<String, String>> namespaceMap = new HashMap<>();
        ZipEntry zipEntry;
        try (ZipInputStream zipInputStream = new ZipInputStream(inputStream)) {
            int countEntries = 0;
            while ((zipEntry = zipInputStream.getNextEntry()) != null && countEntries < maxNbEntries) { //NOSONAR
                countEntries++;
                if (!zipEntry.isDirectory()) {
                    OpenRaoLoggerProvider.TECHNICAL_LOGS.debug("NC crac import: import zip entry {}", zipEntry.getName());
                    try (InputStream entryStream = new NamespaceScanningInputStream(zipInputStream, zipEntry.getName(), namespaceMap)) {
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

        return namespaceMap;
    }

    NcCrac importNativeCrac(InputStream inputStream, int maxNbEntries, OffsetDateTime importTimestamp) {
        TripleStore tripleStoreNcProfile = TripleStoreFactory.create(NcConstants.TRIPLESTORE_RDF4J_NAME);
        Map<String, Map<String, String>> namespaceMap = readZipFolder(inputStream, maxNbEntries, tripleStoreNcProfile);
        return new NcCrac(tripleStoreNcProfile, namespaceMap, importTimestamp);
    }

    private static final class NamespaceScanningInputStream extends FilterInputStream {
        private static final Pattern NAMESPACE_PATTERN = Pattern.compile("xmlns:([^\\s=]+)\\s*=\\s*[\"']([^\"']+)[\"']");
        private final String entryName;
        private final Map<String, Map<String, String>> namespaceMap;
        private final StringBuilder rdfHeader = new StringBuilder();
        private boolean rdfHeaderScanned;

        private NamespaceScanningInputStream(InputStream inputStream, String entryName, Map<String, Map<String, String>> namespaceMap) {
            super(inputStream);
            this.entryName = entryName;
            this.namespaceMap = namespaceMap;
        }

        @Override
        public int read() throws IOException {
            int value = super.read();
            if (value != -1) {
                scan(new byte[] {(byte) value}, 0, 1);
            }
            return value;
        }

        @Override
        public int read(byte[] bytes, int offset, int length) throws IOException {
            int bytesRead = super.read(bytes, offset, length);
            if (bytesRead > 0) {
                scan(bytes, offset, bytesRead);
            }
            return bytesRead;
        }

        private void scan(byte[] bytes, int offset, int length) {
            if (rdfHeaderScanned || rdfHeader.length() >= 1_000_000) {
                return;
            }
            rdfHeader.append(new String(bytes, offset, length, StandardCharsets.UTF_8));
            int rdfStart = rdfHeader.indexOf("<rdf:RDF");
            int rdfEnd = rdfHeader.indexOf(">", rdfStart);
            if (rdfStart >= 0 && rdfEnd >= 0) {
                Matcher namespaceMatcher = NAMESPACE_PATTERN.matcher(rdfHeader.substring(rdfStart, rdfEnd));
                Map<String, String> entryNamespaceMap = new HashMap<>();
                while (namespaceMatcher.find()) {
                    String prefix = checkNamespace(namespaceMatcher.group(1), namespaceMatcher.group(2));
                    entryNamespaceMap.put(prefix, namespaceMatcher.group(2));
                }
                namespaceMap.put(entryName, entryNamespaceMap);
                rdfHeaderScanned = true;
            }
        }

        String checkNamespace(String prefix, String namespace) {
            // if namespace is known, use the known prefix
            Map<String, String> knownNamespace = Map.of(
                "http://iec.ch/TC57/CIM100#", "cim",
                "https://cim.ucaiug.io/ns#", "cim",
                "http://www.w3.org/ns/dcat#", "dcat",
                "http://entsoe.eu/ns/nc#", "nc",
                "https://cim4.eu/ns/nc#", "nc",
                "http://iec.ch/TC57/2013/CIM-schema-cim16#", "cim",
                "http://entsoe.eu/CIM/SchemaExtension/3/1#", "entsoe"
            );
            return knownNamespace.getOrDefault(namespace, prefix);
        }

        @Override
        public void close() {
            // The enclosing importer owns the ZipInputStream.
        }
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
        OffsetDateTime importTimestamp = cracCreationParameters.getExtension(NcCracCreationParameters.class).getTimestamp();
        return new NcCracCreator().createCrac(importNativeCrac(inputStream, importTimestamp), network, cracCreationParameters);
    }
}
