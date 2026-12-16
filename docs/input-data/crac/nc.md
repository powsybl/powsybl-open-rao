# Network Codes (NC) profiles

## Presentation

The [ENTSO-E Network Codes profiles](https://www.entsoe.eu/data/cim/cim-for-grid-models-exchange/#_Network_Code__NC__profiles)
is an extension of the CIM standard. The CRAC data is split over different profiles that reference one another.

## CGMES Network Data

To work properly, the NC CRAC importer expects the network data to come from source CGMES files with the objects being
imported using their `RDF:ID` instead of their `mRID`. The `"iidm.import.cgmes.source-for-iidm-id"` PowSyBl CGMES import
parameter must be set to `"rdfID"` for the NC importer to work properly.

## Header overview

The OpenRAO importer supports NC profile versions `2.4` and `2.5` (see the
[NCP v2.4 metadata document](https://eepublicdownloads.entsoe.eu/clean-documents/CIM_documents/Grid_Model_CIM/MetadataDatasetDistributionSpecification_v2-4-0.pdf)).

> NC profiles in versions `2.2` and `2.3` are expected to import through backward compatibility, but have not been
> thoroughly tested.

NCP v2.5 profiles use new vocabulary namespaces, which the importer detects and reads with the v2.5 schema.

```xml
<?xml version="1.0" encoding="UTF-8"?>
<rdf:RDF
        xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"
        xmlns:eumd="http://entsoe.eu/ns/Metadata-European#"
        xmlns:eu="http://iec.ch/TC57/CIM100-European#"
        xmlns:nc="http://entsoe.eu/ns/nc#"
        xmlns:prov="http://www.w3.org/ns/prov#"
        xmlns:md="http://iec.ch/TC57/61970-552/ModelDescription/1#"
        xmlns:skos="http://www.w3.org/2004/02/skos/core#"
        xmlns:dcat="http://www.w3.org/ns/dcat#"
        xmlns:cim="http://iec.ch/TC57/CIM100#"
        xmlns:dcterms="http://purl.org/dc/terms/#">
    <md:FullModel rdf:about="urn:uuid:e6b94ef6-e043-4d29-a258-1718d6d2f507">
        <dcat:keyword>...</dcat:keyword>
        <dcat:startDate>2023-01-01T00:00:00Z</dcat:startDate>
        <dcat:endDate>2100-01-01T00:00:00Z</dcat:endDate>
        ...
    </md:FullModel>
    ...
</rdf:RDF>
```

Each NC profile is identified by a `dcat:keyword` that states which category of features it bears. To be valid for
OpenRAO, a profile must have exactly one keyword defined in its header. Besides, OpenRAO currently handles 7 different NC
profiles, the keyword and purpose of which are gathered in the following table:

| Keyword | Full Name                | Purpose                                       |
|---------|--------------------------|-----------------------------------------------|
| AE      | Assessed Element         | Definition of CNECs.                          |
| CO      | Contingency              | Definition of contingencies.                  |
| ER      | Equipment Reliability    | Definition of AngleCNECs' thresholds.         |
| RA      | Remedial Action          | Definition of remedial actions.               |
| SIS     | State Instruction Schedule | Overriding data with daily time schedules.  |
| SSI     | Steady State Instruction | Overriding data for specific instants.        |
| SSH     | Steady State Hypothesis  | Overriding data for a specific scenario time. |

Any other file in the zip (e.g. the CGMES EQ profile, or files whose `dcat:keyword` is not one of the above) is
loaded with the `CGMES` keyword and is only queried for `CurrentLimit`, `VoltageLimit` and tap changers. All the other
NCP profiles (MA, AS, PS, PSP, RAS, SIS, OR, IAM, SAR, SM, GD) are **not consumed** by this importer: the capacity
calculation region is provided as an import parameter, not read from the MA profile.

Besides, each NC profile has a period of validity delimited by the `dcat:startDate` and `dcat:endDate` fields in the
header. `dcat:startDate` is required; `dcat:endDate` is optional for the base read but **required for the SSI
overriding queries** (an SSI file without `endDate` is therefore not applied). If the time at which the import occurs
is outside this time interval, the profile is ignored (a business warning is logged and the file is removed from the
import).

> Several other fields can be added to the header, but these will be ignored by OpenRAO.

## Profiles overview

The CRAC data is spread over different profiles that reference one another. The relation between the objects and the
fields read by OpenRAO are displayed in the following chart.

> Fields preceded by a "~" are optional.

![NC profiles usage overview](../../_static/img/CSA-profiles.png)

## Instants

The NC CRAC is systematically created with 3 fixed instants: preventive, outage and auto.

The curative instants must be declared alongside an application window (number of seconds after the outage) in the [NC CRAC creation parameters](creation-parameters.md#nc-specific-parameters).
The import **fails** if no curative instant is declared (defaults are 300 s, 600 s and 1200 s when using the standard parameters).

## Contingencies

The [contingencies](json.md#contingencies) are described in the **CO** profile. They can be represented by three types of
objects: `OrdinaryContingency`, `ExceptionalContingency` and  `OutOfRangeContingency`. The contingency must be
associated to the impacted network elements through `ContingencyEquipment` objects.

::::{tabs}
:::{group-tab} OrdinaryContingency
```xml
<!-- CO Profile -->
<rdf:RDF>
    ...
    <nc:OrdinaryContingency rdf:ID="_ordinary-contingency">
        <cim:IdentifiedObject.mRID>ordinary-contingency</cim:IdentifiedObject.mRID>
        <cim:IdentifiedObject.name>Ordinary contingency</cim:IdentifiedObject.name>
        <cim:IdentifiedObject.description>Example of ordinary contingency.</cim:IdentifiedObject.description>
        <nc:Contingency.normalMustStudy>true</nc:Contingency.normalMustStudy>
        <nc:Contingency.EquipmentOperator rdf:resource="http://data.europa.eu/energy/EIC/10XFR-RTE------Q"/>
    </nc:OrdinaryContingency>
    <cim:ContingencyEquipment rdf:ID="_contingency-equipment">
        <cim:IdentifiedObject.mRID>contingency-equipment</cim:IdentifiedObject.mRID>
        <cim:IdentifiedObject.name>Contingency equipment</cim:IdentifiedObject.name>
        <cim:IdentifiedObject.description>Example of contingency equipment.</cim:IdentifiedObject.description>
        <cim:ContingencyElement.Contingency rdf:resource="#_ordinary-contingency"/>
        <cim:ContingencyEquipment.contingentStatus
                rdf:resource="http://iec.ch/TC57/CIM100#ContingencyEquipmentStatusKind.outOfService"/>
        <cim:ContingencyEquipment.Equipment rdf:resource="#_equipment"/>
    </cim:ContingencyEquipment>
    ...
</rdf:RDF>
```
:::
:::{group-tab} ExceptionalContingency
```xml
<!-- CO Profile -->
<rdf:RDF>
    ...
    <nc:ExceptionalContingency rdf:ID="_exceptional-contingency">
        <cim:IdentifiedObject.mRID>exceptional-contingency</cim:IdentifiedObject.mRID>
        <cim:IdentifiedObject.name>Exceptional contingency</cim:IdentifiedObject.name>
        <cim:IdentifiedObject.description>Example of exceptional contingency.</cim:IdentifiedObject.description>
        <nc:Contingency.normalMustStudy>true</nc:Contingency.normalMustStudy>
        <nc:Contingency.EquipmentOperator rdf:resource="http://data.europa.eu/energy/EIC/10XFR-RTE------Q"/>
    </nc:ExceptionalContingency>
    <cim:ContingencyEquipment rdf:ID="_contingency-equipment">
        <cim:IdentifiedObject.mRID>contingency-equipment</cim:IdentifiedObject.mRID>
        <cim:IdentifiedObject.name>Contingency equipment</cim:IdentifiedObject.name>
        <cim:IdentifiedObject.description>Example of contingency equipment.</cim:IdentifiedObject.description>
        <cim:ContingencyElement.Contingency rdf:resource="#_exceptional-contingency"/>
        <cim:ContingencyEquipment.contingentStatus
                rdf:resource="http://iec.ch/TC57/CIM100#ContingencyEquipmentStatusKind.outOfService"/>
        <cim:ContingencyEquipment.Equipment rdf:resource="#_equipment"/>
    </cim:ContingencyEquipment>
    ...
</rdf:RDF>
```
:::
:::{group-tab} OutOfRangeContingency
```xml
<!-- CO Profile -->
<rdf:RDF>
    ...
    <nc:OutOfRangeContingency rdf:ID="_out-of-range-contingency">
        <cim:IdentifiedObject.mRID>out-of-range-contingency</cim:IdentifiedObject.mRID>
        <cim:IdentifiedObject.name>Out-of-range contingency</cim:IdentifiedObject.name>
        <cim:IdentifiedObject.description>Example of out-of-range contingency.</cim:IdentifiedObject.description>
        <nc:Contingency.normalMustStudy>true</nc:Contingency.normalMustStudy>
        <nc:Contingency.EquipmentOperator rdf:resource="http://data.europa.eu/energy/EIC/10XFR-RTE------Q"/>
    </nc:OutOfRangeContingency>
    <cim:ContingencyEquipment rdf:ID="_contingency-equipment">
        <cim:IdentifiedObject.mRID>contingency-equipment</cim:IdentifiedObject.mRID>
        <cim:IdentifiedObject.name>Contingency equipment</cim:IdentifiedObject.name>
        <cim:IdentifiedObject.description>Example of contingency equipment.</cim:IdentifiedObject.description>
        <cim:ContingencyElement.Contingency rdf:resource="#_out-of-range-contingency"/>
        <cim:ContingencyEquipment.contingentStatus
                rdf:resource="http://iec.ch/TC57/CIM100#ContingencyEquipmentStatusKind.outOfService"/>
        <cim:ContingencyEquipment.Equipment rdf:resource="#_equipment"/>
    </cim:ContingencyEquipment>
    ...
</rdf:RDF>
```
:::
::::

A contingency is imported only if the `normalMustStudy` field is set to `true` and if it is referenced by at least one
valid `ContingencyEquipment`, i.e. having `Equipment` pointing to an existing network element and a `contingentStatus`
being `outOfService`. A contingency with no associated `ContingencyEquipment` will be ignored.

> - The contingency can still be imported if `normalMustStudy` is set to `false` if the contingency is also defined in
    the SSI profile with its field `mustStudy` set to `true`.
> - The network elements must be defined in the CGMES.

From the `OrdinaryContingency` / `ExceptionalContingency` / `OutOfRangeContingency` object, the `mRID` is used as the
contingency's identifier. Besides, the `EquipmentOperator` is converted to a friendly name and concatenated with the
`name` to create the contingency's name (if the TSO is missing, only the name is used; if the name is missing, the
`mRID` will be used instead). Finally, the `ContingencyEquipment`'s `Equipment` is used as the contingency's network
element.

## CNECs

The [CNECs](json.md#cnecs) are described in the **AE** profile with an `AssessedElement` object which bears the identifier,
name, instant(s) and operator information.

```xml
<!-- AE Profile -->
<rdf:RDF>
    ...
    <nc:AssessedElement rdf:ID="_assessed-element">
        <cim:IdentifiedObject.mRID>assessed-element</cim:IdentifiedObject.mRID>
        <cim:IdentifiedObject.name>Assessed element</cim:IdentifiedObject.name>
        <cim:IdentifiedObject.description>Example of assessed element.</cim:IdentifiedObject.description>
        <nc:AssessedElement.inBaseCase>true</nc:AssessedElement.inBaseCase>
        <nc:AssessedElement.normalEnabled>true</nc:AssessedElement.normalEnabled>
        <nc:AssessedElement.isCombinableWithRemedialAction>false</nc:AssessedElement.isCombinableWithRemedialAction>
        <nc:AssessedElement.isCombinableWithContingency>false</nc:AssessedElement.isCombinableWithContingency>
        <nc:AssessedElement.AssessedSystemOperator rdf:resource="http://data.europa.eu/energy/EIC/10XFR-RTE------Q"/>
    </nc:AssessedElement>
    ...
</rdf:RDF>
```

The CNEC is imported only if the `normalEnabled` fields is set to `true` or missing. If the `inBaseCase` field is set
to `true` a **preventive** CNEC is created from this assessed element (but this does not mean that a curative CNEC
cannot be created as well). The `AssessedSystemOperator` and the `name` are concatenated together with the CNEC's
instant (with the pattern *TSO_name - instant*) to create the CNEC's name.

> - The fields `inBaseCase`, `name`, `AssessedSystemOperator` and the `OperationalLimit` / `ConductingEquipment`
>   choice are **required** by the importer: an assessed element missing any of them is silently not read (the SPARQL
>   query returns nothing for it).
> - `isCombinableWithContingency` set to `true` creates the curative CNECs for **all the contingencies imported in the
    > CRAC** (not only the ones of the AE profile).
> - `isCombinableWithRemedialAction` is **not read**: the RA combination semantics come exclusively from the
>   `AssessedElementWithRemedialAction` links (see [Usage Rules](#usage-rules)).
> - An assessed element cannot have both `SecuredForRegion` and `ScannedForRegion` pointing to the same EIC (it would be
>   ignored: *optimized and monitored at the same time*).

> The CNEC can still be imported if `normalEnabled` is set to `false` if the AssessedElement is also defined in the SSI
> profile with its field `enabled` set to `true`.

Finally, in order to specify the type, value(s) of the threshold(s) and associated network elements of the CNEC, two
options are possible:

- using an `OperationalLimit` that points to an eponymous object in either the ER or EQ profile depending on the type of
  CNEC (see below)
- (FlowCNECs only) using a `ConductingEquipment` that points to a line to define FlowCNECs for the PATL and all the TATL
  of the line at once

> If none or both fields are present the AssessedElement will be ignored.

A CNEC can also be made curative by linking it to a contingency through an `AssessedElementWithContingency`. In this
case, the contingency's name is added to the CNEC's name.

```xml
<!-- AE Profile -->
<rdf:RDF>
    ...
    <nc:AssessedElementWithContingency rdf:ID="_assessed-element-with-contingency">
        <nc:AssessedElementWithContingency.mRID>assessed-element-with-contingency
        </nc:AssessedElementWithContingency.mRID>
        <nc:AssessedElementWithContingency.Contingency rdf:resource="#_contingency"/>
        <nc:AssessedElementWithContingency.AssessedElement rdf:resource="#_assessed-element"/>
        <nc:AssessedElementWithContingency.combinationConstraintKind
                rdf:resource="http://entsoe.eu/ns/nc#ElementCombinationConstraintKind.included"/>
        <nc:AssessedElementWithContingency.normalEnabled>true</nc:AssessedElementWithContingency.normalEnabled>
    </nc:AssessedElementWithContingency>
    ...
</rdf:RDF>
```

Finally, the created CNEC can be optimized (resp. monitored) if the `AssessedElement` has a `SecuredForRegion` (resp. `ScannedForRegion`) attribute pointing to the [EI Code of the CCR](creation-parameters.md#capacity-calculation-region-eic-code) declared in the NC parameters extension (default is `10Y1001C--00095L`, i.e. SWE CCR).

The distinction between the types of CNEC (flow CNEC, angle CNEC or voltage CNEC) comes from the type of `OperationalLimit`
of the Assessed Element (or the use of a `ConductingEquipment` for flow CNECs).

### FlowCNEC

::::{tabs}
:::{group-tab} OperationalLimit
The CNEC is a [flow CNEC](json.md#flow-cnecs) if its associated `OperationalLimit` is a `CurrentLimit` which can be found in
the **EQ** profile (CGMES file).

> Note: the limit kind is read from the CGMES 2.4.15 property `entsoe:OperationalLimitType.limitType` (namespace
> `http://entsoe.eu/CIM/SchemaExtension/3/1#`) and `cim:OperationalLimitType.direction` is **required** for a
> `CurrentLimit` to be read at all.

```xml
<!-- AE Profile -->
<rdf:RDF>
    ...
    <nc:AssessedElement rdf:ID="_assessed-element">
        <cim:IdentifiedObject.mRID>assessed-element</cim:IdentifiedObject.mRID>
        <cim:IdentifiedObject.name>Assessed element</cim:IdentifiedObject.name>
        <cim:IdentifiedObject.description>Example of assessed element.</cim:IdentifiedObject.description>
        <nc:AssessedElement.inBaseCase>true</nc:AssessedElement.inBaseCase>
        <nc:AssessedElement.normalEnabled>true</nc:AssessedElement.normalEnabled>
        <nc:AssessedElement.isCombinableWithRemedialAction>false</nc:AssessedElement.isCombinableWithRemedialAction>
        <nc:AssessedElement.isCombinableWithContingency>false</nc:AssessedElement.isCombinableWithContingency>
        <nc:AssessedElement.AssessedSystemOperator rdf:resource="http://data.europa.eu/energy/EIC/10XFR-RTE------Q"/>
        <nc:AssessedElement.OperationalLimit rdf:resource="#_current-limit"/>
    </nc:AssessedElement>
    ...
</rdf:RDF>
```

```xml
<!-- EQ (CGMES) Profile -->
<rdf:RDF>
    ...
    <cim:OperationalLimitSet rdf:ID="_operational-limit-set">
        <cim:IdentifiedObject.mRID>operational-limit-set</cim:IdentifiedObject.mRID>
        <cim:IdentifiedObject.name>Operational limit set</cim:IdentifiedObject.name>
        <cim:IdentifiedObject.description>Example of operational limit set</cim:IdentifiedObject.description>
        <cim:OperationalLimitSet.Terminal rdf:resource="#_terminal"/>
    </cim:OperationalLimitSet>
    <cim:OperationalLimitType rdf:ID="_operational-limit-type">
        <cim:IdentifiedObject.mRID>operational-limit-type</cim:IdentifiedObject.mRID>
        <cim:IdentifiedObject.name>Operational limit type</cim:IdentifiedObject.name>
        <cim:IdentifiedObject.description>Example of operational limit type</cim:IdentifiedObject.description>
        <cim:OperationalLimitType.direction
                rdf:resource="http://iec.ch/TC57/CIM100#OperationalLimitDirectionKind.absoluteValue"/>
        <entsoe:OperationalLimitType.limitType
                rdf:resource="http://entsoe.eu/CIM/SchemaExtension/3/1#LimitTypeKind.tatl"/>
        <cim:OperationalLimitType.acceptableDuration>30</cim:OperationalLimitType.acceptableDuration>
    </cim:OperationalLimitType>
    <nc:CurrentLimit rdf:ID="_current-limit">
        <cim:IdentifiedObject.mRID>current-limit</cim:IdentifiedObject.mRID>
        <cim:IdentifiedObject.name>Current limit</cim:IdentifiedObject.name>
        <cim:IdentifiedObject.description>Example of current limit</cim:IdentifiedObject.description>
        <cim:OperationalLimit.OperationalLimitType rdf:resource="#_operational-limit-type"/>
        <cim:OperationalLimit.OperationalLimitSet rdf:resource="#_operational-limit-set"/>
        <nc:CurrentLimit.value>100.0</nc:CurrentLimit.value>
    </nc:CurrentLimit>
    ...
</rdf:RDF>
```

The CNEC's threshold value (in AMPERES) is determined by the `value` field of the `CurrentLimit` and must be positive.
Whether this is the maximum or minimum threshold of the CNEC depends on the `OperationalLimitType`'s `direction`:

- if the `direction` is `high`, the maximum value of the threshold is `+ normalValue`
- if the `direction` is `absoluteValue`, the maximum value of the threshold is + `normalValue` and the minimum value of
  the threshold is `- normalValue`

The CNEC's threshold side depends on the nature of the `OperationalLimitSet`'s `Terminal` which must reference an
existing line in the network and which also defines the CNEC's network element:

- if the line is a `CGMES.Terminal1` or a `CGMES.Terminal_Boundary_1` in PowSyBl, the threshold of the CNEC is on the
  side **one**
- if the line is a `CGMES.Terminal2` or a `CGMES.Terminal_Boundary_2` in PowSyBl, the threshold of the CNEC is on the
  side **two**

Depending on the `OperationalLimitType`'s `kind` (PATL or TATL) and its `acceptableDuration` (if TATL), the flow CNEC's instant can be deduced (see [this section](#tatl-to-flowcnec-instant-association) for more information).

If the `AssessedElement` is `inBaseCase` and the limit is a PATL, a preventive flow CNEC is added as well.

:::
:::{group-tab} ConductingEquipment

Flow CNECs can also be defined with a `ConductingEquipement` that points to a line in the CGMES.

```xml
<!-- AE Profile -->
<rdf:RDF>
    ...
    <nc:AssessedElement rdf:ID="_assessed-element">
        <cim:IdentifiedObject.mRID>assessed-element</cim:IdentifiedObject.mRID>
        <cim:IdentifiedObject.name>Assessed element</cim:IdentifiedObject.name>
        <cim:IdentifiedObject.description>Example of assessed element.</cim:IdentifiedObject.description>
        <nc:AssessedElement.inBaseCase>true</nc:AssessedElement.inBaseCase>
        <nc:AssessedElement.normalEnabled>true</nc:AssessedElement.normalEnabled>
        <nc:AssessedElement.isCombinableWithRemedialAction>false</nc:AssessedElement.isCombinableWithRemedialAction>
        <nc:AssessedElement.isCombinableWithContingency>false</nc:AssessedElement.isCombinableWithContingency>
        <nc:AssessedElement.AssessedSystemOperator rdf:resource="http://data.europa.eu/energy/EIC/10XFR-RTE------Q"/>
        <nc:AssessedElement.ConductingEquipement rdf:resource="#_conducting-equipment"/>
    </nc:AssessedElement>
    ...
</rdf:RDF>
```

In that case, several flow CNECs can be defined at once depending on the number of TATLs defined for the line (given that
the `AssessedElement` is linked to a contingency).

The whole set of limits of the line is use to determine which limit is associated to which instant (see [this section](#tatl-to-flowcnec-instant-association) for more information).

For each contingency, a curative flow CNEC is also created using the PATL. Finally, if the `AssessedElement`
is `inBaseCase` a preventive flow CNEC is added using the PATL as well. In all case, the limit's threshold is used for
both the maximum (positive) and minimum (negative) flow CNEC's thresholds.
:::
::::

#### TATL to FlowCNEC instant association

Because of the three curative instants used in the NC process, the definition of instants for flow CNECs is based on an algorithm that requires to know the acceptable duration of all the TATLs of a line.

This association is more complex, as the set of TATLs used is not fixed from one line to the next, but the RAO must be able to map each of these limits at all 5 post-contingency instants (outage, auto and curative 1, 2 and 3).

Below are some examples of cases using different sets of TATLs:

::::{tabs}
:::{group-tab} General Case
![Association TATL-instant](../../_static/img/tatl-instant.png){.forced-white-background}
:::
:::{group-tab} No TATL 300
![Association TATL-instant](../../_static/img/tatl-instant-no-tatl-300.png){.forced-white-background}
:::
:::{group-tab} No TATL 600
![Association TATL-instant](../../_static/img/tatl-instant-no-tatl-600.png){.forced-white-background}
:::
::::

The mapping between the different limits and the instants can be done with an algorithm described below. For this to work, the [NC extension](creation-parameters.md#nc-specific-parameters) of the CracCreationParameters must have been set in the first place to associate each curative instant to its [application time](creation-parameters.md#curative-instants) and to indicate which TSOs [use the PATL as the final state's limit](creation-parameters.md#tsos-which-do-not-use-patl-in-final-state) and which do not.

By default, the first curative instant is associated to 300 seconds, the second curative to 600 seconds and the third curative to 1200 seconds.

> **Vocabulary**
>
> In the following, we define the highest (resp. lowest) limit as the limit with the highest (resp. lowest) threshold.
> We also define the longest (resp. shortest) limit as the limit with the longest (resp. shortest) duration. We assume the PATL to have an infinite duration.

For a given AssessedElement, no matter if it is defined using a `ConductingEquipment` or just an `OperationalLimit`, all of the line's limits must be fetched. Then, in order to know to which instant a given limit (PATL/TATL) belongs, the following algorithm must be run:

- _Preventive_: PATL
- _Outage_:
  - if TATLs with duration in [0, 300[ exist: lowest of these limits
  - otherwise, highest limit with a duration >= 0
- _Auto_: highest limit with a duration >= 300
- _First curative (aka "curative 300")_: highest limit with a duration >= 600
- _Second curative (aka "curative 600")_: highest limit with a duration >= 1200
- _Third curative (aka "curative 1200")_:
  - If the TSO uses the PATL for the final state: PATL or longest TATL if the TSO does not use the PATL for the final state
  - If the TSO does **not** use the PATL for the final state: longest TATL if the TSO does not use the PATL for the final state

> **Remarks**
> 1. For each instant, if no TATL meets the condition "highest limit with a duration >= X", the PATL is used instead (or the longest TATL if the TSO does not use the PATL for the final state)
> 2. If the TSO does not use the PATL for the final state but the line has no TATL, the PATL is used by default for all the instants

Then given a limit (PATL or TATL), the flow CNEC's instant is retrieved as followed:
- if the limit is associated to one or several instants by the previous algorithm, one flow CNEC is created per such instant
- if not, the instants associated to the closest limit with a longer duration (and which was mapped to instants by the algorithm) are used instead

> **Remark about interconnections**
> 
> Note that to avoid potential interconnection lines that may have different limits on both sides, one flow CNEC is created for each side

### AngleCNEC

The CNEC is an [angle CNEC](json.md#angle-cnecs) if its associated `OperationalLimit` is a `VoltageAngleLimit` which can be
found in the **ER** profile.

```xml
<!-- ER Profile -->
<rdf:RDF>
    ...
    <cim:OperationalLimitSet rdf:ID="_operational-limit-set">
        <cim:IdentifiedObject.mRID>operational-limit-set</cim:IdentifiedObject.mRID>
        <cim:IdentifiedObject.name>Operational limit set</cim:IdentifiedObject.name>
        <cim:IdentifiedObject.description>Example of operational limit set</cim:IdentifiedObject.description>
        <cim:OperationalLimitSet.Terminal rdf:resource="#_terminal-2"/>
    </cim:OperationalLimitSet>
    <cim:OperationalLimitType rdf:ID="_operational-limit-type">
        <cim:IdentifiedObject.mRID>operational-limit-type</cim:IdentifiedObject.mRID>
        <cim:IdentifiedObject.name>Operational limit type</cim:IdentifiedObject.name>
        <cim:IdentifiedObject.description>Example of operational limit type</cim:IdentifiedObject.description>
        <cim:OperationalLimitType.direction
                rdf:resource="http://iec.ch/TC57/CIM100#OperationalLimitDirectionKind.absoluteValue"/>
    </cim:OperationalLimitType>
    <nc:VoltageAngleLimit rdf:ID="_voltage-angle-limit">
        <cim:IdentifiedObject.mRID>voltage-angle-limit</cim:IdentifiedObject.mRID>
        <cim:IdentifiedObject.name>Voltage angle limit</cim:IdentifiedObject.name>
        <cim:IdentifiedObject.description>Example of voltage angle limit</cim:IdentifiedObject.description>
        <cim:OperationalLimit.OperationalLimitType rdf:resource="#_operational-limit-type"/>
        <cim:OperationalLimit.OperationalLimitSet rdf:resource="#_operational-limit-set"/>
        <nc:VoltageAngleLimit.normalValue>100.0</nc:VoltageAngleLimit.normalValue>
        <nc:VoltageAngleLimit.isFlowToRefTerminal>true</nc:VoltageAngleLimit.isFlowToRefTerminal>
        <nc:VoltageAngleLimit.AngleReferenceTerminal rdf:resource="#_terminal-1"/>
    </nc:VoltageAngleLimit>
    ...
</rdf:RDF>
```

The CNEC's threshold value (in DEGREES) is determined by the `normalValue` field of the `VoltageAngleLimit` and must be
positive. Whether this is the maximum or minimum threshold of the CNEC depends on the `OperationalLimitType`'
s `direction`:

- if the `direction` is `high`, the maximum value of the threshold is `+ normalValue` and it has no minimum value;
- if the `direction` is `low`, the minimum value of the threshold is `- normalValue` and it has no maximum value;
- if the `direction` is `absoluteValue`, the maximum value of the threshold is + `normalValue` and the minimum value of
  the threshold is `- normalValue`.

An angle CNEC also has two terminals, one being the importing element and the other being the exporting element, which
imposes the flow direction. Two terminals are referenced by the angle CNEC in the NC profiles. The first one (called
*terminal_1*) is referenced by the `VoltageAngleLimit`'s `AngleReferenceTerminal` field. The second one (called
*terminal_2*) is referenced by the `OperationalLimitSet`'s `Terminal` field. The flow direction is determined depending
on the `VoltageAngleLimit`'s `isFlowToRefTerminal` field value:

- if it is missing or `true`, the importing element is *terminal_1* and the exporting element is *terminal_2*
- if it is `false`, the exporting element is *terminal_1* and the importing element is *terminal_2*

> ⚠️ Note that if the `OperationalLimitType`'s `direction` is **not** `absoluteValue`, the `isFlowToRefTerminal` must be
> present otherwise the angle CNEC will be ignored.

### VoltageCNEC

The CNEC is a [voltage CNEC](json.md#voltage-cnecs) if its associated `OperationalLimit` is a `VoltageLimit` which can be
found in the **EQ** profile (CGMES file).

```xml
<!-- EQ (CGMES) Profile -->
<rdf:RDF>
    ...
    <cim:OperationalLimitSet rdf:ID="_operational-limit-set">
        <cim:IdentifiedObject.mRID>operational-limit-set</cim:IdentifiedObject.mRID>
        <cim:IdentifiedObject.name>Operational limit set</cim:IdentifiedObject.name>
        <cim:IdentifiedObject.description>Example of operational limit set</cim:IdentifiedObject.description>
        <cim:OperationalLimitSet.Equipment rdf:resource="#_equipment"/>
    </cim:OperationalLimitSet>
    <cim:OperationalLimitType rdf:ID="_operational-limit-type">
        <cim:IdentifiedObject.mRID>operational-limit-type</cim:IdentifiedObject.mRID>
        <cim:IdentifiedObject.name>Operational limit type</cim:IdentifiedObject.name>
        <cim:IdentifiedObject.description>Example of operational limit type</cim:IdentifiedObject.description>
        <cim:OperationalLimitType.isInfiniteDuration>true</cim:OperationalLimitType.isInfiniteDuration>
        <entsoe:OperationalLimitType.limitType
                rdf:resource="http://entsoe.eu/CIM/SchemaExtension/3/1#LimitTypeKind.highVoltage"/>
    </cim:OperationalLimitType>
    <nc:VoltageLimit rdf:ID="voltage-limit">
        <cim:IdentifiedObject.mRID>voltage-limit</cim:IdentifiedObject.mRID>
        <cim:IdentifiedObject.name>Voltage limit</cim:IdentifiedObject.name>
        <cim:IdentifiedObject.description>Example of voltage limit</cim:IdentifiedObject.description>
        <cim:OperationalLimit.OperationalLimitType rdf:resource="#_operational-limit-type"/>
        <cim:OperationalLimit.OperationalLimitSet rdf:resource="#_operational-limit-set"/>
        <nc:VoltageLimit.value>100.0</nc:VoltageLimit.value>
    </nc:VoltageLimit>
    ...
</rdf:RDF>
```

The voltage CNEC's `isInfiniteDuration` field is optional and its default value is `true`. If it is set to `false` the voltage CNEC will
be ignored.

The CNEC's threshold value (in KILOVOLTS) is determined by the `value` field of the `VoltageLimit` (i.e.
`nc:VoltageLimit.value`) and must be positive.
Whether this is the maximum or minimum threshold of the CNEC depends on the `OperationalLimitType`'s `limitType` (read
from the CGMES 2.4.15 `entsoe:OperationalLimitType.limitType` property):

- if the `limitType` is `highVoltage`, the maximum value of the threshold is `+ value`
- if the `limitType` is `lowVoltage`, the minimum value of the threshold is `+ value`

The voltage CNEC's network element is determined by the `OperationalLimitSet`'s `Equipment`. The latter must reference an
existing BusBarSection in the network.

## Remedial Actions

The [remedial actions](json.md#remedial-actions-and-usages-rules) are described in the **RA** profile. The most general way to describe a
remedial action is with a `GridStateAlterationRemedialAction` object that bears the identifier, name, operator, speed
and instant of the remedial action.

```xml
<!-- RA Profile -->
<rdf:RDF>
    ...
    <nc:GridStateAlterationRemedialAction rdf:ID="_remedial-action">
        <cim:IdentifiedObject.mRID>remedial-action</cim:IdentifiedObject.mRID>
        <cim:IdentifiedObject.name>RA</cim:IdentifiedObject.name>
        <cim:IdentifiedObject.description>Example of RA</cim:IdentifiedObject.description>
        <nc:RemedialAction.normalAvailable>true</nc:RemedialAction.normalAvailable>
        <nc:RemedialAction.isManual>true</nc:RemedialAction.isManual>
        <nc:RemedialAction.kind rdf:resource="http://entsoe.eu/ns/nc#RemedialActionKind.preventive"/>
        <nc:RemedialAction.timeToImplement>PT50S</nc:RemedialAction.timeToImplement>
        <nc:RemedialAction.RemedialActionSystemOperator
                rdf:resource="http://data.europa.eu/energy/EIC/10XFR-RTE------Q"/>
    </nc:GridStateAlterationRemedialAction>
    ...
</rdf:RDF>
```

The remedial action is imported only if the `normalAvailable` field is set to `true`.

> The remedial action can still be imported if `normalAvailable` is set to `false` if the remedial action is also
> defined in the SSI profile with its field `available` set to `true`.

As for the [contingencies](#contingencies), the `mRID` is used as the remedial action's identifier and
the `RemedialActionSystemOperator` and `name` are concatenated together to create the remedial action's name. The
instant of the remedial action is determined by the `kind` which can be either `preventive` or `curative`.

> If the remedial action has its `kind` field set to `curative`, the remedial action will be imported for all curative instants at once.

If the remedial action is of kind `curative` and its `isManual` attribute is present and set to `false`, the importer will interpret this remedial action as an automaton. Thus, its [usage rules](#usage-rules) will all be defined for the auto instant.

> Preventive automatons are not supported by OpenRAO so preventive remedial actions with `isManual` set to false will be ignored.

Finally, the `timeToImplement` is converted to a number of seconds and used as the remedial action's speed.

In the following, we describe the different types of remedial actions that can be imported in OpenRAO from the NC
profiles. The general pattern is to link a `GridStateAlteration` object which references the parent remedial
action (`GridStateAlterationRemedialAction`) and a `StaticPropertyRange` which contains the physical and numerical
definition of the remedial action. The field of the `StaticPropertyRange` are:

- `normalValue` which contains the numerical data of the remedial action (such as the set-point, the PST tap, ...)
- `PropertyReference` which indicated the network element's property that will be affected by the remedial action
- `valueKind` which indicates whether the `normalValue` is defined independently of the previous state (`absolute`) of
  the network element or relatively (`incremental`)
- `direction` which bears the logic of whether the `normalValue` is an extreme value, an increase / decrease or just a
  standalone value

### Redispatching Range Action

A `RedispatchRemedialAction` and its `PowerBidSchedule` objects are imported as a `RedispatchingRangeAction` with an
initial setpoint of 0.

> Officially, several `PowerBidSchedule` objects may be defined for a `RedispatchRemedialAction`; OpenRAO NC importer supports at
> most two: one upward and/or one downward bid, using the same generator/distribution-key map.

> Same for `PowerShiftKeyStrategy`, we support at most one `PowerShiftKeyStrategy` per `RedispatchRemedialAction`. This is a convention for now.

The applicable `PowerBidScheduleTimePoint` provides the `p` limit and `price` variation cost.
Participation factors selected for the import timestamp are normalized into the action's distribution keys.

The v2.2-style model, also used for v2.4, uses `GLSKBidActionDistribution` and `GLSKSchedule` to link each bid to a
generating unit. The v2.5 model uses a `PowerShiftKeyStrategy`, `PowerShiftKeyDistribution` and
`PowerShiftKeySchedule`.

:::::{tabs}
::::{group-tab} Class diagram
**NCP v2.2 model**

![NCP v2.2 redispatch remedial action model](../../_static/img/redispatchingRemedialAction_v2.2.png)

**NCP v2.5 model**

![NCP v2.5 redispatch remedial action model](../../_static/img/redispatchingRemedialAction_v2.5.png)
::::
::::{group-tab} XML
Example upward bids and their distributions in NCP v2.2and v2.5 RA profiles:

**NCP v2.2**

```xml
<!-- RA Profile -->
<rdf:RDF>
    ...
    <nc:RedispatchRemedialAction rdf:ID="_redispatch">
        <cim:IdentifiedObject.mRID>redispatch</cim:IdentifiedObject.mRID>
        <cim:IdentifiedObject.name>Redispatch</cim:IdentifiedObject.name>
        <nc:RemedialAction.normalAvailable>true</nc:RemedialAction.normalAvailable>
        <nc:RemedialAction.kind rdf:resource="http://entsoe.eu/ns/nc#RemedialActionKind.preventive"/>
    </nc:RedispatchRemedialAction>
    <nc:PowerBidSchedule rdf:ID="_up-bid">
        <cim:IdentifiedObject.mRID>up-bid</cim:IdentifiedObject.mRID>
        <nc:PowerBidSchedule.PowerRemedialAction rdf:resource="#_redispatch"/>
        <nc:PowerBidSchedule.direction
                rdf:resource="http://entsoe.eu/ns/nc#BidDirectionKind.up"/>
        <nc:PowerBidSchedule.activationCost>10.0</nc:PowerBidSchedule.activationCost>
    </nc:PowerBidSchedule>
    <nc:PowerBidScheduleTimePoint rdf:ID="_up-bid-point">
        <nc:PowerBidScheduleTimePoint.PowerBidSchedule rdf:resource="#_up-bid"/>
        <nc:PowerBidScheduleTimePoint.atTime>2025-01-01T00:00:00Z</nc:PowerBidScheduleTimePoint.atTime>
        <nc:PowerBidScheduleTimePoint.p>20.0</nc:PowerBidScheduleTimePoint.p>
        <nc:PowerBidScheduleTimePoint.price>5.0</nc:PowerBidScheduleTimePoint.price>
    </nc:PowerBidScheduleTimePoint>
    <nc:GLSKBidActionDistribution rdf:ID="_distribution">
        <cim:IdentifiedObject.mRID>distribution</cim:IdentifiedObject.mRID>
        <nc:GLSKBidActionDistribution.PowerBidSchedule rdf:resource="#_up-bid"/>
        <nc:GLSKBidActionDistribution.GLSKSchedule rdf:resource="#_glsk"/>
    </nc:GLSKBidActionDistribution>
    <nc:GLSKSchedule rdf:ID="_glsk">
        <cim:IdentifiedObject.mRID>glsk</cim:IdentifiedObject.mRID>
        <nc:BaseTimeSeries.interpolationKind
                rdf:resource="http://entsoe.eu/ns/nc#TimeSeriesInterpolationKind.next"/>
        <nc:GLSKSchedule.GeneratingUnit rdf:resource="#_generating-unit"/>
    </nc:GLSKSchedule>
    <nc:ParticipationFactorTimePoint rdf:ID="_participation-factor">
        <nc:ParticipationFactorTimePoint.GLSKSchedule rdf:resource="#_glsk"/>
        <nc:ParticipationFactorTimePoint.atTime>2025-01-01T00:00:00Z</nc:ParticipationFactorTimePoint.atTime>
        <nc:ParticipationFactorTimePoint.participationFactor>1.0</nc:ParticipationFactorTimePoint.participationFactor>
    </nc:ParticipationFactorTimePoint>
    ...
</rdf:RDF>
```

**NCP v2.5**

```xml
<!-- RA Profile, NCP v2.5 -->
<rdf:RDF
        xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"
        xmlns:cim="https://cim.ucaiug.io/ns#"
        xmlns:nc="https://cim4.eu/ns/nc#">
    ...
    <nc:RedispatchRemedialAction rdf:ID="_redispatch">
        <cim:IdentifiedObject.mRID>redispatch</cim:IdentifiedObject.mRID>
        <cim:IdentifiedObject.name>Redispatch</cim:IdentifiedObject.name>
        <nc:RemedialAction.normalAvailable>true</nc:RemedialAction.normalAvailable>
        <nc:RemedialAction.kind rdf:resource="https://cim4.eu/ns/nc#RemedialActionKind.preventive"/>
    </nc:RedispatchRemedialAction>
    <nc:PowerBidSchedule rdf:ID="_up-bid">
        <cim:IdentifiedObject.mRID>up-bid</cim:IdentifiedObject.mRID>
        <nc:PowerBidSchedule.PowerRemedialAction rdf:resource="#_redispatch"/>
        <nc:PowerBidSchedule.direction
                rdf:resource="https://cim4.eu/ns/nc#MarketRegulationDirectionKind.up"/>
        <nc:PowerBidSchedule.activationCost>10.0</nc:PowerBidSchedule.activationCost>
    </nc:PowerBidSchedule>
    <nc:PowerBidScheduleTimePoint rdf:ID="_up-bid-point">
        <nc:PowerBidScheduleTimePoint.PowerBidSchedule rdf:resource="#_up-bid"/>
        <nc:PowerBidScheduleTimePoint.atTime>2025-01-01T00:00:00Z</nc:PowerBidScheduleTimePoint.atTime>
        <nc:PowerBidScheduleTimePoint.p>20.0</nc:PowerBidScheduleTimePoint.p>
        <nc:PowerBidScheduleTimePoint.price>5.0</nc:PowerBidScheduleTimePoint.price>
    </nc:PowerBidScheduleTimePoint>
    <nc:PowerShiftKeyStrategy rdf:ID="_strategy">
        <cim:IdentifiedObject.mRID>strategy</cim:IdentifiedObject.mRID>
        <nc:PowerShiftKeyStrategy.PowerRemedialAction rdf:resource="#_redispatch"/>
        <nc:PowerShiftKeyStrategy.method
                rdf:resource="https://cim4.eu/ns/nc#ShiftMethodKind.shared"/>
        <nc:PowerShiftKeyStrategy.powerShiftKey
                rdf:resource="https://cim4.eu/ns/nc#PowerShiftKeyKind.explicit_distribution"/>
    </nc:PowerShiftKeyStrategy>
    <nc:PowerShiftKeyDistribution rdf:ID="_distribution">
        <cim:IdentifiedObject.mRID>distribution</cim:IdentifiedObject.mRID>
        <nc:PowerShiftKeyDistribution.PowerShiftKeySchedule rdf:resource="#_power-shift-key-schedule"/>
        <nc:PowerShiftKeyDistribution.PowerShiftKeyStrategy rdf:resource="#_strategy"/>
    </nc:PowerShiftKeyDistribution>
    <nc:PowerShiftKeySchedule rdf:ID="_power-shift-key-schedule">
        <cim:IdentifiedObject.mRID>power-shift-key-schedule</cim:IdentifiedObject.mRID>
        <nc:BaseTimeSeries.interpolationKind
                rdf:resource="https://cim4.eu/ns/nc#TimeSeriesInterpolationKind.next"/>
        <nc:PowerShiftKeySchedule.GeneratingUnit rdf:resource="#_generating-unit"/>
    </nc:PowerShiftKeySchedule>
    <nc:ParticipationFactorTimePoint rdf:ID="_participation-factor">
        <nc:ParticipationFactorTimePoint.PowerShiftKeySchedule rdf:resource="#_power-shift-key-schedule"/>
        <nc:ParticipationFactorTimePoint.atTime>2025-01-01T00:00:00Z</nc:ParticipationFactorTimePoint.atTime>
        <nc:ParticipationFactorTimePoint.participationFactor>1.0</nc:ParticipationFactorTimePoint.participationFactor>
    </nc:ParticipationFactorTimePoint>
    ...
</rdf:RDF>
```
::::
:::::

### PST Range Action

A [PST range action](json.md#pst-range-action) is described by a `TapPositionAction` object which references its parent
remedial action (`GridStateAlterationRemedialAction`) and the PST affected by the action.

```xml
<!-- RA Profile -->
<rdf:RDF>
    ...
    <nc:TapPositionAction rdf:ID="_tap-position-action">
        <cim:IdentifiedObject.mRID>tap-position-action</cim:IdentifiedObject.mRID>
        <cim:IdentifiedObject.name>Tap position action</cim:IdentifiedObject.name>
        <cim:IdentifiedObject.description>Example of tap position action</cim:IdentifiedObject.description>
        <nc:GridStateAlteration.normalEnabled>true</nc:GridStateAlteration.normalEnabled>
        <nc:GridStateAlteration.GridStateAlterationRemedialAction rdf:resource="#_remedial-action"/>
        <nc:GridStateAlteration.PropertyReference
                rdf:resource="http://energy.referencedata.eu/PropertyReference/TapChanger.step"/>
        <nc:TapPositionAction.TapChanger rdf:resource="#_tap-changer"/>
    </nc:TapPositionAction>
    ...
</rdf:RDF>
```

The PST range action is considered only if the `normalEnabled` field is set to `true`. Besides, the `TapChanger` must
reference an existing PST in the network and the `PropertyReference` must necessarily be `TapChanger.step` since it is
the PST's tap position which shifts.

> The PST range action can still be imported if `normalEnabled` is set to `false` if the TapPositionAction is also
> defined in the SSI profile with its field `enabled` set to `true`.

To be valid, the `TapPositionAction` must itself be referenced by at most two `StaticPropertyRange` objects which
provide the numerical values for the minimum and/or maximum reachable taps. If no `StaticPropertyRange` is present, the
range of the remedial action will be set from the PST range read in the network.

```xml
<!-- RA Profile -->
<rdf:RDF>
    ...
    <nc:StaticPropertyRange rdf:ID="_static-property-range-for-tap-position-action-max">
        <cim:IdentifiedObject.mRID>static-property-range-for-tap-position-action-max</cim:IdentifiedObject.mRID>
        <cim:IdentifiedObject.name>Upper bound for tap position action</cim:IdentifiedObject.name>
        <nc:RangeConstraint.GridStateAlteration rdf:resource="#_tap-position-action"/>
        <nc:RangeConstraint.normalValue>7.0</nc:RangeConstraint.normalValue>
        <nc:RangeConstraint.direction rdf:resource="http://entsoe.eu/ns/nc#RelativeDirectionKind.up"/>
        <nc:RangeConstraint.valueKind rdf:resource="http://entsoe.eu/ns/nc#ValueOffsetKind.absolute"/>
        <nc:StaticPropertyRange.PropertyReference
                rdf:resource="http://energy.referencedata.eu/PropertyReference/TapChanger.step"/>
    </nc:StaticPropertyRange>
    <nc:StaticPropertyRange rdf:ID="_static-property-range-for-tap-position-action-min">
        <cim:IdentifiedObject.mRID>static-property-range-for-tap-position-action-min</cim:IdentifiedObject.mRID>
        <cim:IdentifiedObject.name>Lower bound for tap position action</cim:IdentifiedObject.name>
        <nc:RangeConstraint.GridStateAlteration rdf:resource="#_tap-position-action"/>
        <nc:RangeConstraint.normalValue>-7.0</nc:RangeConstraint.normalValue>
        <nc:RangeConstraint.direction rdf:resource="http://entsoe.eu/ns/nc#RelativeDirectionKind.down"/>
        <nc:RangeConstraint.valueKind rdf:resource="http://entsoe.eu/ns/nc#ValueOffsetKind.absolute"/>
        <nc:StaticPropertyRange.PropertyReference
                rdf:resource="http://energy.referencedata.eu/PropertyReference/TapChanger.step"/>
    </nc:StaticPropertyRange>
    ...
</rdf:RDF>
```

For the `StaticPropertyRange`, the `PropertyReference` must also be `TapChanger.step`. The value of the tap is
determined by the `normalValue`: if the `direction` is `up` this is the maximum reachable tap and if it is `down` it is
the minimum. Note that the `valueKind` must be `absolute` to indicate that the limit does not depend on the previous
PST's state. Up to two `StaticPropertyRange` objects can be linked to the same PST range action to set the minimum
and/or maximum tap.

> The `normalValue` can be overridden in the SSI profile if a `RangeConstraint` with the same mRID as
> the `StaticPropertyRange` is defined. In that case, the field `value` of the `RangeConstraint` will be considered
> instead.

### Network Actions

#### Switch Action

A [switch action](json.md#network-actions) is described by a `TopologyAction` object which references its parent
remedial action (`GridStateAlterationRemedialAction`) and the switch affected by the action.

```xml
<!-- RA Profile -->
<rdf:RDF>
    ...
    <nc:TopologyAction rdf:ID="_topology-action">
        <cim:IdentifiedObject.mRID>topology-action</cim:IdentifiedObject.mRID>
        <cim:IdentifiedObject.name>Topology action</cim:IdentifiedObject.name>
        <cim:IdentifiedObject.description>Example of topology action</cim:IdentifiedObject.description>
        <nc:GridStateAlteration.normalEnabled>true</nc:GridStateAlteration.normalEnabled>
        <nc:GridStateAlteration.GridStateAlterationRemedialAction rdf:resource="#_remedial-action"/>
        <nc:GridStateAlteration.PropertyReference
                rdf:resource="http://energy.referencedata.eu/PropertyReference/Switch.open"/>
        <nc:TopologyAction.Switch rdf:resource="#_switch"/>
    </nc:TopologyAction>
    ...
</rdf:RDF>
```

The topological action is considered only if the `normalEnabled` field is set to `true`. Besides, the `Switch` must
reference an existing switch in the network and the `PropertyReference` must necessarily be `Switch.open` since a
topological action is about opening or closing such a switch.

> The topological action can still be imported if `normalEnabled` is set to `false` if the TopologyAction is also
> defined in the SSI profile with its field `enabled` set to `true`.

To be valid, the `TopologyAction` must itself be referenced by one `StaticPropertyRange` object which indicates whether
to open or to close the switch.

```xml
<!-- RA Profile -->
<rdf:RDF>
    ...
    <nc:StaticPropertyRange rdf:ID="_static-property-range-for-topology-action">
        <cim:IdentifiedObject.mRID>static-property-range-for-topology-action</cim:IdentifiedObject.mRID>
        <cim:IdentifiedObject.name>Example of StaticPropertyRange to open a switch</cim:IdentifiedObject.name>
        <nc:RangeConstraint.GridStateAlteration rdf:resource="#_topology-action"/>
        <nc:RangeConstraint.normalValue>1</nc:RangeConstraint.normalValue>
        <nc:RangeConstraint.direction rdf:resource="http://entsoe.eu/ns/nc#RelativeDirectionKind.none"/>
        <nc:RangeConstraint.valueKind rdf:resource="http://entsoe.eu/ns/nc#ValueOffsetKind.absolute"/>
        <nc:StaticPropertyRange.PropertyReference
                rdf:resource="http://energy.referencedata.eu/PropertyReference/Switch.open"/>
    </nc:StaticPropertyRange>
    ...
</rdf:RDF>
```

For the `StaticPropertyRange`, the `PropertyReference` must also be `Switch.open`. Note that the `valueKind` must
be `absolute` and the `direction` must be `none` to indicate that the limit does not depend on the previous switch's
state. Finally, the `normalValue` field sets the behavior of the switch:

- if it is 0 the switch will be closed
- if it is 1 the switch will be opened

> The `normalValue` can be overridden in the SSI profile if a `RangeConstraint` with the same mRID as
> the `StaticPropertyRange` is defined. In that case, the field `value` of the `RangeConstraint` will be considered
> instead.

#### Generator Action and Load Action

A [generator action](json.md#network-actions) or a [load action](json.md#network-actions) is described by a
`RotatingMachineAction` object which references its parent remedial action (`GridStateAlterationRemedialAction`) and
the network element affected by the action (a generator or a load).

```xml
<!-- RA Profile -->
<rdf:RDF>
    ...
    <nc:RotatingMachineAction rdf:ID="_rotating-machine-action">
        <cim:IdentifiedObject.mRID>rotating-machine-action</cim:IdentifiedObject.mRID>
        <cim:IdentifiedObject.name>Rotating machine action</cim:IdentifiedObject.name>
        <cim:IdentifiedObject.description>Example of rotating machine action</cim:IdentifiedObject.description>
        <nc:GridStateAlteration.normalEnabled>true</nc:GridStateAlteration.normalEnabled>
        <nc:GridStateAlteration.GridStateAlterationRemedialAction rdf:resource="#_remedial-action"/>
        <nc:GridStateAlteration.PropertyReference
                rdf:resource="http://energy.referencedata.eu/PropertyReference/RotatingMachine.p"/>
        <nc:RotatingMachineAction.RotatingMachine rdf:resource="#_rotating-machine"/>
    </nc:RotatingMachineAction>
    ...
</rdf:RDF>
```

The rotating machine action is considered only if the `normalEnabled` field is set to `true`. Besides,
the `RotatingMachine` must reference an existing generator or load in the network and the `PropertyReference` must
necessarily be `RotatingMachine.p` since the remedial action acts on the generator or load's power.

> The rotating machine action can still be imported if `normalEnabled` is set to `false` if the RotatingMachineAction is
> also defined in the SSI profile with its field `enabled` set to `true`.

To be valid, the `RotatingMachineAction` must itself be referenced by a `StaticPropertyRange` which provides the targeted
active power value.

```xml
<!-- RA Profile -->
<rdf:RDF>
    ...
    <nc:StaticPropertyRange rdf:ID="_static-property-range-for-rotating-machine-action">
        <cim:IdentifiedObject.mRID>static-property-range-for-rotating-machine-action</cim:IdentifiedObject.mRID>
        <cim:IdentifiedObject.name>Set-point in MW</cim:IdentifiedObject.name>
        <nc:RangeConstraint.GridStateAlteration rdf:resource="#_rotating-machine-action"/>
        <nc:RangeConstraint.normalValue>100.0</nc:RangeConstraint.normalValue>
        <nc:RangeConstraint.direction rdf:resource="http://entsoe.eu/ns/nc#RelativeDirectionKind.none"/>
        <nc:RangeConstraint.valueKind rdf:resource="http://entsoe.eu/ns/nc#ValueOffsetKind.absolute"/>
        <nc:StaticPropertyRange.PropertyReference
                rdf:resource="http://energy.referencedata.eu/PropertyReference/RotatingMachine.p"/>
    </nc:StaticPropertyRange>
    ...
</rdf:RDF>
```

For the `StaticPropertyRange`, the `PropertyReference` must also be `RotatingMachine.p`. The value of the active power
(in MW) is determined by the `normalValue` given that the `valueKind` is `absolute` and that the `direction` is none to
indicate that the active power is an imposed value without any degree of freedom for the RAO.

> The `normalValue` can be overridden in the SSI profile if a `RangeConstraint` with the same mRID as
> the `StaticPropertyRange` is defined. In that case, the field `value` of the `RangeConstraint` will be considered
> instead.

#### Shunt Compensator Position Action

A [shunt compensator position action](json.md#network-actions) is described by a `ShuntCompensatorModification` object
which references its parent remedial action (`GridStateAlterationRemedialAction`) and the network element affected by
the action (a shunt compensator).

```xml
<!-- RA Profile -->
<rdf:RDF>
    ...
    <nc:ShuntCompensatorModification rdf:ID="_shunt-compensator-modification">
        <cim:IdentifiedObject.mRID>shunt-compensator-modification</cim:IdentifiedObject.mRID>
        <cim:IdentifiedObject.name>Shunt compensator modification</cim:IdentifiedObject.name>
        <cim:IdentifiedObject.description>Example of shunt compensator modification</cim:IdentifiedObject.description>
        <nc:GridStateAlteration.normalEnabled>true</nc:GridStateAlteration.normalEnabled>
        <nc:GridStateAlteration.GridStateAlterationRemedialAction rdf:resource="#_remedial-action"/>
        <nc:GridStateAlteration.PropertyReference
                rdf:resource="http://energy.referencedata.eu/PropertyReference/ShuntCompensator.sections"/>
        <nc:ShuntCompensatorModification.ShuntCompensator rdf:resource="#_shunt-compensator"/>
    </nc:ShuntCompensatorModification>
    ...
</rdf:RDF>
```

The shunt compensator modification is considered only if the `normalEnabled` field is set to `true`. Besides,
the `ShuntCompensator` must reference a shunt compensator in the network and the `PropertyReference` must necessarily
be `ShuntCompensator.sections` since the remedial action acts on the number of sections of the shunt compensator.

> The shunt compensator modification can still be imported if `normalEnabled` is set to `false` if the
> ShuntCompensatorModification is also defined in the SSI profile with its field `enabled` set to `true`.

To be valid, the `ShuntCompensatorModification` must itself be referenced by a `StaticPropertyRange` which provides the
value of the targeted section count.

```xml
<!-- RA Profile -->
<rdf:RDF>
    ...
    <nc:StaticPropertyRange rdf:ID="_static-property-range-for-shunt-compensator-modification">
        <cim:IdentifiedObject.mRID>static-property-range-for-shunt-compensator-modification</cim:IdentifiedObject.mRID>
        <cim:IdentifiedObject.name>Set-point in SECTION_COUNT</cim:IdentifiedObject.name>
        <nc:RangeConstraint.GridStateAlteration rdf:resource="#_shunt-compensator-modification"/>
        <nc:RangeConstraint.normalValue>5.0</nc:RangeConstraint.normalValue>
        <nc:RangeConstraint.direction rdf:resource="http://entsoe.eu/ns/nc#RelativeDirectionKind.none"/>
        <nc:RangeConstraint.valueKind rdf:resource="http://entsoe.eu/ns/nc#ValueOffsetKind.absolute"/>
        <nc:StaticPropertyRange.PropertyReference
                rdf:resource="http://energy.referencedata.eu/PropertyReference/ShuntCompensator.sections"/>
    </nc:StaticPropertyRange>
    ...
</rdf:RDF>
```

For the `StaticPropertyRange`, the `PropertyReference` must also be `ShuntCompensator.sections`. The value of the
section count is determined by the `normalValue` given that the `valueKind` is `absolute` and that
the `direction`is none to indicate that the number of section is an imposed value without any degree of freedom for the
RAO. Note that `normalValue` must be integer-*castable* (i.e. a float number with null decimal part) to model a number
of sections.

> The `normalValue` can be overridden in the SSI profile if a `RangeConstraint` with the same mRID as
> the `StaticPropertyRange` is defined. In that case, the field `value` of the `RangeConstraint` will be considered
> instead.

:::
::::

### Counter-trade Range Action

A [counter-trade range action](json.md#counter-trade-range-action) is described by a `CountertradeRemedialAction` 
object. Unlike other remedial actions, it does **not** use a `GridStateAlterationRemedialAction` object as parent, 
nor does it use `GridStateAlteration` or `StaticPropertyRange` objects. Instead, all the information is contained 
directly within the `CountertradeRemedialAction` object itself, which inherits from `RemedialAction`. Its range combines 
absolute values from the RA profile with variations from the SSI profile, possibly defined on a `RemedialActionGroup` 
(see [range](#range)).

> ⚠️ Counter-trade remedial actions are only supported for NC profiles in version `2.2`.

```xml
<!-- RA Profile -->
<rdf:RDF>
    <md:FullModel rdf:about="urn:uuid:e6b94ef6-e043-4d29-a258-1718d6d2f507">
        <dcterms:creator>http://energy.referencedata.eu/EIC/10XFR-RTE------Q</dcterms:creator>
        <dcterms:conformsTo>http://entsoe.eu/ns/CIM/RemedialAction-EU/2.2</dcterms:conformsTo>
        ...
    </md:FullModel>
    ...
    <nc:CountertradeRemedialAction rdf:ID="_remedial-action">
        <cim:IdentifiedObject.mRID>remedial-action</cim:IdentifiedObject.mRID>
        <cim:IdentifiedObject.name>Counter-trade action</cim:IdentifiedObject.name>
        <cim:IdentifiedObject.description>Example of counter-trade action</cim:IdentifiedObject.description>
        <nc:RemedialAction.normalAvailable>true</nc:RemedialAction.normalAvailable>
        <nc:RemedialAction.isManual>true</nc:RemedialAction.isManual>
        <nc:RemedialAction.kind rdf:resource="http://entsoe.eu/ns/nc#RemedialActionKind.preventive"/>
        <nc:RemedialAction.timeToImplement>PT10S</nc:RemedialAction.timeToImplement>
        <nc:RemedialAction.isCrossBorderRelevant>true</nc:RemedialAction.isCrossBorderRelevant>
        <nc:RemedialAction.RemedialActionSystemOperator 
                rdf:resource="http://energy.referencedata.eu/EIC/10XFR-RTE------Q"/>
        <nc:PowerRemedialAction.BiddingZone 
                rdf:resource="http://energy.referencedata.eu/EIC/10YFR-RTE------C"/>
        <nc:CountertradeRemedialAction.maxEconomicP>4000</nc:CountertradeRemedialAction.maxEconomicP>
        <nc:CountertradeRemedialAction.minEconomicP>1500</nc:CountertradeRemedialAction.minEconomicP>
        <nc:CountertradeRemedialAction.shiftMethod 
                rdf:resource="http://entsoe.eu/ns/nc#ShiftMethodKind.shared"/>
        <nc:CountertradeRemedialAction.gLSKStrategy 
                rdf:resource="http://entsoe.eu/ns/nc#GLSKStrategyKind.proportionalForGenerator"/>
    </nc:CountertradeRemedialAction>
    ...
</rdf:RDF>
```

The counter-trade remedial action is imported only if the `normalAvailable` field is set to `true`.

> The remedial action can still be imported if `normalAvailable` is set to `false` if the remedial action is also
> defined in the SSI profile with its field `available` set to `true`.

The availability can also be overridden by the SIS profile, through a `GenericAvailableSchedule` pointing to the
remedial action and its `AvailabilityTimePoint`s:

```xml
<rdf:RDF ...>
    ...
    <nc:GenericAvailableSchedule rdf:ID="_schedule-1">
        <cim:IdentifiedObject.mRID>schedule-1</cim:IdentifiedObject.mRID>
        <nc:BaseTimeSeries.interpolationKind 
                rdf:resource="http://entsoe.eu/ns/nc#TimeSeriesInterpolationKind.next"/>
        <nc:GenericAvailableSchedule.RemedialAction rdf:resource="#_counter-trade-remedial-action"/>
    </nc:GenericAvailableSchedule>
    <nc:AvailabilityTimePoint rdf:ID="_time-point-1">
        <nc:AvailabilityTimePoint.GenericAvailableSchedule rdf:resource="#_schedule-1"/>
        <nc:AvailabilityTimePoint.atTime>2025-01-01T06:00:00Z</nc:AvailabilityTimePoint.atTime>
        <nc:AvailabilityTimePoint.available>false</nc:AvailabilityTimePoint.available>
    </nc:AvailabilityTimePoint>
    ...
</rdf:RDF>
```

Only the `next` interpolation kind is supported: the availability is the one of the first `AvailabilityTimePoint` whose
`atTime` is at or after the import timestamp. If this time point has no `available` field, the availability is not
overridden. A `GenericAvailableSchedule` whose `interpolationKind` is not `next` is ignored with a warning. If several
`GenericAvailableSchedule`s with the `next` interpolation kind point to the remedial action, only the one with the
smallest identifier is read, with a warning. The SIS profile is also ignored for the remedial action, with a warning, if
its `GenericAvailableSchedule` has no `AvailabilityTimePoint` at or after the import timestamp.

> The availability is overridden in the following order: the SIS profile overrides the `normalAvailable` field of the
> RA profile, and the SSI profile overrides both.

As for other remedial actions, the `mRID` is used as the remedial action's identifier.

The operator of the counter-trade range action is the TSO identified by the `dcterms:creator` field of the RA profile 
header. The remedial action is not imported if the creator is missing, does not contain a valid EIC code or is not a 
supported TSO.

The `RemedialActionSystemOperator` field is optional. If it is provided, it is only checked against the creator: if 
both EIC codes are different, a warning is logged and the remedial action is still imported with the creator as 
operator.

> ⚠️ Currently, only preventive counter-trading is supported: counter-trade remedial actions of kind `curative` will be ignored.

> Counter-trading cannot be automatic, so counter-trade remedial actions with `isManual` set to `false` are not used in the RAO and will be ignored.

Finally, the `timeToImplement` is converted to a number of seconds and used as the remedial action's speed.

#### Specific fields

The `CountertradeRemedialAction` object has specific fields that define the range and behavior of the counter-trade action:

- **`maxEconomicP`**: The maximum economic net position (in MW) of the bidding zone. It is used to compute the upper 
  bound of the counter-trade range action (see [range](#range)).
- **`minEconomicP`**: The minimum economic net position (in MW) of the bidding zone. It is used to compute the lower 
  bound of the counter-trade range action (see [range](#range)).
- **`BiddingZone`**: The bidding zone of the counter-trade action. It defines the area of the counter-trade range 
  action (see [area and connected areas](#area-and-connected-areas)) and the net position its range is relative to 
  (see [range](#range)).
- **`shiftMethod`**: (Optional) The method used for shifting power. Can be values like `shared`.
- **`gLSKStrategy`**: (Optional) The GLSK (Generation and Load Shift Keys) strategy to be applied. Can be values like 
  `proportionalForGenerator`.

#### Range

The range of the counter-trade range action is relative to the initial net position of the bidding zone's area: its 
initial setpoint is 0, and a setpoint of X means that the net position of the area is shifted by X MW.

The initial net position is computed from the network (which must carry a load flow result). It has no default value:
if no net position can be computed for the area (no neighbouring area, or a missing flow on one of its borders), the
economic limits (`minEconomicP` and `maxEconomicP`) are ignored, since they cannot be converted into variations, and the
remedial action is flagged as altered, with its import status detail giving the reason. The remedial action is still
imported.

In the following, `NP0` denotes this initial net position.

Each bound of the range is defined from two limits, which are not expressed in the same way:

- the **economic limit** comes from the `minEconomicP` and `maxEconomicP` fields of the `CountertradeRemedialAction` in 
  the RA profile. These are **absolute values**: the minimum and maximum net positions (in MW) of the bidding zone. They 
  are converted into variations from the initial setpoint by subtracting the initial net position:
  - economic lower limit = `minEconomicP` - `NP0`
  - economic upper limit = `maxEconomicP` - `NP0`
- the **physical limit** comes from the `maxRegulatingDown` and `maxRegulatingUp` fields of the SSI profile. These are 
  **variations from the initial setpoint** (in MW, given as positive values): the maximum quantity by which the net 
  position can be decreased and increased. Since the initial setpoint is 0, they are used directly:
  - physical lower limit = -`maxRegulatingDown`
  - physical upper limit = `maxRegulatingUp`

> `minEconomicP` and `maxEconomicP` are only read from the RA profile (the SSI profile does not override them), whereas 
> `maxRegulatingDown` and `maxRegulatingUp` are only read from the SSI profile.

The `CountertradeRemedialAction` and `RemedialActionGroup` objects of the SSI profile are matched with those of the RA 
profile through their RDF identifier: the `rdf:about` of the SSI object refers to the `rdf:ID` of the RA profile object 
(by convention, `_` followed by its `mRID`).

##### Physical limit defined on the counter-trade remedial action

The `maxRegulatingDown` and `maxRegulatingUp` values can be defined on the `CountertradeRemedialAction` itself, in the 
SSI profile:

```xml
<!-- SSI Profile -->
<rdf:RDF>
    ...
    <nc:CountertradeRemedialAction rdf:about="#_remedial-action">
        <nc:RemedialAction.available>true</nc:RemedialAction.available>
        <nc:PowerRemedialAction.maxRegulatingUp>1500</nc:PowerRemedialAction.maxRegulatingUp>
        <nc:PowerRemedialAction.maxRegulatingDown>800</nc:PowerRemedialAction.maxRegulatingDown>
    </nc:CountertradeRemedialAction>
    ...
</rdf:RDF>
```

> ⚠️ The `CountertradeRemedialAction` of the SSI profile is only read if its `available` field is set. Otherwise, its 
> `maxRegulatingDown` and `maxRegulatingUp` values are ignored.

##### Physical limit defined on a remedial action group

The `maxRegulatingDown` and `maxRegulatingUp` values can also be defined, in the SSI profile, on a 
`RemedialActionGroup` to which the `CountertradeRemedialAction` is linked, in the RA profile, through a 
`RemedialActionDependency`:

```xml
<!-- RA Profile -->
<rdf:RDF>
    ...
    <nc:RemedialActionGroup rdf:ID="_remedial-action-group">
        <cim:IdentifiedObject.mRID>remedial-action-group</cim:IdentifiedObject.mRID>
        <cim:IdentifiedObject.name>Counter-trade group</cim:IdentifiedObject.name>
    </nc:RemedialActionGroup>
    <nc:RemedialActionDependency rdf:ID="_remedial-action-dependency">
        <nc:RemedialActionDependency.mRID>remedial-action-dependency</nc:RemedialActionDependency.mRID>
        <nc:RemedialActionDependency.normalEnabled>true</nc:RemedialActionDependency.normalEnabled>
        <nc:RemedialActionDependency.kind rdf:resource="http://entsoe.eu/ns/nc#RemedialActionDependencyKind.none"/>
        <nc:RemedialActionDependency.RemedialAction rdf:resource="#_remedial-action"/>
        <nc:RemedialActionDependency.DependingRemedialActionGroup rdf:resource="#_remedial-action-group"/>
    </nc:RemedialActionDependency>
    ...
</rdf:RDF>
```

```xml
<!-- SSI Profile -->
<rdf:RDF>
    ...
    <nc:RemedialActionGroup rdf:about="#_remedial-action-group">
        <nc:RemedialActionGroup.maxRegulatingUp>600</nc:RemedialActionGroup.maxRegulatingUp>
        <nc:RemedialActionGroup.maxRegulatingDown>1200</nc:RemedialActionGroup.maxRegulatingDown>
    </nc:RemedialActionGroup>
    ...
</rdf:RDF>
```

The group is handled as follows:

- the `RemedialActionDependency` is only considered if its `normalEnabled` field is set to `true` or missing (it can be 
  overridden by the `enabled` field of the SSI profile); otherwise the group is ignored for this remedial action;
- the group is only used to read the physical limit of the counter-trade range action: it is not imported as a network 
  action, and the counter-trade range action is not combined with the other remedial actions of the group;
- the values of the group apply to each counter-trade range action linked to it **individually**: if several 
  `CountertradeRemedialAction`s are linked to the same group, each of them gets the full `maxRegulatingDown` and 
  `maxRegulatingUp` of the group as its own physical limit (they do not share it);
- a group without `maxRegulatingDown` and `maxRegulatingUp` values in the SSI profile has no effect.

If the `CountertradeRemedialAction` defines at least one of `maxRegulatingDown` and `maxRegulatingUp` in the SSI profile, 
both values are read on the `CountertradeRemedialAction` (a missing one is not completed with the value of the group). 
Otherwise, both values are read on the group. If both the `CountertradeRemedialAction` and its group define values, 
they must be identical (a value defined on one side and missing on the other counts as different), otherwise the 
remedial action is not imported.

##### Bounds computation

Each bound is resolved independently, with the following order of priority:

1. the **physical limit** (`-maxRegulatingDown` for the lower bound, `maxRegulatingUp` for the upper bound), if provided;
2. otherwise, the **economic limit** (`minEconomicP` - `NP0` for the lower bound, `maxEconomicP` - `NP0` for the upper
   bound), if provided and if the initial net position is available;
3. otherwise, the `counter-trading-min-range` (resp. `counter-trading-max-range`) creation parameter, used as is. If
   this parameter is not set either, the remedial action is not imported.

The physical limit therefore always has priority over the economic limit, even if it is wider. The remedial action is
flagged as altered, with its import status detail giving the following messages (`{RA ID}`, `{area}`, `{X}`, `{Y}`,
`{E}` and `{D}` are replaced by the remedial action id, its area, the limit used, the economic limit, the initial net
position `NP0` and the creation parameter respectively; the lower bound messages are the same with `lower bound`,
`maxRegulatingDown`, `minEconomicP` and `counter-trading-min-range`):

| Case                                                                          | Message                                                                                                                                                                       |
|-------------------------------------------------------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Physical limit wider than the economic margin                                 | `CT RA {RA ID}: upper bound = {X} MW, from maxRegulatingUp. Exceeds the economic margin of {area} (maxEconomicP {Y} MW - NP {E} MW = {Y - E} MW).`                           |
| No physical limit, economic limit used                                        | `CT RA {RA ID}: upper bound = {Y - E} MW, from maxEconomicP ({Y} MW) and NP of {area} ({E} MW). maxRegulatingUp not provided.`                                               |
| Neither limit available, creation parameter used                              | `CT RA {RA ID}: upper bound = {D} MW, from counter-trading-max-range. maxRegulatingUp and maxEconomicP not provided.`                                                        |
| `maxEconomicP` provided but initial net position unavailable, parameter used  | `CT RA {RA ID}: upper bound = {D} MW, from counter-trading-max-range. maxRegulatingUp not provided, maxEconomicP unusable (NP of {area} unavailable).`                       |
| Initial net position unavailable, with at least one economic limit provided   | `CT RA {RA ID}: NP of {area} unavailable ({reason}). minEconomicP and maxEconomicP ignored.` (once per remedial action)                                                      |

If the resulting lower bound is greater than the upper bound (for instance if `minEconomicP` is greater than
`maxEconomicP` and no physical limit is provided), the remedial action is not imported.

Depending on where the physical limit is defined, four cases are possible ("SSI" stands for values defined on the
`CountertradeRemedialAction` in the SSI profile, "group" for values defined on its `RemedialActionGroup` in the SSI
profile):

| Case             | `maxRegulatingDown` / `maxRegulatingUp` used                                                                                             | Lower bound                                         | Upper bound                                      |
|------------------|------------------------------------------------------------------------------------------------------------------------------------------|-----------------------------------------------------|--------------------------------------------------|
| No SSI, no group | none                                                                                                                                     | `minEconomicP` - `NP0`                              | `maxEconomicP` - `NP0`                           |
| SSI, no group    | those of the `CountertradeRemedialAction`                                                                                                | -`maxRegulatingDown`                                | `maxRegulatingUp`                                |
| No SSI, group    | those of the `RemedialActionGroup`                                                                                                       | -`maxRegulatingDown`                                | `maxRegulatingUp`                                |
| SSI, group       | those of the `CountertradeRemedialAction`, which must be identical to those of the group (otherwise the remedial action is not imported) | -`maxRegulatingDown`                                | `maxRegulatingUp`                                |

In all four cases, the rules above (priority of the physical limit, fallback on the creation parameters, empty range)
apply. A bound for which the corresponding physical limit is missing falls back on the economic limit.

> For instance, with an initial net position of 2000 MW, `minEconomicP` = 500 and `maxEconomicP` = 3000, the economic
> limits are [500 - 2000, 3000 - 2000] = [-1500, 1000]:
>
> | Case             | Physical limit                                                     | Range         | Alteration messages                                                  |
> |------------------|--------------------------------------------------------------------|---------------|----------------------------------------------------------------------|
> | No SSI, no group | none                                                               | [-1500, 1000] | economic limit used for both bounds                                  |
> | SSI, no group    | SSI: `maxRegulatingDown` = 800, `maxRegulatingUp` = 1500           | [-800, 1500]  | the upper bound (1500) exceeds the economic margin (1000)            |
> | No SSI, group    | group: `maxRegulatingDown` = 1200, `maxRegulatingUp` = 600         | [-1200, 600]  | the lower bound (-1200) is within the economic margin: none          |
> | SSI, group       | SSI and group: `maxRegulatingDown` = 800, `maxRegulatingUp` = 1500 | [-800, 1500]  | the upper bound (1500) exceeds the economic margin (1000)            |
> | SSI, group       | SSI: 800 / 1500, group: 1200 / 600                                 | not imported  |                                                                      |

> For instance, with an initial net position of 500 MW, `minEconomicP` = -1000, `maxEconomicP` = 1000,
> `maxRegulatingDown` = 3000 and `maxRegulatingUp` = 2000, the economic limits are [-1000 - 500, 1000 - 500] =
> [-1500, 500] and the physical limits are [-3000, 2000]. The physical limits have priority, so the range of the
> counter-trade range action is [-3000, 2000], and two messages indicate that both bounds exceed the economic margin.

#### Area and connected areas

The [counter-trade range action](json.md#counter-trade-range-action) is an exchange between its area and one or more 
connected areas sharing a border with it.

The area is the country of the `BiddingZone`, whose EIC code is converted to a country code (for instance, 
`10YFR-RTE------C` gives `FR`). The remedial action is not imported if the `BiddingZone` is missing, does not contain a 
valid EIC code or does not correspond to a country.

The connected areas are all the areas sharing a border with the area in the network. No border range is defined on 
them, so the power exchanged with each connected area is not constrained.

> For instance, if France shares borders with Belgium, Germany and Spain in the network, a counter-trade remedial action 
> with the `BiddingZone` `10YFR-RTE------C` has `FR` as area and `BE`, `DE` and `ES` as connected areas.

> ⚠️ Currently, the area of a counter-trade remedial action must be a country: bidding zones that do not correspond to 
> a single country (e.g. DE-LU, or the Italian and Nordic bidding zones) are not supported.

### Usage Rules

#### OnInstant

By default, if no additional information is given, the remedial action is imported with an **onInstant usage rule**.

#### OnContingencyState

If the remedial action is linked to a contingency, its usage rule is no longer onInstant and is now
**onContingencyState**. This link is created with a `ContingencyWithRemedialAction` object that bounds together the
remedial action and the contingency.

```xml
<!-- RA Profile -->
<rdf:RDF>
    ...
    <nc:ContingencyWithRemedialAction rdf:ID="_contingency-with-remedial-action">
        <nc:ContingencyWithRemedialAction.mRID>contingency-with-remedial-action</nc:ContingencyWithRemedialAction.mRID>
        <nc:ContingencyWithRemedialAction.combinationConstraintKind
                rdf:resource="http://entsoe.eu/ns/nc#ElementCombinationConstraintKind.included"/>
        <nc:ContingencyWithRemedialAction.RemedialAction rdf:resource="#_remedial-action"/>
        <nc:ContingencyWithRemedialAction.Contingency rdf:resource="#_contingency"/>
        <nc:ContingencyWithRemedialAction.normalEnabled>true</nc:ContingencyWithRemedialAction.normalEnabled>
    </nc:ContingencyWithRemedialAction>
    ...
</rdf:RDF>
```

> **⛔ Illegal situations**
> - A preventive remedial action cannot be linked to a contingency.
> - If several links between the same remedial action and the same contingency exist, they will all be ignored to avoid any ambiguity.

#### OnConstraint

If the remedial action is linked to an assessed element (a CNEC), its usage rule is no longer onInstant and is now
**onConstraint**. This link is created with a `AssessedElementWithRemedialAction` object that bounds together the
assessed element and the contingency.

```xml
<!-- AE Profile -->
<rdf:RDF>
    ...
    <nc:AssessedElementWithRemedialAction rdf:ID="_assessed-element-with-remedial-action">
        <nc:AssessedElementWithRemedialAction.mRID>assessed-element-with-remedial-action
        </nc:AssessedElementWithRemedialAction.mRID>
        <nc:AssessedElementWithRemedialAction.combinationConstraintKind
                rdf:resource="http://entsoe.eu/ns/nc#ElementCombinationConstraintKind.included"/>
        <nc:AssessedElementWithRemedialAction.AssessedElement rdf:resource="#_assessed-element"/>
        <nc:AssessedElementWithRemedialAction.RemedialAction rdf:resource="#_remedial-action"/>
        <nc:AssessedElementWithRemedialAction.normalEnabled>true</nc:AssessedElementWithRemedialAction.normalEnabled>
    </nc:AssessedElementWithRemedialAction>
    ...
</rdf:RDF>
```

> - If several flow CNECs were created from the `AssessedElement`, an onConstraint usage rule is created for each as
    long as the instant of the flow CNEC occurs after the instant of the remedial action (except for ARAs for which only
    auto CNECs are supported)
> - If the `AssessedElement` is also linked to a `Contingency`, only the flow CNECs monitored after said contingency
    will be considered for the onConstraint usage rules (see previous bullet point)

## SSH (Steady State Hypothesis) profile

Files with the keyword `SSH` are used to override the values of the flow and voltage CNEC limits for a specific
scenario time: the importer matches the file's `md:Model.scenarioTime` against the import timestamp and, when they are
equal, replaces the read values with:

- `nc:CurrentLimit.value` (flow CNEC thresholds),
- `nc:VoltageLimit.value` (voltage CNEC thresholds).

An `nc:VoltageAngleLimit.value` override with the same semantics can also be provided in the **SSI** profile (validity
interval checked against the import timestamp).

## Limitations and unsupported elements

The following elements of the NCP are **not** imported by the NC CRAC importer. This list is not exhaustive: the
authoritative "read contract" is the SPARQL catalog of the module (`crac-io-nc/src/main/resources/nc.sparql`).

### Profiles not consumed

- Only the `AE`, `CO`, `ER`, `RA`, `SSI` and `SSH` profiles (plus the CGMES fallback described above) are queried.
- The `RAS` (Remedial Action Schedule), `SIS` (State Instruction Schedule), `AS` (Availability Schedule), `MA`,
  `PS`, `PSP`, `OR` and output profiles (`IAM`, `SAR`, `SM`, `GD`) are **not read**: their content in the zip has no
  effect on the created CRAC. In particular, the capacity calculation region EIC is provided in the
  [NC parameters extension](creation-parameters.md#nc-specific-parameters), not read from the MA profile.

### Contingencies

- `Contingency.normalProbability` (and its SSI override `probability`) is ignored.
- `ExceptionalContingency.kind` (`ContingencyConditionKind`) and `Contingency.SimulationEvents` are ignored.
- `ContingencyEquipment` with `contingentStatus = inService` is ignored (only `outOfService` is supported).

### CNECs

- `isCombinableWithRemedialAction` is not read (RA combination comes from `AssessedElementWithRemedialAction` links).
- `criticalElement`, `exclusionReason`, `isCriticalForCapacityCalculation` and the capacity-calculation margin
  attributes (`normalAppointedMargin`, `normalMaxFlow`, `normalScannedThresholdMargin`, validation adjustments and
  justifications, …) are ignored.
- Assessed elements defined on `Line`, `DCTieCorridor` or a power transfer corridor (instead of `ConductingEquipment`)
  are ignored, as is `BaseCaseCurrentLimit`.
- For the combination links (`AssessedElementWithContingency`, `AssessedElementWithRemedialAction`,
  `ContingencyWithRemedialAction`), only `ElementCombinationConstraintKind.included` is supported; any other kind is
  reported as an inconsistency and the link is ignored.

### Remedial actions

- Only `GridStateAlterationRemedialAction` with one of the four elementary action types is imported:
  `TopologyAction` (`Switch.open`), `TapPositionAction` (`TapChanger.step`), `RotatingMachineAction`
  (`RotatingMachine.p`)
  and `ShuntCompensatorModification` (`ShuntCompensator.sections`). Any other `PropertyReference` is rejected.
- The other 2.x remedial action types (`LoadAction`, `InServiceAction`, `ACDCConverterAction`, `PowerRemedialAction`,
  `RedispatchRemedialAction`, `CountertradeRemedialAction`, `BiddingZoneAction`, `StaticVarCompensatorAction`, …) are
  not supported.
- The scheme-based modelling of automatons is **not imported**: `RemedialActionScheme`, `Stage`, `StageTrigger`,
  `Gate`, `GateInputPin`, `Pin*`, `MeasurementCalculator` have no effect (curative automatons must be expressed with
  `kind = curative` + `isManual = false`, see above).
- `RelativeDirectionKind.upAndDown` is not supported.
- `GridStateAlteration.maximumPerDay`, `minimumActivation`, `timePerStage` (and the SSI
  `participationFactor` override) are ignored.
- `RemedialActionGroup`/`RemedialActionDependency` merge the depending actions into a single network action only when
  all dependencies share the same kind and usage rules; the `kind` of a dependency is checked for consistency but has
  no additional semantics (e.g. `exclusive` does not prevent the merge). Groups of PST range actions are not supported.
- `RemedialAction.AppointedToRegion` and `RemedialAction.impactThresholdMargin` / `penaltyFactor` are ignored.

### SSI overrides (supported list)

Only these SSI overrides are applied (the corresponding `normal*` field is replaced by the SSI value when the SSI file
keyword and validity interval match the import timestamp):

`Contingency.mustStudy`, `AssessedElement.enabled`, `AssessedElementWithContingency.enabled`,
`AssessedElementWithRemedialAction.enabled`, `ContingencyWithRemedialAction.enabled`,
`GridStateAlterationRemedialAction.available`, `GridStateAlteration.enabled`, `RangeConstraint.value`,
`RemedialActionScheme.armed`, `RemedialActionDependency.enabled`, `VoltageAngleLimit.value`.
All the other SSI attributes (margins, probabilities, `inService`, `participationFactor`, …) are ignored.

### Import robustness

- The importer detects NCP 2.5 vocabulary namespaces and reads the package as v2.5; if both v2.4 and v2.5 version signals
  are present, v2.5 takes precedence.
- The zip must contain at most 200 file entries and each entry at most 1 GB (hard limits in the importer);
  entries beyond those limits are silently skipped.
- A file whose `dcat:keyword` is not one of the supported keywords is treated as a CGMES file (see above).
- A file whose validity interval does not cover the import timestamp is removed from the import (business warning).
