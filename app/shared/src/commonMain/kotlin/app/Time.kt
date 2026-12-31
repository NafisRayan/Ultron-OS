package app

import kotlinx.datetime.*
import kotlin.time.Clock
import kotlin.time.Instant

private fun two(n: Int) = n.toString().padStart(2, '0')
private fun local(i: Instant) = i.toLocalDateTime(TimeZone.currentSystemDefault())
private fun LocalDateTime.short() = "$date ${two(hour)}:${two(minute)}"

/** `2026-12-30T08:30` on this device's clock. */
fun localStamp(): String = local(Clock.System.now()).let { "${it.date}T${two(it.hour)}:${two(it.minute)}" }

/** A server time as `2026-12-30 08:30` in this device's time zone. */
fun showTime(iso: String): String = runCatching { local(Instant.parse(iso)).short() }.getOrDefault(iso)

/** Reads `2026-12-30 08:30`, or null when it is not a time. */
fun readTime(text: String): String? = runCatching {
    LocalDateTime.parse(text.trim().replace(' ', 'T')).toInstant(TimeZone.currentSystemDefault()).toString()
}.getOrNull()

/** The next full hour, as a start for a new reminder. */
fun nextHour(): String = local(Instant.fromEpochSeconds((Clock.System.now().epochSeconds / 3600 + 1) * 3600)).short()

// The two clocks. Browsers bring no time zone data for Kotlin, so the summer time rules of these two places are here.
private fun lastSunday(year: Int, month: Int) = LocalDate(year, month + 1, 1).let { it.minus(it.dayOfWeek.isoDayNumber, DateTimeUnit.DAY) }
private fun firstSunday(year: Int, month: Int) = LocalDate(year, month, 1).let { it.plus((7 - it.dayOfWeek.isoDayNumber) % 7, DateTimeUnit.DAY) }
private fun utc(day: LocalDate, hour: Int) = LocalDateTime(day, LocalTime(hour, 0)).toInstant(TimeZone.UTC)

/** Hours ahead of UTC: summer time from the last Sunday of March to the last Sunday of October, at 01:00 UTC. */
fun londonOffset(ms: Long): Int = Instant.fromEpochMilliseconds(ms).let { now ->
    val year = now.toLocalDateTime(TimeZone.UTC).year
    if (now >= utc(lastSunday(year, 3), 1) && now < utc(lastSunday(year, 10), 1)) 1 else 0
}

/** Summer time from the last Sunday of September to the first Sunday of April; both changes come at 14:00 UTC on the Saturday before. */
fun aucklandOffset(ms: Long): Int = Instant.fromEpochMilliseconds(ms).let { now ->
    val year = now.toLocalDateTime(TimeZone.UTC).year
    val ends = utc(firstSunday(year, 4).minus(1, DateTimeUnit.DAY), 14)
    val starts = utc(lastSunday(year, 9).minus(1, DateTimeUnit.DAY), 14)
    if (now < ends || now >= starts) 13 else 12
}

fun clockAt(ms: Long, offset: Int): String = Instant.fromEpochMilliseconds(ms + offset * 3_600_000L).toLocalDateTime(TimeZone.UTC).let { "${two(it.hour)}:${two(it.minute)}" }
