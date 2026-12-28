Feature: 7.3: Hybrid CT Actions
  This feature covers preventive CT actions whose areas mix the two GLSK kinds in a single RAO, as on SWE: some areas follow a merit order, the others a proportional GLSK.
  An area given a merit order follows it; every other area keeps a proportional GLSK: the GLSK file's when the file lists the area, the default one otherwise.
  Each scenario checks one thing the others do not:
  7.3.1: the SWE layout FR - ES - PT with two merit-order areas; PT borders only ES and an area is never a transit for counter trading, so PT cannot help FR.
  7.3.2: the three GLSK sources in one RAO: a GLSK file for FR, the default proportional GLSK for BE (no file provided), a merit order for ES.
  7.3.3: saturation on the merit-order side: a tranche cut by its generator's Pmin, next to a proportional saturation in the other area.


  @rao @counter-trading @default-glsk
  Scenario: 7.3.1: SWE-like chain, an area is never a transit for counter trading
  Covers: the SWE layout: FR - ES - PT in a chain, FR proportional, ES and PT in merit order; PT borders only ES.
  GLSK: FR generated automatically (no GLSK file, weights 600 / 400), ES and PT in merit order.
  Situation: FR exports 1000 MW to ES over 2 lines of 600 MW, so an N-1 needs FR down by 400 MW.
  ES costs 10/MW but its range is +/-300 MW; PT (30/MW) could cover the rest but would have to go through ES,
  and an area cannot be used as an intermediate by counter trading, so only 300 MW are traded and the RAO stays unsecured.
  ES moves ES1_b fully (+200) then ES1_a (+100), where its proportional GLSK would give 480 / 320; PT is untouched.
    Given network file is "counter-trading/3Areas_SWE_FR2_ES2_PT2.xiidm"
    Given crac file is "counter-trading/crac-3-areas-swe.json"
    Given configuration file is "counter-trading/rao-parameters-ct.json"
    Given merit order glsk for area "ES" is:
      | direction | generator | minP | maxP |
      | up        | ES1_b     | 200  | 400  |
      | up        | ES1_a     | 300  | 500  |
    Given merit order glsk for area "PT" is:
      | direction | generator | minP | maxP |
      | up        | PT1_b     | 300  | 500  |
      | up        | PT1_a     | 300  | 500  |
    When I launch rao at "2021-04-30 22:30"
    Then the execution details should be "The RAO only went through first preventive"
    Then its security status should be "UNSECURED"
    Then the worst margin is -100 MW
    Then the generator "FR1_a" should have a targetP of 420 MW after PRA
    Then the generator "FR1_b" should have a targetP of 280 MW after PRA
    Then the generator "ES1_a" should have a targetP of 400 MW after PRA
    Then the generator "ES1_b" should have a targetP of 400 MW after PRA
    Then the generator "PT1_a" should have a targetP of 300 MW after PRA
    Then the generator "PT1_b" should have a targetP of 300 MW after PRA
    Then the setpoint of RangeAction "counterTradingAction_FR" should be -300 MW in preventive
    Then the setpoint of RangeAction "counterTradingAction_ES" should be 300 MW in preventive
    Then the remedial action "counterTradingAction_PT" is not used in preventive
    Then the value of the objective function after PRA should be 118020.0

  @rao @counter-trading @glsk-file
  Scenario: 7.3.2: A GLSK file, a default proportional GLSK and a merit order in the same RAO
    Covers: an area missing from the GLSK file gets the default proportional GLSK (a warning is logged), next to a file area and a merit-order area.
    GLSK: file for FR only, BE missing from the file so generated automatically, ES in merit order.
    Situation: same case as 7.1.3; each area has a single generator, so the dispatch matches 7.1.3 whatever its GLSK kind.
    BE and FR exchange 400 MW, ES and FR 350 MW; ES goes down along its single downward tranche.
    Given network file is "counter-trading/3Nodes.uct"
    Given crac file is "counter-trading/crac-3-nodes.json"
    Given configuration file is "counter-trading/rao-parameters-ct.json"
    Given ucte glsk file is "counter-trading/glsk_3nodes_fr.xml"
    Given merit order glsk for area "ES" is:
      | direction | generator          | minP | maxP |
      | down      | EES1AA1 _generator | 0    | 800  |
    When I launch rao at "2021-04-30 22:30"
    Then the execution details should be "The RAO only went through first preventive"
    Then its security status should be "SECURED"
    Then the remedial action "counterTradingAction_FR" is used in preventive
    Then the remedial action "counterTradingAction_BE" is used in preventive
    Then the remedial action "counterTradingAction_ES" is used in preventive
    Then the generator "FFR1AA1 _generator" should have a targetP of -1050 MW after PRA
    Then the generator "BBE1AA1 _generator" should have a targetP of 600 MW after PRA
    Then the generator "EES1AA1 _generator" should have a targetP of 450 MW after PRA
    Then the value of the objective function after PRA should be 75020.0

  @rao @counter-trading @default-glsk
  Scenario: 7.3.3: Saturation on both sides, a merit-order tranche cut by Pmin in FR and a proportional saturation in BE
    Covers: a merit-order tranche reduced to the generator's network limits, together with a proportional saturation in the other area.
    GLSK: FR in merit order, BE generated automatically (no GLSK file).
    Situation: FR must produce 400 MW less and BE 400 MW more. The first FR tranche FR1_c [0, 100] is cut to [90, 100] by its Pmin,
    so FR1_c gives 10 MW and FR1_a the remaining 390 MW; FR1_b is in no tranche. BE1_b (weight 1/3) can only go up by 10 MW, so BE1_a takes the rest.
    Given network file is "counter-trading/2Nodes_FR3Generators_down_BE2Generators_up.xiidm"
    Given crac file is "counter-trading/crac-2-nodes.json"
    Given configuration file is "counter-trading/rao-parameters-ct.json"
    Given merit order glsk for area "FR" is:
      | direction | generator | minP | maxP |
      | down      | FR1_c     | 0    | 100  |
      | down      | FR1_a     | 0    | 600  |
    When I launch rao at "2021-04-30 22:30"
    Then the execution details should be "The RAO only went through first preventive"
    Then the worst margin is 0 MW
    Then the generator "FR1_a" should have a targetP of 210 MW after PRA
    Then the generator "FR1_b" should have a targetP of 300 MW after PRA
    Then the generator "FR1_c" should have a targetP of 90 MW after PRA
    Then the generator "BE1_a" should have a targetP of 790 MW after PRA
    Then the generator "BE1_b" should have a targetP of 210 MW after PRA
    Then the setpoint of RangeAction "counterTradingActionFR" should be -400 MW in preventive
    Then the setpoint of RangeAction "counterTradingActionBE" should be 400 MW in preventive
    Then the value of the objective function after PRA should be 20010.0
