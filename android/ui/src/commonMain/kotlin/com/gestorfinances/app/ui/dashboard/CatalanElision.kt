package com.gestorfinances.app.ui.dashboard

/** Whether Catalan "de" contracts to "d’" before [name]: a vowel, or a silent h plus vowel. */
// ponytail: ignores semivowel exceptions like "Iogurt"; add them if a real account name trips it.
fun elidesCatalanDe(name: String): Boolean {
    val vowels = "aeiouàèéíïòóúü"
    val lower = name.trim().lowercase()
    val first = lower.getOrNull(0) ?: return false
    return first in vowels || (first == 'h' && lower.getOrNull(1)?.let { it in vowels } == true)
}
