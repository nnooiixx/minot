package fr.minot.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.minot.Finder
import fr.minot.WebMode
import fr.minot.ui.theme.*

/** Une façon simple de choisir un modèle : par usage, pas par nom. */
internal class Brain(val id:String, val name:String, val promise:String, val glyph:Glyph)
private val brains=listOf(
    Brain("qwen-06b","Léger","Démarre vite. Pour des questions simples.",Glyph.BOLT),
    Brain("gemma4-e2b","Équilibré","Bon français, lit tes photos.",Glyph.HEART),
    Brain("gemma4-e4b","Puissant","Les meilleures réponses, lit tes photos.",Glyph.BRAIN),
    Brain("gemma4-e4b-128k","Grande mémoire","Garde un livre entier en tête. Expérimental.",Glyph.BOOKS),
)
private val ways=listOf(
    Triple(Glyph.BOLT,"Rapide","Une seconde environ. Seuls les mots cherchés partent, vers un moteur fait pour les IA."),
    Triple(Glyph.DEVICE,"Sur le téléphone","Ton téléphone ouvre le moteur et lit les pages lui-même. Plus lent, parfois bloqué."),
    Triple(Glyph.LOCK,"Jamais","Je réponds seulement avec ce que je sais."),
)
/** Conseil selon la mémoire du téléphone. */
internal fun advised(ram:Long)=when { ram>=10_500_000_000 -> "gemma4-e4b"; ram>=7_000_000_000 -> "gemma4-e2b"; else -> "qwen-06b" }
internal fun brainsFor(ram:Long,known:Set<String>)=brains.filter { it.id in known && when(it.id) { "gemma4-e4b","gemma4-e4b-128k" -> ram>=10_500_000_000; "gemma4-e2b" -> ram>=5_000_000_000; else -> true } }

@Composable
fun Welcome(items:List<ModelUiState>,ram:Long,name:String,start:(name:String,model:ModelUiState?)->Unit,search:(WebMode,Finder)->Unit={ _,_ -> },choose:()->Unit) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    var called by rememberSaveable { mutableStateOf(name) }
    val options=remember(items.isEmpty(),ram) { brainsFor(ram,items.map { it.model.id }.toSet()) }
    var picked by rememberSaveable(options.isEmpty()) { mutableStateOf(advised(ram).takeIf { id -> options.any { it.id==id } } ?: options.firstOrNull()?.id) }
    val model=items.firstOrNull { it.model.id==picked }
    var way by rememberSaveable { mutableIntStateOf(0) }
    val touch=rememberTouch()
    val motion=Motion.current
    BackHandler(step>0) { step-- }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start=20.dp,end=10.dp,top=8.dp),verticalAlignment=Alignment.CenterVertically) {
            Row(Modifier.weight(1f),horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                repeat(4) { i ->
                    val full by animateFloatAsState(if(i<=step) 1f else 0f,if(motion) spring(.8f,200f) else snap(),label="étape")
                    Box(Modifier.width(32.dp).height(6.dp).background(colors.outlineVariant)) { Box(Modifier.fillMaxHeight().fillMaxWidth(full.coerceIn(0f,1f)).background(Bands[(i+1)%Bands.size])) }
                }
            }
            TextButton(onClick={ start(called,null) },shape=MaterialTheme.shapes.small) { Text("Passer",color=colors.onSurfaceVariant) }
        }
        AnimatedContent(step,Modifier.weight(1f).fillMaxWidth(),transitionSpec={
            val way=if(targetState>initialState) 1 else -1
            if(!motion) EnterTransition.None togetherWith ExitTransition.None
            else (slideInHorizontally(spring(.86f,240f)) { it*way }+fadeIn()) togetherWith (slideOutHorizontally(spring(.9f,240f)) { -it*way/3 }+fadeOut())
        },label="présentation") { page ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=22.dp)) {
                when(page) {
                    0 -> {
                        Box(Modifier.fillMaxWidth().padding(top=18.dp).height(300.dp),contentAlignment=Alignment.BottomCenter) {
                            Horizon(Modifier.matchParentSize().clip(MaterialTheme.shapes.large))
                            Mascot(Modifier.padding(bottom=26.dp).size(190.dp),if(called.isNotBlank()) Mood.HAPPY else Mood.HELLO,halo=colors.background)
                        }
                        Text("Salut, moi c’est Minot.",Modifier.padding(top=26.dp).appear(1),style=fonts.displaySmall)
                        Text("Ton IA vit dans ce téléphone. Elle répond même sans réseau.",Modifier.padding(top=10.dp,bottom=22.dp).appear(2),style=fonts.bodyLarge,color=colors.onSurfaceVariant)
                        Box(Modifier.appear(3)) { Field(called,"Ton prénom, si tu veux",{ called=it.take(40) },icon=Glyph.EDIT,name="Prénom") }
                    }
                    1 -> {
                        Row(Modifier.padding(top=20.dp),verticalAlignment=Alignment.Bottom) {
                            Text("Quel cerveau je prends ?",Modifier.weight(1f).appear(0),style=fonts.displaySmall)
                            Mascot(Modifier.size(96.dp),Mood.THINKING)
                        }
                        Text("Un seul téléchargement, puis tout se passe ici. Tu pourras changer.",Modifier.padding(top=10.dp,bottom=18.dp).appear(1),style=fonts.bodyLarge,color=colors.onSurfaceVariant)
                        options.forEachIndexed { i,brain ->
                            val item=items.first { it.model.id==brain.id }
                            val on=picked==brain.id
                            val line by animateColorAsState(if(on) Leaf else colors.outlineVariant,label="cerveau")
                            Row(Modifier.fillMaxWidth().padding(bottom=9.dp).appear(i+2).tile(if(on) colors.primaryContainer else colors.surfaceContainer,line,role=Role.RadioButton) { touch.tick();picked=brain.id }.padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
                                Box(Modifier.size(42.dp).clip(MaterialTheme.shapes.small).background(if(on) Leaf else colors.surfaceVariant),contentAlignment=Alignment.Center) { Mark(brain.glyph,if(on) OnLeaf else colors.onSurface,21.dp) }
                                Column(Modifier.weight(1f).padding(start=14.dp)) {
                                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                                        Text(brain.name,style=fonts.titleMedium)
                                        if(brain.id==advised(ram)) Box(Modifier.clip(MaterialTheme.shapes.extraSmall).background(Bands[0]).padding(horizontal=6.dp)) { Caption("Conseillé",OnLeaf) }
                                    }
                                    Text(brain.promise,style=fonts.bodyMedium,color=colors.onSurfaceVariant)
                                    Caption(item.model.name+" · "+if(item.downloaded) "installé" else formatBytes(item.model.sizeBytes))
                                }
                            }
                        }
                        TextButton(onClick=choose,shape=MaterialTheme.shapes.small) { Text("Voir tous les modèles") }
                    }
                    2 -> {
                        Row(Modifier.padding(top=20.dp),verticalAlignment=Alignment.Bottom) {
                            Text("Et pour chercher sur Internet ?",Modifier.weight(1f).appear(0),style=fonts.displaySmall)
                            Mascot(Modifier.size(96.dp),Mood.SEARCHING)
                        }
                        Text("Quand je ne sais pas, je peux vérifier en ligne. Tu pourras changer dans Réglages.",Modifier.padding(top=10.dp,bottom=18.dp).appear(1),style=fonts.bodyLarge,color=colors.onSurfaceVariant)
                        ways.forEachIndexed { i,(glyph,title,text) ->
                            val on=way==i
                            val line by animateColorAsState(if(on) Leaf else colors.outlineVariant,label="recherche")
                            Row(Modifier.fillMaxWidth().padding(bottom=9.dp).appear(i+2).tile(if(on) colors.primaryContainer else colors.surfaceContainer,line,role=Role.RadioButton) { touch.tick();way=i }.padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
                                Box(Modifier.size(42.dp).clip(MaterialTheme.shapes.small).background(if(on) Leaf else colors.surfaceVariant),contentAlignment=Alignment.Center) { Mark(glyph,if(on) OnLeaf else colors.onSurface,21.dp) }
                                Column(Modifier.weight(1f).padding(start=14.dp)) {
                                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                                        Text(title,style=fonts.titleMedium)
                                        if(i==0) Box(Modifier.clip(MaterialTheme.shapes.extraSmall).background(Bands[0]).padding(horizontal=6.dp)) { Caption("Conseillé",OnLeaf) }
                                    }
                                    Text(text,style=fonts.bodyMedium,color=colors.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    else -> {
                        Row(Modifier.padding(top=20.dp),verticalAlignment=Alignment.Bottom) {
                            Text("Ce qui est à toi reste ici.",Modifier.weight(1f).appear(0),style=fonts.displaySmall)
                            Mascot(Modifier.size(96.dp),Mood.IDLE)
                        }
                        Spacer(Modifier.height(20.dp))
                        listOf(Triple(Glyph.LOCK,"Tout est local","Discussions, photos et documents sont lus et chiffrés sur ce téléphone."),
                            if(way==2) Triple(Glyph.GLOBE,"Hors ligne","Je ne cherche jamais sur Internet, sauf si tu touches le bouton Web.") else Triple(Glyph.GLOBE,"Le Web, sans se dévoiler","Une recherche envoie seulement quelques mots, jamais la discussion."),
                            Triple(Glyph.MIC,"Parle ou écris","Dicte, téléphone à Minot, montre-lui une photo ou un PDF."),
                            Triple(Glyph.EYE,"Garde un œil ouvert","Une IA peut se tromper. Vérifie ce qui compte.")).forEachIndexed { i,(glyph,title,text) ->
                            Row(Modifier.fillMaxWidth().appear(i+1).padding(vertical=12.dp)) {
                                Box(Modifier.size(42.dp).clip(MaterialTheme.shapes.small).background(Bands[i]),contentAlignment=Alignment.Center) { Mark(glyph,if(i<3) OnLeaf else androidx.compose.ui.graphics.Color.White,21.dp) }
                                Column(Modifier.padding(start=14.dp)) { Text(title,style=fonts.titleLarge);Text(text,style=fonts.bodyMedium,color=colors.onSurfaceVariant) }
                            }
                            Rule()
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
            }
        }
        Column(Modifier.padding(start=22.dp,end=22.dp,top=10.dp,bottom=16.dp)) {
            if(step==3 && model!=null && !model.downloaded) Text("Le téléchargement continue en arrière-plan. Le Wi-Fi est conseillé.",Modifier.padding(bottom=10.dp),style=fonts.bodySmall,color=colors.onSurfaceVariant,maxLines=2,overflow=TextOverflow.Ellipsis)
            when {
                step==0 -> Primary(if(called.isBlank()) "On y va" else "Enchanté, "+called.trim()) { touch.tick();step=1 }
                step==1 -> Primary("Continuer",enabled=options.isEmpty() || picked!=null) { touch.tick();step=2 }
                step==2 -> Primary("Continuer") { touch.tick();search(if(way==2) WebMode.NEVER else WebMode.AUTO,if(way==1) Finder.PHONE else Finder.FAST);step=3 }
                model==null || model.downloaded -> Primary("Commencer") { touch.confirm();start(called,model) }
                else -> Primary("Télécharger · "+formatBytes(model.model.sizeBytes),Glyph.DOWNLOAD) { touch.confirm();start(called,model) }
            }
        }
    }
}
