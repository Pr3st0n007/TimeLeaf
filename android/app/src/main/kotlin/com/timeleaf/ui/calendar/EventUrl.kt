package com.timeleaf.ui.calendar

internal fun normalizeEventUrl(input: String): String? = input.takeUnless { it.isBlank() }
