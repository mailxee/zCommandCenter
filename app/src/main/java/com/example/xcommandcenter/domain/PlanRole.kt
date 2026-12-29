package com.example.xcommandcenter.domain

/**
 * The two plans every task and habit falls back to (§2.106): each one sits under exactly one plan,
 * and one with none is put under [REST], or [RECURRING] for a repeating task. [title] is what a new
 * one is called and the name an existing plan is recognised by; either can be renamed after.
 */
enum class PlanRole(val title: String, val alsoKnownAs: List<String> = emptyList()) {
    REST("Rest of the tasks"),
    RECURRING("Recurring tasks", listOf("Recurring")),
    ;

    fun matches(title: String): Boolean = (listOf(this.title) + alsoKnownAs).any { it.equals(title.trim(), ignoreCase = true) }
}
