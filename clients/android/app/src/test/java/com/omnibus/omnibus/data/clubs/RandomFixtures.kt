package com.omnibus.omnibus.data.clubs

import com.omnibus.omnibus.data.library.randomBook
import com.omnibus.omnibus.testing.randomBoolean
import com.omnibus.omnibus.testing.randomInt
import com.omnibus.omnibus.testing.randomLong
import com.omnibus.omnibus.testing.randomString

fun randomClubMember(): ClubMember = ClubMember(userId = randomLong(), percent = if (randomBoolean()) randomInt(0..100) else null)

fun randomClub(): Club = Club(
    id = randomLong(),
    name = randomString(),
    memberCount = randomLong(1L..50L),
    currentBook = if (randomBoolean()) randomBook() else null,
    progress = List(randomInt(0..4)) { randomClubMember() },
)
