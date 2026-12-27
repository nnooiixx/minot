package fr.minot.web

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.webkit.*
import kotlinx.coroutines.*
import okhttp3.HttpUrl
import org.json.JSONArray

/** Ouvre la page d’un moteur de recherche et renvoie les liens qu’elle affiche. */
internal fun interface Browser { suspend fun links(page:HttpUrl):List<HttpUrl> }

/** Liens de résultats, dans l’ordre de la page. Les liens internes du moteur et ses publicités sont écartés. */
internal fun outside(addresses:List<String>, engine:String):List<HttpUrl> {
    val own=engine.split('.').takeLast(2).joinToString(".")
    return addresses.mapNotNull(::publicUrl).filterNot { it.host==own || it.host.endsWith(".$own") }
        .distinctBy { it.host.removePrefix("www.") }.take(5)
}

/**
 * Recherche faite par le téléphone lui-même : le navigateur d’Android, sans affichage, ouvre le moteur comme le ferait l’utilisateur.
 * Si le moteur demande de prouver qu’on est humain, Groak n’insiste pas.
 */
internal class HiddenBrowser(private val context:Context) : Browser {
    @SuppressLint("SetJavaScriptEnabled")
    override suspend fun links(page:HttpUrl):List<HttpUrl> = withContext(Dispatchers.Main) {
        val lost=CompletableDeferred<Unit>()
        val view=try { WebView(context) } catch(e:RuntimeException) { throw java.io.IOException("Navigateur Android absent",e) }
        try {
            view.settings.apply {
                javaScriptEnabled=true; domStorageEnabled=true; blockNetworkImage=true
                allowFileAccess=false; allowContentAccess=false; setGeolocationEnabled(false); setSupportMultipleWindows(false)
                mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW; mediaPlaybackRequiresUserGesture=true
            }
            CookieManager.getInstance().setAcceptThirdPartyCookies(view,false)
            view.webViewClient=object:WebViewClient() {
                override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest):Boolean =
                    publicUrl(request.url.toString())?.host?.let { it==page.host || it.endsWith("."+page.host) || page.host.endsWith(".$it") }!=true
                // Sans cette réponse, la mort du navigateur fermerait Groak.
                override fun onRenderProcessGone(view:WebView,detail:RenderProcessGoneDetail):Boolean { lost.complete(Unit); return true }
                override fun onReceivedError(view:WebView,request:WebResourceRequest,error:WebResourceError) { if(request.isForMainFrame) lost.complete(Unit) }
            }
            view.measure(View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(2200,View.MeasureSpec.EXACTLY))
            view.layout(0,0,1080,2200)
            view.loadUrl(page.toString())
            var before=0
            for(i in 0 until 26) {
                delay(400)
                if(lost.isCompleted) throw java.io.IOException("Page du moteur inaccessible")
                val answer=CompletableDeferred<String?>()
                view.evaluateJavascript(SCRIPT) { answer.complete(it) }
                val found=outside(decode(withTimeoutOrNull(3000) { answer.await() }),page.host)
                // La liste se remplit petit à petit : on attend qu’elle soit stable.
                if(found.size>=3 && found.size==before || found.isNotEmpty() && i>=20) return@withContext found
                before=found.size
            }
            throw Refused()
        } finally {
            view.stopLoading(); view.destroy()
            CookieManager.getInstance().removeAllCookies(null); WebStorage.getInstance().deleteAllData()
        }
    }
    internal companion object {
        const val SCRIPT="(function(){var n=document.querySelectorAll('a[data-testid=\"result-title-a\"], a.result__a');"+
            "if(!n.length)n=document.querySelectorAll('main a[href^=\"https\"], #root a[href^=\"https\"], article a[href^=\"https\"]');"+
            "var o=[];for(var i=0;i<n.length&&o.length<40;i++){var a=n[i];if((a.innerText||'').trim().length>14&&!a.closest('[data-testid=\"ad\"], .result--ad'))o.push(a.href)}return JSON.stringify(o)})()"
        /** evaluateJavascript renvoie une chaîne JSON qui contient elle-même du JSON. */
        fun decode(raw:String?):List<String> = runCatching {
            val list=JSONArray(JSONArray("[$raw]").getString(0))
            (0 until list.length()).map(list::getString)
        }.getOrDefault(emptyList())
    }
}
