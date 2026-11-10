package com.financecontroller.core.domain.util

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

interface TimeProvider {
    fun nowMillis(): Long
    fun zone(): ZoneId

    fun today(): LocalDate = Instant.ofEpochMilli(nowMillis()).atZone(zone()).toLocalDate()

    fun startOfDayMillis(date: LocalDate): Long = date.atStartOfDay(zone()).toInstant().toEpochMilli()

    fun millisUntilNextMidnight(): Long {
        val now = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMillis()), zone())
        val next = now.toLocalDate().plusDays(1).atStartOfDay(zone())
        return next.toInstant().toEpochMilli() - now.toInstant().toEpochMilli()
    }

    /** Emits the current date and re-emits right after every midnight rollover. */
    fun days(): Flow<LocalDate> = flow {
        while (true) {
            emit(today())
            delay(millisUntilNextMidnight() + 500)
        }
    }
}

@Singleton
class SystemTimeProvider @Inject constructor() : TimeProvider {
    override fun nowMillis(): Long = System.currentTimeMillis()
    override fun zone(): ZoneId = ZoneId.systemDefault()
}
