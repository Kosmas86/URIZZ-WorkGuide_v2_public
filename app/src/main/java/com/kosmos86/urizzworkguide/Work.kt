package com.kosmos86.urizzworkguide

data class Work(
    val id: Long,
    val code: String,
    val name: String,
    val hours: Double,
    val isFavorite: Boolean,
    val sortOrder: Int,
    val instruction: String = ""
)
