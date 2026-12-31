package com.omnibus.omnibus.feature.bookdetail.highlights

import com.omnibus.omnibus.testing.randomBoolean
import com.omnibus.omnibus.testing.randomDouble
import com.omnibus.omnibus.testing.randomInt
import com.omnibus.omnibus.testing.randomString

fun randomMapChapter(): MapChapter = MapChapter(
    title = randomString(),
    percent = randomDouble(0.0, 100.0),
    spineIndex = randomInt(0..500),
    anchorPath = if (randomBoolean()) "/4/${randomInt(1..99)}" else null,
)
