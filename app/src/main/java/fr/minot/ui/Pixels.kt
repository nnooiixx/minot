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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import fr.minot.ui.theme.Motion
import fr.minot.ui.theme.Night
import kotlinx.coroutines.delay
import kotlin.math.*
import kotlin.random.Random

private val pixels = mapOf(
    'Y' to Color(0xFFFFDB24), 'A' to Color(0xFFFFAD0B), 'O' to Color(0xFFFF7920),
    'R' to Color(0xFFFA5013), 'D' to Color(0xFFD73412), 'I' to Color(0xFF231B28),
    'W' to Color(0xFFFFF7CE), 'P' to Color(0xFFAE92FF), 'V' to Color(0xFF7551D0),
    'B' to Color(0xFF3779D8), 'C' to Color(0xFF72CDFF), 'G' to Color(0xFF35B38A),
    'T' to Color(0xFF007E6D), 'L' to Color(0xFF9BE7A4), 'F' to Color(0xFFF5799A)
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
    MINOT(listOf("........YY........",
        ".......YWWY.......",
        "........OO........",
        "....YYYYYYYYYY....",
        "..YYAAAAAAAAAAYY..",
        "..AAOOOOOOOOOOAA..",
        ".OOOIIIIIIIIIIOOO.",
        ".OOIIWWIIIIWWIIOO.",
        "DOOIIWWIIIIWWIIOOD",
        "DDRIIYYIIIIYYIIRDD",
        ".DRRIIIIIIIIIIRRD.",
        "..DRRRRRRRRRRRRD..",
        "....DDDDDDDDDD....",
        "....RRR....RRR....",
        "...DDDD....DDDD...")),
    IDEA(listOf("....YY....",".Y......Y.","...YYYY...","..YWYYYA..","O.YWYYYA.O","..AYYYAA..","...AAAA...","...OOOO...","....RR....","....DD....")),
    WRITE(listOf(".......OO.","......YPRO",".....YAVR.","....YAAO..","...YAAO...","..YAAO....",".YAAO.....",".WAO......","IW...VVVVV","..........")),
    CODE(listOf("......C...", ".....CC...", "..B..C.B..",".BB.C..BB.","BB..C...BB",".VV.C..VV.","..V.C..V..","...PP.....","...P......","..........")),
    COMPASS(listOf("...CCCC...","..CBBBBB..",".CBWWWWBB.","CBWWWFRWWB","CBWWFRRWWB","CBWBBRWWWB","CBWBBWWWWB",".BBWWWWBB.","..BBBBBB..","...VVVV...")),
    MOUNTAIN(listOf(".......YY...", "......YYYA..","......YAA...", "....WW......","...WCWW..C..","..CBBCCWCBC.",".CBBCBBCCBBB","BBBCBBVBBVVB","BVBBVPVVPVVV","VVVPPVVVVVVV")),
    FLOWER(listOf("....FF....",".FF.FF.FF.",".FROOOORF.","..OAYYAO..","FFOYWYAOFF","FROAYYAORF","..OOAAOO..",".FR.OO.RF.",".FF.GG.FF.","...LGGT...")),
    TREE(listOf(".....L....","....LLL...","...LLGGG..","....LGG...","..LLGGGT..","...LGGGG..",".LGGGGGGT.","LGGGGGGTTT","....OO....","....DD....")),
    WAVE(listOf("....CCCC..","..CCWWWWC.",".CCWBB..WW",".CBBB.....","CBBV....WC","CBBB..WWCB","BCBBCCCBBC","BBCBBBBCBB","VBBCBBCBBV","VVBBBBBVVV")),
    MIC(listOf("....YY....","...YAAA...","...YAAA...","...AOOO...",".O.OOOO.O.",".O.RRRR.O.",".R..RR..R.","..RRRRRR..","....DD....","...DDDD...")),
    STAR(listOf("....YY....","....YY....","...AYYA...","..AYWWYA..","YYYWWWWYYY","AAAWWWWAAA","..OAYYAO..","...ORRO...","....RR....","....DD....")),
}
@Composable
fun Pixel(sprite: Sprite, modifier: Modifier = Modifier, alive: Boolean = false) {
    val animate = Motion.current && alive
    var blink by remember { mutableStateOf(false) }
    if (animate) LaunchedEffect(sprite) {
        while (true) { delay(3450); blink = true; delay(155); blink = false }
    }
    Canvas(modifier) {
        val scale = floor(min(size.width / sprite.rows.first().length, size.height / sprite.rows.size)).coerceAtLeast(1f)
        val left = round((size.width - sprite.rows.first().length * scale) / 2)
        val top = round((size.height - sprite.rows.size * scale) / 2)
        sprite.rows.forEachIndexed { y, row ->
            row.forEachIndexed { x, value ->
                val key = if (animate && blink && y in 7..8 && (x in 5..6 || x in 11..12)) 'I' else value
                pixels[key]?.let { drawRect(it, Offset(left + x*scale, top + y*scale), Size(scale, scale)) }
            }
        }
    }
}

@Composable
fun Mascot(modifier: Modifier = Modifier) {
    val motion = Motion.current
    val dy = if (motion) rememberInfiniteTransition(label = "Minot").animateFloat(
        -3f, 3f, infiniteRepeatable(tween(1900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "flotte"
    ) else null
    Pixel(Sprite.MINOT, modifier.graphicsLayer { translationY = (dy?.value ?: 0f) * density }, alive = true)
}

private class Grid(val scope: DrawScope, val w: Int, val h: Int) {
    private val unit = scope.size.width / w
    fun rect(x: Int, y: Int, width: Int, height: Int, color: Color) {
        val l = round(x*unit)
        val t = round(y*unit)
        scope.drawRect(color, Offset(l,t), Size(round((x+width)*unit)-l, round((y+height)*unit)-t))
    }
    fun disk(cx: Int, cy: Int, radius: Int, color: Color) {
        for (dy in -radius..radius) {
            val r = sqrt((radius*radius - dy*dy).toDouble()).roundToInt()
            rect(cx-r, cy+dy, r*2+1, 1, color)
        }
    }
    fun hill(points: IntArray, color: Color, bottom: Int) {
        for (i in 0 until points.size-2 step 2) {
            val span = points[i+2] - points[i]
            for (x in 0 until span) {
                val y = points[i+1] + x * (points[i+3] - points[i+1]) / span
                if (y <= bottom) rect(points[i]+x, y, 1, bottom-y+1, color)
            }
        }
    }
}

// One grid for the whole bay. Pixel boundaries snap to physical pixels.
@Composable
fun Calanques(modifier: Modifier = Modifier) {
    val night = Night.current
    Canvas(modifier.aspectRatio(144f / 81f).graphicsLayer { clip = true }) {
        with(Grid(this,144,81)) {
            val sky = if (night) listOf(0x171719,0x211F34,0x3D3059,0x61416B,0xBC5967,0xFF7847)
                else listOf(0xFFFAF3,0xFFEFCE,0xFFE59B,0xFFD36A,0xFFAF4C,0xFF8441)
            fun tint(hex: Int) = Color(hex or 0xff000000.toInt())
            fun shade(a:Int,b:Int) = tint(if(night) b else a)
            val water = shade(0xFF9450,0x754767)
            val ridge = shade(0xC84B3C,0x3C284C)
            val foreground = shade(0x502A44,0x16192D)
            val rock = shade(0x96344B,0x29233F)
            val gold = shade(0xFFF1A3,0xFFAE54)
            val rng = Random(82)
            for (y in 0..55) {
                val pos = y / 11f
                val index = pos.toInt()
                val c = androidx.compose.ui.graphics.lerp(tint(sky[index]),tint(sky[min(5,index+1)]),pos-index)
                rect(0,y,144,1,c)
            }
            if(night) repeat(58) { rect(rng.nextInt(144),rng.nextInt(3,40),1,1,gold.copy(alpha=.65f)) }
            disk(82,44,16,shade(0xFFDE56,0xFF9353))
            disk(82,44,14,shade(0xFFF3AA,0xFFCC62))
            for ((x,y) in listOf(9 to 27,29 to 19,100 to 31,121 to 24,54 to 40)) {
                val c=shade(0xFFF6D0,0xDF7276).copy(alpha=.72f)
                rect(x,y,20,1,c); rect(x+4,y-2,11,2,c); rect(x+9,y-3,4,1,c)
                rect(x-5,y+2,9,1,c)
            }
            hill(intArrayOf(0,39,12,43,22,37,35,42,45,43,58,51,70,53,80,54,93,53,108,49,121,39,130,42,144,37),shade(0xFF7934,0x984664),55)
            hill(intArrayOf(0,36,13,39,26,32,31,32,46,47,51,47,69,55,96,55,112,49,124,44,133,47,144,42),ridge,55)
            // Notre-Dame de la Garde and the houses climbing the hillside
            rect(22,29,12,5,rock);rect(24,22,4,9,rock);rect(25,18,2,5,rock)
            rect(23,24,6,1,rock);rect(25,17,2,3,gold);rect(26,16,1,2,gold)
            rect(25,26,2,2,gold);rect(30,27,3,3,rock)
            for (i in 0..52) {
                val x = rng.nextInt(0,54)
                val y = rng.nextInt(40,54) + max(0,x-32)/2
                if (y<54) {
                    rect(x,y,4,55-y,if(i%3==0) rock else ridge)
                    rect(x,y,4,1,shade(0xFF9D57,0xA75156))
                    rect(x+1,y+2,1,1,gold)
                }
            }
            rect(0,55,144,26,water)
            for (y in 55..80) {
                if (y%2==0) rect(0,y,144,1,rock.copy(alpha=.18f))
                val half = rng.nextInt(4,17)
                rect(82-half,y,half*2,1,if(y%3==0) gold else shade(0xFFD04C,0xF57C54))
                repeat(6) { rect(rng.nextInt(144),y,rng.nextInt(2,11),1,if(rng.nextBoolean()) rock.copy(.26f) else gold.copy(.48f)) }
            }
            hill(intArrayOf(101,58,111,54,116,55,122,50,128,50,136,42,144,44),rock,58)
            hill(intArrayOf(0,45,13,50,25,55,42,60,55,62),rock,62)
            // Lateen sail
            rect(94,57,1,10,foreground)
            for(i in 0..6)rect(93-i*2/3,58+i,1+i*2/3,1,Color(0xFFFFF3CB))
            for(i in 0..4)rect(95,60+i,1+i/2,1,gold)
            rect(88,66,12,1,foreground);rect(90,67,8,1,foreground)
            rect(87,69,14,1,ridge)
            hill(intArrayOf(0,54,8,55,17,62,27,64,35,71,48,74,60,81),foreground,81)
            hill(intArrayOf(89,81,104,75,120,71,128,62,135,60,144,51),foreground,81)
            for ((x,y) in listOf(13 to 43,134 to 39,126 to 53,5 to 38)) {
                rect(x,y,2,18,foreground)
                rect(x-3,y+4,5,2,foreground)
                rect(x-4,y+2,2,4,foreground)
                for (i in 0..4) {
                    val r = intArrayOf(3,6,9,8,6)[i]
                    rect(x-r,y-3+i,r*2+1,1,foreground)
                }
            }
            for ((x,y) in listOf(55 to 26,61 to 22,68 to 25,101 to 17)) {
                rect(x,y,2,1,rock);rect(x+2,y+1,1,1,rock);rect(x+3,y,2,1,rock)
            }
            for ((x,y) in listOf(12 to 73,23 to 76,133 to 70,139 to 64,118 to 78,4 to 65)) {
                rect(x,y,2,2,tint(0xFF6526)); rect(x+1,y-1,1,1,gold)
            }
        }
    }
}
