// Nuclear Radiation GameTest fixture (startup). Copied to run-gametest/kubejs by `prepareGameTestKubeJS`.
// Every value here is asserted by igentuman.nr.gametest.KubeJSTests — keep both files in sync.
// Datapack entries referenced below ("kjs_*") are shipped by the nr_gametest test mod.

NRStartupEvents.isotopes(event => {
    event.add('nr_gametest:kjs_iso')
        .beta(0.5)
        .xray(0.25)
        .alpha(0.0)
        .neutron(0.0)
        .halfLifeDays(5.25)
        .quality(1, 2, 15, 10)          // qXray, qBeta, qAlpha, qNeutron
        .decaysTo('nr:co_60')

    event.add('nr_gametest:kjs_branchy')
        .alpha(0.6).xray(0.2)
        .halfLifeYears(1200)
        .branch('nr:pu_239', 0.7)
        .branch('nr:am_241', 0.3)

    event.remove('nr_gametest:kjs_doomed')
})

NRStartupEvents.bindings(event => {
    event.item('minecraft:glowstone_dust').isotope('nr:co_60', 1.0e18)
    event.item('minecraft:prismarine_shard').isotope('nr:co_60', 3.0e18)            // overrides datapack H-3
    event.item('minecraft:redstone').isotope('nr:co_60', 1.0e18).isotope('nr:co_60', 1.0e18) // summed -> 2e18
    event.block('minecraft:honeycomb_block').isotope('nr:cs_137', 5.0e20)
    event.itemTag('#minecraft:wool').isotope('nr:sr_90', 1.0e18)
    event.removeItem('minecraft:amethyst_shard')                                      // datapack binding
    event.item('minecraft:diamond')                                                   // no isotopes -> warn + skip
})

NRStartupEvents.shielding(event => {
    event.block('minecraft:obsidian').raw(0.35, 0.80)
    event.block('minecraft:crying_obsidian').tier('HEAVY')
    event.blockTag('#minecraft:wool').tier('light')
    event.tierPreset('light', 0.11, 0.31)
    event.remove('minecraft:tinted_glass')                                            // datapack binding
    event.block('minecraft:end_stone').tier('bogus')                                  // unknown tier -> skip
})

NRStartupEvents.armor(event => {
    event.add('minecraft:turtle_helmet', 0.6, 1.0, 0.9, 0.2)
    event.add('minecraft:chainmail_helmet', 0.0, 0.9, 0.3, 0.0, true)
    event.remove('minecraft:leather_helmet')                                          // datapack entry
    event.add('nr_gametest:does_not_exist', 0.1, 0.1, 0.1, 0.1)                     // unknown item -> skip
})
