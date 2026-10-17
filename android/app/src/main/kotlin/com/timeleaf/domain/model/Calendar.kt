package com.timeleaf.domain.model

data class Calendar(
    val id: String,
    val ownerId: String?,
    val name: String,
    val color: String,
    val description: String?,
    val isDefault: Boolean,
)
