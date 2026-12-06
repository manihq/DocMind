package com.manihq.docmind.domain.util

import java.util.UUID

fun interface IdGenerator { fun newId(): String }
object UuidIdGenerator : IdGenerator { override fun newId(): String = UUID.randomUUID().toString() }

fun interface Clock { fun now(): Long }
object SystemClock : Clock { override fun now(): Long = System.currentTimeMillis() }
