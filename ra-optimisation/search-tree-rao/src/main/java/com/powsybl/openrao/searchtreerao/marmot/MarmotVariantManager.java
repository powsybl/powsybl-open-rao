/*
 * Copyright (c) 2026, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.searchtreerao.marmot;

import com.powsybl.iidm.network.Network;
import com.powsybl.iidm.network.VariantManager;
import com.powsybl.openrao.commons.TemporalData;
import com.powsybl.openrao.commons.TemporalDataImpl;
import com.powsybl.openrao.raoapi.LazyNetwork;

import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * @author Thomas Bouquet {@literal <thomas.bouquet at rte-france.com>}
 */
public class MarmotVariantManager {
    public static final String MARMOT_VARIANT = "marmot-variant";
    public static final String MARMOT_POST_TOPO_VARIANT_SAVE = "marmot-post-topo-variant-save";
    public static final String MARMOT_POST_TOPO_VARIANT = "marmot-post-topo-variant";

    private final TemporalData<Network> networks;
    private final List<OffsetDateTime> timestamps;
    private final TemporalData<String> initialVariants;
    private final TemporalData<Set<String>> preDefinedVariants;

    public MarmotVariantManager(TemporalData<Network> networks) {
        this.networks = networks;
        this.timestamps = networks.getTimestamps();
        this.initialVariants = new TemporalDataImpl<>();
        this.preDefinedVariants = new TemporalDataImpl<>();
        initialize();
    }

    private void initialize() {
        for (OffsetDateTime timestamp : timestamps) {
            Network network = networks.getData(timestamp).orElseThrow();
            VariantManager variantManager = network.getVariantManager();
            String initialVariantId = variantManager.getWorkingVariantId();
            initialVariants.put(timestamp, initialVariantId);
            preDefinedVariants.put(timestamp, new HashSet<>(variantManager.getVariantIds()));
            variantManager.cloneVariant(initialVariantId, MARMOT_VARIANT);
            variantManager.setWorkingVariant(MARMOT_VARIANT);
        }
    }

    public void reset() {
        for (OffsetDateTime timestamp : timestamps) {
            Network network = networks.getData(timestamp).orElseThrow();
            VariantManager variantManager = network.getVariantManager();
            Set<String> variantsToRemove = new HashSet<>();
            variantManager.getVariantIds().stream()
                .filter(variantId -> !preDefinedVariants.getData(timestamp).orElseThrow().contains(variantId))
                .forEach(variantsToRemove::add);
            variantsToRemove.forEach(variantManager::removeVariant);
            variantManager.setWorkingVariant(initialVariants.getData(timestamp).orElseThrow());
        }
    }

    public void savePostTopoVariant() {
        for (OffsetDateTime timestamp : timestamps) {
            Network network = networks.getData(timestamp).orElseThrow();
            if (!(network instanceof LazyNetwork)) {
                VariantManager variantManager = network.getVariantManager();
                variantManager.cloneVariant(variantManager.getWorkingVariantId(), MARMOT_POST_TOPO_VARIANT_SAVE, true);
            }
        }
    }

    public void goToPostTopoVariant() {
        for (OffsetDateTime timestamp : timestamps) {
            Network network = networks.getData(timestamp).orElseThrow();
            if (!(network instanceof LazyNetwork)) {
                VariantManager variantManager = network.getVariantManager();
                variantManager.cloneVariant(MARMOT_POST_TOPO_VARIANT_SAVE, MARMOT_POST_TOPO_VARIANT, true);
                variantManager.setWorkingVariant(MARMOT_POST_TOPO_VARIANT);
            }
        }
    }
}
