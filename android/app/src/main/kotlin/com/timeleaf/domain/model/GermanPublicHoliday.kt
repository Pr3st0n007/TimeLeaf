package com.timeleaf.domain.model

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

data class GermanFederalState(val code: String, val name: String)

object GermanFederalStates {
    val all = listOf(
        GermanFederalState("BW", "Baden-Württemberg"),
        GermanFederalState("BY", "Bayern"),
        GermanFederalState("BE", "Berlin"),
        GermanFederalState("BB", "Brandenburg"),
        GermanFederalState("HB", "Bremen"),
        GermanFederalState("HH", "Hamburg"),
        GermanFederalState("HE", "Hessen"),
        GermanFederalState("MV", "Mecklenburg-Vorpommern"),
        GermanFederalState("NI", "Niedersachsen"),
        GermanFederalState("NW", "Nordrhein-Westfalen"),
        GermanFederalState("RP", "Rheinland-Pfalz"),
        GermanFederalState("SL", "Saarland"),
        GermanFederalState("SN", "Sachsen"),
        GermanFederalState("ST", "Sachsen-Anhalt"),
        GermanFederalState("SH", "Schleswig-Holstein"),
        GermanFederalState("TH", "Thüringen"),
    )
    val codes = all.mapTo(linkedSetOf()) { it.code }
}

data class GermanPublicHoliday(
    val date: LocalDate,
    val name: String,
    val applicableStates: Set<String> = emptySet(),
) {
    val isNationwide: Boolean
        get() = applicableStates.size == GermanFederalStates.all.size
}

object GermanPublicHolidays {
    private val epiphanyStates = setOf("BW", "BY", "ST")
    private val corpusChristiStates = setOf("BW", "BY", "HE", "NW", "RP", "SL")
    private val allSaintsStates = setOf("BW", "BY", "NW", "RP", "SL")
    private val reformationStates = setOf("BB", "MV", "SN", "ST", "TH")
    private val reformationStatesFrom2018 = setOf("HB", "HH", "NI", "SH")

    fun forYear(year: Int, state: String? = null): List<GermanPublicHoliday> {
        if (state == null) return forYear(year, emptySet())
        return forYear(year, setOf(state))
    }

    fun forYear(year: Int, selectedStates: Set<String>): List<GermanPublicHoliday> {
        val allHolidays = allForYear(year)
        val validSelection = selectedStates.intersect(GermanFederalStates.codes)
        return allHolidays.filter { holiday ->
            holiday.isNationwide || holiday.applicableStates.any(validSelection::contains)
        }
    }

    fun allForYear(year: Int): List<GermanPublicHoliday> {
        require(year in 1..9999) { "year must be between 1 and 9999" }
        val grouped = linkedMapOf<Pair<LocalDate, String>, MutableSet<String>>()
        for (state in GermanFederalStates.codes) {
            for (holiday in forState(year, state)) {
                grouped.getOrPut(holiday.date to holiday.name) { linkedSetOf() } += state
            }
        }
        return grouped.map { (key, states) ->
            GermanPublicHoliday(key.first, key.second, states)
        }.sortedWith(compareBy<GermanPublicHoliday> { it.date }.thenBy { it.name })
    }

    private fun forState(year: Int, state: String): List<GermanPublicHoliday> {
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

        if (state in epiphanyStates) holidays += GermanPublicHoliday(LocalDate.of(year, 1, 6), "Heilige Drei Könige")
        if ((state == "BE" && year >= 2019) || (state == "MV" && year >= 2023)) {
            holidays += GermanPublicHoliday(LocalDate.of(year, 3, 8), "Internationaler Frauentag")
        }
        if (state == "BE" && (year == 2020 || year == 2025)) {
            holidays += GermanPublicHoliday(LocalDate.of(year, 5, 8), "Tag der Befreiung")
        }
        if (state == "BE" && year == 2028) {
            holidays += GermanPublicHoliday(LocalDate.of(year, 6, 17), "75. Jahrestag des Aufstandes vom 17. Juni 1953")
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
        return holidays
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
