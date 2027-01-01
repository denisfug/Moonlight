package com.moonlight.android.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Uma retrospectiva pronta para ver: de [from] até antes de [until]. */
data class RecapSpan(val name: String, val from: LocalDate, val until: LocalDate)

/** A retrospectiva é uma por ano: aparece em 15 de dezembro e sai depois de 7 de janeiro. */
object RecapSeason {
    fun now(today: LocalDate = LocalDate.now()): RecapSpan? {
        val year = when {
            today.monthValue == 12 && today.dayOfMonth >= 15 -> today.year
            today.monthValue == 1 && today.dayOfMonth <= 7 -> today.year - 1
            else -> return null
        }
        return RecapSpan("$year", LocalDate.of(year, 1, 1), LocalDate.of(year + 1, 1, 1))
    }
}

/** Em que mês e em que parte do dia a pessoa mais ouviu. */
data class RecapRhythm(val month: String, val inMonth: Int, val part: String, val inPart: Int, val days: Int) {
    companion object {
        private val months = listOf("Janeiro", "Fevereiro", "Março", "Abril", "Maio", "Junho", "Julho", "Agosto", "Setembro", "Outubro", "Novembro", "Dezembro")
        private fun part(h: Int) = when (h) { in 5..11 -> "De manhã"; in 12..17 -> "À tarde"; in 18..22 -> "À noite"; else -> "De madrugada" }

        fun of(playedAt: List<Long>, zone: ZoneId = ZoneId.systemDefault()): RecapRhythm? {
            if (playedAt.isEmpty()) return null
            val at = playedAt.map { Instant.ofEpochMilli(it).atZone(zone) }
            val m = at.groupingBy { it.monthValue }.eachCount().maxByOrNull { it.value }!!
            val p = at.groupingBy { part(it.hour) }.eachCount().maxByOrNull { it.value }!!
            return RecapRhythm(months[m.key - 1], m.value, p.key, p.value, at.distinctBy { it.toLocalDate() }.size)
        }
    }
}
