package com.timeleaf.domain.model

import com.google.common.truth.Truth.assertThat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import org.junit.Test

class GermanPublicHolidaysTest {
    @Test
    fun `empty state selection shows only nationwide holidays and includes all applicable states`() {
        val nationwide = GermanPublicHolidays.forYear(2026)
        val selected = GermanPublicHolidays.allForYear(2026).filter { it.isNationwide }

        assertThat(nationwide).containsExactlyElementsIn(selected)
        assertThat(nationwide.map { it.name }).contains("Karfreitag")
        assertThat(nationwide.map { it.name }).doesNotContain("Heilige Drei Könige")
        assertThat(nationwide.single { it.name == "Karfreitag" }.applicableStates)
            .containsExactlyElementsIn(GermanFederalStates.codes)
        assertThat(GermanPublicHolidays.forYear(2026, setOf("BY")).map { it.name })
            .containsAtLeast("Heilige Drei Könige", "Fronleichnam", "Allerheiligen")
    }

    @Test
    fun `multiple states return the deduplicated union while retaining full applicability`() {
        val hamburgAndLowerSaxony = GermanPublicHolidays.forYear(2026, setOf("HH", "NI"))
        val expected = GermanPublicHolidays.allForYear(2026).filter {
            it.isNationwide || it.applicableStates.any { state -> state in setOf("HH", "NI") }
        }

        assertThat(hamburgAndLowerSaxony).containsExactlyElementsIn(expected)
        assertThat(hamburgAndLowerSaxony.map { it.date to it.name }.toSet()).hasSize(hamburgAndLowerSaxony.size)
        assertThat(hamburgAndLowerSaxony.single { it.name == "Reformationstag" }.applicableStates)
            .containsAtLeast("BB", "MV", "SN", "ST", "TH", "HB", "HH", "NI", "SH")
    }

    @Test
    fun `all states and years 2025 through 2035 match the source rule matrix`() {
        val easterSundays = mapOf(
            2025 to LocalDate.of(2025, 4, 20),
            2026 to LocalDate.of(2026, 4, 5),
            2027 to LocalDate.of(2027, 3, 28),
            2028 to LocalDate.of(2028, 4, 16),
            2029 to LocalDate.of(2029, 4, 1),
            2030 to LocalDate.of(2030, 4, 21),
            2031 to LocalDate.of(2031, 4, 13),
            2032 to LocalDate.of(2032, 3, 28),
            2033 to LocalDate.of(2033, 4, 17),
            2034 to LocalDate.of(2034, 4, 9),
            2035 to LocalDate.of(2035, 3, 25),
        )
        val expectedSpecialStates = mapOf(
            "Heilige Drei Könige" to setOf("BW", "BY", "ST"),
            "Fronleichnam" to setOf("BW", "BY", "HE", "NW", "RP", "SL"),
            "Allerheiligen" to setOf("BW", "BY", "NW", "RP", "SL"),
            "Reformationstag" to setOf("BB", "MV", "SN", "ST", "TH", "HB", "HH", "NI", "SH"),
        )

        for ((year, easter) in easterSundays) {
            val expected = linkedMapOf<Pair<LocalDate, String>, MutableSet<String>>()
            for (state in GermanFederalStates.codes) {
                val holidays = mutableListOf(
                    LocalDate.of(year, 1, 1) to "Neujahr",
                    easter.minusDays(2) to "Karfreitag",
                    easter.plusDays(1) to "Ostermontag",
                    LocalDate.of(year, 5, 1) to "Tag der Arbeit",
                    easter.plusDays(39) to "Christi Himmelfahrt",
                    easter.plusDays(50) to "Pfingstmontag",
                    LocalDate.of(year, 10, 3) to "Tag der Deutschen Einheit",
                    LocalDate.of(year, 12, 25) to "1. Weihnachtstag",
                    LocalDate.of(year, 12, 26) to "2. Weihnachtstag",
                )
                expectedSpecialStates.forEach { (name, states) ->
                    if (state in states) {
                        val date = when (name) {
                            "Heilige Drei Könige" -> LocalDate.of(year, 1, 6)
                            "Fronleichnam" -> easter.plusDays(60)
                            "Allerheiligen" -> LocalDate.of(year, 11, 1)
                            else -> LocalDate.of(year, 10, 31)
                        }
                        holidays += date to name
                    }
                }
                if ((state == "BE") || (state == "MV")) holidays += LocalDate.of(year, 3, 8) to "Internationaler Frauentag"
                if (state == "BE" && year == 2025) holidays += LocalDate.of(year, 5, 8) to "Tag der Befreiung"
                if (state == "BE" && year == 2028) {
                    holidays += LocalDate.of(year, 6, 17) to "75. Jahrestag des Aufstandes vom 17. Juni 1953"
                }
                if (state == "TH") holidays += LocalDate.of(year, 9, 20) to "Weltkindertag"
                if (state == "SL") holidays += LocalDate.of(year, 8, 15) to "Mariä Himmelfahrt"
                if (state == "BB") {
                    holidays += easter to "Ostersonntag"
                    holidays += easter.plusDays(49) to "Pfingstsonntag"
                }
                if (state == "SN") {
                    holidays += LocalDate.of(year, 11, 23)
                        .with(TemporalAdjusters.previous(DayOfWeek.WEDNESDAY)) to "Buß- und Bettag"
                }
                holidays.forEach { (date, name) ->
                    expected.getOrPut(date to name) { linkedSetOf() } += state
                }
            }

            val expectedHolidays = expected.map { (key, states) ->
                GermanPublicHoliday(key.first, key.second, states)
            }.sortedWith(compareBy<GermanPublicHoliday> { it.date }.thenBy { it.name })

            assertThat(GermanPublicHolidays.allForYear(year)).containsExactlyElementsIn(expectedHolidays).inOrder()
        }
    }

    @Test
    fun `one-off holidays and effective-year rules are included`() {
        assertThat(GermanPublicHolidays.forYear(2017).single { it.name == "Reformationstag" }.isNationwide).isTrue()
        assertThat(GermanPublicHolidays.forYear(2018, "BE").map { it.name })
            .doesNotContain("Internationaler Frauentag")
        assertThat(GermanPublicHolidays.forYear(2019, "BE").map { it.name })
            .contains("Internationaler Frauentag")
        assertThat(GermanPublicHolidays.forYear(2022, "MV").map { it.name })
            .doesNotContain("Internationaler Frauentag")
        assertThat(GermanPublicHolidays.forYear(2023, "MV").map { it.name })
            .contains("Internationaler Frauentag")
        assertThat(GermanPublicHolidays.forYear(2020, "BE").map { it.name })
            .contains("Tag der Befreiung")
        assertThat(GermanPublicHolidays.forYear(2020, "BY").map { it.name })
            .doesNotContain("Tag der Befreiung")
        assertThat(GermanPublicHolidays.forYear(2025, "BE").map { it.name })
            .contains("Tag der Befreiung")
        assertThat(GermanPublicHolidays.forYear(2028, "BE").map { it.name })
            .contains("75. Jahrestag des Aufstandes vom 17. Juni 1953")
        assertThat(GermanPublicHolidays.forYear(2126, "BB").map { it.date.year })
            .contains(2126)
    }

    @Test
    fun `Repentance and Prayer Day is nationwide before 1995 and remains in Saxony`() {
        val historical = GermanPublicHolidays.forYear(1994).single { it.name == "Buß- und Bettag" }
        assertThat(historical.date).isEqualTo(LocalDate.of(1994, 11, 16))
        assertThat(historical.isNationwide).isTrue()
        assertThat(GermanPublicHolidays.forYear(2022, "SN"))
            .contains(GermanPublicHolidays.allForYear(2022).single { it.name == "Buß- und Bettag" })
    }
}
