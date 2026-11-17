package com.timeleaf.domain.model

import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import org.junit.Test

class GermanPublicHolidaysTest {
    @Test
    fun `nationwide and state holidays use the selected state's applicable rules`() {
        val nationwide = GermanPublicHolidays.forYear(2026)
        val bavaria = GermanPublicHolidays.forYear(2026, "BY")
        val saxony = GermanPublicHolidays.forYear(2026, "SN")

        assertThat(nationwide).contains(GermanPublicHoliday(LocalDate.of(2026, 4, 3), "Karfreitag"))
        assertThat(nationwide.map { it.name }).doesNotContain("Heilige Drei Könige")
        assertThat(bavaria.map { it.name }).containsAtLeast("Heilige Drei Könige", "Fronleichnam", "Allerheiligen")
        assertThat(bavaria.map { it.name }).doesNotContain("Mariä Himmelfahrt")
        assertThat(saxony.map { it.name }).containsAtLeast("Reformationstag", "Buß- und Bettag")
    }

    @Test
    fun `state law effective years and later calendar years are computed`() {
        assertThat(GermanPublicHolidays.forYear(2018, "BE").map { it.name })
            .doesNotContain("Internationaler Frauentag")
        assertThat(GermanPublicHolidays.forYear(2019, "BE").map { it.name })
            .contains("Internationaler Frauentag")
        assertThat(GermanPublicHolidays.forYear(2022, "MV").map { it.name })
            .doesNotContain("Internationaler Frauentag")
        assertThat(GermanPublicHolidays.forYear(2023, "MV").map { it.name })
            .contains("Internationaler Frauentag")
        assertThat(GermanPublicHolidays.forYear(2126, "BB").map { it.date.year })
            .contains(2126)
    }

    @Test
    fun `Repentance and Prayer Day is the Wednesday before November 23`() {
        assertThat(GermanPublicHolidays.forYear(2022, "SN"))
            .contains(GermanPublicHoliday(LocalDate.of(2022, 11, 16), "Buß- und Bettag"))
        assertThat(GermanPublicHolidays.forYear(1994))
            .contains(GermanPublicHoliday(LocalDate.of(1994, 11, 16), "Buß- und Bettag"))
    }

    @Test
    fun `Thuringia Childrens Day and the nationwide 2017 Reformation holiday are included`() {
        assertThat(GermanPublicHolidays.forYear(2018, "TH").map { it.name })
            .doesNotContain("Weltkindertag")
        assertThat(GermanPublicHolidays.forYear(2019, "TH"))
            .contains(GermanPublicHoliday(LocalDate.of(2019, 9, 20), "Weltkindertag"))
        assertThat(GermanPublicHolidays.forYear(2017))
            .contains(GermanPublicHoliday(LocalDate.of(2017, 10, 31), "Reformationstag"))
        assertThat(GermanPublicHolidays.forYear(2020, "BE"))
            .contains(GermanPublicHoliday(LocalDate.of(2020, 5, 8), "Tag der Befreiung"))
        assertThat(GermanPublicHolidays.forYear(2025, "BE"))
            .contains(GermanPublicHoliday(LocalDate.of(2025, 5, 8), "Tag der Befreiung"))
    }
}
