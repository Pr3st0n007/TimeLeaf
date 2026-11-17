package com.timeleaf.domain.model

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

data class GermanPublicHoliday(val date: LocalDate, val name: String)

object GermanPublicHolidays {
    private val epiphanyStates = setOf("BW", "BY", "ST")
    private val corpusChristiStates = setOf("BW", "BY", "HE", "NW", "RP", "SL")
    private val allSaintsStates = setOf("BW", "BY", "NW", "RP", "SL")
    private val reformationStates = setOf("BB", "MV", "SN", "ST", "TH")
    private val reformationStatesFrom2018 = setOf("HB", "HH", "NI", "SH")

    fun forYear(year: Int, state: String? = null): List<GermanPublicHoliday> {
        require(year in 1..9999) { "year must be between 1 and 9999" }
        val easter = easterSunday(year)
        val holidays = mutableListOf(
            GermanPublicHoliday(LocalDate.of(year, 1, 1), "Neujahr"),
            GermanPublicHoliday(easter.minusDays(2), "Karfreitag"),
            GermanPublicHoliday(easter.plusDays(1), "Ostermontag"),
            GermanPublicHoliday(LocalDate.of(year, 5, 1), "Tag der Arbeit"),
            GermanPublicHoliday(easter.plusDays(39), "Christi Himmelfahrt"),
            GermanPublicHoliday(easter.plusDays(50), "Pfingstmontag"),
            GermanPublicHoliday(LocalDate.of(year, 12, 25), "1. Weihnachtstag"),
            GermanPublicHoliday(LocalDate.of(year, 12, 26), "2. Weihnachtstag"),
        )
        if (year >= 1990) holidays += GermanPublicHoliday(LocalDate.of(year, 10, 3), "Tag der Deutschen Einheit")
        if (year == 2017) holidays += GermanPublicHoliday(LocalDate.of(year, 10, 31), "Reformationstag")
        if (year < 1995 || state == "SN") {
            holidays += GermanPublicHoliday(
                LocalDate.of(year, 11, 23).with(TemporalAdjusters.previous(DayOfWeek.WEDNESDAY)),
                "Buß- und Bettag",
            )
        }

        if (state == null) return holidays.sortedBy { it.date }

        if (state in epiphanyStates) holidays += GermanPublicHoliday(LocalDate.of(year, 1, 6), "Heilige Drei Könige")
        if ((state == "BE" && year >= 2019) || (state == "MV" && year >= 2023)) {
            holidays += GermanPublicHoliday(LocalDate.of(year, 3, 8), "Internationaler Frauentag")
        }
        if (state == "BE" && (year == 2020 || year == 2025)) {
            holidays += GermanPublicHoliday(LocalDate.of(year, 5, 8), "Tag der Befreiung")
        }
        if (state == "TH" && year >= 2019) holidays += GermanPublicHoliday(LocalDate.of(year, 9, 20), "Weltkindertag")
        if (state in corpusChristiStates) holidays += GermanPublicHoliday(easter.plusDays(60), "Fronleichnam")
        if (state == "SL") holidays += GermanPublicHoliday(LocalDate.of(year, 8, 15), "Mariä Himmelfahrt")
        if (state in reformationStates || (year >= 2018 && state in reformationStatesFrom2018)) {
            holidays += GermanPublicHoliday(LocalDate.of(year, 10, 31), "Reformationstag")
        }
        if (state in allSaintsStates) holidays += GermanPublicHoliday(LocalDate.of(year, 11, 1), "Allerheiligen")
        if (state == "BB") {
            holidays += GermanPublicHoliday(easter, "Ostersonntag")
            holidays += GermanPublicHoliday(easter.plusDays(49), "Pfingstsonntag")
        }

        return holidays.sortedBy { it.date }
    }

    private fun easterSunday(year: Int): LocalDate {
        val a = year % 19
        val b = year / 100
        val c = year % 100
        val d = b / 4
        val e = b % 4
        val f = (b + 8) / 25
        val g = (b - f + 1) / 3
        val h = (19 * a + b - d - g + 15) % 30
        val i = c / 4
        val k = c % 4
        val l = (32 + 2 * e + 2 * i - h - k) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val month = (h + l - 7 * m + 114) / 31
        val day = (h + l - 7 * m + 114) % 31 + 1
        return LocalDate.of(year, month, day)
    }
}
