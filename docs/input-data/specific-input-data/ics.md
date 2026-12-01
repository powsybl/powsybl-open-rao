# ICS

ICS data contains necessary data to define redispatching actions' specific constraints. ICS data are only used for 
[costly computations](../../algorithms/castor/linear-problem/time-coupled-constraints.md).

### Static

Static ICS data defines a remedial action's generator's static constraints:

| Name                                       | Details                                                                                                        |
|--------------------------------------------|----------------------------------------------------------------------------------------------------------------|
| RA RD ID                                   | Remedial action ID                                                                                             |
| TSO                                        | TSO location  ("CZ", "BE", "PL", "D2", ...).                                                                   |
| Preventive                                 | RA is applied before any contingency occurs (true/false)                                                       |
| Curative                                   | RA is applied after given contingency occurs (true/false)                                                      |
| Time From                                  |                                                                                                                |
| Time To                                    |                                                                                                                |
| Generator Name                             | RA's associated generator's name                                                                               |
| RD Description mode                        | One of two values possible: "NODE" or "GSK"                                                                    |
| UCT Node or GSK ID                         | Name of connection node or ID of GSK as specified in GSK ICS data                                              |
| Minimum Redispatch [MW]                    | Minimum amount of redispatch in MW.                                                                            |
| Fuel type                                  | Fuel type one of the following: "Coal", "Hydro(NonPS)", "Nuclear", "Oil", "PumpStorage", "PV", "Wing", "Other" |
| Minimum up-time [h]                        | Minimum uptime for RA RD in hours.                                                                             |
| Minimum down-time [h]                      | Minimum downtime for RA RD in hours.                                                                           |
| **Maximum positive power gradient [MW/h]** | Maximum positive power gradient for RA RD in MW/h.                                                             |
| **Maximum negative power gradient [MW/h]** | Maximum negative power gradient for RA RD in MW/h.                                                             |
| **Lead time [h]**                          | Lead time for activation of RA RD in h.                                                                        |
| **Lag time [h]**                           | Lag time for deactivation of RA RD in h.                                                                       |
| **Shutdown allowed**                       | To indicate if RA RD can be shutdown. One of two values possible: "TRUE", "FALSE".                             |
| **Startup allowed**                        | To indicate if RA RD can be started from standstill. One of two values possible: "TRUE", "FALSE".              |

### Series

This CSV defines a remedial action's generator's operating program P0, allowed undershoot/overshoot from P0 (RDP- and
RDP+, positive values), and the Pmin of redispatching (Pmin_RD). These values are defined as time series over 24 hours.

### GSK

| Name   | Details                                                                                  |
|--------|------------------------------------------------------------------------------------------|
| GSK ID | Unique identifier of GSK                                                                 |
| Node   | UCT code of the node described with 8 characters.                                        |
| Weight | Weight for GSK at respective node.  Sum of weights for all nodes in one GSK should be 1. |


## Read ICS data

```java
InputStream staticIcs = new FileInputStream("path/to/ics/static.csv");
InputStream seriesIcs = new FileInputStream("path/to/ics/series.csv");
InputStream gskIcs = new FileInputStream("path/to/ics/gsk.csv");
IcsData icsData = new IcsDataImporter.read(staticIcs, seriesIcs, gskIcs);
```

## ICS data to create TimeCoupledRaoInput

When the redispatching actions are imported using ICS data, for each action and each timestamp, the network is modified to add the missing generators
on the right bus and the crac is modified to add the redispatching actions (for more information see [below](#creating-redispatching-actions). 

![ICS Importer](../../_static/img/icsdata.png)_

```java
        Network network1 = LazyNetwork.of("networkPath");
        TemporalData<RaoInput> raoInputs = new TemporalDataImpl<>(
            Map.of(
                timestamp1, RaoInput.build(network1, crac1).build(),
                // other timestamps
            ));

        TimeCoupledRaoInput timeCoupledRaoInput = new TimeCoupledRaoInput(raoInputs, new TimeCoupledConstraints());
        IcsData icsData = IcsDataImporter.read(
            getClass().getResourceAsStream("/ics/static.csv"),
            getClass().getResourceAsStream("/ics/series.csv"),
            getClass().getResourceAsStream("/glsk/gsk.csv"),
            timestampsToRun);

        TimeCoupledRaoInput postIcsRaoInputs = icsData.processAllRedispatchingActions(timeCoupledRaoInput, costUp, costDown, exportDirectory);
        
        // Export Time-Coupled Constraints JSON
        OutputStream outputStream = Files.newOutputStream(Path.of(exportPath.concat("time-coupled-constraints.json")));
        JsonTimeCoupledConstraints.write(postIcsRaoInputs.getTimeCoupledConstraints(), outputStream);
        
        postIcsRaoInputs.getRaoInputs().getDataPerTimestamp().forEach( (timestamp, raoInput) -> {
            
            // Export network in JIIDM format with the added generators
            String networkPath = exportPath.concat("networks/").concat(timestamp.toString()).concat(".jiidm");
            raoInput.getNetwork().write("JIIDM", new Properties(), Path.of(networkPath));
            
            // Export CRAC in JSON format with the added redispatching actions
            OutputStream fileOutputStream = Files.newOutputStream(Path.of(exportPath.concat("cracs/").concat(timestamp.toString()).concat(".json")));
            raoInput.getCrac().write("JSON", fileOutputStream);
        });
        
```

## Creating redispatching actions

As redispatching actions are defined using injection range actions, the [guidelines](../crac/json.md#injection-range-action) still apply.

Additionally:
- Make sure that the active load and the generator active power are defined correctly in the network.
When using a UCTE network, for a given node in the network, two network elements are automatically created: a generator with ID `nodeCode + " _generator"` and a load with ID `nodeCode + " _load"`.
  For example, if you use the network element "FFR2AA1 _generator" make sure that the power associated with the node FFR2AA1 is defined in the 8th column in the ucte file (in the 6th column for loads). See the example below and [UCTE format definition](../../_static/pdf/UCTE-format.pdf).

You can find below a complete illustration:

UCTE Network
```
##ZFR
FFR1AA1  FR1          0 2 400.00 0.00000 0.00000 -1000.0 0.00000 9000.00 -9000.0 9000.00 -9000.0
FFR2AA1  FR2          0 2 400.00 0.00000 0.00000 700.000 0.00000 9000.00 -9000.0 9000.00 -9000.0
```

CRAC JSON

```json
"injectionRangeActions": [
    {
      "id": "redispatchingActionFR1FR2",
      "name": "redispatchingActionFR1FR2",
      "operator": "FR",
      "activationCost": 10.0,
      "variationCosts": {
        "up": 50.0,
        "down": 50.0
      },
      "onInstantUsageRules": [
        {
          "instant": "preventive",
          "usageMethod": "available"
        }
      ],
      "networkElementIdsAndKeys": {
        "FFR1AA1 _generator": 1.0,
        "FFR2AA1 _generator": -0.7
      },
      "ranges": [
        {
          "min": -1000.0,
          "max": 1000.0
        }
      ]
    }
]
```
In this case the initial active power of `FFR1AA1 _generator` is 1000 MW and  `FFR2AA1 _generator` -700 MW so
the initial setpoint of `redispatchingActionFR1FR2` is equal to $\frac{1000}{1}=\frac{-700}{-0.7}=1000$.
