package com.omnibus.omnibus.data.stats.local

import com.omnibus.omnibus.testing.randomString

fun randomActivityAccount(): ActivityAccount = ActivityAccount(libraryId = randomString(), username = randomString())
