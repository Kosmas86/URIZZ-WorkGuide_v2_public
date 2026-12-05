package com.kosmos86.urizzworkguide

data class DayRecord(
    val id: Long,
    val date: String,
    val status: String,
    val note: String,
    val totalHours: Double,
    val earnings: Double,
    val overtimeHours: Double = 0.0
)

data class DayWorkLine(
    val work: Work,
    val qty: Double,
    val comment: String = ""
)

