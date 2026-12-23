package com.omnibus.omnibus.data.home

import com.omnibus.omnibus.testing.TEST_RANDOM
import com.omnibus.omnibus.testing.randomBoolean
import com.omnibus.omnibus.testing.randomEnum
import com.omnibus.omnibus.testing.randomInt
import com.omnibus.omnibus.testing.randomOf

fun randomWidgetKind(): WidgetKind = randomEnum()

/** An item of [kind], at a size the kind allows and, for a kind with an option, sometimes holding one of its values. */
fun randomHomeItem(kind: WidgetKind = randomWidgetKind()): HomeItem {
    val option = kind.option
    return HomeItem(
        kind = kind,
        size = randomOf(kind.sizes),
        options = if (option != null && randomBoolean()) mapOf(option.key to randomOf(option.values)) else emptyMap(),
    )
}

/** A widget at a random cell of the first 20 rows, its columns inside the grid. */
fun randomPlacement(): Placement {
    val item = randomHomeItem()
    return Placement(item, column = randomInt(0..HOME_COLUMNS - item.size.columns), row = randomInt(0..20))
}

/** A layout holding each of a random subset of kinds once, packed onto the grid, every placed kind seen, plus some removed kinds' last sizes. */
fun randomHomeLayout(): HomeLayout {
    val placed = WidgetKind.entries.filter { randomBoolean() }.shuffled(TEST_RANDOM)
    val seen = placed.toSet() + WidgetKind.entries.filter { randomBoolean() }
    return HomeLayout(
        placements = pack(placed.map { randomHomeItem(it) }),
        seen = seen,
        lastSizes = (seen - placed.toSet()).filter { randomBoolean() }.associateWith { randomOf(it.sizes) },
    )
}

fun randomAvailabilityContext(): AvailabilityContext = AvailabilityContext(
    clubsDisabled = randomBoolean(),
    bookRequests = randomBoolean(),
    hasCamera = randomBoolean(),
)
