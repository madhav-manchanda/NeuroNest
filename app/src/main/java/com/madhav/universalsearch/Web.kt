package com.madhav.universalsearch

import android.graphics.Bitmap
import android.net.Uri
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.*
import org.json.JSONArray
import java.net.URL
import javax.net.ssl.HttpsURLConnection

private fun completions(term:String):List<String>{
    val connection=URL("https://suggestqueries.google.com/complete/search?client=firefox&q="+Uri.encode(term)).openConnection() as HttpsURLConnection
    return try {
        connection.connectTimeout=2500
        connection.readTimeout=3000
        connection.instanceFollowRedirects=false
        connection.useCaches=false
        if(connection.responseCode!=200)return emptyList()
        val text=connection.inputStream.bufferedReader().use { input->
            val chars=CharArray(32768)
            var size=0
            while(size<chars.size){
                val n=input.read(chars,size,chars.size-size)
                if(n<0)break
                size+=n
            }
            String(chars,0,size)
        }
        val values=JSONArray(text).getJSONArray(1)
        (0 until minOf(6,values.length())).map { values.optString(it).trim() }
            .filter { it.length in 1..180 && !it.equals(term,true) }.distinct()
    } finally {connection.disconnect()}
}

@Composable
fun suggestions(term:String,online:Boolean):List<String>{
    var result by remember(term,online){mutableStateOf(emptyList<String>())}
    LaunchedEffect(term,online){
        if(!online || term.length<2)return@LaunchedEffect
        delay(380)
        result=withContext(Dispatchers.IO){runCatching { completions(term) }.getOrDefault(emptyList())}
    }
    return result.ifEmpty {
        when {
            term.isBlank()->listOf("Weather today","Latest news","Movies near me","Live cricket scores")
            term.length>155->emptyList()
            term.endsWith("?")->listOf("Explain $term","Examples of "+term.dropLast(1))
            else->listOf("$term news","$term images","$term videos","$term near me")
        }
    }
}

@Composable
fun Results(term:String,close:()->Unit){
    val url="https://www.google.com/search?q="+Uri.encode(term)
    var browser by remember { mutableStateOf<WebView?>(null) }
    var host by remember { mutableStateOf("www.google.com") }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    fun back(){
        val page=browser
        if(page!=null && page.canGoBack())page.goBack() else close()
    }
    BackHandler { back() }
    Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
        TextButton({back()}){Text("Back")}
        Text(host,Modifier.weight(1f),color=Color.White,maxLines=1,overflow=TextOverflow.Ellipsis)
        TextButton(close){Text("Close")}
    }
    if(error){
        Text("Couldn’t load this page. Check your connection and try again.",color=Color.White)
        Button({error=false;loading=true;retry++}){Text("Retry search")}
        return
    }
    if(loading)LinearProgressIndicator(Modifier.fillMaxWidth())
    key(retry){
        AndroidView(modifier=Modifier.fillMaxSize().padding(bottom=8.dp).clip(RoundedCornerShape(18.dp)),
            factory={ctx->
                WebView(ctx).apply {
                    browser=this
                    settings.apply {
                        allowFileAccess=false
                        allowContentAccess=false
                        javaScriptCanOpenWindowsAutomatically=false
                        mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        setGeolocationEnabled(false)
                        safeBrowsingEnabled=true
                        cacheMode=WebSettings.LOAD_NO_CACHE
                        javaScriptEnabled=true
                    }
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this,false)
                    setDownloadListener { _,_,_,_,_->android.widget.Toast.makeText(ctx,"Downloads are disabled in search",android.widget.Toast.LENGTH_SHORT).show() }
                    webViewClient=object:WebViewClient(){
                        override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest):Boolean =
                            request.url.scheme!="https" || request.url.host.isNullOrBlank()
                        override fun onPageStarted(view:WebView,target:String,icon:Bitmap?){
                            if(browser===view){host=Uri.parse(target).host.orEmpty();loading=true}
                        }
                        override fun onPageFinished(view:WebView,target:String){
                            if(browser===view){host=Uri.parse(view.url?:target).host.orEmpty();loading=false}
                        }
                        override fun onReceivedError(view:WebView,request:WebResourceRequest,e:WebResourceError){
                            if(request.isForMainFrame && browser===view)error=true
                        }
                        override fun onRenderProcessGone(view:WebView,detail:RenderProcessGoneDetail):Boolean{
                            if(browser===view)error=true
                            return true
                        }
                    }
                    loadUrl(url)
                }
            },onRelease={ page->if(browser===page)browser=null;page.destroy() })
    }
}
