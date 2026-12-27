package fr.minot.ui

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.minot.ai.*
import androidx.compose.ui.platform.LocalContext
import fr.minot.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun AiModel.picture() = when {
    role==ModelRole.TRANSCRIPTION -> Sprite.MIC
    role==ModelRole.MEANING -> Sprite.COMPASS
    name.contains("Qwen",true) -> Sprite.MOUNTAIN
    name.contains("Gemma",true) -> Sprite.FLOWER
    name.contains("DeepSeek",true) -> Sprite.WAVE
    name.contains("LFM",true) -> Sprite.TREE
    name.contains("Phi",true) -> Sprite.CODE
    else -> Sprite.STAR
}
internal fun AiModel.headline() = when {
    soc!=null -> "NPU"
    long -> "Très longue mémoire"
    vision -> "Voit les images"
    role==ModelRole.MEANING -> "Documents et discussions"
    experimental -> "Expérimental"
    id=="qwen-06b" || id=="whisper-tiny" -> "Pour débuter"
    role==ModelRole.TRANSCRIPTION -> "Dictée"
    else -> "Conversation"
}

@Composable
fun ModelsPage(vm:ModelsViewModel,items:List<ModelUiState>,tab:Int,switch:(Int)->Unit,
               detail:String?,show:(String?)->Unit,busy:Boolean,onUse:(ModelUiState)->Unit,
               onRemove:(ModelUiState)->Unit,fetch:(AiModel)->Unit=vm::download,detect:()->Unit={},back:()->Unit) {
    val sync by vm.catalogState.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    val list=rememberLazyListState()
    val shown=remember(items,query,tab) {
        items.filter {
            val model=it.model
            val matches=when(tab) {
                0 -> model.role==ModelRole.CONVERSATION
                1 -> model.role==ModelRole.TRANSCRIPTION
                3 -> model.vision
                else -> model.role!=ModelRole.EYES && model.role!=ModelRole.BOOST && (it.downloaded || it.downloading || it.downloadedBytes>0)
            }
            matches && (model.name+" "+model.repoId).contains(query.trim(),ignoreCase=true)
        }.sortedWith(compareByDescending<ModelUiState>{it.selected}.thenByDescending{it.downloaded}
            .thenBy { it.model.experimental }.thenBy { it.model.sizeBytes })
    }
    val host=LocalContext.current.applicationContext as fr.minot.MinotApplication
    // Un modèle publié après la dernière analyse peut dépasser ceux du téléphone : le détecteur le signale ici.
    var hidden by remember { mutableStateOf<String?>(null) }
    val better by produceState<Advice?>(null,hidden,items.map { it.model.id to it.downloaded }) { value=withContext(Dispatchers.Default) { runCatching { CatalogWatch.find(host) }.getOrNull() } }
    LaunchedEffect(query,tab) {list.scrollToItem(0)}
    Column {
        Bar("Modèles",back) {
            if(sync.refreshing) Box(Modifier.size(48.dp),contentAlignment=Alignment.Center) {
                Loader(17.dp)
            } else Action(Glyph.REFRESH,"Actualiser le catalogue"){vm.refreshCatalog(true)}
        }
        Column(Modifier.padding(start=20.dp,end=20.dp,top=8.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Choices(listOf("Chat","Dictée","Installés","Vision"),tab){query="";switch(it)}
            val settings=(LocalContext.current.applicationContext as fr.minot.MinotApplication).settings
            val options by settings.options.collectAsStateWithLifecycle()
            if(tab!=1 && (options.auto || items.count { it.downloaded && it.model.role==ModelRole.CONVERSATION }>1))
                Panel { Toggle("Choix automatique","Le petit modèle répond vite, le grand prend les demandes complexes, un modèle Vision lit les photos",options.auto) { on -> settings.update { it.copy(auto=on) } } }
            Field(query,"Rechercher un modèle",{query=it},icon=Glyph.SEARCH) { if(query.isNotEmpty())Action(Glyph.CLOSE,"Effacer la recherche"){query=""} }
        }
        LazyColumn(state=list,contentPadding=PaddingValues(start=20.dp,end=20.dp,top=18.dp,bottom=28.dp)) {
            item {
                if(sync.error!=null && tab!=2)Text("Catalogue local · synchronisation partielle",
                    color=colors.onSurfaceVariant,style=fonts.bodySmall,modifier=Modifier.padding(bottom=8.dp))
                Caption(if(tab==2) formatBytes(items.sumOf { it.downloadedBytes })+" sur le téléphone"
                    else "Hugging Face  /  "+shown.size)
                Spacer(Modifier.height(6.dp))
            }
            if(tab!=2 && query.isBlank()) item(key="detecteur") {
                Column(Modifier.padding(bottom=12.dp).fillMaxWidth().tile(colors.surfaceContainer,Leaf,role=androidx.compose.ui.semantics.Role.Button,click=detect).padding(15.dp)) {
                    Caption(if(better!=null) "Mieux que tes modèles actuels" else "Détecteur",colors.primary)
                    Row(Modifier.padding(top=9.dp),verticalAlignment=Alignment.CenterVertically) {
                        Mascot(Modifier.size(54.dp),if(better!=null) Mood.HAPPY else Mood.SEARCHING)
                        Column(Modifier.weight(1f).padding(horizontal=13.dp)) {
                            Text(better?.model?.name ?: "Trouver le meilleur modèle",style=fonts.titleLarge)
                            Text(better?.let { it.need.title+" · "+it.speed() } ?: "Texte, photos et voix, selon la puce et la mémoire de ton téléphone",style=fonts.bodySmall,color=colors.onSurfaceVariant)
                        }
                        Mark(Glyph.NEXT,colors.outline,15.dp)
                    }
                    if(better!=null) TextButton(onClick={ better?.let { CatalogWatch.dismiss(host,it.model.id) }; hidden=better?.model?.id },shape=MaterialTheme.shapes.small,contentPadding=PaddingValues(0.dp)) { Text("Ne plus proposer",color=colors.onSurfaceVariant) }
                }
            }
            if(shown.isEmpty())item {
                Column(Modifier.fillMaxWidth().padding(vertical=40.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    Mascot(Modifier.size(120.dp),Mood.SEARCHING)
                    Spacer(Modifier.height(16.dp))
                    Text(if(query.isBlank())"Aucun modèle installé" else "Aucun résultat",style=fonts.titleLarge)
                    TextButton(onClick={query="";switch(0)}){Text("Voir les modèles de chat")}
                }
            }
            items(shown,key={it.model.id}) { item ->
                ModelRow(item,{show(item.model.id)},{vm.cancel(item.model)})
                HorizontalDivider(color=colors.outlineVariant)
            }
        }
    }
    val chosen=items.firstOrNull{it.model.id==detail}
    if(detail!=null && chosen==null && items.isNotEmpty()) LaunchedEffect(detail) { show(null) }
    if(chosen!=null) ModelDetail(chosen,busy,{show(null)},{onUse(chosen)},
        {fetch(chosen.model)},{vm.cancel(chosen.model)},{onRemove(chosen);show(null)})
}

@Composable
private fun ModelRow(item:ModelUiState,open:()->Unit,pause:()->Unit) {
    val m=item.model
    Row(Modifier.fillMaxWidth().tile(click=open)
        .padding(vertical=14.dp),verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.size(50.dp).clip(MaterialTheme.shapes.medium).background(if(item.selected && item.downloaded) colors.primaryContainer else colors.surfaceVariant),
            contentAlignment=Alignment.Center){Pixel(m.picture(),Modifier.size(33.dp))}
        Column(Modifier.weight(1f).padding(horizontal=14.dp)) {
            Text(m.name,style=fonts.titleMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
            Spacer(Modifier.height(3.dp))
            val status=when {
                item.waiting -> "En attente du réseau · "+item.progress+" %"
                item.downloading -> item.progress.toString()+" %"
                item.downloaded && item.selected -> "Actif"
                item.downloaded -> "Installé"
                item.error!=null -> "À réessayer"
                item.downloadedBytes>0L -> "En pause"
                else -> m.headline()
            }
            Text(formatBytes(m.sizeBytes)+" · "+status,style=fonts.bodySmall,
                color=if(item.downloaded && item.selected)colors.secondary else colors.onSurfaceVariant)
            if(item.downloading) { Spacer(Modifier.height(6.dp));Meter(item.progress) }
        }
        when {
            item.downloading -> Action(Glyph.PAUSE,"Suspendre "+m.name,perform=pause)
            item.downloaded -> Mark(if(item.selected) Glyph.CHECK else Glyph.NEXT,colors.secondary)
            else -> Mark(Glyph.DOWNLOAD,colors.onSurfaceVariant)
        }
    }
}

private fun count(value:Int)=String.format(java.util.Locale.FRANCE,"%,d",value).replace('\u202f','\u00a0')
/** Un token vaut environ deux tiers de mot en français. */
internal fun contextSize(tokens:Int)=count(tokens)+" tokens, environ "+count(tokens*2/3/100*100)+" mots"

@Composable
internal fun WindowChoice(choice:Int,most:Int,enabled:Boolean,choices:List<Int> = windowChoices,choose:(Int)->Unit) {
    val all=choices.filter { it<=most || it-most<1000 }
    Choices(all.map { if(it==0) "Auto" else "${it/1024}k" },(if(choice==0) 0 else all.indexOfLast { it<=choice }).coerceAtLeast(0)) { if(enabled) choose(all[it]) }
}
internal fun windowAdvice(choice:Int,current:Int,cap:Int,accelerator:Accelerator?=null,precision:Precision?=null,long:Boolean=false):String {
    val memory=String.format(java.util.Locale.FRANCE,"%.1f",(if(long) longMegabytes(current) else windowMegabytes(current,accelerator,precision))/1000f)
    return (if(cap in 1..current) "Taille réduite après un manque de mémoire. Choisis à nouveau une taille pour réessayer. " else "")+
        "Environ $memory Go de mémoire en plus du modèle. "+
        (if(choice>16_384) "Plus tu lui donnes de texte, plus Minot lit longtemps et plus le téléphone peut chauffer. S’il manque de mémoire, Minot réduira la taille tout seul."
         else if(choice==0) "Auto s’adapte à la mémoire de ton téléphone." else "La nouvelle taille s’applique au prochain message.")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelDetail(item:ModelUiState,busy:Boolean,close:()->Unit,use:()->Unit,
                        download:()->Unit,pause:()->Unit,remove:()->Unit) {
    var deleting by remember { mutableStateOf(false) }
    val m=item.model
    val isVoice=m.role==ModelRole.TRANSCRIPTION
    ModalBottomSheet(onDismissRequest=close,sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),
        containerColor=colors.background,shape=MaterialTheme.shapes.extraLarge) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start=24.dp,end=24.dp,bottom=24.dp),
            verticalArrangement=Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.size(72.dp).clip(MaterialTheme.shapes.medium).background(colors.primaryContainer),contentAlignment=Alignment.Center) { Pixel(m.picture(),Modifier.size(48.dp)) }
                Column(Modifier.weight(1f).padding(start=16.dp)) {
                    Caption(m.headline(),colors.primary)
                    Text(m.name,style=fonts.headlineSmall)
                }
            }
            Stripe()
            if(m.soc!=null)Text("Compilé pour le NPU de ta puce ("+m.soc+"). Mémoire de conversation plus courte.",style=fonts.bodyMedium,color=colors.secondary)
            if(m.vision)Text("Comprend les photos et les captures d’écran.",style=fonts.bodyMedium,color=colors.secondary)
            if(m.gated)Text("Licence à accepter sur huggingface.co, puis jeton à ajouter dans Réglages.",style=fonts.bodyMedium,color=colors.primary)
            Text(if(m.role==ModelRole.MEANING)"Retrouve un passage de tes documents ou d’une ancienne discussion même si tu utilises d’autres mots."
                else if(isVoice)"Transforme ta voix en texte sur ce téléphone. Tu peux relire le message avant de l’envoyer."
                else if(m.experimental)"Ce modèle communautaire peut être lent ou incompatible avec certains téléphones."
                else "Une fois téléchargé, ce modèle te permet de discuter sans connexion.",
                style=fonts.bodyLarge,color=colors.onSurfaceVariant)
            Info("Stockage",formatBytes(m.sizeBytes))
            Info("Mémoire conseillée",formatBytes(m.recommendedRamBytes))
            if(m.role==ModelRole.CONVERSATION) {
                val app=LocalContext.current.applicationContext as fr.minot.MinotApplication
                val options by app.settings.options.collectAsStateWithLifecycle()
                val status by app.engine.status.collectAsStateWithLifecycle()
                val size by produceState<Pair<Int,Int>?>(null,m.id,item.downloaded,options.window) {
                    value=if(item.downloaded) withContext(Dispatchers.IO) { app.engine.contextTokens(m) to app.engine.maxTokens(m) } else null
                }
                Info("Contexte",size?.let { contextSize(it.first) } ?: if(item.downloaded) "Lecture…" else "Affiché après le téléchargement")
                size?.takeIf { it.second>it.first }?.let { Info("Maximum du modèle",count(it.second)+" tokens") }
                if(size!=null) Text("Le contexte, c’est ce que l’IA garde en tête : tes messages, ses réponses, les documents et les pages web. Au-delà, Minot résume le début et va rechercher les anciens échanges utiles.",style=fonts.bodySmall,color=colors.onSurfaceVariant)
                if(status.modelId==m.id && status.used>0) {
                    Info("Dernière réponse",count(status.used)+" tokens sur "+count(status.window))
                    Meter(status.used*100/status.window.coerceAtLeast(1))
                }
                app.engine.precision(m)?.let { precision ->
                    Info("Chiffres sur GPU",when(precision) { Precision.HALF -> "Vérifiés"; Precision.FULL -> "Vérifiés, calcul 32 bits"; Precision.LOOSE -> "Peu fiables" })
                    if(precision==Precision.LOOSE) Text("Le GPU de ce téléphone peut abîmer les nombres quand la discussion est longue. Pour des chiffres exacts, choisis CPU dans Réglages, Performances : c’est plus lent.",style=fonts.bodySmall,color=colors.error)
                }
                size?.takeIf { m.soc==null && it.second>SMALL_WINDOW }?.let { (current,most) ->
                    Caption("Taille du contexte")
                    WindowChoice(options.window,most,!busy,if(m.long) longChoices else windowChoices) { choice ->
                        app.accelerators.uncap()
                        app.settings.update { it.copy(window=choice) }
                    }
                    Text(windowAdvice(options.window,current,app.accelerators.cap(m.id),status.accelerator,app.engine.precision(m),m.long),style=fonts.bodySmall,color=colors.onSurfaceVariant)
                }
            }
            Info("Format",m.format)
            Info("Source",m.repoId.ifBlank {m.source})
            item.error?.let { Text(it,color=colors.error,style=fonts.bodyMedium) }
            when {
                item.downloading -> {
                    Meter(item.progress)
                    Text(formatBytes(item.downloadedBytes)+" / "+formatBytes(m.sizeBytes)+" · "+item.progress+" %",style=fonts.bodyMedium)
                    Text(if(item.waiting)"En attente du réseau. La reprise est automatique." else "Tu peux quitter Minot, le téléchargement continue.",style=fonts.bodySmall,color=colors.onSurfaceVariant)
                    Primary("Mettre en pause",Glyph.PAUSE,click=pause)
                }
                item.downloaded && m.role==ModelRole.MEANING -> Text("Installé et actif.",style=fonts.titleMedium,color=colors.secondary)
                item.downloaded -> Primary(if(isVoice)"Utiliser pour la dictée" else "Discuter avec ce modèle",enabled=!busy,click=use)
                else -> Primary((if(item.downloadedBytes>0L)"Reprendre" else "Télécharger")+" · "+formatBytes(m.sizeBytes),
                    Glyph.DOWNLOAD,click=download)
            }
            if(busy && item.downloaded)Text("Attends la fin de la réponse ou de la dictée.",style=fonts.bodySmall)
            if(!item.downloading && (item.downloaded || item.downloadedBytes>0L)) {
                TextButton(onClick={deleting=true},enabled=!busy,modifier=Modifier.align(Alignment.CenterHorizontally)){
                    Text("Supprimer du téléphone",color=if(!busy)colors.error else colors.onSurfaceVariant)
                }
            }
        }
    }
    if(deleting)Decision("Retirer ce modèle ?",m.name+" pourra être téléchargé à nouveau.","Supprimer",{deleting=false},remove)
}

@Composable
private fun Info(key:String,value:String) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Text(key,Modifier.weight(.43f),style=fonts.bodyMedium,color=colors.onSurfaceVariant)
        Text(value,Modifier.weight(.57f),style=fonts.titleSmall)
    }
}

/** Changer de cerveau sans quitter la discussion. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ModelSwitcher(items:List<ModelUiState>,auto:Boolean,busy:Boolean,setAuto:(Boolean)->Unit,use:(ModelUiState)->Unit,all:()->Unit,close:()->Unit) {
    val ready=remember(items) { items.filter { it.model.role==ModelRole.CONVERSATION && (it.downloaded || it.downloading) }.sortedBy { it.model.sizeBytes } }
    ModalBottomSheet(onDismissRequest=close,sheetState=rememberModalBottomSheetState(true),containerColor=colors.background,shape=MaterialTheme.shapes.extraLarge) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start=20.dp,end=20.dp,bottom=24.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) { Text("Quel cerveau ?",Modifier.weight(1f),style=fonts.headlineSmall);Mascot(Modifier.size(64.dp),Mood.THINKING) }
            if(auto || ready.count { it.downloaded }>1) Panel { Toggle("Choix automatique","Le petit répond vite, le grand prend les demandes complexes",auto) { if(!busy) setAuto(it) } }
            ready.forEach { item ->
                val on=item.selected && !auto && item.downloaded
                Row(Modifier.fillMaxWidth().tile(if(on) colors.primaryContainer else colors.surfaceContainer,if(on) Leaf else colors.outlineVariant,enabled=item.downloaded && !busy,role=androidx.compose.ui.semantics.Role.RadioButton) { use(item) }.padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
                    Pixel(item.model.picture(),Modifier.size(36.dp))
                    Column(Modifier.weight(1f).padding(horizontal=12.dp)) {
                        Text(item.model.name,style=fonts.titleMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
                        Text(if(item.downloading) item.progress.toString()+" %" else item.model.headline()+" · "+formatBytes(item.model.sizeBytes),style=fonts.bodySmall,color=colors.onSurfaceVariant)
                        if(item.downloading) { Spacer(Modifier.height(6.dp));Meter(item.progress) }
                    }
                    if(on) Mark(Glyph.CHECK,colors.primary,18.dp)
                }
            }
            if(ready.isEmpty()) Text("Aucun modèle installé pour l’instant.",style=fonts.bodyMedium,color=colors.onSurfaceVariant)
            Secondary("Tous les modèles",Glyph.MODELS,Modifier.fillMaxWidth()) { all() }
        }
    }
}
