package com.moonlight.android.data

import java.time.LocalDate
import java.time.YearMonth

/** Uma retrospectiva pronta para ver: de [from] até antes de [until]. */
data class RecapSpan(val label: String, val name: String, val from: LocalDate, val until: LocalDate)

/**
 * Quando a retrospectiva aparece: nos dois últimos dias do mês e nos dois primeiros do
 * seguinte. Na virada do ano (30 de dezembro a 7 de janeiro) vem a geral do ano.
 */
object RecapSeason {
    private val months = listOf("Janeiro", "Fevereiro", "Março", "Abril", "Maio", "Junho", "Julho", "Agosto", "Setembro", "Outubro", "Novembro", "Dezembro")

    fun now(today: LocalDate = LocalDate.now()): List<RecapSpan> {
        val here = YearMonth.from(today)
        val month = when {
            today.dayOfMonth >= here.lengthOfMonth() - 1 -> here
            today.dayOfMonth <= 2 || (today.monthValue == 1 && today.dayOfMonth <= 7) -> here.minusMonths(1)
            else -> return emptyList()
        }
        val name = months[month.monthValue - 1]
        val one = RecapSpan(name, name.lowercase(), month.atDay(1), month.plusMonths(1).atDay(1))
        if (month.monthValue != 12) return listOf(one)
        val y = month.year
        return listOf(RecapSpan("$y inteiro", "$y", LocalDate.of(y, 1, 1), LocalDate.of(y + 1, 1, 1)), one)
    }
}
