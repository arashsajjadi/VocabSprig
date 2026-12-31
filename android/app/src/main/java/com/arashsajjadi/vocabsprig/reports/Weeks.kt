package com.arashsajjadi.vocabsprig.reports

/** Weeks start on Monday. Study days are epoch days, and day 0 was a Thursday. */
object Weeks {
    fun of(day: Long): Long = Math.floorDiv(day + 3, 7L)

    fun monday(week: Long): Long = week * 7 - 3

    fun mondayOf(day: Long): Long = monday(of(day))
}
