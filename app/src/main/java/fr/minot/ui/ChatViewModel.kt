package fr.minot.ui

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.minot.tools.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import fr.minot.MinotApplication
import fr.minot.WebMode
import fr.minot.actions.*
import fr.minot.ai.*
import fr.minot.docs.*
import fr.minot.live.*
import fr.minot.memory.*
import fr.minot.place.Place
import fr.minot.place.Whereabouts
import fr.minot.search.credit
import fr.minot.search.shelfPrompt
import fr.minot.web.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal typealias ChatMessage = fr.minot.memory.ChatMessage
internal typealias ThreadData = fr.minot.memory.ThreadData

internal fun List<ChatMessage>.recentPairs() = takeLast(16).windowed(2)
    .filter { (request,reply) -> request.fromUser && !reply.fromUser }
    .takeLast(4)

internal fun List<ChatMessage>.beforeLastQuestion() =
    dropLastWhile { !it.fromUser }.dropLast(1)

/** Demande d’accord avant une recherche que Groak juge utile. */
/** [query] : recherche demandée par le modèle, à la place des mots de l’utilisateur. */
data class WebAsk(val text: String, val files: List<Attachment>, val oral: Boolean, val query: String? = null)

/** Action sur le téléphone, en attente de l’accord. */
/** Accord demandé pendant une réponse, qui attend. [need] : autorisation Android à obtenir. */
data class Gate(val title: String, val text: String, val verb: String, val detail: String? = null, val need: String? = null, val always: Boolean = false)
data class ActionAsk(val text: String, val action: PhoneAction, val oral: Boolean)

/** Morceau de réponse à lire. Un texte null marque la fin. */
data class Spoken(val turn:Long, val text:String?)

data class ChatUiState(
    val current: ThreadData = ThreadData(0L,emptyList()),
    val recent: List<ThreadData> = emptyList(),
    val loading: Boolean = false,
    val webStatus: String? = null,
    val replying: Boolean = false,
    val loaded: String? = null,
    val accelerator: Accelerator? = null,
    val error: String? = null,
    val ask: WebAsk? = null,
    val action: ActionAsk? = null,
    val gate: Gate? = null,
    val attached: List<Attachment> = emptyList(),
    val reading: Int = 0,
    val problem: String? = null,
    val care: String? = null,
    val paused: Boolean = false,
    /** Le modèle chargé sait réfléchir avant de répondre. */
    val thinks: Boolean = false,
    val checking: Boolean = false,
    /** Un modèle se charge avant le premier message. */
    val preparing: Boolean = false,
    /** Part du contexte occupée après la dernière réponse, en pourcentage. */
    val filled: Int = 0,
    /** Étapes d’une recherche approfondie en cours. */
    val steps: List<QuestStep> = emptyList(),
    /** Réponse lue à voix haute. */
    val aloud: Long? = null,
) {
    val busy get() = loading || replying
}

class ChatViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MinotApplication
    private val manager = app.modelManager
    private val engine = app.engine
    private val history = app.history
    private val scope = viewModelScope
    private val mutable = MutableStateFlow(ChatUiState(current=ThreadData(history.nextId(),emptyList())))
    val state = mutable.asStateFlow()
    private val spoken = MutableSharedFlow<Spoken>(extraBufferCapacity=512)
    val stream = spoken.asSharedFlow()
    /** Réponse en cours de lecture. Les morceaux d’une réponse interrompue portent un autre numéro. */
    var oralTurn = 0L
        private set
    private var turn: Job? = null
    private var background: Job? = null

    init {
        scope.launch { history.library.collect { lib -> mutable.update { it.copy(recent=lib.threads,problem=lib.problem) } } }
        scope.launch { engine.status.collect { s ->
            val able=s.modelId?.let { id -> manager.models.firstOrNull { it.id==id } }?.let { m -> withContext(Dispatchers.IO) { engine.thinks(m) } }
            mutable.update { it.copy(loaded=s.modelId,accelerator=s.accelerator,thinks=able ?: it.thinks,checking=s.checking,preparing=s.loading,filled=if(s.window>0) s.used*100/s.window else 0) }
        } }
        scope.launch { app.care.vitals.collect { val pace=app.care.pace; mutable.update { it.copy(care=pace.notice,paused=!pace.allowed) } } }
        preload()
    }

    private val memory by lazy { android.app.ActivityManager.MemoryInfo().also { app.getSystemService(android.app.ActivityManager::class.java)?.getMemoryInfo(it) }.totalMem }
    /** Modèle préféré, ou le mieux adapté à la demande si le choix automatique est actif. */
    private fun choose(text:String, files:List<Attachment>, opening:Boolean):AiModel {
        if(!app.settings.options.value.auto) return manager.llm
        return pick(manager.models.filter(manager::isDownloaded),manager.llm,engine.status.value.modelId,text,files.any { it.kind==Kind.IMAGE },files.any { it.kind==Kind.DOCUMENT },
            opening,app.care.pace.smooth,memory,app.trials.all().filterValues { !it.failed && it.asked>0 && it.good*4>=it.asked*3 }.keys)
    }
    private val live get()=manager.models.firstOrNull { it.id==mutable.value.loaded } ?: manager.llm

    /** Charge le modèle choisi avant le premier message, si la batterie et la température le permettent. */
    fun preload() {
        val model=choose("",emptyList(),mutable.value.current.messages.isEmpty())
        val empty=mutable.value.current.messages.isEmpty()
        if(!app.settings.options.value.preload || !app.care.pace.background || !manager.isDownloaded(model) || mutable.value.busy || mutable.value.loaded==model.id && !empty) return
        background?.cancel()
        background=scope.launch {
            delay(600)
            try {
                engine.load(model)
                // Une discussion neuve : les consignes sont lues tout de suite, il ne restera que ta question.
                val thread=mutable.value.current
                if(empty && thread.messages.isEmpty() && !mutable.value.busy) brief(model,thread,oral=false,making=false,deep=false,agentFor(model),kitFor(model),app.care.pace).let { engine.warm(model,it.system,it.thinking>0,thread.id) }
            } catch(e:CancellationException) { throw e } catch(_:Exception) {}
        }
    }
    private class Brief(val limit:Int,val fast:Boolean,val exact:Boolean,val rooms:Rooms,val thinking:Int,val system:String)
    private fun kitFor(model:AiModel)=if(model.sizeBytes>AGENT) kit else emptyList()
    private fun agentFor(model:AiModel)=model.sizeBytes>AGENT && app.settings.options.value.web!=WebMode.NEVER && !mutable.value.current.private
    /** Place disponible et consignes d’un message. Même calcul pour la lecture à l’avance et pour la vraie question. */
    private suspend fun brief(model:AiModel,thread:ThreadData,oral:Boolean,making:Boolean,deep:Boolean,agent:Boolean,kit:List<Connector>,pace:Pace):Brief {
        val able=model.sizeBytes>AGENT && !making && !deep
        val options=app.settings.options.value
        val limit=withContext(Dispatchers.IO) { engine.contextTokens(model) }
        val fast=engine.status.value.accelerator!=Accelerator.CPU && pace.smooth
        val exact=engine.status.value.accelerator!=Accelerator.GPU || engine.precision(model)!=Precision.LOOSE
        val rooms=roomsFor(limit,fast,exact)
        val thinking=if(options.think && !oral && !making && !deep && pace.smooth && withContext(Dispatchers.IO) { engine.thinks(model) }) minOf(1024,limit/4) else 0
        val facts=if(thread.private) emptyList() else known(thread.id,rooms.facts)
        return Brief(limit,fast,exact,rooms,thinking,systemPrompt(facts,thread.summary,oral,factRoom=rooms.facts,summaryRoom=rooms.summary,tools=agent,connectors=if(making) emptyList() else kit,asks=able && !oral,moment=able && options.moment))
    }
    /** Souvenirs appris que cette discussion a sous les yeux. La liste ne change plus ensuite : le modèle devrait tout relire. */
    private var portrait:Pair<Long,Set<Long>>?=null
    private fun memories():List<Fact> { val options=app.settings.options.value; return app.facts.facts.value.filter { if(it.learned) options.learn else options.memory } }
    private fun known(thread:Long, room:Int):List<Fact> {
        val all=memories()
        val seen=portrait?.takeIf { it.first==thread }?.second ?: profile(all,room).first.filter { it.learned }.map { it.id }.toSet().also { portrait=thread to it }
        return all.filter { it.learned && it.id in seen }+all.filterNot { it.learned }
    }

    // Position
    /** Refusée une fois : Groak ne redemande pas avant sa prochaine ouverture. */
    private var declined=false
    private val locates:Boolean get() { val o=app.settings.options.value; return o.actions && "position" !in o.phoneOff }
    /** Ville du téléphone. Attendue seulement quand la question en dépend. */
    private suspend fun here(needed:Boolean):Place? {
        if(!locates) return null
        val find=app.whereabouts
        if(!needed) { if(find.allowed && find.known==null) app.scope.launch { find.find() }; return find.known }
        if(!find.allowed) {
            if(declined) return null
            if(!pass(gateFor(Whereabouts.NEED)) || !find.allowed) { declined=true; return null }
        }
        find.known?.let { return it }
        mutable.update { it.copy(webStatus="Groak cherche où tu es…") }
        return try { find.find() } finally { mutable.update { it.copy(webStatus=null) } }
    }

    fun dismissError() { mutable.update { it.copy(error = null) } }
    fun open(id: Long? = null, private: Boolean = false) {
        val s = mutable.value
        if (s.busy || id == s.current.id) return
        val target = if (id == null) ThreadData(history.nextId(), emptyList(), private=private)
            else s.recent.firstOrNull { it.id == id } ?: return
        val left=s.current
        s.attached.forEach { history.drop(it.key) }
        unfinished=null
        hush()
        mutable.value = s.copy(current=target,error=null,ask=null,action=null,attached=emptyList())
        if(left.private) history.delete(left) else afterwards(left,Long.MAX_VALUE)
        if(id==null && background?.isActive!=true) preload()
    }
    fun delete(id: Long) {
        val s=mutable.value
        if (s.busy) return
        (if(s.current.id==id) s.current else s.recent.firstOrNull { it.id==id })?.let(history::delete)
        if (s.current.id==id) mutable.update { it.copy(current=ThreadData(history.nextId(),emptyList()),error=null,ask=null,action=null) }
    }
    fun deleteAll() {
        if(mutable.value.busy) return
        background?.cancel()
        history.deleteAll()
        mutable.update { it.copy(current=ThreadData(history.nextId(),emptyList()),error=null,ask=null,action=null) }
    }
    fun unload() { if (!mutable.value.busy) { background?.cancel(); app.scope.launch { engine.release() } } }
    /** À appeler une fois le nouveau modèle choisi. Il se prépare tout de suite et chasse l’ancien, au lieu d’attendre le premier message. */
    fun switched() {
        if (mutable.value.busy) return
        val before=background
        before?.cancel()
        background=null
        preload()
        if(engine.status.value.modelId==choose("",emptyList(),mutable.value.current.messages.isEmpty()).id) return
        // Rien à préparer (batterie faible, téléphone chaud ou fichier absent) : l’ancien modèle rend au moins sa mémoire.
        if(background==null) app.scope.launch { engine.release() }
    }

    fun rename(id: Long, name: String) = touchUp(id) { it.copy(name=name.trim().take(72)) }
    fun pin(id: Long, on: Boolean) = touchUp(id) { it.copy(pinned=on) }
    private fun touchUp(id: Long, change:(ThreadData)->ThreadData) {
        val s=mutable.value
        if(s.current.id==id) edit(change) else s.recent.firstOrNull { it.id==id }?.let { history.save(change(it)) }
    }

    // Lecture à voix haute
    private val speaker by lazy { fr.minot.voice.Speaker(app) }
    private var reader: Job? = null
    fun listen(message: ChatMessage) {
        if(mutable.value.aloud==message.id) { hush(); return }
        hush()
        mutable.update { it.copy(aloud=message.id,error=null) }
        reader=scope.launch {
            try {
                val options=app.settings.options.value
                if(!speaker.open() || !speaker.choose(options.voice,options.rate)) { mutable.update { it.copy(error="Aucune voix française hors ligne. Ajoute-la dans Réglages Android → Synthèse vocale.") }; return@launch }
                val phrases=fr.minot.voice.Phrases()
                (phrases.add(message.text+"\n")+phrases.finish()).forEach(speaker::say)
                speaker.speaking.first { !it }
            } finally { speaker.close(); mutable.update { if(it.aloud==message.id) it.copy(aloud=null) else it } }
        }
    }
    fun hush() { reader?.cancel(); reader=null; mutable.update { it.copy(aloud=null) } }

    // Pièces jointes
    fun attach(uri: Uri) = attach { app.files.read(uri) }
    fun attachPhoto(jpeg: ByteArray) = attach { app.files.picture("Photo",jpeg) }
    private fun attach(read: suspend ()->Loaded) {
        val s=mutable.value
        if(s.attached.size+s.reading>=3) { mutable.update { it.copy(error="Trois pièces jointes au maximum.") }; return }
        val thread=s.current
        mutable.update { it.copy(reading=it.reading+1,error=null) }
        scope.launch {
            try {
                val file=read()
                val item=when(file) {
                    is Loaded.Picture -> Attachment(Kind.IMAGE,history.store(file.jpeg,thread.private),file.name,text=file.text)
                    is Loaded.Text -> Attachment(Kind.DOCUMENT,history.store(file.pages.encode(),thread.private),file.name,file.pages.pages.size)
                }
                if(mutable.value.current.id==thread.id) mutable.update { it.copy(attached=it.attached+item) } else history.drop(item.key)
            } catch(e:CancellationException) { throw e }
              catch(e:Exception) { mutable.update { it.copy(error=e.message?.take(200) ?: "Lecture impossible.") } }
              finally { mutable.update { it.copy(reading=it.reading-1) } }
        }
    }
    fun detach(item: Attachment) {
        mutable.update { it.copy(attached=it.attached-item) }
        history.drop(item.key)
    }

    // Accord pour la recherche
    fun answerAsk(agree: Boolean, always: Boolean = false) {
        val ask=mutable.value.ask ?: return
        if(always) app.settings.update { it.copy(web=WebMode.AUTO) }
        mutable.update { it.copy(ask=null,attached=ask.files) }
        send(ask.text,online=agree,decided=true,oral=ask.oral,query=ask.query,refused=!agree)
    }
    fun dropAsk(): String? {
        val ask=mutable.value.ask
        mutable.update { it.copy(ask=null) }
        return ask?.text
    }

    // Actions sur le téléphone
    /** Demande incomplète (« Quand ? »), à réunir avec la réponse suivante. */
    private var unfinished:String?=null
    fun answerAction(agree: Boolean) {
        val ask=mutable.value.action ?: return
        mutable.update { it.copy(action=null) }
        settle(ask.text,if(agree) app.performer.run(ask.action) else "D’accord, je ne fais rien.",ask.oral)
    }
    /** La phrase n’était pas une demande d’action : le modèle y répond. */
    fun discussAction() {
        val ask=mutable.value.action ?: return
        mutable.update { it.copy(action=null) }
        send(ask.text,decided=true,oral=ask.oral)
    }
    fun dropAction() { mutable.update { it.copy(action=null) } }
    /** Ajoute un échange complet, sans passer par le modèle. */
    private fun settle(text:String, reply:String, oral:Boolean) {
        val question=ChatMessage(history.nextId(),text,true)
        val answer=ChatMessage(history.nextId(),reply,false)
        if(oral) oralTurn=answer.id
        edit { it.copy(messages=it.messages+question+answer,updated=System.currentTimeMillis()) }
        if(oral) { spoken.tryEmit(Spoken(answer.id,reply)); spoken.tryEmit(Spoken(answer.id,null)) }
    }
    /** Vrai si la phrase a été traitée ici. */
    private fun act(input:String, oral:Boolean):Boolean {
        val earlier=unfinished
        unfinished=null
        val joined=earlier?.let { it+" "+input }?.takeIf { input.length<60 }
        val order=joined?.let { text -> actionFor(text)?.takeIf { it !is PhoneAction.Reply }?.let { text to it } }
            ?: actionFor(input)?.let { input to it } ?: return false
        when(val action=order.second) {
            is PhoneAction.Reply -> { if(action.incomplete) unfinished=input; settle(input,action.text,oral) }
            else -> mutable.update { it.copy(action=ActionAsk(order.first,action,oral),error=null) }
        }
        return true
    }

    // Outils
    private var latch: CompletableDeferred<Boolean>? = null
    private var forever=false
    fun answerGate(agree: Boolean, always: Boolean = false) { forever=always && agree; latch?.complete(agree) }
    /** Suspend la réponse jusqu’à la décision de l’utilisateur. */
    private suspend fun pass(gate: Gate): Boolean {
        val wait=CompletableDeferred<Boolean>().also { latch=it }
        forever=false
        mutable.update { it.copy(gate=gate) }
        try { return wait.await() } finally { latch=null; mutable.update { it.copy(gate=null) } }
    }
    private val kit:List<Connector> get() {
        val options=app.settings.options.value
        // Une discussion privée ne parle à aucun serveur.
        return (if(options.actions) listOf(phoneConnector(options.phoneOff)) else emptyList())+(if(mutable.value.current.private) emptyList() else app.connectors.list.value.filter { it.on && it.active.isNotEmpty() })
    }
    /** Lance un outil, après les accords nécessaires. */
    private suspend fun use(connector:Connector, name:String, given:JSONObject, room:Int, ruled:Boolean=false):Use {
        fun no(why:String)=Use(connector.name,name.ifEmpty { "outil" },readable(given),why,false)
        val tool=connector.active.firstOrNull { it.name==name } ?: return no("cet outil n’existe pas ou il est coupé dans Connecteurs")
        val (arguments,problem)=checked(tool,given)
        if(problem!=null) return no(problem)
        if(connector.id!=PHONE) {
            // Des données personnelles sont dans la discussion : chaque envoi est montré, même à un serveur de confiance.
            val sensitive=mutable.value.current.messages.any { m -> m.files.isNotEmpty() || m.uses.any { it.private } }
            if(!(connector.trusted && tool.safe && !sensitive)) {
                val agree=pass(Gate(if(tool.safe) "Demander à ${connector.name} ?" else "Laisser ${connector.name} agir ?",(if(tool.safe) "Ces informations partent vers " else "Cet outil peut modifier quelque chose. Ces informations partent vers ")+(connector.url.toHttpUrlOrNull()?.host ?: connector.name)+".",
                    if(tool.safe) "Envoyer" else "Autoriser",tool.name+"\n"+readable(arguments),always=tool.safe && !sensitive))
                if(!agree) return no("l’utilisateur a refusé")
                if(forever) app.connectors.change(connector.id) { it.copy(trusted=true) }
            }
            mutable.update { it.copy(webStatus="Groak interroge ${connector.name}…") }
            return app.connectors.use(connector,tool,arguments,room)
        }
        app.phone.missing(name,arguments)?.let { need ->
            if(!pass(gateFor(need)) || app.phone.missing(name,arguments)!=null) return no("l’accès n’a pas été autorisé")
        }
        if(!tool.safe) {
            val action=app.phone.toConfirm(name,arguments) ?: return no("la date, l’heure ou la durée n’est pas valable")
            if(!ruled && !pass(Gate(action.question(),action.detail(),if(name=="message" || name=="rendez_vous") "Préparer" else "Confirmer"))) return no("l’utilisateur a refusé")
            return Use(connector.name,name,readable(arguments),withContext(Dispatchers.IO) { app.phone.confirmed(action) },private=name in PRIVATE_TOOLS)
        }
        return app.phone.run(name,arguments).let { it.copy(output=it.output.take(room)) }
    }
    /** Ordre simple exécuté sans modèle. */
    private fun direct(input:String, order:Order, oral:Boolean) {
        val before=mutable.value.current.messages
        val question=ChatMessage(history.nextId(),input,true)
        mutable.update { it.copy(current=it.current.copy(messages=before+question,updated=System.currentTimeMillis()),ask=null,action=null,error=null,replying=true) }
        turn=scope.launch {
            var done:Use?=null
            try { done=use(phoneConnector(app.settings.options.value.phoneOff),order.tool,order.arguments,6000,true) }
            finally {
                val use=done
                mutable.update { it.copy(replying=false,webStatus=null,current=if(use==null) it.current.copy(messages=before) else it.current) }
                if(use!=null) {
                    val answer=ChatMessage(history.nextId(),use.output.replaceFirstChar(Char::uppercase).let { if('\n' !in it && it.last().isLetterOrDigit()) "$it." else it },false)
                    if(oral) oralTurn=answer.id
                    edit { t -> t.copy(messages=t.messages.map { if(it.id==question.id && use.private) it.copy(uses=listOf(use)) else it }+answer) }
                    if(oral) { spoken.tryEmit(Spoken(answer.id,fr.minot.voice.plainText(answer.text))); spoken.tryEmit(Spoken(answer.id,null)) }
                }
            }
        }
    }

    // Météo
    /** La ville vient de la demande, de la question précédente, de la carte affichée ou de la mémoire. */
    private fun weatherFor(input:String, retry:Boolean):Pair<String,WeatherAsk>? {
        if(input.length>90) return null
        val last=mutable.value.current.messages.lastOrNull()?.card?.let(::forecastFrom)
        if(retry && last!=null) return input to (weatherAsk(input) ?: WeatherAsk(last.place,last.focus)).let { it.copy(place=it.place ?: last.place) }
        unfinished?.let { it.trimEnd('?',' ','.')+" "+input }?.let { joined -> weatherAsk(joined)?.takeIf { it.place!=null }?.let { return joined to it } }
        val follow=if(last!=null) Regex("""(?i)^et (?=demain|apr[èe]s|ce |cette |le |la semaine|lundi|mardi|mercredi|jeudi|vendredi|samedi|dimanche|pour |à )(?:pour )?(.+)$""").find(input.trim())?.let { "météo "+it.groupValues[1] } else null
        val ask=weatherAsk(follow ?: input) ?: return null
        return input to ask.copy(place=ask.place ?: last?.place?.takeIf { follow!=null } ?: if(locates && app.whereabouts.allowed) null else home())
    }
    private fun home():String? = memories().firstNotNullOfOrNull {
            Regex("""(?i)(?:habite|vis|ville)[^.,]{0,14}?(?: à | : | sur | en )([\p{L}' -]{2,40})""").find(it.text.replace('’','\''))?.groupValues?.get(1)?.trim() }
    private fun weather(input:String, ask:WeatherAsk, retry:Boolean, oral:Boolean) {
        unfinished=null
        val before=mutable.value.current.messages.let { if(retry) it.beforeLastQuestion() else it }
        val question=ChatMessage(history.nextId(),input,true)
        mutable.update { it.copy(current=it.current.copy(messages=before+question,updated=System.currentTimeMillis()),ask=null,action=null,error=null,replying=true,webStatus=ask.place?.let { "Je regarde le ciel de $it…" }) }
        turn=scope.launch {
            var cast:Forecast?=null
            var lost=false
            try {
                val spot=if(ask.place==null) here(true) else null
                val place=ask.place ?: spot?.name ?: home()
                lost=place==null
                mutable.update { it.copy(webStatus="Je regarde le ciel de $place…") }
                if(place!=null) cast=withTimeoutOrNull(20_000) { if(spot!=null) app.weather.forecast(spot,ask.day) else app.weather.forecast(place,ask.day) }
            } finally {
                val found=cast
                mutable.update { it.copy(replying=false,webStatus=null,current=if(found==null) it.current.copy(messages=before) else it.current) }
                if(found!=null) {
                    val answer=ChatMessage(history.nextId(),found.told(ask.span),false,card=found.toJson())
                    if(oral) oralTurn=answer.id
                    edit { it.copy(messages=it.messages+answer) }
                    if(oral) { spoken.tryEmit(Spoken(answer.id,answer.text)); spoken.tryEmit(Spoken(answer.id,null)) }
                }
            }
            if(lost) { unfinished=input; settle(input,"Pour quelle ville ? Dis-moi « Retiens que j’habite à… » et je m’en souviendrai.",oral) }
            // Ville inconnue ou service absent : une recherche ordinaire prend le relais.
            else if(cast==null) send(input,online=true,decided=true,oral=oral,plain=true)
        }
    }

    /** Relit les pages déjà ouvertes, sans nouvelle requête. */
    fun compare(message: ChatMessage) = send("Compare ces sources dans un tableau : points communs, différences, dates. Sujet : "+message.text.take(180),
        decided=true,reuse=message.sources)

    fun stop() {
        if(turn?.isActive==true) engine.cancel()
        turn?.cancel()
    }
    suspend fun stopAndWait() { stop(); turn?.join() }

    /** Oublie ce que le dernier message avait fait retenir. */
    fun undoMemo(message: ChatMessage) {
        val text=message.memo?.removePrefix(KEPT) ?: return
        app.facts.facts.value.firstOrNull { it.text==text }?.let { app.facts.remove(it.id) }
        edit { thread -> thread.copy(messages=thread.messages.map { if(it.id==message.id) it.copy(memo=null) else it }) }
    }
    private fun edit(change:(ThreadData)->ThreadData) {
        mutable.update { it.copy(current=change(it.current)) }
        history.save(mutable.value.current)
    }

    fun send(text:String, retry:Boolean=false, online:Boolean=false, decided:Boolean=false, oral:Boolean=false, reuse:List<Source> = emptyList(), query:String?=null, refused:Boolean=false,
             quest:Boolean=false, plain:Boolean=false): Boolean {
        val previous = mutable.value
        val files = if(retry) emptyList() else previous.attached
        val input = text.trim().ifEmpty { if(files.isEmpty()) "" else if(files.any { it.kind==Kind.IMAGE }) "Décris cette image." else "Résume ce document." }
        val cached=if(retry) previous.current.messages.lastOrNull { it.fromUser && it.text==input } else null
        val model = choose(input,cached?.files ?: files,previous.current.messages.size<=(if(retry) 2 else 0))
        val available=manager.isDownloaded(model)
        val options=app.settings.options.value
        if (input.isEmpty() || previous.busy || previous.reading>0) return false
        hush()
        val deep=quest || cached?.quest==true
        if(!plain && !deep && files.isEmpty() && cached?.files.isNullOrEmpty() && cached?.web!=true && reuse.isEmpty() && query==null && !refused && (online || options.web!=WebMode.NEVER && !previous.current.private))
            weatherFor(input,retry)?.let { (text,ask) ->
                if(ask.place==null && (!locates || declined && !app.whereabouts.allowed)) { unfinished=input; settle(input,"Pour quelle ville ? Dis-moi « Retiens que j’habite à… » et je m’en souviendrai.",oral) }
                else if(options.web==WebMode.ASK && !online && !retry) { unfinished=null; mutable.update { it.copy(ask=WebAsk(text,files,oral),error=null) } }
                else weather(input,ask,retry,oral)
                return true
            }
        // Un modèle assez fort choisit lui-même ses outils.
        val capable=available && model.sizeBytes>AGENT
        if(!retry && !online && !decided && !deep && files.isEmpty() && options.actions) {
            if(act(input,oral)) return true
            phoneOrder(input,capable=capable) { app.phone.findApp(it)!=null }?.takeIf { it.tool !in options.phoneOff }?.let { direct(input,it,oral);return true }
        }
        val kit=if(capable && !deep) kit else emptyList()
        // Avec des connecteurs, une question de prix ou d’horaire n’est pas forcément pour le Web : le modèle tranche.
        val suggested=!retry && !online && !decided && !deep && !previous.current.private && files.isEmpty() && options.web!=WebMode.NEVER && kit.none { it.id!=PHONE } && needsWeb(input)
        val agent=capable && (online || cached?.web==true || options.web!=WebMode.NEVER && !previous.current.private)
        if(suggested && options.web==WebMode.ASK) {
            mutable.update { it.copy(ask=WebAsk(input,files,oral),error=null) }
            return true
        }
        val web=online || deep || cached?.web==true || suggested || reuse.isNotEmpty()
        if (!web && !available) return false
        val pace=app.care.pace
        if(!pace.allowed) { mutable.update { it.copy(error=pace.notice) }; return false }
        background?.cancel()
        val before = if (retry) previous.current.messages.beforeLastQuestion() else previous.current.messages
        val memo = if(retry) cached?.memo else if(options.memory && !previous.current.private) remember(input) else null
        val making=!deep && files.isEmpty() && cached?.files.isNullOrEmpty() && wantsApp(input,before.lastOrNull())
        val prompt = ChatMessage(history.nextId(),input,true,web,files=cached?.files ?: files,memo=memo,quest=deep)
        val replyId = history.nextId()
        if(oral) oralTurn=replyId
        var pending = before + prompt
        fun show(messages:List<ChatMessage>) = mutable.update {
            it.copy(current=it.current.copy(messages=messages,updated=System.currentTimeMillis()))
        }
        mutable.value = previous.copy(attached=emptyList(),ask=null,action=null,
            loading=available && previous.loaded != model.id,replying=true,error=null,
            webStatus=if(web) "Préparation des sources…" else null)
        show(pending)
        history.save(mutable.value.current)
        turn=scope.launch {
            val ticker=launch { follow() }
            val answer = StringBuilder()
            val thought = StringBuffer()
            // Numéro de l’étape en cours : la réponse affichée porte celui de la dernière, que le moteur garde en mémoire.
            var step=replyId
            var asks=false
            fun publish(writing:Boolean=true) {
                val said=if(asks) inquiry(answer.toString(),writing).let { if(it.text.isBlank() && !writing) Inquiry(answer.toString(),emptyList()) else it } else Inquiry(answer.toString(),emptyList())
                if(said.text.isNotBlank()) show(pending + ChatMessage(step,said.text,false,choices=said.choices,thought=thought.toString().trim().takeIf { it.isNotEmpty() }))
            }
            fun note(text:String) { pending=pending.dropLast(1)+pending.last().let { it.copy(notice=listOfNotNull(it.notice,text).joinToString(" ")) } }
            var failed=false
            try {
                var found=cached?.sources.orEmpty().ifEmpty { reuse }
                if(reuse.isNotEmpty()) { pending=before+prompt.copy(sources=reuse); show(pending) }
                var words=query
                val near=!deep && files.isEmpty() && needsPlace(input)
                val spot=here(near)
                if(near && locates && spot==null) note(if(!app.whereabouts.allowed) "Sans ta position." else if(app.whereabouts.off) "Localisation coupée dans Android : Groak ne sait pas où tu es." else "Position introuvable pour l’instant.")
                val clip=if(files.isEmpty() && options.actions && "presse_papiers" !in options.phoneOff && needsClipboard(input)) app.phone.copied() else null
                if(clip!=null) { pending=pending.dropLast(1)+pending.last().let { it.copy(uses=it.uses+Use("Téléphone","presse_papiers","Aucune information",clip.take(4000),private=true)) }; show(pending) }
                // Sans modèle pour choisir les mots, la ville est ajoutée à la recherche.
                val local=if(near && spot!=null && query==null && plan(input) is WebPlan.Search) searchTerms(input)+" "+spot.name else query
                suspend fun search(terms:String?) {
                    if(terms!=null) mutable.update { it.copy(webStatus="Recherche : « $terms »") }
                    val result=withTimeoutOrNull(40_000) {
                        app.web.read(input,terms) { phase -> if(terms==null || "Lecture" in phase) mutable.update { it.copy(webStatus=phase) } }
                    } ?: ReadResult(emptyList(),"Délai dépassé. Essaie un lien direct.")
                    found=result.pages
                    words=terms
                    pending = before + prompt.copy(web=true,sources=found,notice=listOfNotNull(prompt.notice,terms?.let { "Cherché : « $it »." },result.notice).joinToString(" ").ifBlank { null })
                    show(pending)
                }
                // Sans lien à ouvrir, le modèle choisit d’abord les mots de la recherche.
                val picks=!deep && agent && query==null && reuse.isEmpty() && found.isEmpty() && plan(input) !is WebPlan.Pages
                if(deep && found.isEmpty() && available) {
                    engine.load(model)
                    mutable.update { it.copy(loading=false) }
                    val (pages,searched)=investigate(input,before)
                    found=pages
                    pending=before+prompt.copy(web=true,sources=found,notice="Cherché : "+searched.joinToString(", ") { "« $it »" }+"."+(if(pages.isEmpty()) " Aucune page utile n’a pu être lue." else ""))
                    show(pending)
                }
                if(web && found.isEmpty() && !picks) search(local)
                mutable.update { it.copy(webStatus=null) }
                if((web && found.isEmpty() && !suggested && !picks && !agent) || !available) return@launch

                val sees=withContext(Dispatchers.IO) { engine.seesImages(model) }
                // Le modèle est chargé d’abord : la fenêtre réellement ouverte fixe ce que Groak peut lui donner à lire.
                engine.load(model,sees && prompt.files.any { it.kind==Kind.IMAGE })
                mutable.update { it.copy(loading=false) }
                val thread=mutable.value.current
                val brief=brief(model,thread,oral,making,deep,agent,kit,pace)
                val limit=brief.limit; val fast=brief.fast; val exact=brief.exact; val rooms=brief.rooms
                val room=rooms.reading
                asks=capable && !oral && !making && !deep
                val out=minOf(if(making) APP_TOKENS else pace.maxOutputTokens,if(making) limit/2 else limit/3,if(oral) 260 else Int.MAX_VALUE)
                val thinking=brief.thinking; val system=brief.system
                val body=StringBuilder()
                val whole=mutableSetOf<String>()
                val images=mutableListOf<ByteArray>()
                for(file in prompt.files) {
                    val bytes=history.fetch(file.key)
                    if(bytes==null) { note(file.name+" est introuvable."); continue }
                    if(file.kind==Kind.DOCUMENT) {
                        val pages=Pages.decode(bytes)
                        val share=(if(chunks(pages).sumOf { c -> c.text.length }*prompt.files.size<=rooms.whole) rooms.whole else room)/prompt.files.size
                        val notes=if(prompt.files.size==1 && wantsAll(input)) digest(file,pages,room,if(!fast) 6 else if(exact) 12 else 40) else null
                        if(notes!=null) { body.append("Notes prises sur tout le document « ").append(file.name).appendLine(" » :").appendLine(notes.first.take(room)).appendLine("Fin des notes."); note(notes.second) }
                        else body.appendLine(documentPrompt(file.name,pages,input,share,sense(file,pages,input,share))).also { if(chunks(pages).sumOf { c -> c.text.length }<=share) whole+=file.key }
                    }
                    else {
                        if(sees) images+=bytes
                        if(file.text.isNotBlank()) body.appendLine("Texte lu dans l’image « "+file.name+" » :\n"+file.text.take(if(sees) 900 else room/prompt.files.size)+"\nFin du texte lu.")
                        if(!sees) {
                            val eyes=MinotModelCatalog.eyesOf(model)
                            if(eyes!=null) {
                                app.downloads.start(eyes)
                                if(file.text.isBlank()) throw IllegalStateException("La vision de ce modèle se télécharge (560 Mo). Réessaie dès que c’est fini.")
                                note("La vision se télécharge : en attendant, Groak lit seulement le texte de la photo.")
                                continue
                            }
                            if(file.text.isBlank()) throw IllegalStateException("Ce modèle ne voit pas les images et aucun texte n’a été trouvé. Choisis un modèle « Vision » dans Modèles.")
                            note("Ce modèle ne voit pas les images : Groak répond à partir du texte lu dans la photo.")
                        }
                    }
                }
                if(clip!=null) body.append("Texte copié par l’utilisateur :\n").append(clip.take(room)).append("\nFin du texte copié.\n")
                val library=if(options.shelf && prompt.files.isEmpty() && found.isEmpty() && app.shelf.docs.value.isNotEmpty() && keywords(input).isNotEmpty())
                    app.finder.inShelf(input,room).first else emptyList()
                if(library.isNotEmpty()) { body.append(shelfPrompt(library)); note(credit(library)) }
                if(prompt.files.isEmpty() && found.isEmpty() && library.isEmpty()) earlierDocument(before,input)?.let { (file,pages) ->
                    // Déjà lu en entier et encore en mémoire : le redonner ferait relire des dizaines de pages.
                    if(engine.remembers(before.last().id,system,thinking>0,file.key)) return@let
                    val length=chunks(pages).sumOf { c -> c.text.length }
                    val share=if(fast && length<=rooms.whole) rooms.whole else room/2
                    val near=sense(file,pages,input,share)
                    if(select(pages,input,share,near).matched) body.appendLine(documentPrompt(file.name,pages,input,share,near)).also { if(length<=share) whole+=file.key }
                }
                val said=if(found.isEmpty()) fit(input,((limit-out-thinking-roughTokens(system)-300)*3-body.length).coerceAtLeast(900)) else input
                if(said.length<input.length) note("Message très long : Groak a lu le début et la fin. Joins-le en document pour qu’il soit lu en entier.")
                val asked=when {
                    deep && found.isNotEmpty() -> questPrompt(said,found,((limit-out-roughTokens(system)-400)*2).coerceIn(1500,if(fast && exact) 18_000 else 9000))
                    making -> said+APP_ORDER
                    found.isNotEmpty() -> asQuestion(said,found,rooms.web,words)
                    picks && web -> "$said\n\n(Recherche Web demandée : commence par chercher.)"
                    refused && agent -> "$said\n\n(Réponds sans chercher sur Internet.)"
                    web && agent -> said+NOTHING
                    else -> said
                }
                val budget=(limit-roughTokens(system)-roughTokens(asked)-roughTokens(body.toString())-rooms.echo/3-images.size*300-out-thinking-120).coerceIn(0,limit*3/4)
                val past=recall(before.filter { it.id>thread.summarized || thread.summary.isBlank() },budget)
                val question=body.toString()+recall(thread,before,past.from,input,rooms.echo,::note)+
                    (if(thread.private) "" else related(memories().filter { it.learned && it.id !in portrait?.second.orEmpty() },input,rooms.facts/3))+
                    (if(options.moment && !making && !deep) momentLine(input,spot,capable) else "")+asked
                show(pending)
                if(images.isNotEmpty() && model.long) mutable.update { it.copy(webStatus="Groak regarde la photo…") }
                var turns=past.turns
                var text=question
                var tail=before.lastOrNull()?.id ?: thread.id
                var uses=if(kit.isEmpty() || deep || making || prompt.files.isNotEmpty() || reuse.isNotEmpty()) 0 else 6
                var open:Connector?=null
                var left=if(agent && !deep && !making && prompt.files.isEmpty() && reuse.isEmpty() && !refused) (if(found.isEmpty()) 2 else 1) else 0
                while(true) {
                    val request=ChatRequest(tail,step,system,turns,text,if(tail==(before.lastOrNull()?.id ?: thread.id)) images else emptyList(),out,thinking,asked=prompt.id,onThought={ piece ->
                        if(thought.length<12_000) thought.append(piece)
                        if(answer.isEmpty()) mutable.update { it.copy(webStatus="Groak réfléchit… ${thought.length/6} mots") }
                    },onRead={ done,all ->
                        if(all>1500) mutable.update { it.copy(webStatus=if(done<all) "Groak lit… ${done*100/all} % de ${all/1000}\u00a0000 tokens" else null) }
                    },documents=whole)
                    var told=0
                    fun speak() { if(oral && answer.length>told) { spoken.tryEmit(Spoken(replyId,answer.substring(told))); told=answer.length } }
                    // Dès que la demande de recherche est complète, inutile de laisser le modèle inventer la suite.
                    engine.reply(model,request).takeWhile { !(left>0 && wishDone(answer.toString())) && !(uses>0 && toolWishDone(answer.toString(),open)) }.collect { chunk ->
                        val first=answer.isEmpty()
                        answer.append(chunk)
                        if(left>0 && maybeWish(answer.toString()) || kit.isNotEmpty() && maybeTool(answer.toString(),open)) return@collect
                        if(first || mutable.value.webStatus!=null) mutable.update { it.copy(loading=false,webStatus=null,steps=emptyList()) }
                        speak()
                        val now=SystemClock.elapsedRealtime()
                        // Plus la réponse est longue, plus la redessiner coûte cher.
                        if(now-frame>=50+minOf(answer.length/80,70)) { publish(); frame=now }
                    }
                    val tool=if(uses>0) toolWish(answer.toString(),kit,open) else null
                    if(tool!=null) {
                        val reply=answer.toString().trim()
                        answer.setLength(0)
                        turns=turns+Turn(true,text)+Turn(false,reply)
                        uses--
                        when(tool) {
                            is Wish.Connect -> {
                                open=tool.connector
                                if(open==null) uses=0
                                mutable.update { it.copy(webStatus="Groak ouvre ${tool.connector?.name ?: "ses outils"}…") }
                                text=tool.connector?.let { stepPrompt(it,input,if(limit>SMALL_WINDOW) 5000 else 2600) } ?: "Ce connecteur n’existe pas. Réponds à ma demande sans connecteur."
                            }
                            is Wish.Call -> {
                                val done=use(open!!,tool.tool,tool.arguments,if(open?.id==PHONE) minOf(rooms.web,5000) else rooms.web.coerceIn(1500,6000))
                                pending=pending.dropLast(1)+pending.last().let { it.copy(uses=it.uses+done) }
                                show(pending)
                                mutable.update { it.copy(webStatus="Groak réfléchit…") }
                                // Un refus ne se redemande pas.
                                if(done.output=="l’utilisateur a refusé" || done.output=="l’accès n’a pas été autorisé") uses=0
                                text=resultPrompt(done,uses==0)
                            }
                        }
                        tail=step
                        step=history.nextId()
                        continue
                    }
                    // Plus d’essai possible : mieux vaut le dire que d’afficher un appel brut.
                    if(uses==0 && kit.isNotEmpty() && toolWish(answer.toString(),kit,open).let { it is Wish.Connect || it is Wish.Call && it.tool.isNotEmpty() }) { answer.setLength(0);answer.append("Je n’ai pas réussi à utiliser mes outils pour cette demande. Dis-la autrement, ou plus simplement.") }
                    val terms=if(left>0) wished(answer.toString()) else null
                    if(terms==null) { speak(); break }
                    val reply=answer.toString().trim()
                    answer.setLength(0)
                    if(options.web==WebMode.ASK && !online && cached?.web!=true) {
                        // La question reste affichée dans la demande d’accord et sera renvoyée avec la réponse.
                        pending=before
                        mutable.update { it.copy(ask=WebAsk(input,prompt.files,oral,terms)) }
                        return@launch
                    }
                    turns=turns+Turn(true,text)+Turn(false,reply)
                    // Une notification piégée ne doit pas pouvoir faire sortir tes données par une recherche.
                    val free=mutable.value.current.messages.none { m -> m.uses.any { it.private } } ||
                        pass(Gate("Chercher sur le Web ?","Cette discussion contient des données de ton téléphone. Seuls ces mots partiraient vers un moteur de recherche.","Chercher",terms))
                    if(free) search(terms)
                    mutable.update { it.copy(webStatus="Groak lit les pages…") }
                    text=if(!free) input+"\n\n(Réponds sans chercher sur Internet.)" else if(found.isEmpty()) input+NOTHING else asQuestion(input,found,rooms.web,terms)
                    tail=step
                    step=history.nextId()
                    left--
                }
                if (answer.isBlank()) mutable.update { it.copy(error="Réponse vide. Essaie une autre formulation.") }
            } catch (e: CancellationException) {
                if(web && pending.last().sources.isEmpty()) note("Recherche interrompue.")
                throw e
            } catch (e: Exception) {
                failed=e !is IllegalStateException
                mutable.update { it.copy(error=e.message?.takeIf { m -> e is IllegalStateException && m.length<220 } ?: "Réponse impossible. Essaie un message plus court ou un modèle plus léger.") }
            } catch (_: LinkageError) {
                failed=true
                mutable.update { it.copy(error="Le moteur local ne fonctionne pas sur cet appareil.") }
            } finally {
                ticker.cancel()
                show(pending)
                publish(false)
                mutable.update { it.copy(loading=false,replying=false,webStatus=null,steps=emptyList()) }
                history.save(mutable.value.current)
                Live.end(app,answer.toString().takeIf { it.isNotBlank() && options.live && currentCoroutineContext().isActive }?.let { if(mutable.value.current.private) "" else fr.minot.voice.plainText(if(asks) inquiry(it).text else it).take(400) })
                if(oral) spoken.tryEmit(Spoken(replyId,null))
                if(failed) app.scope.launch { engine.release() }
            }
            tidy(model)
        }
        return true
    }
    private var frame=0L

    /** Tient la notification à jour. Android ignore les mises à jour trop rapprochées. */
    private suspend fun follow() {
        // Une réponse immédiate ne mérite pas de notification.
        delay(500)
        while(true) {
            liveStatus(mutable.value)?.let { if(app.settings.options.value.live || it.stage==Stage.READ) Live.show(app,it) { stop() } }
            delay(900)
        }
    }

    /** Recherche approfondie : le modèle choisit quatre angles, Groak les explore l’un après l’autre. */
    private suspend fun investigate(input:String, before:List<ChatMessage>):Pair<List<Source>,List<String>> {
        fun steps(list:List<QuestStep>) = mutable.update { it.copy(steps=list,webStatus=null) }
        var list=listOf(QuestStep("Choisir les angles"))
        steps(list)
        val context=before.takeLast(2).joinToString("\n") { (if(it.fromUser) "Avant : " else "Réponse : ")+it.text.take(300) }
        val searches=questSearches(engine.once(questSystem(),(if(context.isEmpty()) "" else context+"\nNouvelle demande : ")+input.take(1500),90),input)
        list=searches.map { QuestStep(it) }+QuestStep("Rédiger le rapport")
        steps(list)
        var pages=emptyList<Source>()
        searches.forEachIndexed { i,words ->
            // Une courte pause évite d’être refusé par les moteurs.
            if(i>0) withContext(Dispatchers.Default) { delay(400) }
            val more=gather(pages,withTimeoutOrNull(30_000) { app.web.read(input,words) }?.pages.orEmpty())
            list=list.mapIndexed { n,s -> if(n==i) s.copy(done=true,pages=more.size-pages.size) else s }
            pages=more
            steps(list)
        }
        return pages to searches
    }

    /** Rien n’est calculé pour un document court (lu en entier) ni pour une discussion privée (rien ne doit rester sur le disque). */
    private suspend fun sense(file:Attachment, pages:Pages, input:String, room:Int):List<Float?>? {
        if(!app.meaning.ready || mutable.value.current.private || keywords(input).isEmpty() || pages.pages.sumOf { it.length }<=room) return null
        mutable.update { it.copy(webStatus="Lecture du document…") }
        return try { app.finder.senses(file.key,pages,input) } finally { mutable.update { it.copy(webStatus=null) } }
    }
    /** Ce qui n’est plus dans la mémoire du modèle mais éclaire la question : début de la discussion, ou autres discussions si l’utilisateur y renvoie. */
    private suspend fun recall(thread:ThreadData, before:List<ChatMessage>, from:Long?, input:String, room:Int, note:(String)->Unit):String {
        if(room<300) return ""
        return try {
            val terms=echoTerms(input)
            val old=before.takeWhile { it.id!=from }
            val here=if(old.size<2) emptyList() else app.finder.recollect(listOf(thread.copy(messages=old)),input,room)
            if(here.isNotEmpty()) return echoPrompt(here,terms,false,room)
            if(thread.private || !app.settings.options.value.memory || !asksPast(input)) return ""
            val others=app.finder.recollect(mutable.value.recent.filter { it.id!=thread.id && !it.private },input,room)
            if(others.isEmpty()) return ""
            note("Retrouvé dans "+others.map { it.thread.title.take(40) }.distinct().joinToString(", ") { "« $it »" }+".")
            echoPrompt(others,terms,true,room)
        } catch(e:CancellationException) { throw e } catch(_:Exception) { "" }
    }

    /** Notes déjà prises, pour ne pas relire un long document à chaque nouvel essai. */
    private val digests=LinkedHashMap<String,Pair<String,String>>()
    /** Lit un long document partie par partie. Null si une seule lecture suffit ou s’il est vraiment trop long. */
    private suspend fun digest(file:Attachment, pages:Pages, room:Int, most:Int):Pair<String,String>? {
        digests[file.key]?.let { return it }
        val cut=parts(pages,room,most) ?: return null
        val notes=StringBuilder()
        var read=0
        try {
            for((i,part) in cut.withIndex()) {
                if(i>0 && app.care.vitals.value.heat>=3) break
                mutable.update { it.copy(webStatus="Lecture du document, partie ${i+1} sur ${cut.size}…") }
                val text=engine.once(PART_SYSTEM,"Partie ${i+1} sur ${cut.size} du document « ${file.name} » :\n"+part,(room/3/cut.size).coerceIn(80,320))
                notes.append("Partie ").append(i+1).append(" : ").appendLine(text)
                read++
            }
        } finally { mutable.update { it.copy(webStatus=null) } }
        val done=notes.toString() to if(read==cut.size) "Document lu en entier, en $read parties." else "Téléphone chaud : Groak a lu $read parties sur ${cut.size}."
        if(read==cut.size && !mutable.value.current.private) { digests[file.key]=done; if(digests.size>3) digests.remove(digests.keys.first()) }
        return done
    }
    private suspend fun earlierDocument(before:List<ChatMessage>, input:String):Pair<Attachment,Pages>? {
        if(keywords(input).isEmpty()) return null
        val file=before.takeLast(10).flatMap { it.files }.lastOrNull { it.kind==Kind.DOCUMENT } ?: return null
        return history.fetch(file.key)?.let { file to Pages.decode(it) }
    }

    private fun remember(input:String):String? = when(val order=memoryOrder(input)) {
        is MemoryOrder.Keep -> KEPT+app.facts.add(order.text).text
        is MemoryOrder.Forget -> closest(app.facts.facts.value,order.text)?.let { app.facts.remove(it.id); "Oublié : "+it.text }
        null -> null
    }

    /** Résume ce qui ne tient plus dans la mémoire du modèle, quand Groak n’a rien d’autre à faire. */
    private fun tidy(model:AiModel) {
        val thread=mutable.value.current
        val limit=engine.contextTokens(model)
        val messages=thread.messages.filter { it.id>thread.summarized }
        if(recall(messages,if(limit>SMALL_WINDOW) limit*3/5 else limit*2/5).complete) {
            // Une très longue discussion n’attend pas d’être quittée pour être apprise.
            afterwards(null,0,8000)
            return
        }
        // On résume nettement plus que nécessaire : chaque résumé oblige le modèle à relire la conversation.
        afterwards(thread,recall(messages,limit*3/10).from ?: Long.MAX_VALUE)
    }
    /** Travail de fond, quand Groak n’a rien d’autre à faire : résumer [thread], puis apprendre des dernières discussions. */
    private fun afterwards(thread:ThreadData?, upTo:Long, pause:Long=1500) {
        if(!app.care.pace.background || mutable.value.loaded==null) return
        val options=app.settings.options.value
        // Rien à faire : la place reste libre pour préparer la discussion suivante.
        if((thread==null || thread.private || !options.summaries || upTo==Long.MAX_VALUE && thread.messages.size<8) && !(options.learn && toLearn().any { learnPrompt(it,emptyList(),500)!=null })) return
        background?.cancel()
        background=scope.launch {
            delay(pause)
            if(thread!=null) summarize(thread,upTo)
            learn()
            if(mutable.value.current.messages.isEmpty() && !mutable.value.busy) { portrait=null; background=null; preload() }
        }
    }
    /** Discussions récentes pas encore apprises. Celle qui est ouverte attend d’être assez longue. */
    private fun toLearn():List<ThreadData> {
        val s=mutable.value
        val recent=System.currentTimeMillis()-14*86_400_000L
        return (listOf(s.current).filter { t -> t.messages.count { it.fromUser && it.id>t.learned }>=8 }+s.recent.filter { it.id!=s.current.id && it.updated>recent })
            .filter { !it.private && it.messages.isNotEmpty() && it.learned<it.messages.last().id }
    }
    /** Relit les messages récents de l’utilisateur et complète sa fiche. */
    private suspend fun learn() {
        val limit=engine.contextTokens(live)
        val room=((limit-700)*2).coerceIn(500,if(mutable.value.accelerator==Accelerator.CPU) 1800 else 5000)
        var done=0
        for(thread in toLearn()) {
            if(!app.settings.options.value.learn || !app.care.pace.background || done==3) break
            val (prompt,last)=learnPrompt(thread,app.facts.facts.value,room) ?: continue
            if(done++>0) delay(1000)
            val reply=try { engine.once(LEARN,prompt,140) } catch(e:CancellationException) { throw e } catch(_:Exception) { return }
            if(!app.settings.options.value.learn) return
            app.facts.learn(learnedFrom(reply,prompt))
            val now=mutable.value
            if(now.current.id==thread.id) edit { it.copy(learned=last) } else now.recent.firstOrNull { it.id==thread.id }?.let { history.save(it.copy(learned=last)) }
        }
    }
    /** Active l’apprentissage et commence par les discussions récentes. */
    fun startLearning() { app.settings.update { it.copy(learn=true,offered=true) }; if(!mutable.value.busy) afterwards(null,0) }
    private suspend fun summarize(thread:ThreadData, upTo:Long) {
        val s=mutable.value
        if(thread.private || !app.settings.options.value.summaries || (upTo==Long.MAX_VALUE && thread.messages.size<8)) return
        val limit=engine.contextTokens(live)
        val rooms=roomsFor(limit,s.accelerator!=Accelerator.CPU)
        val (prompt,last)=summaryPrompt(thread,upTo,minOf(limit/2,if(s.accelerator==Accelerator.CPU) 2500 else 8000),if(limit>SMALL_WINDOW) 1500 else 500) ?: return
        val text=try { engine.once(summarySystem(rooms.summaryTokens),prompt,rooms.summaryTokens) } catch(e:CancellationException) { throw e } catch(_:Exception) { return }
        if(text.length<20) return
        val latest=mutable.value.let { if(it.current.id==thread.id) it.current else it.recent.firstOrNull { t -> t.id==thread.id } } ?: return
        val updated=latest.copy(summary=text.take(rooms.summary),summarized=last)
        if(mutable.value.current.id==thread.id) mutable.update { it.copy(current=updated) }
        history.save(updated)
    }

    override fun onCleared() {
        engine.cancel()
        hush()
        val s=mutable.value
        if(s.current.private) history.delete(s.current)
    }
    private fun gateFor(need:String)=when(need) {
        NOTICES -> Gate("Lire tes notifications ?","Active Groak dans la liste d’Android, puis reviens. Elles sont lues seulement quand tu le demandes et ne sont jamais envoyées.\nSi Android parle de « réglages restreints » : Réglages → Applications → Groak → ⋮ → Autoriser les paramètres restreints.","Ouvrir la liste",need=need)
        android.Manifest.permission.READ_CALENDAR -> Gate("Lire ton agenda ?","Groak lit tes rendez-vous sur ton téléphone, seulement quand tu le demandes.","Autoriser",need=need)
        Whereabouts.NEED -> Gate("Utiliser ta position ?","Groak cherche seulement ta ville, sur ton téléphone et sans l’enregistrer. Le nom de la ville peut ensuite servir à une recherche ou à la météo. À couper dans Réglages → Connecteurs.","Autoriser",need=need)
        android.Manifest.permission.READ_CONTACTS -> Gate("Lire tes contacts ?","Groak y cherche le numéro, sur ton téléphone. Rien n’est envoyé.","Autoriser",need=need)
        else -> Gate("Afficher des notifications ?","Il faut cet accord pour que ton rappel apparaisse.","Autoriser",need=need)
    }
    internal companion object { private const val KEPT="Retenu : "
        /** Taille à partir de laquelle un modèle décide correctement de chercher. */
        const val AGENT=1_900_000_000L
        const val NOTHING="\n\n(La recherche sur Internet n’a rien donné. Réponds avec ce que tu sais et précise que c’est à vérifier.)" }
}
