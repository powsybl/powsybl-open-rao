/*
 * Copyright (c) 2024, RTE (http://www.rte-france.com)
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */

package com.powsybl.openrao.data.crac.io.nc.craccreator.remedialaction;

import com.powsybl.openrao.data.crac.io.nc.NcCrac;
import com.powsybl.openrao.data.crac.io.nc.craccreator.NcCracUtils;
import com.powsybl.openrao.data.crac.io.nc.objects.ContingencyWithRemedialAction;
import com.powsybl.openrao.data.crac.io.nc.objects.EquivalentInjectionAction;
import com.powsybl.openrao.data.crac.io.nc.objects.RemedialActionDependency;
import com.powsybl.openrao.data.crac.io.nc.objects.RemedialActionGroup;
import com.powsybl.openrao.data.crac.io.nc.objects.RotatingMachineAction;
import com.powsybl.openrao.data.crac.io.nc.objects.ShuntCompensatorModification;
import com.powsybl.openrao.data.crac.io.nc.objects.StaticPropertyRange;
import com.powsybl.openrao.data.crac.io.nc.objects.TapPositionAction;
import com.powsybl.openrao.data.crac.io.nc.objects.TopologyAction;

import java.util.Map;
import java.util.Set;

/**
 * @author Mohamed Ben-rejeb {@literal <mohamed.ben-rejeb at rte-france.com>}
 */
public class ElementaryActionsHelper {
    private final Set<RemedialActionGroup> nativeRemedialActionGroups;
    private final Map<String, Set<RemedialActionDependency>> nativeRemedialActionDependencyPerNativeRemedialActionGroup;
    private final Map<String, Set<TopologyAction>> nativeTopologyActionsPerNativeRemedialAction;
    private final Map<String, Set<RotatingMachineAction>> nativeRotatingMachineActionsPerNativeRemedialAction;
    private final Map<String, Set<ShuntCompensatorModification>> nativeShuntCompensatorModificationsPerNativeRemedialAction;
    private final Map<String, Set<TapPositionAction>> nativeTapPositionActionsPerNativeRemedialAction;
    private final Map<String, Set<EquivalentInjectionAction>> nativeEquivalentInjectionActionPerNativeRemedialAction;
    private final Map<String, Set<StaticPropertyRange>> nativeStaticPropertyRangesPerNativeGridStateAlteration;
    final Map<String, Set<ContingencyWithRemedialAction>> nativeContingencyWithRemedialActionPerNativeRemedialAction;

    public ElementaryActionsHelper(NcCrac nativeCrac) {
        this.nativeRemedialActionGroups = nativeCrac.getRemedialActionGroups();

        this.nativeRemedialActionDependencyPerNativeRemedialActionGroup = NcCracUtils.aggregateOn(nativeCrac.getRemedialActionDependencies(), RemedialActionDependency::dependingRemedialActionGroup);
        this.nativeContingencyWithRemedialActionPerNativeRemedialAction = NcCracUtils.aggregateOn(nativeCrac.getContingencyWithRemedialActions(), ContingencyWithRemedialAction::remedialAction);
        // the id here is the id of the subclass of gridStateAlteration (tapPositionAction, RotatingMachine, ..)
        this.nativeStaticPropertyRangesPerNativeGridStateAlteration = NcCracUtils.aggregateOn(nativeCrac.getStaticPropertyRanges(), StaticPropertyRange::gridStateAlteration);

        this.nativeTopologyActionsPerNativeRemedialAction = NcCracUtils.aggregateOn(nativeCrac.getTopologyActions(), TopologyAction::gridStateAlterationRemedialAction);
        this.nativeRotatingMachineActionsPerNativeRemedialAction = NcCracUtils.aggregateOn(nativeCrac.getRotatingMachineActions(), RotatingMachineAction::gridStateAlterationRemedialAction);
        this.nativeShuntCompensatorModificationsPerNativeRemedialAction = NcCracUtils.aggregateOn(
            nativeCrac.getShuntCompensatorModifications(),
            ShuntCompensatorModification::gridStateAlterationRemedialAction
        );
        this.nativeTapPositionActionsPerNativeRemedialAction = NcCracUtils.aggregateOn(nativeCrac.getTapPositionActions(), TapPositionAction::gridStateAlterationRemedialAction);
        this.nativeEquivalentInjectionActionPerNativeRemedialAction = NcCracUtils.aggregateOn(nativeCrac.getEquivalentInjectionActions(), EquivalentInjectionAction::gridStateAlterationRemedialAction);
    }

    public Map<String, Set<RemedialActionDependency>> getNativeRemedialActionDependencyPerNativeRemedialActionGroup() {
        return nativeRemedialActionDependencyPerNativeRemedialActionGroup;
    }

    public Set<RemedialActionGroup> getRemedialActionGroupsPropertyBags() {
        return nativeRemedialActionGroups;
    }

    public Map<String, Set<StaticPropertyRange>> getNativeStaticPropertyRangesPerNativeGridStateAlteration() {
        return nativeStaticPropertyRangesPerNativeGridStateAlteration;
    }

    public Map<String, Set<TopologyAction>> getTopologyActions() {
        return nativeTopologyActionsPerNativeRemedialAction;
    }

    public Map<String, Set<RotatingMachineAction>> getRotatingMachineActions() {
        return nativeRotatingMachineActionsPerNativeRemedialAction;
    }

    public Map<String, Set<ShuntCompensatorModification>> getShuntCompensatorModifications() {
        return nativeShuntCompensatorModificationsPerNativeRemedialAction;
    }

    public Map<String, Set<TapPositionAction>> getTapPositionActions() {
        return nativeTapPositionActionsPerNativeRemedialAction;
    }

    public Map<String, Set<EquivalentInjectionAction>> getEquivalentInjectionActions() {
        return nativeEquivalentInjectionActionPerNativeRemedialAction;
    }
}
