package fr.minot.text

import java.text.Normalizer
import java.util.Locale

private val accents = Regex("""\p{M}+""")

/** Minuscules sans accents, pour comparer et chercher. */
internal fun String.fold(): String = Normalizer.normalize(lowercase(Locale.ROOT), Normalizer.Form.NFD)
    .replace(accents, "").replace("œ", "oe").replace("æ", "ae").replace('’', '\'')
