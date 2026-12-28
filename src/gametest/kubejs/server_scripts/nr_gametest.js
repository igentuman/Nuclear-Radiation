// Nuclear Radiation GameTest fixture (server). Copied to run-gametest/kubejs by `prepareGameTestKubeJS`.
// Every value here is asserted by igentuman.nr.gametest.KubeJSTests — keep both files in sync.

ServerEvents.recipes(event => {
    // Typed schema, optional max_sv_per_hour / chance omitted.
    event.recipes.nuclear_radiation.mutation(
        { entity: 'minecraft:chicken' },
        { entity: 'minecraft:rabbit' },
        0.5, 0.0
    ).id('nr_gametest:kjs_chicken_to_rabbit')

    // Input NBT is a partial match; output NBT is merged onto the result.
    event.recipes.nuclear_radiation.mutation(
        { entity: 'minecraft:goat', nbt: '{Invulnerable:1b}' },
        { entity: 'minecraft:llama', nbt: '{Invulnerable:1b}' },
        0.5, 0.0, 1.0e9, 1.0
    ).id('nr_gametest:kjs_goat_invulnerable')

    // Raw JSON fallback.
    event.custom({
        type: 'nuclear_radiation:mutation',
        input: { entity: 'minecraft:mule' },
        result: { entity: 'minecraft:donkey' },
        total_dose_sv: 0.5,
        min_sv_per_hour: 0.0,
        chance: 1.0
    }).id('nr_gametest:kjs_custom_mule')

    event.recipes.nuclear_radiation.block_irradiation(
        'minecraft:melon',
        1.0,
        [
            { block: 'minecraft:pumpkin', weight: 3 },
            { block: 'minecraft:carved_pumpkin' }
        ],
        1.0
    ).id('nr_gametest:kjs_irradiate_melon')

    event.remove({ id: 'nr_gametest:kjs_remove_me' })
})

// Only reacts to entities spawned by the tests (tag nr_kjs_probe).
NRServerEvents.dosePhase(event => {
    const e = event.entity
    const tags = e.entityTags()
    if (!tags.contains('nr_kjs_probe')) return

    // Results are reported back to Java through entity tags.
    if (tags.contains('nr_kjs_fired')) e.addTag('nr_kjs_fired_twice')
    e.addTag('nr_kjs_fired')
    e.addTag('nr_kjs_phase_' + event.phase)
    e.addTag('nr_kjs_total_' + Math.round(event.totalDoseSv * 100))
    if (event.svPerHour >= 0) e.addTag('nr_kjs_rate_ok')

    if (tags.contains('nr_kjs_meltdown')) {
        const p = e.blockPosition()
        NRServerUtils.emitMeltdown(e.level, p.x, p.y, p.z, 600)   // Rhino exposes level()/getX() as properties
    }
    if (tags.contains('nr_kjs_cancel')) {
        event.cancel()
    }
})
