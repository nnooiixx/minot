package fr.minot.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toArgb
import fr.minot.ui.theme.Calm
import fr.minot.ui.theme.Motion
import kotlin.math.*

/** Une seule famille de verts, relevée de corail et d’eau. */
private val pixels = mapOf(
    'Y' to Color(0xFFE4F24A), 'A' to Color(0xFFA5E53C), 'O' to Color(0xFF55CE4E),
    'R' to Color(0xFF17A04C), 'D' to Color(0xFF0A6B3D), 'I' to Color(0xFF0C1F14),
    'W' to Color(0xFFFBFFF0), 'P' to Color(0xFF9FE8D2), 'V' to Color(0xFF0A6B3D),
    'B' to Color(0xFF17A04C), 'C' to Color(0xFF7FDDBE), 'G' to Color(0xFF55CE4E),
    'S' to Color(0xFFDCEBE0), 'Q' to Color(0xFFBBD2C4), 'N' to Color(0xFF93B09F), 'M' to Color(0xFF6B8A7A),
    'T' to Color(0xFF0A6B3D), 'L' to Color(0xFFC9EF6A), 'F' to Color(0xFFFF8F73)
)
enum class Sprite(val rows: List<String>) {
    GLOBE(listOf(
        "....CCCC....",
        "..CCCLLLGG..",
        ".CWCLLLGGGG.",
        ".CWCCCGGCCB.",
        "CCCGCCCCCBBB",
        "CCLLGGCCCGBB",
        "BCGLGGGCBGTB",
        "BBBGGGBBBTTB",
        ".BBGGTBBBBB.",
        ".BBGTBBBBBB.",
        "..BTBBBBBB..",
        "....BBBB....")),
    IDEA(listOf("....YY....",".Y......Y.","...YYYY...","..YWYYYA..","O.YWYYYA.O","..AYYYAA..","...AAAA...","...OOOO...","....RR....","....DD....")),
    WRITE(listOf(".......OO.","......YPRO",".....YAVR.","....YAAO..","...YAAO...","..YAAO....",".YAAO.....",".WAO......","IW...FFFFF","..........")),
    PLUG(listOf("...Y..Y...","...Y..Y...","..LLLLLL..","..GGGGGG..","..GGGGGT..","...GGTT...","....TT....","....TT....","...TT.....","TTTT......")),
    CODE(listOf("......C...", ".....CC...", "..B..C.B..",".BB.C..BB.","BB..C...BB",".VV.C..VV.","..V.C..V..","...PP.....","...P......","..........")),
    COMPASS(listOf("...CCCC...","..CBBBBB..",".CBWWWWBB.","CBWWWFRWWB","CBWWFRRWWB","CBWBBRWWWB","CBWBBWWWWB",".BBWWWWBB.","..BBBBBB..","...VVVV...")),
    MOUNTAIN(listOf(".......YY...", "......YYYA..","......YAA...", "....WW......","...WCWW..C..","..CBBCCWCBC.",".CBBCBBCCBBB","BBBCBBVBBVVB","BVBBVPVVPVVV","VVVPPVVVVVVV")),
    FLOWER(listOf("....FF....",".FF.FF.FF.",".FROOOORF.","..OAYYAO..","FFOYWYAOFF","FROAYYAORF","..OOAAOO..",".FR.OO.RF.",".FF.GG.FF.","...LGGT...")),
    TREE(listOf(".....L....","....LLL...","...LLGGG..","....LGG...","..LLGGGT..","...LGGGG..",".LGGGGGGT.","LGGGGGGTTT","....OO....","....DD....")),
    WAVE(listOf("....CCCC..","..CCWWWWC.",".CCWBB..WW",".CBBB.....","CBBV....WC","CBBB..WWCB","BCBBCCCBBC","BBCBBBBCBB","VBBCBBCBBV","VVBBBBBVVV")),
    MIC(listOf("....YY....","...YAAA...","...YAAA...","...AOOO...",".O.OOOO.O.",".O.RRRR.O.",".R..RR..R.","..RRRRRR..","....DD....","...DDDD...")),
    STAR(listOf("....YY....","....YY....","...AYYA...","..AYWWYA..","YYYWWWWYYY","AAAWWWWAAA","..OAYYAO..","...ORRO...","....RR....","....DD....")),
    SUN(listOf(".....YY.....",".Y...YY...Y.","..Y......Y..","....YYYY....","...YWWYYA...","YY.YWYYYA.YY","YY.YYYYAA.YY","...YYYAAO...","....AAAO....","..Y......Y..",".Y...YY...Y.",".....YY.....")),
    MOON(listOf("....YYYY....","..YYYA......",".YYYA...W...",".YYA........","YYYA.....W..","YYYA........","YYYA........","YYYYA....A..",".YYYYA..AA..",".YYYYYYYYA..","..AYYYYAA...","....AAAA....")),
    CLOUD(listOf("............","............",".....SSS....","...SSSSSQ...","..SSSSSSQQ..",".SSSSSSQQQQ.","SSSSSSQQQQQQ","SSSSQQQQQQNN","QQQQQQQQNNNN",".NNNNNNNNNN.","............","............")),
    SUNCLOUD(listOf("......Y..Y..",".Y..YYYY....","...YSSYYA...","...YSYYYA.Y.","..SSSYYAA...",".SSSSSQAO...","SSSSSSQQQQ..","SSSSSQQQQQQ.","SSQQQQQQQNNN","QQQQQQNNNNNN",".NNNNNNNNNN.","............")),
    NIGHTCLOUD(listOf(".....YYYY...","....YYA...S.","...YYA......","...YYA......","..SSSYYA.A..",".SSSSSQYAA..","SSSSSSQQQQ..","SSSSSQQQQQQ.","SSQQQQQQQNNN","QQQQQQNNNNNN",".NNNNNNNNNN.","............")),
    RAIN(listOf("....SSSS....","..SSSSSQQQ..",".SSSSSQQQQQ.","SSSSQQQQQQNN","QQQQQQQNNNNN",".NNNNNNNNNN.","..C...C...C.",".CB..CB..CB.",".B...B...B..","...C...C....","..CB..CB....","..B...B.....")),
    SNOW(listOf("....WWWW....","..WWWWWSSS..",".WWWWWSSSSS.","WWWWSSSSSSNN","SSSSSSSNNNNN",".NNNNNNNNNN.","..P...P...P.",".PWP.PWP.PWP","..P...P...P.","....P...P...","...PWP.PWP..","....P...P...")),
    STORM(listOf("....SSSS....","..SSSSSNNN..",".SSSSSNNNNN.","SSSSNNNNNNMM","NNNNNNNMMMMM",".MMMMMMMMMM.",".C...YY...C.","C...YYA..C..","...YYYYA....","....YYA..C..",".C..YA..C...","C...A.......")),
    PHOTO(listOf("............","...DDDD.....","..DGGGGD.YY.",".DDDDDDDDDD.",".DGGWWWWGGD.",".DGWCCCCWGD.",".DGWCWCBWGD.",".DGWCCBBWGD.",".DGWCBBBWGD.",".DGGWWWWGGD.",".DDDDDDDDDD.","............")),
    BELL(listOf(".....YY.....","....YYYY....","...YWYYAA...","...YWYYAA...","..YYWYYAAA..","..YYYYYAAA..","..YYYYAAAO..",".YYYYYAAAOO.","YYYYAAAAOOOO","OOOOOOOORRRR","....RRRR....",".....DD.....")),
    SLATE(listOf("RRRRRRRRRR","RIIIIIIIIR","RIWIIIIYIR","RWWWIIYIIR","RIWIIYIIIR","RIIIYIIIIR","RIIYIIWWWR","RIIIIIIIIR","RRRRRRRRRR","..........")),
    POT(listOf("...S..S...","..S..S....","...S..S...","....DD....",".OOOOOOOO.","DDDDDDDDDD","DGGGGGGGGD",".GGGGGGGT.",".GGGGGGGT.","..TTTTTT..")),
    NOTE(listOf("...GGGGGG.","...GGGGGG.","...G....G.","...G....G.","...G....G.","...G..BBB.",".BBB.BBBB.","BBBB.BBB..","BBB.......","..........")),
    BUBBLES(listOf(".OOOOOO...","OOOOOOOO..","OOWWWWOO..","OOOOOOOO..",".OOOOOOFF.",".O..FFFFFF","....FFWWFF","....FFFFFF",".....FFFF.",".......F..")),
    PAGE(listOf(".SSSSSS...",".SWWWWSS..",".SWWWWSSS.",".SWWWWWWS.",".SWRRRRWS.",".SWWWWWWS.",".SWRRRRWS.",".SWWWWWWS.",".SWRRWWWS.",".SSSSSSSS.")),
    LEAF(listOf("..GG..GG..",".GWIGGWIG.",".GWWGGWWG.","GGGGGGGGGG","GIGGGGGGIG","GGIIIIIIGG",".GGGGGGGG.","..LLLLLL..",".TGLLLLGT.","TTT....TTT")),
}
private fun DrawScope.paint(rows: List<String>) {
    val scale = floor(min(size.width / rows.first().length, size.height / rows.size)).coerceAtLeast(1f)
    val left = round((size.width - rows.first().length * scale) / 2)
    val top = round((size.height - rows.size * scale) / 2)
    rows.forEachIndexed { y, row ->
        // Les pixels voisins de même couleur sont dessinés en une seule fois.
        var x = 0
        while (x < row.length) {
            var end = x + 1
            while (end < row.length && row[end] == row[x]) end++
            pixels[row[x]]?.let { drawRect(it, Offset(left + x*scale, top + y*scale), Size((end-x)*scale, scale)) }
            x = end
        }
    }
}

@Composable
fun Pixel(sprite: Sprite, modifier: Modifier = Modifier) { Canvas(modifier) { paint(sprite.rows) } }

/** Dessine une grille en regroupant les pixels voisins de même couleur. */
internal inline fun runs(cells: IntArray, width: Int, draw: (x: Int, y: Int, length: Int, color: Int) -> Unit) {
    for (y in 0 until cells.size / width) {
        var x = 0
        while (x < width) {
            val c = cells[y * width + x]
            var end = x + 1
            while (end < width && cells[y * width + end] == c) end++
            if (c != 0) draw(x, y, end - x, c)
            x = end
        }
    }
}

/**
 * La rainette. Chaque humeur vise une posture et le corps la rejoint en glissant : les changements d’humeur s’enchaînent sans coupure.
 * [halo] entoure la silhouette d’un liseré, pour la détacher d’un décor de même couleur.
 * [mouth] est lu à chaque image pendant que Groak parle : la bouche et la gorge suivent la voix.
 */
@Composable
fun Mascot(modifier: Modifier = Modifier, mood: Mood = Mood.IDLE, mouth: () -> Float = { 0f }, halo: Color = Color.Unspecified) {
    val motion = Motion.current
    val calm by rememberUpdatedState(Calm.current)
    val wanted by rememberUpdatedState(mood)
    val level by rememberUpdatedState(mouth)
    val rig = remember { stillPose(mood).first }
    var cells by remember { mutableStateOf(stillPose(mood).let { (pose, t) -> frog(pose, t, mood) }) }
    if (!motion) LaunchedEffect(mood) { cells = stillPose(mood).let { (pose, t) -> frog(pose, t, mood) } }
    else LaunchedEffect(Unit) {
        val goal = Pose()
        val live = Pose()
        rig.v.copyInto(live.v)
        var now = wanted; var born = 0L; var last = 0L
        while (true) {
            withInfiniteAnimationFrameNanos { frame ->
                if (born == 0L || wanted != now) { born = frame; now = wanted }
                val dt = ((frame - last) / 1e9f).coerceIn(0f, .1f)
                last = frame
                val t = (frame - born) / 1e9f
                aim(now, t, level().coerceIn(0f, 1f), goal)
                for (i in live.v.indices) live.v[i] += (goal.v[i] - live.v[i]) * (1 - exp(-dt * SPEED[i]))
                val next = frog(live, t, now)
                if (!next.contentEquals(cells)) cells = next
            }
            // Trente images par seconde suffisent à un dessin en pixels et ménagent la batterie.
            kotlinx.coroutines.delay(if (calm) 58 else 25)
        }
    }
    Canvas(modifier) {
        val scale = floor(min(size.width / FROG_W, size.height / FROG_H)).coerceAtLeast(1f)
        val left = round((size.width - FROG_W * scale) / 2)
        val top = round(size.height - FROG_H * scale)
        if (halo != Color.Unspecified) runs(cells, FROG_W) { x, y, length, _ -> drawRect(halo, Offset(left + (x - 1) * scale, top + (y - 1) * scale), Size((length + 2) * scale, 3 * scale)) }
        runs(cells, FROG_W) { x, y, length, color -> drawRect(Color(color), Offset(left + x * scale, top + y * scale), Size(length * scale, scale)) }
    }
}
/** Vivacité de chaque partie du corps, dans l’ordre de Pose : les paupières claquent, la tête s’incline doucement. */
private val SPEED = floatArrayOf(16f, 16f, 45f, 30f, 28f, 14f, 20f, 26f, 60f, 26f, 8f, 20f, 20f, 3f, 3f, 40f, 20f, 10f, 30f)

/** Les mêmes dessins hors de Compose, pour le widget et les raccourcis. */
private fun bitmap(side: Int, background: Int, width: Int, height: Int, margin: Int, draw: (rect: (x: Int, y: Int, length: Int, color: Int) -> Unit) -> Unit): android.graphics.Bitmap {
    val bitmap = android.graphics.Bitmap.createBitmap(side, side, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    if (background != 0) canvas.drawColor(background)
    val scale = ((side - margin * 2) / maxOf(width, height)).coerceAtLeast(1)
    val left = (side - width * scale) / 2
    val top = (side - height * scale) / 2
    val paint = android.graphics.Paint()
    draw { x, y, length, color ->
        paint.color = color
        canvas.drawRect((left + x * scale).toFloat(), (top + y * scale).toFloat(), (left + (x + length) * scale).toFloat(), (top + (y + 1) * scale).toFloat(), paint)
    }
    return bitmap
}
internal fun spriteBitmap(sprite: Sprite, side: Int, background: Int) = bitmap(side, background, sprite.rows.first().length, sprite.rows.size, side / 4) { rect ->
    sprite.rows.forEachIndexed { y, row -> row.forEachIndexed { x, key -> pixels[key]?.let { rect(x, y, 1, it.toArgb()) } } }
}
internal fun frogBitmap(mood: Mood, side: Int) = bitmap(side, 0, FROG_W, FROG_H, 0) { rect -> runs(stillPose(mood).let { (pose, t) -> frog(pose, t, mood) }, FROG_W) { x, y, n, c -> rect(x, y, n, c) } }
