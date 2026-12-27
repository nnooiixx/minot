package fr.minot.ui

import kotlin.math.*

enum class Mood { IDLE, HELLO, LISTENING, THINKING, READING, SEARCHING, SPEAKING, HAPPY, SLEEPY, SAD, HOT,
    // Selon le sujet, voir Subject.kt et Props.kt.
    CODING, COUNTING, WRITING, COOKING, MUSIC, TRAVEL, TRANSLATING, PHOTO, PHONING, SUNNY, CLOUDY, RAINY, SNOWY, STORMY }

/** Couleurs de la rainette, du haut vers le bas. Les mêmes bandes servent dans toute l’application. */
internal val bandColors = intArrayOf(0xFFE4F24A.toInt(), 0xFFA5E53C.toInt(), 0xFF55CE4E.toInt(), 0xFF17A04C.toInt(), 0xFF0A6B3D.toInt())
private const val INK = 0xFF0C1F14.toInt()
private const val WHITE = 0xFFFBFFF0.toInt()
private const val BELLY = 0xFFF3F8C2.toInt()
private const val BELLY_SHADE = 0xFFD5E88A.toInt()
private const val CHEEK = 0xFFFF9C7E.toInt()
private const val TONGUE = 0xFFFF6B6B.toInt()
private const val SKY = 0xFF6FD6E8.toInt()
private const val DEEP = 0xFF07492C.toInt()

/** Posture complète. Toutes les valeurs glissent de l’une à l’autre : aucune image n’est figée d’avance. */
internal class Pose {
    val v = FloatArray(COUNT)
    var lookX by v.slot(0); var lookY by v.slot(1)
    /** 0 ouvert, 1 fermé. */ var lid by v.slot(2)
    /** Yeux en arc quand elle est contente. */ var joy by v.slot(3)
    var mouth by v.slot(4)
    /** 1 sourire, -1 moue. */ var smile by v.slot(5)
    /** Gorge gonflée. */ var throat by v.slot(6)
    /** Positif : tassée. Négatif : étirée. */ var squash by v.slot(7)
    var lift by v.slot(8)
    /** Main droite levée. */ var hand by v.slot(9)
    var tilt by v.slot(10)
    /** Main au menton. */ var chin by v.slot(11)
    var book by v.slot(12)
    var heat by v.slot(13)
    var gloom by v.slot(14)
    var tongue by v.slot(15)
    var lens by v.slot(16)
    /** Yeux agrandis par l’attention. */ var wide by v.slot(17)
    /** Mains prises par un objet. */ var load by v.slot(18)
    companion object { const val COUNT = 19 }
}
private class Slot(val at: Int) {
    operator fun getValue(pose: Any?, p: kotlin.reflect.KProperty<*>) = (pose as Pose).v[at]
    operator fun setValue(pose: Any?, p: kotlin.reflect.KProperty<*>, value: Float) { (pose as Pose).v[at] = value }
}
@Suppress("UnusedReceiverParameter") private fun FloatArray.slot(at: Int) = Slot(at)

/** Postures visées par humeur, à l’instant [t] en secondes. [level] : volume de la voix, de 0 à 1. */
internal fun aim(mood: Mood, t: Float, level: Float, out: Pose) = out.run {
    v.fill(0f)
    val breath = sin(t * 2.1f)
    squash = breath * .35f
    smile = .6f
    when (mood) {
        Mood.IDLE -> {
            // Un petit programme de vie : regards, bond, mouche.
            when (val s = t % 17f) {
                in 3f..4.6f -> lookX = -1f
                in 4.6f..6f -> lookX = 1f
                in 8f..8.9f -> hop((s - 8f) / .9f, 5f)
                in 11.4f..12.8f -> { lookX = 1f; lookY = -1f }
                in 12.8f..13.1f -> { lookX = 1f; lookY = -1f; tongue = 1f; mouth = .5f }
                in 13.1f..14.4f -> { joy = 1f; smile = 1f }
                // Son coassement, qui lui donne son nom.
                in 14.8f..16.8f -> { val g = max(0f, sin((s - 14.8f) * 2 * PI.toFloat())); throat = g; squash = g * .8f; lid = if (g > .3f) .45f else 0f; smile = 1f }
            }
        }
        Mood.HELLO -> { hand = .75f + sin(t * 11f) * .25f; smile = 1f; mouth = .45f; tilt = sin(t * 2.6f) * .8f; if (t % 4f < .8f) hop(t % 4f / .8f, 4f) }
        Mood.LISTENING -> { wide = 1f; tilt = sin(t * 1.7f) * .7f; squash = -.4f + breath * .2f - level * .8f; smile = .4f; lookY = -.3f }
        Mood.THINKING -> { chin = 1f; lookY = -1f; lookX = if (t % 4.4f < 2.2f) 1f else -1f; smile = 0f; tilt = if (t % 4.4f < 2.2f) .8f else -.4f }
        Mood.READING -> { book = 1f; lookY = 1f; lookX = -1f + (t % 1.5f) / 1.5f * 2f; smile = .3f }
        Mood.SEARCHING -> { lens = 1f; lookX = sin(t * 2.4f); lookY = .4f; tilt = sin(t * 2.4f) * .9f; wide = .5f; smile = .3f }
        Mood.SPEAKING -> { mouth = min(1f, level * 1.5f); throat = level * .9f; squash = -level * .7f + breath * .2f; smile = .8f; lookX = sin(t * .9f) * .6f; hand = if (sin(t * .7f) > .55f) .45f + level * .4f else 0f }
        Mood.HAPPY -> { joy = 1f; smile = 1f; mouth = .35f; if (t % 2.6f < .75f) hop(t % 2.6f / .75f, 6f) }
        Mood.SLEEPY -> { lid = 1f; squash = .9f + sin(t * 1.1f) * .5f; smile = .2f; throat = max(0f, sin(t * 1.1f)) * .35f }
        Mood.SAD -> { gloom = 1f; smile = -1f; lookY = .8f; lid = .35f; squash = .8f }
        Mood.CODING -> { load = 1f; lookY = 1f; lookX = -1f + (t * 9f % 14f) / 7f; smile = .3f; lift = 0f; squash = sin(t * 16f) * .18f }
        Mood.COUNTING -> { load = 1f; val s = t % 2.6f; if (s > 1.3f) { joy = 1f; smile = 1f } else { lookY = 1f; lookX = sin(t * 5f) * .6f; smile = .1f } }
        Mood.WRITING -> { load = 1f; lookY = 1f; lookX = -1f + (t * .55f % 1f * 3f % 1f) * 2f; tilt = -.3f; smile = .5f }
        Mood.COOKING -> { load = 1f; val p = t * .7f % 1f; lookY = if (p < .6f) 1f - 2.2f * sin(p / .6f * PI.toFloat()) else 1f; smile = 1f; squash = if (p < .1f) 1f else breath * .3f; mouth = if (p in .15f.. .5f) .3f else 0f }
        Mood.MUSIC -> { joy = 1f; smile = 1f; tilt = sin(t * 5.2f) * .9f; squash = abs(sin(t * 5.2f)) * 1.2f; mouth = if (t % 5f > 3.4f) .3f + abs(sin(t * 7f)) * .3f else 0f }
        Mood.TRAVEL -> { load = 1f; if (t % 5.8f < 3.4f) { lookY = 1f; lookX = sin(t * 2f) } else { lookY = -1f; lookX = sin(t * .9f); mouth = .3f }; smile = .8f }
        Mood.TRANSLATING -> { val s = if ((t / 1.1f).toInt() % 2 == 0) -1f else 1f; lookX = s; lookY = -.6f; tilt = s * .6f; val m = abs(sin(t * 9f)) * .5f; mouth = m; throat = m * .6f; smile = .8f }
        Mood.PHOTO -> { load = 1f; if (t % 2.4f < .3f) lid = 1f else { lookY = .5f; wide = .6f }; smile = .9f }
        Mood.PHONING -> { load = 1f; lookX = .9f; lookY = .6f; tilt = .4f; smile = .6f; squash = breath * .3f }
        Mood.SUNNY -> { smile = 1f; lid = .45f; tilt = sin(t * 1.6f) * .7f; mouth = if (t % 4f < 1.2f) .3f else 0f }
        Mood.CLOUDY -> { val x = (t * 3.2f % 54f - 8f); lookX = ((x - 18f) / 12f).coerceIn(-1f, 1f); lookY = -1f; smile = .3f }
        Mood.RAINY -> { load = 1f; squash = 1.5f + breath * .25f; lookY = -.4f; lookX = sin(t * .8f); smile = .7f }
        Mood.SNOWY -> { tilt = sin(t * 34f) * .28f; squash = 1.1f; smile = if (t % 4f < 2f) .2f else .9f; lookY = -.5f; lookX = sin(t * .9f) }
        Mood.STORMY -> { val flash = t % 1.9f < .5f; wide = if (flash) 1f else .2f; mouth = if (flash) .45f else 0f; squash = if (flash) 1.6f else .9f; lookY = -.8f; lookX = -.8f; smile = -.3f }
        Mood.HOT -> { heat = 1f; lid = .4f; mouth = .4f + abs(sin(t * 5f)) * .35f; smile = -.4f; squash = .5f + sin(t * 5f) * .4f }
    }
    if (mood != Mood.HAPPY && mood != Mood.SLEEPY && joy < .5f) { val b = t % 3.7f; if (b < .13f || b in .26f.. .37f) lid = 1f }
}

/** Élan, envol, réception : la déformation du corps donne le poids. */
private fun Pose.hop(p: Float, height: Float) {
    when {
        p < .2f -> squash = p / .2f * 2f
        p < .8f -> { val u = (p - .2f) / .6f; lift = 4 * u * (1 - u) * height; squash = -1.4f * (1 - u) + .2f; mouth = .3f }
        else -> squash = 2f * (1 - (p - .8f) / .2f)
    }
}

internal const val FROG_W = 36
internal const val FROG_H = 33

private fun mix(a: Int, b: Int, k: Float): Int {
    if (k <= .01f) return a
    fun c(s: Int) = ((a shr s and 255) + ((b shr s and 255) - (a shr s and 255)) * k).toInt().coerceIn(0, 255) shl s
    return (0xFF shl 24) or c(16) or c(8) or c(0)
}

/** Dessine la rainette dans une grille de pixels. Zéro veut dire transparent. */
internal fun frog(pose: Pose, t: Float, mood: Mood, cells: IntArray = IntArray(FROG_W * FROG_H)): IntArray {
    cells.fill(0)
    fun put(x: Int, y: Int, c: Int) { if (x in 0 until FROG_W && y in 0 until FROG_H) cells[y * FROG_W + x] = c }
    fun tone(c: Int) = mix(mix(c, 0xFFFF8A3C.toInt(), pose.heat * .42f), 0xFF5E93A8.toInt(), pose.gloom * .38f)
    val skin = IntArray(5) { tone(bandColors[it]) }
    val belly = tone(BELLY); val shade = tone(BELLY_SHADE); val deep = tone(DEEP)
    fun oval(cx: Float, cy: Float, rx: Float, ry: Float, color: (Int, Int, Float) -> Int) {
        for (y in floor(cy - ry).toInt()..ceil(cy + ry).toInt()) for (x in floor(cx - rx).toInt()..ceil(cx + rx).toInt()) {
            val dx = (x + .5f - cx) / rx; val dy = (y + .5f - cy) / ry
            if (dx * dx + dy * dy <= 1f) color(x, y, dy).let { if (it != 0) put(x, y, it) }
        }
    }
    val up = pose.lift.roundToInt()
    val q = pose.squash
    val ground = 31 - up
    val lean = pose.tilt
    val top = ground - 22.5f + q * 1.5f              // sommet du crâne
    val wide = 11.6f + q * .9f
    val mid = (top + 6.8f)
    fun band(y: Int): Int { val k = (y - top + 2f) / (ground - top + 1f) * 5f; return skin[k.toInt().coerceIn(1, 4)] }

    // Pattes arrière, repliées au sol, tendues en l’air.
    val stretch = min(4, up)
    for (side in intArrayOf(-1, 1)) {
        val cx = 18f + side * (10.2f + q * .6f)
        oval(cx, ground - 4.2f, 4.6f, 4.4f) { _, _, dy -> if (dy < -.35f) skin[3] else skin[4] }
        for (i in 0..5) put((18 + side * (9 + i)) - if (side < 0) 1 else 0, ground, skin[4])
        for (k in intArrayOf(10, 12, 14)) put((18 + side * k) - if (side < 0) 1 else 0, ground + 1 - if (stretch > 1) 0 else 1, skin[3])
        for (i in 0 until stretch) { put(18 + side * 12, ground + 1 + i, skin[4]); put(18 + side * 13, ground + 1 + i, skin[4]) }
    }
    // Corps, puis tête : deux volumes qui se fondent.
    oval(18f, ground - 7f, 9.6f + q * .8f, 8f - q * .3f) { _, y, _ -> band(y) }
    oval(18f, ground - 4.8f, 6.6f + q * .5f, 5.6f) { _, y, _ -> if (y >= ground - 1) shade else belly }
    val hx = 18f + lean * .9f
    oval(hx, mid + 1.6f, wide, 7.3f - q * .45f) { _, y, _ -> band(y) }
    // Gorge : elle se gonfle avec la voix.
    if (pose.throat > .06f) {
        val r = 3f + pose.throat * 4.6f
        oval(hx, mid + 7.4f + pose.throat * 1.4f, r * 1.25f, r * .82f) { x, y, dy -> if (dy < -.75f) shade else if (x + .5f < hx - r * .35f && dy < -.05f && dy > -.55f) WHITE else belly }
    }
    // Bras avant.
    for (side in intArrayOf(-1, 1)) {
        val x = 18 + side * 5 - if (side < 0) 1 else 0
        val busy = (side > 0 && (pose.hand > .2f || pose.chin > .5f || pose.lens > .5f)) || pose.book > .5f || pose.load > .5f
        if (!busy) { for (y in ground - 5..ground - 1) { put(x, y, skin[3]); put(x + side, y, skin[3]) }
            for (i in -1..2) put(x + side * i, ground, skin[4]); }
    }
    // Yeux : deux dômes au-dessus du crâne.
    val lookX = pose.lookX; val lookY = pose.lookY
    for (side in intArrayOf(-1, 1)) {
        val ex = hx + side * 7f
        val ey = top + 2.2f + side * lean * .8f
        oval(ex, ey, 5.1f, 5f) { _, _, dy -> if (dy < -.45f) skin[1] else skin[2] }
        val r = 3.7f + pose.wide * .45f
        if (pose.joy > .5f) {
            // Arc rieur.
            val x0 = ex.roundToInt(); val y0 = ey.roundToInt()
            for (i in -3..2) { val h = if (i == -3 || i == 2) 1 else if (i == -2 || i == 1) 0 else -1; put(x0 + i, y0 + h, INK); put(x0 + i, y0 + h + 1, if (abs(i * 2 + 1) >= 3) INK else skin[2]) }
        } else {
            val cut = ey - r + pose.lid * 2 * r
            oval(ex, ey, r, r) { _, y, _ -> if (y + .5f < cut) (if (y + 1.5f >= cut) deep else skin[2]) else WHITE }
            if (pose.lid < .8f) {
                val px = ex + lookX * 1.4f; val py = ey + lookY * 1.3f + .2f
                oval(px, py, 1.95f + pose.wide * .3f, 2.4f + pose.wide * .3f) { _, y, _ -> if (y + .5f < cut) 0 else INK }
                if (py - 1.2f > cut) { put((px - 1.1f).roundToInt(), (py - 1.6f).roundToInt(), WHITE) }
            }
        }
    }
    // Bouche large, narines, joues.
    val my = mid + 4.2f
    val half = 6
    if (pose.mouth > .12f) {
        val h = pose.mouth * 4.2f
        val w = 5.4f - pose.mouth * .8f
        oval(hx, my + h * .25f, w, max(1.05f, h * .75f)) { _, _, dy -> if (dy > .25f && h > 1.6f) TONGUE else INK }
        if (pose.smile > .3f) { put((hx - w - 1).roundToInt(), (my - 1).roundToInt(), INK); put((hx + w).roundToInt(), (my - 1).roundToInt(), INK) }
    } else for (i in -half until half) {
        val u = (i + .5f) / half
        put((hx + i).roundToInt(), (my + 1f - u * u * 2.6f * pose.smile).roundToInt(), INK)
    }
    put((hx - 1.6f).roundToInt(), (mid + .6f).roundToInt(), skin[4]); put((hx + 1.2f).roundToInt(), (mid + .6f).roundToInt(), skin[4])
    if (pose.smile > .5f || pose.heat > .4f) for (side in intArrayOf(-1, 1)) for (i in 0..1) put((hx + side * 8.8f + i - 1f).roundToInt(), (my - .2f).roundToInt(), CHEEK)

    // Accessoires et mains.
    if (pose.hand > .2f) {
        // Bras levé à côté de l’œil, main ouverte.
        val sway = ((pose.hand - .75f) * 9f).roundToInt()
        val x1 = 32 + sway; val y1 = ground - (11 + pose.hand * 5).roundToInt()
        for (i in 0..8) { val x = 27 + ((x1 - 27) * i / 8f).roundToInt(); val y = (ground - 6 + (y1 - ground + 6) * i / 8f).roundToInt(); put(x, y, skin[3]); put(x + 1, y, skin[3]); put(x, y + 1, skin[4]); put(x + 1, y + 1, skin[4]) }
        for ((dx, dy) in listOf(-1 to 0, 0 to 0, 1 to 0, 2 to 0, 0 to -1, 1 to -1, -2 to -2, -2 to -1, 0 to -3, 0 to -2, 2 to -2, 2 to -3, 3 to -1)) put(x1 + dx, y1 + dy, if (dy == 0) skin[2] else skin[1])
    }
    if (pose.chin > .5f) {
        for (i in 0..4) { put(25 - i / 2, ground - 5 - i, skin[3]); put(26 - i / 2, ground - 5 - i, skin[3]) }
        val cy = (my + 3.4f).roundToInt()
        for (x in 21..24) { put(x, cy, skin[1]); put(x, cy + 1, skin[2]) }
        put(21, cy - 1, skin[1]); put(23, cy - 1, skin[1])
        val dots = (t * 2.2f).toInt() % 4
        for (i in 0 until dots) { val x = 29 + i * 2; val y = 5 - i * 2; put(x, y, bandColors[2 - i]); if (i > 0) { put(x + 1, y, bandColors[2 - i]); put(x, y - 1, bandColors[2 - i]); put(x + 1, y - 1, bandColors[2 - i]) } }
    }
    if (pose.book > .5f) {
        val by = ground - 7; val turn = t % 3f
        for (y in 0..7) for (x in -9..8) { val edge = x == -9 || x == 8 || y == 7; put(18 + x, by + y + if (abs(x + .5f) > 7f) 0 else if (abs(x + .5f) < 1.5f) 1 else 0, if (edge) deep else if (x == -1 || x == 0) BELLY_SHADE else WHITE) }
        for (y in intArrayOf(2, 4)) for (x in 2..6) { put(18 + x - 1, by + y, bandColors[3]); if (x < 6 - y / 3) put(18 - x - 1, by + y, bandColors[3]) }
        if (turn < .5f) { val k = (turn / .5f * 14).toInt(); for (y in -1..5) { put(25 - k, by + y, BELLY); put(26 - k, by + y, BELLY_SHADE) } }
        for (side in intArrayOf(-1, 1)) for (y in 3..5) { put(if (side < 0) 8 else 27, by + y, skin[2]); put(if (side < 0) 9 else 26, by + y, skin[1]) }
    }
    if (pose.lens > .5f) {
        val lx = 25 + (lookX * 2).roundToInt(); val ly = ground - 9
        oval(lx + .5f, ly + .5f, 4.6f, 4.6f) { x, y, _ -> val d = hypot(x - lx.toFloat(), y - ly.toFloat()); if (d > 3.2f) INK else if (x - y > lx - ly + 1) 0xFFDDF7F2.toInt() else SKY }
        for (i in 0..2) { put(lx + 3 + i, ly + 4 + i, INK); put(lx + 4 + i, ly + 4 + i, INK) }
        put(lx + 4, ly + 6, skin[2]); put(lx + 5, ly + 7, skin[2]); put(lx + 4, ly + 7, skin[1])
    }
    if (pose.tongue > .3f) {
        val tx = 34; val ty = 9; val sx = (hx + 1).roundToInt(); val sy = my.roundToInt()
        for (i in 0..16) { val x = sx + ((tx - sx) * i * min(1f, pose.tongue) / 16f).roundToInt(); val y = sy + ((ty - sy) * i * min(1f, pose.tongue) / 16f).roundToInt(); put(x, y, TONGUE); put(x, y + 1, TONGUE) }
    }
    if (mood == Mood.IDLE && t % 17f in 10.6f..12.95f) { val s = t % 17f - 10.6f; val fx = 34 - (sin(s * 5f) * 1.4f).roundToInt(); val fy = 9 + (cos(s * 7f) * 1.6f).roundToInt(); put(fx, fy, INK); put(fx - 1, fy - if ((s * 16).toInt() % 2 == 0) 1 else 0, SKY); put(fx + 1, fy - if ((s * 16).toInt() % 2 == 0) 1 else 0, SKY) }
    if (mood == Mood.SLEEPY) for (i in 0..1) {
        val p = (t * .45f + i * .5f) % 1f; val x = 27 + (p * 5).toInt(); val y = 9 - (p * 8).toInt(); val n = if (p > .45f) 3 else 2
        for (k in 0 until n) { put(x + k, y, SKY); put(x + k, y + n - 1, SKY); put(x + n - 1 - k, y + k, SKY) }
    }
    if (mood == Mood.HOT) for (i in 0..1) { val p = (t * .8f + i * .5f) % 1f; val x = if (i == 0) 33 else 2; val y = 8 + (p * 9).toInt(); put(x, y, SKY); put(x, y + 1, SKY); if (p > .3f) put(x + 1, y + 1, SKY) }
    if (mood == Mood.SAD) { val p = (t * .6f) % 1f; val y = (top + 6 + p * 11).toInt(); put((hx - 8).toInt(), y, SKY); put((hx - 8).toInt(), y + 1, SKY) }
    Scene(cells, skin, hx, top, my, ground).prop(mood, t)
    if (mood == Mood.LISTENING) for (side in intArrayOf(-1, 1)) for (k in 0..1) if (((t * 3).toInt() + k) % 3 != 0) { val x = if (side < 0) 2 - k * 2 else 33 + k * 2; val r = 1 + k * 2; for (y in -r..r) put(x + if (abs(y) == r) -side else 0, 15 + y, bandColors[2 + k]) }
    return cells
}

/** Posture tenue quand les animations sont coupées, et pour l’icône. */
internal fun stillPose(mood: Mood): Pair<Pose, Float> { val t = when (mood) { Mood.IDLE -> 1.2f; Mood.HAPPY -> 1.4f; Mood.HELLO -> 1.6f; Mood.THINKING -> 1.45f; Mood.READING -> .9f; Mood.PHOTO -> 2.45f; Mood.STORMY -> 1.96f; Mood.CODING -> 4.2f; Mood.COOKING -> .5f; Mood.TRAVEL -> 2.6f; Mood.CLOUDY -> 6f; Mood.WRITING -> 1.4f; else -> 1.3f }; return Pose().also { aim(mood, t, .6f, it) } to t }
