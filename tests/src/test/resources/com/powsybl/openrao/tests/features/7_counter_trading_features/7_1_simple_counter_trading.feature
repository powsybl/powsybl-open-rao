Feature: 7.1: Simple CT Actions
  This features covers preventive CT Actions defined per area (proportional GLSK).
  7.1.1 to 7.1.9: nominal cases on 2 and 3 areas, with and without generator saturation.
  7.1.10 to 7.1.26: robustness and edge cases (multi-area, generators, GLSK, CRAC definition, other remedial actions).
  7.1.27 to 7.1.30: CT combined with a PST, an HVDC and an injection range action, and with a second preventive RAO.
  Reading the expected values:
  - a positive CT setpoint means the area produces more, a negative one that it produces less;
  - CT cost = activation cost + variation cost (up or down) x |setpoint|;
  - an N-1 on one of two parallel lines puts the whole exchange on the remaining line;
  - @default-glsk: no GLSK file, each area gets the default GLSK: its connected generators weighted by |targetP| (a warning is logged);
  - @glsk-file: a GLSK file sets the weights under test, through "ucte glsk file is" ("counterTrade glsk file is" is not read by CT yet).

  @rao @counter-trading
  Scenario: 7.1.1: Preventive search tree RAO REDISPATCH
    Covers: reference case with a redispatching (injection) remedial action instead of CT, on 2 nodes.
    Situation: one overloaded border, a redispatching action available on an FR generator, preventive only.
    Given network file is "counter-trading/2Nodes.uct"
    Given crac file is "counter-trading/crac-2-nodes-redispatch.json"
    Given configuration file is "counter-trading/rao-parameters-ct.json"
    When I launch rao at "2021-04-30 22:30"
    Then the execution details should be "The RAO only went through first preventive"
    Then its security status should be "SECURED"
    Then the remedial action "redispatchingActionFR1" is used in preventive
    Then the value of the objective function after PRA should be 20010.0
    Then the worst margin is 0 MW

  @rao @counter-trading @default-glsk
  Scenario: 7.1.2: Preventive search tree RAO with 2 areas of 1 node
    Covers: CT actions on 2 areas (FR, BE), each with a single node, proportional GLSK.
    GLSK: generated automatically (no GLSK file).
    Situation: the same overload as 7.1.1, now solved by counter trading instead of redispatch.
    Given network file is "counter-trading/2Nodes.uct"
    Given crac file is "counter-trading/crac-2-nodes.json"
    Given configuration file is "counter-trading/rao-parameters-ct.json"
    When I launch rao at "2021-04-30 22:30"
    Then the execution details should be "The RAO only went through first preventive"
    Then its security status should be "SECURED"
    Then the remedial action "counterTradingActionFR" is used in preventive
    Then the remedial action "counterTradingActionBE" is used in preventive
    Then the value of the objective function after PRA should be 20010.0

  @rao @counter-trading @default-glsk
  Scenario: 7.1.3: Preventive search tree RAO with 3 areas of 1 node
    Covers: CT actions on 3 areas, each with a single node, proportional GLSK.
    GLSK: generated automatically (no GLSK file).
    Situation: one overload on each border, the two CT actions must be used.
    Given network file is "counter-trading/3Nodes.uct"
    Given crac file is "counter-trading/crac-3-nodes.json"
    Given configuration file is "counter-trading/rao-parameters-ct.json"
    When I launch rao at "2021-04-30 22:30"
    Then the execution details should be "The RAO only went through first preventive"
    Then its security status should be "SECURED"
    Then the remedial action "counterTradingAction_FR" is used in preventive
    Then the remedial action "counterTradingAction_BE" is used in preventive
    Then the remedial action "counterTradingAction_ES" is used in preventive
    Then the generator "FFR1AA1 _generator" should have a targetP of -1050 MW after PRA
    Then the generator "BBE1AA1 _generator" should have a targetP of 600 MW after PRA
    Then the generator "EES1AA1 _generator" should have a targetP of 450 MW after PRA

  @rao @counter-trading @glsk-file
  Scenario: 7.1.4: Preventive search tree RAO with 2 areas and 2 generators in an area
    Covers: CT on an area with two generators (FFR1, FFR2) and a second area with one node (BE).
    GLSK: file, FFR1/FFR2 = 0.7/0.3 (see 7.1.5).
    Situation: the same 400 MW exchange as 7.1.2, but FR's reduction must be split between two generators.
    Given network file is "counter-trading/2NodesFR1NodeBE.uct"
    Given crac file is "counter-trading/crac-2-nodes-fr-1-node-be.json"
    Given configuration file is "counter-trading/rao-parameters-ct.json"
    Given ucte glsk file is "counter-trading/glsk_2nodes_fr_1node_be.xml"
    When I launch rao at "2021-04-30 22:30"
    Then the execution details should be "The RAO only went through first preventive"
    Then its security status should be "SECURED"
    Then the remedial action "counterTradingActionFR" is used in preventive
    Then the remedial action "counterTradingActionBE" is used in preventive
    Then the generator "FFR1AA1 _generator" should have a targetP of approximately 220 MW after PRA
    Then the generator "FFR2AA1 _generator" should have a targetP of approximately 380 MW after PRA
    Then the value of the objective function after PRA should be 20010.0

  @rao @counter-trading @default-glsk
  Scenario: 7.1.5: Preventive search tree RAO with 2 areas and 2 generators in an area with equal proportions
    Covers: 7.1.4 without its GLSK file: FFR1 and FFR2 have the same targetP (500 MW).
    GLSK: generated automatically (no GLSK file).
    Situation: the FR setpoint is split 0.5/0.5 instead of the 0.7/0.3 of 7.1.4's file.
    Given network file is "counter-trading/2NodesFR1NodeBE.uct"
    Given crac file is "counter-trading/crac-2-nodes-fr-1-node-be.json"
    Given configuration file is "counter-trading/rao-parameters-ct.json"
    When I launch rao at "2021-04-30 22:30"
    Then the execution details should be "The RAO only went through first preventive"
    Then its security status should be "SECURED"
    Then the remedial action "counterTradingActionFR" is used in preventive
    Then the remedial action "counterTradingActionBE" is used in preventive
    Then the generator "FFR1AA1 _generator" should have a targetP of 300 MW after PRA
    Then the generator "FFR2AA1 _generator" should have a targetP of 300 MW after PRA
    Then the value of the objective function after PRA should be 20010.0


  @rao @counter-trading @default-glsk
  Scenario: 7.1.6: Preventive search tree RAO with 2 areas and 2 generators in an area with different proportions
    Covers: same as 7.1.5, with initial targetP 700/300, so the FR setpoint is split 0.7/0.3.
    GLSK: generated automatically (no GLSK file).
    Situation: FFR1's weight is larger than FFR2's, so it must carry a larger share of the FR setpoint.
    Given network file is "counter-trading/2NodesFR1NodeBE_differentProportions.uct"
    Given crac file is "counter-trading/crac-2-nodes-fr-1-node-be.json"
    Given configuration file is "counter-trading/rao-parameters-ct.json"
    When I launch rao at "2021-04-30 22:30"
    Then the execution details should be "The RAO only went through first preventive"
    Then its security status should be "SECURED"
    Then the remedial action "counterTradingActionFR" is used in preventive
    Then the remedial action "counterTradingActionBE" is used in preventive
    Then the generator "FFR1AA1 _generator" should have a targetP of approximately 420 MW after PRA
    Then the generator "FFR2AA1 _generator" should have a targetP of approximately 180 MW after PRA
    Then the value of the objective function after PRA should be 20010.0

  @rao @counter-trading @glsk-file
  Scenario: 7.1.7: Preventive search tree RAO with 2 areas and 2 generators in an area, one of them reaches saturation
    Covers: saturation of one FR generator at its lower limit, with the GLSK split of 7.1.4.
    GLSK: file, 0.7/0.3.
    Situation: FFR2 would have to go down to 0 MW or below to follow its GLSK share, which is not allowed.
    Given network file is "counter-trading/2NodesFR1NodeBE_saturationFR2.uct"
    Given crac file is "counter-trading/crac-2-nodes-fr-1-node-be.json"
    Given configuration file is "counter-trading/rao-parameters-ct.json"
    Given ucte glsk file is "counter-trading/glsk_2nodes_fr_1node_be.xml"
    When I launch rao at "2021-04-30 22:30"
    Then the execution details should be "The RAO only went through first preventive"
    Then its security status should be "SECURED"
    Then the remedial action "counterTradingActionFR" is used in preventive
    Then the remedial action "counterTradingActionBE" is used in preventive
    Then the generator "FFR1AA1 _generator" should have a targetP of 600 MW after PRA
    Then the generator "FFR2AA1 _generator" should have a targetP of 0 MW after PRA
    Then the value of the objective function after PRA should be 20010.0


  @rao @counter-trading @default-glsk
  Scenario: 7.1.8: Preventive search tree RAO with 2 areas and 2 generators in an area, one of them reaches saturation
    Covers: saturation of FFR1 at its minimum generation (350 MW), with the even split of 7.1.5.
    GLSK: generated automatically (no GLSK file).
    Situation: FFR1's half of the 400 MW would bring it to 300 MW, below its 350 MW minimum, so FFR2 takes the rest.
    Given network file is "counter-trading/2NodesFR1NodeBE_saturationFR2_0.uct"
    Given crac file is "counter-trading/crac-2-nodes-fr-1-node-be.json"
    Given configuration file is "counter-trading/rao-parameters-ct.json"
    When I launch rao at "2021-04-30 22:30"
    Then the execution details should be "The RAO only went through first preventive"
    Then its security status should be "SECURED"
    Then the remedial action "counterTradingActionFR" is used in preventive
    Then the remedial action "counterTradingActionBE" is used in preventive
    Then the generator "FFR1AA1 _generator" should have a targetP of approximately 350 MW after PRA
    Then the generator "FFR2AA1 _generator" should have a targetP of approximately 250 MW after PRA
    Then the value of the objective function after PRA should be 20010.0

  @rao @counter-trading @default-glsk
  Scenario: 7.1.9: CT action on one area only, its neighbour has none
    Covers: a CT action defined on FR only, with no counterpart on BE.
    GLSK: generated automatically (no GLSK file).
    Situation: the 2-node overload of 7.1.2, with only FR having a CT action (1 iteration).
    Given network file is "counter-trading/2Nodes.uct"
    Given crac file is "counter-trading/crac-2-nodes-fr-only.json"
    Given configuration file is "counter-trading/rao-parameters-ct-1-iteration.json"
    When I launch rao at "2021-04-30 22:30"
    Then the remedial action "counterTradingActionFR" is not used in preventive
    Then its security status should be "UNSECURED"

  @rao @counter-trading @default-glsk
  Scenario: 7.1.10: Two areas exchange through a third area which has no CT action
    Covers: exchange between BE and ES on 3 areas, where FR (in between) has no CT action.
    GLSK: generated automatically (no GLSK file).
    Situation: 400 MW must come from ES to BE, but the path would cross FR.
    Given network file is "counter-trading/3Nodes.uct"
    Given crac file is "counter-trading/crac-3-nodes-no-ct-fr.json"
    Given configuration file is "counter-trading/rao-parameters-ct.json"
    When I launch rao at "2021-04-30 22:30"
    Then the remedial action "counterTradingAction_BE" is not used in preventive
    Then the remedial action "counterTradingAction_ES" is not used in preventive
    Then its security status should be "UNSECURED"

  @rao @counter-trading @default-glsk
  Scenario: 7.1.11: A border area without CT action is left untouched
    Covers: 3 areas where ES has no CT action; FR is the only counterpart of BE.
    GLSK: generated automatically (no GLSK file).
    Situation: BE needs 400 MW of counter trading, ES keeps producing its initial 800 MW.
    Given network file is "counter-trading/3Nodes.uct"
    Given crac file is "counter-trading/crac-3-nodes-no-ct-es.json"
    Given configuration file is "counter-trading/rao-parameters-ct.json"
    When I launch rao at "2021-04-30 22:30"
    Then its security status should be "SECURED"
    Then the generator "FFR1AA1 _generator" should have a targetP of -1400 MW after PRA
    Then the generator "BBE1AA1 _generator" should have a targetP of 600 MW after PRA
    Then the generator "EES1AA1 _generator" should have a targetP of 800 MW after PRA
    Then the setpoint of RangeAction "counterTradingAction_FR" should be 400 MW in preventive
    Then the setpoint of RangeAction "counterTradingAction_BE" should be -400 MW in preventive
    Then the value of the objective function after PRA should be 20015.0

  @rao @counter-trading @default-glsk
  Scenario: 7.1.12: The initial exchanges cannot be increased
    Covers: A solution which would increase the exchanges on a border is not accepted although less costly.
    GLSK: generated automatically (no GLSK file).
    Situation: BE needs 400 MW; ES costs 10/MW but its range is +/-100 MW; FR costs 50/MW with a wider range.
    The cheapest solution would activate CT on both borders, but it would increase the initial exchange on ES-FR.
    Exchange in ES-FR border cannot be increased, so the only CT is between FR and BE.
    Given network file is "counter-trading/3Nodes_ES-not-overloaded.uct"
    Given crac file is "counter-trading/crac-3-nodes-es-cheap-limited.json"
    Given configuration file is "counter-trading/rao-parameters-ct.json"
    When I launch rao at "2021-04-30 22:30"
    Then its security status should be "SECURED"
    Then the generator "FFR1AA1 _generator" should have a targetP of -1400 MW after PRA
    Then the generator "BBE1AA1 _generator" should have a targetP of 600 MW after PRA
    Then the generator "EES1AA1 _generator" should have a targetP of 800 MW after PRA
    Then the setpoint of RangeAction "counterTradingAction_BE" should be -400 MW in preventive
    Then the setpoint of RangeAction "counterTradingAction_ES" should be 0 MW in preventive
    Then the setpoint of RangeAction "counterTradingAction_FR" should be 400 MW in preventive
    Then the value of the objective function after PRA should be 40015.0

  @rao @counter-trading @default-glsk
  Scenario: 7.1.13: The cheapest counterpart is used up to its range
    Covers: similar to 7.1.12, but the cheapest CT in ES can be used, since there is an initial exchange ES - FR
    which can be reduced with CT to reduce the overload in the border FR-BE at the lowest cost.
    GLSK: generated automatically (no GLSK file).
    Situation: ES can add up to 100 MW of its 100 MW range.
    Given network file is "counter-trading/3Nodes_ES-negative-production.uct"
    Given crac file is "counter-trading/crac-3-nodes-es-cheap-limited.json"
    Given configuration file is "counter-trading/rao-parameters-ct.json"
    When I launch rao at "2021-04-30 22:30"
    Then its security status should be "SECURED"
    Then the generator "FFR1AA1 _generator" should have a targetP of -600 MW after PRA
    Then the generator "BBE1AA1 _generator" should have a targetP of 600 MW after PRA
    Then the generator "EES1AA1 _generator" should have a targetP of 0 MW after PRA
    Then the setpoint of RangeAction "counterTradingAction_BE" should be -400 MW in preventive
    Then the setpoint of RangeAction "counterTradingAction_ES" should be 100 MW in preventive
    Then the setpoint of RangeAction "counterTradingAction_FR" should be 300 MW in preventive
    Then the value of the objective function after PRA should be 36020.0


  @rao @counter-trading @default-glsk
  Scenario: 7.1.14: Three areas connected in a triangle
    Covers: 3 areas with an extra BE-ES line (x = 25), so the border exchanges form a loop.
    GLSK: generated automatically (no GLSK file).
    Situation: after an N-1, the remaining FR-BE line carries 3/4 of BE's production and 1/8 of ES's, symmetrically for FR-ES.
    Given network file is "counter-trading/3Nodes_triangle.uct"
    Given crac file is "counter-trading/crac-3-nodes.json"
    Given configuration file is "counter-trading/rao-parameters-ct.json"
    When I launch rao at "2021-04-30 22:30"
    Then the worst margin is 0 MW
    Then the generator "FFR1AA1 _generator" should have a targetP of -1200 MW after PRA
    Then the generator "BBE1AA1 _generator" should have a targetP of 720 MW after PRA
    Then the generator "EES1AA1 _generator" should have a targetP of 480 MW after PRA
    Then the setpoint of RangeAction "counterTradingAction_FR" should be 600 MW in preventive
    Then the setpoint of RangeAction "counterTradingAction_BE" should be -280 MW in preventive
    Then the setpoint of RangeAction "counterTradingAction_ES" should be -320 MW in preventive
    Then the value of the objective function after PRA should be 60020.0

  @rao @counter-trading @default-glsk
  Scenario: 7.1.15: Proportional GLSK on an area with special generators
    Covers: the default GLSK on FR with four special generators, one per edge case.
    GLSK: generated automatically (no GLSK file).
    Situation: FR must produce 400 MW less. FR1_disconnected is left out of the GLSK; FR1_zero has targetP 0; FR1_fixed has Pmin = Pmax.
    Given network file is "counter-trading/2Nodes_FRSeveralGenerators.xiidm"
    Given crac file is "counter-trading/crac-2-nodes.json"
    Given configuration file is "counter-trading/rao-parameters-ct.json"
    When I launch rao at "2021-04-30 22:30"
    Then its security status should be "SECURED"
    Then the generator "FR1_big" should have a targetP of approximately 300 MW after PRA
    Then the generator "FR1_small" should have a targetP of approximately 100 MW after PRA
    Then the generator "FR1_zero" should have a targetP of approximately 0 MW after PRA
    Then the generator "FR1_fixed" should have a targetP of approximately 200 MW after PRA
    Then the generator "FR1_disconnected" should have a targetP of 300 MW after PRA
    Then the generator "BBE1AA1 _generator" should have a targetP of -600 MW after PRA
    Then the value of the objective function after PRA should be 20010.0

  @rao @counter-trading @glsk-file
  Scenario: 7.1.16: GLSK referring to a node absent from the network
    Covers: a GLSK file that lists a node (FFR9AA1) which does not exist in the network.
    GLSK: file, with an extra node unknown to the network.
    Situation: same case as 7.1.4 with the extra unknown node in the GLSK.
    Given network file is "counter-trading/2NodesFR1NodeBE.uct"
    Given crac file is "counter-trading/crac-2-nodes-fr-1-node-be.json"
    Given configuration file is "counter-trading/rao-parameters-ct.json"
    Given ucte glsk file is "counter-trading/glsk_2nodes_fr_1node_be_unknownNode.xml"
    When I launch rao at "2021-04-30 22:30"
    Then its security status should be "SECURED"
    Then the generator "FFR1AA1 _generator" should have a targetP of approximately 220 MW after PRA
    Then the generator "FFR2AA1 _generator" should have a targetP of approximately 380 MW after PRA
    Then the value of the objective function after PRA should be 20010.0

  @rao @counter-trading @default-glsk
  Scenario: 7.1.17: CT range too small in the needed direction
    Covers: a CT range that is too narrow in the direction needed to relieve the overload.
    GLSK: generated automatically (no GLSK file).
    Situation: 400 MW are needed, but FR's range is [-200, 1000], so FR can only go down by 200 MW.
    Given network file is "counter-trading/2Nodes.uct"
    Given crac file is "counter-trading/crac-2-nodes-fr-range-too-small.json"
    Given configuration file is "counter-trading/rao-parameters-ct.json"
    When I launch rao at "2021-04-30 22:30"
    Then its security status should be "UNSECURED"
    Then the worst margin is -200 MW
    Then the generator "FFR1AA1 _generator" should have a targetP of 800 MW after PRA
    Then the generator "BBE1AA1 _generator" should have a targetP of -800 MW after PRA
    Then the setpoint of RangeAction "counterTradingActionFR" should be -200 MW in preventive
    Then the setpoint of RangeAction "counterTradingActionBE" should be 200 MW in preventive

  @rao @counter-trading @default-glsk
  Scenario: 7.1.18: CT range relative to the initial network
    Covers: a CT range defined relative to the initial network, with no initialNetPosition given.
    GLSK: generated automatically (no GLSK file).
    Situation: the relative range is +/-300 MW, and the overload needs 400 MW.
    Given network file is "counter-trading/2Nodes.uct"
    Given crac file is "counter-trading/crac-2-nodes-relative-range.json"
    Given configuration file is "counter-trading/rao-parameters-ct.json"
    When I launch rao at "2021-04-30 22:30"
    Then its security status should be "UNSECURED"
    Then the worst margin is -100 MW
    Then the generator "FFR1AA1 _generator" should have a targetP of 700 MW after PRA
    Then the generator "BBE1AA1 _generator" should have a targetP of -700 MW after PRA
    Then the setpoint of RangeAction "counterTradingActionFR" should be -300 MW in preventive
    Then the setpoint of RangeAction "counterTradingActionBE" should be 300 MW in preventive
    Then the value of the objective function after PRA should be 115010.0

  @rao @counter-trading @default-glsk
  Scenario: 7.1.19: CT combined with a topological action
    Covers: a topological remedial action (closing line 3, cost 100) combined with CT.
    GLSK: generated automatically (no GLSK file).
    Situation: closing line 3 leaves 3/4 of the exchange on the remaining line after an N-1, so the limit becomes 800 MW.
    Given network file is "counter-trading/2Nodes_openLine3.uct"
    Given crac file is "counter-trading/crac-2-nodes-ct-and-topo.json"
    Given configuration file is "counter-trading/rao-parameters-ct.json"
    When I launch rao at "2021-04-30 22:30"
    Then its security status should be "SECURED"
    Then the remedial action "closeLine3" is used in preventive
    Then the generator "FFR1AA1 _generator" should have a targetP of 800 MW after PRA
    Then the generator "BBE1AA1 _generator" should have a targetP of -800 MW after PRA
    Then the setpoint of RangeAction "counterTradingActionFR" should be -200 MW in preventive
    Then the setpoint of RangeAction "counterTradingActionBE" should be 200 MW in preventive
    Then the value of the objective function after PRA should be 10110.0

  @rao @counter-trading @default-glsk
  Scenario: 7.1.20: CT with the MAX_MIN_MARGIN objective
    Covers: CT under the MAX_MIN_MARGIN objective, where costs are ignored.
    GLSK: generated automatically (no GLSK file).
    Situation: the 2-node overload of 7.1.2, with the margin as the only criterion.
    Given network file is "counter-trading/2Nodes.uct"
    Given crac file is "counter-trading/crac-2-nodes.json"
    Given configuration file is "counter-trading/rao-parameters-ct-max-min-margin.json"
    When I launch rao at "2021-04-30 22:30"
    Then its security status should be "SECURED"
    Then the generator "FFR1AA1 _generator" should have a targetP of 0 MW after PRA
    Then the generator "BBE1AA1 _generator" should have a targetP of 0 MW after PRA
    Then the setpoint of RangeAction "counterTradingActionFR" should be -1000 MW in preventive
    Then the setpoint of RangeAction "counterTradingActionBE" should be 1000 MW in preventive

  @rao @counter-trading @default-glsk
  Scenario: 7.1.21: Downward saturation of one generator, the two others keep their 2:1 proportion
    Covers: downward saturation of one FR generator among three, with a 2:1 ratio between the two others.
    GLSK: generated automatically (no GLSK file).
    Situation: FR must go down by 400 MW; one of the three generators hits its lower limit.
    Given network file is "counter-trading/2Nodes_FR3Generators_down.xiidm"
    Given crac file is "counter-trading/crac-2-nodes.json"
    Given configuration file is "counter-trading/rao-parameters-ct.json"
    When I launch rao at "2021-04-30 22:30"
    Then the worst margin is 0 MW
    Then the generator "FR1_a" should have a targetP of 340 MW after PRA
    Then the generator "FR1_b" should have a targetP of 170 MW after PRA
    Then the generator "FR1_c" should have a targetP of 90 MW after PRA
    Then the generator "BBE1AA1 _generator" should have a targetP of -600 MW after PRA
    Then the setpoint of RangeAction "counterTradingActionFR" should be -400 MW in preventive
    Then the setpoint of RangeAction "counterTradingActionBE" should be 400 MW in preventive
    Then the value of the objective function after PRA should be 20010.0

  @rao @counter-trading @default-glsk
  Scenario: 7.1.22: The whole area saturates downwards before reaching its range
    Covers: the whole FR area saturating downwards before the CT range is reached.
    GLSK: generated automatically (no GLSK file).
    Situation: FR generators can only go down by 200 + 80 + 20 = 300 MW, while 400 MW are needed.
    Given network file is "counter-trading/2Nodes_FR3Generators_down_areaSaturated.xiidm"
    Given crac file is "counter-trading/crac-2-nodes.json"
    Given configuration file is "counter-trading/rao-parameters-ct.json"
    When I launch rao at "2021-04-30 22:30"
    Then its security status should be "UNSECURED"
    Then the worst margin is -100 MW
    Then the generator "FR1_a" should have a targetP of 400 MW after PRA
    Then the generator "FR1_b" should have a targetP of 220 MW after PRA
    Then the generator "FR1_c" should have a targetP of 80 MW after PRA
    Then the generator "BBE1AA1 _generator" should have a targetP of -700 MW after PRA
    Then the setpoint of RangeAction "counterTradingActionFR" should be -300 MW in preventive
    Then the setpoint of RangeAction "counterTradingActionBE" should be 300 MW in preventive
    Then the value of the objective function after PRA should be 115010.0

  @rao @counter-trading @default-glsk
  Scenario: 7.1.23: Upward saturation of one generator
    Covers: upward saturation of one FR generator, and a generator at its Pmin that must still be able to go up.
    GLSK: generated automatically (no GLSK file).
    Situation: FR imports 1000 MW from BE and consumes 2000 MW, so FR must produce 400 MW more. FR1_c can only go up by 10 MW; FR1_a is at its Pmin.
    Given network file is "counter-trading/2Nodes_FR3Generators_up.xiidm"
    Given crac file is "counter-trading/crac-2-nodes.json"
    Given configuration file is "counter-trading/rao-parameters-ct.json"
    When I launch rao at "2021-04-30 22:30"
    Then the worst margin is 0 MW
    Then the generator "FR1_a" should have a targetP of 860 MW after PRA
    Then the generator "FR1_b" should have a targetP of 430 MW after PRA
    Then the generator "FR1_c" should have a targetP of 110 MW after PRA
    Then the generator "BBE1AA1 _generator" should have a targetP of 600 MW after PRA
    Then the setpoint of RangeAction "counterTradingActionFR" should be 400 MW in preventive
    Then the setpoint of RangeAction "counterTradingActionBE" should be -400 MW in preventive
    Then the value of the objective function after PRA should be 20010.0

  @rao @counter-trading @default-glsk
  Scenario: 7.1.24: The cheapest counterpart saturates at its Pmin before reaching its range, mirror of 7.1.13
    Covers: mirror of 7.1.13 with reversed flows and also the cheapest counterpart is limited by its Pmin.
    GLSK: generated automatically (no GLSK file).
    Situation: FR produces 900 MW, BE imports 1000 MW and ES produces 100 MW; BE must produce 400 MW more. ES is the cheapest (range +/-100 MW) but its Pmin is 50 MW.
    Given network file is "counter-trading/3Nodes-ES-not-overloaded-reversed.uct"
    Given crac file is "counter-trading/crac-3-nodes-es-cheap-limited.json"
    Given configuration file is "counter-trading/rao-parameters-ct.json"
    When I launch rao at "2021-04-30 22:30"
    Then the worst margin is 0 MW
    Then the generator "FFR1AA1 _generator" should have a targetP of 550 MW after PRA
    Then the generator "BBE1AA1 _generator" should have a targetP of -600 MW after PRA
    Then the generator "EES1AA1 _generator" should have a targetP of 50 MW after PRA
    Then the setpoint of RangeAction "counterTradingAction_BE" should be 400 MW in preventive
    Then the setpoint of RangeAction "counterTradingAction_ES" should be -50 MW in preventive
    Then the setpoint of RangeAction "counterTradingAction_FR" should be -350 MW in preventive
    Then the value of the objective function after PRA should be 38020.0

  @rao @counter-trading @default-glsk
  Scenario: 7.1.25: A curative CT action is rejected
    Covers: only preventive CT actions are supported, so a CT action usable at a curative instant stops the RAO.
    GLSK: generated automatically (no GLSK file).
    Situation: same case as 7.1.2, but FR's CT action is available at the curative instant instead of preventive.
    Given network file is "counter-trading/2Nodes.uct"
    Given crac file is "counter-trading/crac-2-nodes-curative-ct.json"
    Given configuration file is "counter-trading/rao-parameters-ct.json"
    When I launch rao at "2021-04-30 22:30"
    Then the calculation fails
    Then the execution details should be "RAO failed during data initialization : Counter trading action counterTradingActionFR is available at instant curative: only preventive counter trading actions are supported"

  @rao @counter-trading @default-glsk
  Scenario: 7.1.26: Saturation on both sides of the border, downward in FR and upward in BE
    Covers: the downward saturation of 7.1.21 in FR together with an upward saturation in BE, in the same run.
    GLSK: generated automatically (no GLSK file).
    Situation: FR must produce 400 MW less and BE 400 MW more. BE1_b (weight 1/3) can only go up by 10 MW, so BE1_a takes the rest after 30 MW of CT.
    Given network file is "counter-trading/2Nodes_FR3Generators_down_BE2Generators_up.xiidm"
    Given crac file is "counter-trading/crac-2-nodes.json"
    Given configuration file is "counter-trading/rao-parameters-ct.json"
    When I launch rao at "2021-04-30 22:30"
    Then the worst margin is 0 MW
    Then the generator "FR1_a" should have a targetP of 340 MW after PRA
    Then the generator "FR1_b" should have a targetP of 170 MW after PRA
    Then the generator "FR1_c" should have a targetP of 90 MW after PRA
    Then the generator "BE1_a" should have a targetP of 790 MW after PRA
    Then the generator "BE1_b" should have a targetP of 210 MW after PRA
    Then the setpoint of RangeAction "counterTradingActionFR" should be -400 MW in preventive
    Then the setpoint of RangeAction "counterTradingActionBE" should be 400 MW in preventive
    Then the value of the objective function after PRA should be 20010.0

  @rao @counter-trading @default-glsk
  Scenario: 7.1.27: CT combined with a PST
    Covers: combined PST and CT
    GLSK: generated automatically (no GLSK file).
    Situation: after an N-1 the remaining line carries 3/4 of the exchange; the PST at its last tap moves 75 MW onto the third path, so CT only needs 100 MW.
    Given network file is "counter-trading/2Nodes_pst.xiidm"
    Given crac file is "counter-trading/crac-2-nodes-ct-and-pst.json"
    Given configuration file is "counter-trading/rao-parameters-ct.json"
    When I launch rao at "2021-04-30 22:30"
    Then the execution details should be "The RAO only went through first preventive"
    Then its security status should be "SECURED"
    Then the worst margin is 0 MW
    Then the remedial action "pstFR" is used in preventive
    Then the setpoint of RangeAction "counterTradingActionFR" should be -110 MW in preventive
    Then the setpoint of RangeAction "counterTradingActionBE" should be 110 MW in preventive

  @rao @counter-trading @default-glsk
  Scenario: 7.1.28: CT combined with an HVDC
    Covers: an HVDC FR-BE in parallel to the AC lines, combined with CT.
    GLSK: generated automatically (no GLSK file).
    Situation: the HVDC is cheaper than CT and takes 150 MW off the AC lines, CT does the remaining 250 MW.
    Given network file is "counter-trading/2Nodes_hvdc.xiidm"
    Given crac file is "counter-trading/crac-2-nodes-ct-and-hvdc.json"
    Given configuration file is "counter-trading/rao-parameters-ct.json"
    When I launch rao at "2021-04-30 22:30"
    Then the execution details should be "The RAO only went through first preventive"
    Then its security status should be "SECURED"
    Then the worst margin is 0 MW
    Then the setpoint of RangeAction "hvdcFRBE" should be 150 MW in preventive
    Then the setpoint of RangeAction "counterTradingActionFR" should be -250 MW in preventive
    Then the setpoint of RangeAction "counterTradingActionBE" should be 250 MW in preventive
    Then the generator "FFR1AA1 _generator" should have a targetP of 750 MW after PRA
    Then the generator "BBE1AA1 _generator" should have a targetP of -750 MW after PRA
    Then the value of the objective function after PRA should be 14010.0

  @rao @counter-trading @glsk-file
  Scenario: 7.1.29: CT combined with an injection range action on other generators
    Covers: a redispatching action (cost 10 + 10/MW, range +/-100 MW) on FFR2 and BBE2, combined with CT on FFR1 and BBE1.
    GLSK: file listing only FFR1 and BBE1, so the redispatching generators are outside the CT GLSK (a generator in both is rejected).
    Situation: the 400 MW of 7.1.2; FFR2 and BBE2 are radial behind FFR1 and BBE1, redispatching is cheaper than CT and gives its 100 MW, CT does the remaining 300 MW.
    Given network file is "counter-trading/4Nodes_redispatchGenerators.uct"
    Given crac file is "counter-trading/crac-2-nodes-ct-and-injection.json"
    Given configuration file is "counter-trading/rao-parameters-ct.json"
    Given ucte glsk file is "counter-trading/glsk_2nodes.xml"
    When I launch rao at "2021-04-30 22:30"
    Then the execution details should be "The RAO only went through first preventive"
    Then its security status should be "SECURED"
    Then the worst margin is 0 MW
    Then the setpoint of RangeAction "redispatchingAction" should be -100 MW in preventive
    Then the setpoint of RangeAction "counterTradingActionFR" should be -300 MW in preventive
    Then the setpoint of RangeAction "counterTradingActionBE" should be 300 MW in preventive
    Then the generator "FFR1AA1 _generator" should have a targetP of 700 MW after PRA
    Then the generator "FFR2AA1 _generator" should have a targetP of -100 MW after PRA
    Then the generator "BBE1AA1 _generator" should have a targetP of -700 MW after PRA
    Then the generator "BBE2AA1 _generator" should have a targetP of 100 MW after PRA
    Then the value of the objective function after PRA should be 16020.0

  @rao @counter-trading @default-glsk
  Scenario: 7.1.30: Second preventive uses more CT than first preventive
    Covers: a second preventive RAO increasing the preventive CT chosen by the first preventive RAO.
    GLSK: generated automatically (no GLSK file).
    Situation: preventive limit 450 MW per line (CT 100 MW in 1P), outage limit 1100 MW, curative limit 600 MW.
    Given network file is "counter-trading/2Nodes_openLine3.uct"
    Given crac file is "counter-trading/crac-2-nodes-ct-2p.json"
    Given configuration file is "counter-trading/rao-parameters-ct-2p.json"
    When I launch rao at "2021-04-30 22:30"
    Then the execution details should be "Second preventive improved first preventive results"
    Then its security status should be "SECURED"
    Then the worst margin is 0 MW
    Then the generator "FFR1AA1 _generator" should have a targetP of 900 MW after PRA
    Then the generator "BBE1AA1 _generator" should have a targetP of -900 MW after PRA
    Then the remedial action "closeLine3" is used after "line2" at "curative"
    Then the remedial action "closeLine3" is used after "line1" at "curative"
    Then the setpoint of RangeAction "counterTradingActionFR" should be -200 MW in preventive
    Then the setpoint of RangeAction "counterTradingActionBE" should be 200 MW in preventive