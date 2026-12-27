package fr.minot.ui

import kotlin.math.*

// Ce que la grenouille tient ou porte selon le sujet. Chaque dessin est posé sur la grille de Frog.kt.

private const val NIGHT = 0xFF12291C.toInt()
private const val PAPER = 0xFFFBFFF0.toInt()
private const val LINE = 0xFFC3D3B4.toInt()
private const val SUN = 0xFFFFD23F.toInt()
private const val AMBER = 0xFFFF9F2E.toInt()
private const val CORAL = 0xFFFF6B6B.toInt()
private const val BLUE = 0xFF6FD6E8.toInt()
private const val SEA = 0xFF3FA9C9.toInt()
private const val STEEL = 0xFF93B09F.toInt()
private const val MIST = 0xFFDCEBE0.toInt()
private const val COAL = 0xFF0C1F14.toInt()

/** Chiffres et signes de l’ardoise, trois pixels sur cinq. */
private val signs = mapOf('2' to listOf("##.", "..#", ".#.", "#..", "###"), '4' to listOf("#.#", "#.#", "###", "..#", "..#"), '6' to listOf(".##", "#..", "###", "#.#", "###"), '7' to listOf("###", "..#", ".#.", ".#.", ".#."),
    '+' to listOf("...", ".#.", "###", ".#.", "..."), '=' to listOf("...", "###", "...", "###", "..."), '×' to listOf("...", "#.#", ".#.", "#.#", "..."), ' ' to emptyList())
private val sums = listOf("2+2", "=4 ", "6×7", "=42")

internal class Scene(val cells: IntArray, val skin: IntArray, val hx: Float, val top: Float, val mouth: Float, val ground: Int) {
    fun put(x: Int, y: Int, c: Int) { if (x in 0 until FROG_W && y in 0 until FROG_H) cells[y * FROG_W + x] = c }
    /** Derrière la grenouille : seulement là où rien n’est dessiné. */
    fun behind(x: Int, y: Int, c: Int) { if (x in 0 until FROG_W && y in 0 until FROG_H && cells[y * FROG_W + x] == 0) cells[y * FROG_W + x] = c }
    fun box(x: Int, y: Int, w: Int, h: Int, c: Int) { for (j in y until y + h) for (i in x until x + w) put(i, j, c) }
    fun stamp(rows: List<String>, x: Int, y: Int, c: Int) = rows.forEachIndexed { j, row -> row.forEachIndexed { i, k -> if (k == '#') put(x + i, y + j, c) } }
    /** Deux mains sur les bords d’un objet tenu devant le ventre. */
    fun hands(left: Int, right: Int, y: Int) { for (j in 0..2) { put(left, y + j, skin[2]); put(left + 1, y + j, skin[1]); put(right, y + j, skin[2]); put(right - 1, y + j, skin[1]) } }
}

internal fun Scene.prop(mood: Mood, t: Float) { when (mood) {
    Mood.CODING -> {
        // Un écran où le code s’écrit, ligne après ligne.
        val y = ground - 9; box(8, y, 20, 9, COAL); box(9, y + 1, 18, 7, NIGHT)
        val inks = intArrayOf(BLUE, bandColors[1], AMBER, bandColors[2], bandColors[0], BLUE, bandColors[1])
        val lengths = intArrayOf(9, 13, 7, 11, 5, 12, 8); val steps = intArrayOf(0, 2, 4, 4, 2, 0, 2)
        val typed = t * 9f; val line = (typed / 14).toInt(); val head = typed % 14
        for (row in 0..2) {
            val n = line - 2 + row; if (n < 0) continue
            val k = n % 7; val shown = if (row == 2) min(head.toInt(), lengths[k]) else lengths[k]
            for (i in 0 until min(shown, 16 - steps[k])) if (i != 3 + k % 3) put(10 + steps[k] + i, y + 2 + row * 2, if (i < 3 + k % 3) inks[k] else MIST)
            if (row == 2 && (t * 3).toInt() % 2 == 0) put(min(10 + steps[k] + shown, 26), y + 2 + row * 2, bandColors[0])
        }
        box(6, ground, 24, 1, STEEL); hands(6, 29, ground - 3 + (t * 8).toInt() % 2)
    }
    Mood.COUNTING -> {
        val y = ground - 9; box(9, y, 18, 9, 0xFFB5793A.toInt()); box(10, y + 1, 16, 7, NIGHT)
        sums[(t / 1.3f).toInt() % sums.size].forEachIndexed { i, c -> stamp(signs.getValue(c), 12 + i * 4, y + 2, PAPER) }
        hands(8, 27, y + 3)
    }
    Mood.WRITING -> {
        val y = ground - 9; box(9, y, 17, 10, PAPER); box(9, y + 9, 17, 1, LINE)
        val p = (t * .55f) % 1f * 3f; val row = p.toInt(); val at = ((p - row) * 13).toInt()
        for (j in 0..2) for (i in 0 until if (j < row) 13 - j * 2 else if (j == row) at else 0) if (i % 5 != 4) put(11 + i, y + 2 + j * 2, bandColors[3])
        // Le crayon suit la ligne.
        val x = 11 + at; val r = y + 2 + row * 2; put(x, r, COAL)
        for (i in 1..5) { put(x + i, r - i, if (i > 4) CORAL else SUN); put(x + i + 1, r - i, if (i > 4) CORAL else AMBER) }
        put(x + 3, r - 2, skin[1]); put(x + 4, r - 2, skin[2]); put(x + 4, r - 1, skin[2]); put(x + 5, r - 1, skin[2])
        for (j in 4..6) { put(8, y + j, skin[2]); put(9, y + j, skin[1]) }
    }
    Mood.COOKING -> {
        val cx = hx.roundToInt(); val y = top.roundToInt()
        box(cx - 5, y - 3, 10, 4, STEEL); box(cx - 6, y - 7, 12, 4, STEEL); box(cx - 4, y - 8, 8, 1, STEEL)
        box(cx - 4, y - 4, 8, 4, PAPER); box(cx - 5, y - 6, 10, 2, PAPER); box(cx - 4, y - 7, 8, 1, PAPER); put(cx - 2, y - 4, LINE); put(cx + 1, y - 4, LINE)
        // La crêpe saute et se retourne.
        val p = (t * .7f) % 1f; val up = if (p < .6f) (4 * (p / .6f) * (1 - p / .6f) * 9).roundToInt() else 0
        val pan = ground - 5; box(12, pan, 13, 2, COAL); box(13, pan + 2, 11, 1, NIGHT); box(25, pan, 5, 1, 0xFFB5793A.toInt()); put(27, pan - 1, skin[1]); put(28, pan - 1, skin[1]); put(27, pan + 1, skin[2]); put(28, pan + 1, skin[2])
        val flat = up < 2 || (p * 10).toInt() % 2 == 0
        if (flat) { box(14, pan - 1 - up, 9, 1, SUN); box(15, pan - up, 7, 1, AMBER) } else { box(16, pan - 3 - up, 4, 4, SUN); box(19, pan - 3 - up, 1, 4, AMBER) }
    }
    Mood.MUSIC -> {
        val x = hx.roundToInt(); val y = top.roundToInt()
        for (i in -11..10) { val k = (i + .5f) / 11f; val h = y - 3 + (k * k * 7).roundToInt(); put(x + i, h, COAL); if (abs(i) < 9) put(x + i, h - 1, COAL) }
        for (s in intArrayOf(-1, 1)) { val e = if (s < 0) x - 13 else x + 10; box(e, y + 4, 3, 6, CORAL); box(if (s < 0) e + 2 else e, y + 5, 1, 4, COAL) }
        for (i in 0..1) { val p = (t * .5f + i * .5f) % 1f; val a = (if (i == 0) 31 else 1) + (sin(p * 9f) * 1.2f).roundToInt(); val b = 14 - (p * 13).toInt(); val c = if (i == 0) bandColors[3] else SEA
            put(a, b + 3, c); put(a + 1, b + 3, c); put(a, b + 4, c); put(a + 1, b + 4, c); for (k in 0..3) put(a + 2, b + k, c); put(a + 3, b, c); put(a + 3, b + 1, c) }
    }
    Mood.TRAVEL -> {
        // Une carte, un itinéraire qui avance, un avion qui passe.
        val y = ground - 8; for (i in 0..19) { val fold = if ((i / 5) % 2 == 0) 0 else 1; for (j in 0..7) put(8 + i, y + j + fold, if (j == 7) LINE else if ((i / 5) % 2 == 0) PAPER else MIST) }
        for ((a, b, w) in listOf(Triple(10, 1, 4), Triple(9, 2, 5), Triple(19, 4, 5), Triple(18, 5, 7))) box(a, y + b, w, 1, bandColors[2]); box(14, y + 5, 3, 1, BLUE); box(22, y + 1, 4, 1, BLUE)
        val way = listOf(10 to 5, 11 to 4, 13 to 4, 15 to 3, 17 to 3, 19 to 2, 21 to 3, 23 to 3); val n = (t * 3).toInt() % 12
        way.take(n).forEach { (a, b) -> put(a, y + b, CORAL) }; if (n > 8) { put(25, y + 2, CORAL); put(24, y + 1, CORAL); put(26, y + 1, CORAL); put(25, y + 1, CORAL) }
        hands(7, 28, y + 3)
        val x = ((t * 9) % 52).toInt() - 8; box(x, 2, 7, 1, STEEL); put(x, 1, STEEL); put(x + 2, 3, STEEL); put(x + 3, 3, STEEL); put(x + 1, 4, STEEL); put(x + 3, 1, STEEL); for (i in 0..3) put(x - 2 - i * 2, 2, MIST)
    }
    Mood.TRANSLATING -> {
        val other = (t / 1.1f).toInt() % 2
        fun bubble(x: Int, c: Int, ink: Int, tail: Int, rows: List<String>) { box(x + 1, 0, 6, 8, c); box(x, 1, 8, 6, c); put(tail, 8, c); stamp(rows, x + 1, 1, ink) }
        bubble(0, if (other == 0) bandColors[2] else LINE, COAL, 5, listOf("..#...", ".#.#..", "#...#.", "#####.", "#...#."))
        bubble(28, if (other == 1) SUN else LINE, COAL, 30, listOf("..#...", "#####.", ".#.#..", "..#...", "##.##."))
    }
    Mood.PHOTO -> {
        val y = ground - 9; box(9, y + 1, 18, 8, COAL); box(12, y, 5, 1, COAL); box(10, y + 2, 16, 1, bandColors[2])
        for (j in -3..3) for (i in -3..3) { val d = hypot(i.toFloat(), j.toFloat()); if (d <= 3.3f) put(18 + i, y + 5 + j, if (d > 2.3f) STEEL else if (i - j > 1) BLUE else SEA) }
        box(23, y + 1, 2, 1, SUN); hands(8, 27, y + 4)
        val p = t % 2.4f; if (p < .22f) { for (i in 1..4) for ((a, b) in listOf(1 to -1, 0 to -1, 1 to 0, -1 to -1)) put(24 + a * i, y + b * i, if (i < 3) PAPER else SUN) }
    }
    Mood.PHONING -> {
        val y = ground - 12; box(21, y, 9, 13, COAL); box(22, y + 1, 7, 10, bandColors[3]); box(24, y + 11, 3, 1, STEEL)
        val on = (t * 2.5f).toInt() % 6; for (i in 0..5) box(23 + i % 2 * 3, y + 2 + i / 2 * 3, 2, 2, if (i == on) SUN else bandColors[1])
        for (j in 0..2) { put(30, y + 6 + j, skin[1]); put(20, y + 5 + j * 2, skin[1]); put(21, y + 5 + j * 2, skin[2]) }
    }
    Mood.SUNNY -> {
        // Lunettes noires et soleil qui tourne.
        val y = (top + 1f).roundToInt()
        for (s in intArrayOf(-1, 1)) { val x = (hx + s * 7f).roundToInt() - 5; box(x, y, 10, 4, COAL); box(x + 1, y + 4, 8, 1, COAL); val g = ((t * 6) % 26).toInt(); for (j in 0..3) if (g + 3 - j in 1..8) put(x + g + 3 - j, y + j, MIST); put(x + 1, y + 1, STEEL) }
        box((hx - 3).roundToInt(), y + 1, 6, 1, COAL)
        val turn = (t * 1.6f).toInt() % 2; for (j in -2..2) for (i in -2..2) if (abs(i) + abs(j) < 4) put(32 + i, 3 + j, if (i + j > 1) AMBER else SUN)
        for ((a, b) in if (turn == 0) listOf(-4 to 0, 0 to 4, -3 to 3) else listOf(-4 to 1, 1 to 4, -4 to -1, -1 to 4)) put(32 + a, 3 + b, SUN)
    }
    Mood.RAINY -> {
        for (i in 0..9) { val x = intArrayOf(0, 2, 34, 32, 1, 35, 3, 33, 0, 34)[i]; val y = ((t * 22 + i * 7.3f) % 36).toInt(); behind(x, y, BLUE); behind(x, y - 1, SEA) }
        for (x in intArrayOf(1, 33)) if (((t * 4).toInt() + x) % 3 == 0) { behind(x - 1, 31, BLUE); behind(x + 1, 31, BLUE) }
        // Parapluie aux cinq couleurs.
        val edge = intArrayOf(7, 11, 13, 14, 15); for (y in 0..4) for (i in -edge[y] until edge[y]) put(18 + i, y, bandColors[((i + 15) / 6).coerceIn(0, 4)]); for (i in -15 until 15) if ((i + 15) % 6 !in 2..3) put(18 + i, 5, bandColors[((i + 15) / 6).coerceIn(0, 4)])
        for (y in 5..ground - 6) put(31, y, COAL); put(30, ground - 5, COAL); put(31, ground - 5, COAL)
        for (i in 0..3) { put(27 + i, ground - 7 - i, skin[3]); put(27 + i, ground - 6 - i, skin[4]) }; for (j in 0..2) { put(30, ground - 11 + j, skin[2]); put(31, ground - 11 + j, skin[1]); put(32, ground - 11 + j, skin[2]) }
    }
    Mood.SNOWY -> {
        val x = hx.roundToInt(); val y = top.roundToInt()
        box(x - 4, y - 1, 8, 2, PAPER); box(x - 4, y - 4, 8, 3, CORAL); box(x - 3, y - 5, 6, 1, CORAL); for (i in -3..3 step 2) box(x + i, y - 4, 1, 3, 0xFFE24B55.toInt()); box(x - 1, y - 7, 3, 2, MIST)
        val n = (mouth + 3).roundToInt(); for (i in -9..8) { val d = if (abs(i + .5f) > 7) -1 else 0; put(x + i, n + d, CORAL); put(x + i, n + 1 + d, if (i % 3 == 0) PAPER else CORAL) }; box(x + 5, n + 2, 3, 5, CORAL); box(x + 5, n + 6, 3, 1, PAPER)
        for (i in 0..11) { val a = ((i * 11 + sin(t + i) * 1.6f).roundToInt() + 36) % 36; val b = ((t * 6 + i * 5.7f) % 34).toInt(); behind(a, b, BLUE) }
        for (i in 0..35) if (i !in 5..30) behind(i, 32, MIST)
    }
    Mood.STORMY -> {
        for (i in 0..7) { val a = intArrayOf(0, 3, 33, 35, 1, 34, 2, 32)[i]; val b = ((t * 26 + i * 5.1f) % 36).toInt(); behind(a, b, SEA); behind(a - 1, b + 1, SEA) }
        val grey = 0xFF6B8A7A.toInt(); box(9, 2, 18, 3, grey); box(12, 0, 7, 2, STEEL); box(19, 1, 5, 1, STEEL); box(10, 4, 16, 1, 0xFF4B6558.toInt())
        if (t % 1.9f < .5f && (t * 14).toInt() % 3 != 0) for ((a, b) in listOf(3 to 4, 2 to 5, 2 to 6, 1 to 7, 1 to 8, 2 to 8, 3 to 8, 2 to 9, 2 to 10, 1 to 11, 1 to 12, 0 to 13)) { put(a, b, SUN); put(a + 1, b, AMBER) }
    }
    Mood.CLOUDY -> {
        val x = ((t * 3.2f) % 54).toInt() - 16; box(x, 3, 15, 2, 0xFFBBD2C4.toInt()); box(x + 2, 1, 6, 2, MIST); box(x + 3, 0, 4, 1, MIST); box(x + 8, 2, 4, 1, MIST); box(x + 1, 5, 13, 1, STEEL)
    }
    else -> Unit
} }
