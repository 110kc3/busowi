package pl.busowi.core.time

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

val TRANSIT_ZONE: ZoneId = ZoneId.of("Europe/Warsaw")

const val SECONDS_PER_DAY = 86_400

fun serviceDayStart(date: LocalDate): Instant =
    date.atTime(LocalTime.NOON).atZone(TRANSIT_ZONE).minusHours(12).toInstant()

fun instantOf(date: LocalDate, secondsSinceServiceDayStart: Int): Instant =
    serviceDayStart(date).plusSeconds(secondsSinceServiceDayStart.toLong())

fun secondsSinceServiceDayStart(date: LocalDate, instant: Instant): Int =
    (instant.epochSecond - serviceDayStart(date).epochSecond).toInt()

fun serviceDateAt(instant: Instant): LocalDate = instant.atZone(TRANSIT_ZONE).toLocalDate()

fun LocalDate.toGtfsInt(): Int = year * 10_000 + monthValue * 100 + dayOfMonth

fun gtfsIntToDate(value: Int): LocalDate = LocalDate.of(value / 10_000, value / 100 % 100, value % 100)

fun gtfsStringToDate(value: String): LocalDate = gtfsIntToDate(value.trim().toInt())
