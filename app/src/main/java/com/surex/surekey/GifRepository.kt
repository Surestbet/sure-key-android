package com.surex.surekey

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

data class GifItem(val id:String,val previewUrl:String,val contentUrl:String,val title:String="")

interface GifRepository {
    suspend fun trending():List<GifItem>
    suspend fun download(context:Context,item:GifItem):java.io.File

    class LocalOffline:GifRepository {
        override suspend fun trending()=emptyList<GifItem>()
        override suspend fun download(context:Context,item:GifItem):java.io.File =
            throw UnsupportedOperationException("The offline GIF repository has no remote GIF assets")
    }

    /** Optional Giphy-compatible OkHttp adapter. Reads its key from BuildConfig.GIF_API_KEY. */
    class HttpApi(private val apiKey:String,private val endpoint:String="https://api.giphy.com/v1/gifs/trending"):GifRepository {
        private val client=OkHttpClient()
        override suspend fun trending():List<GifItem> = withContext(Dispatchers.IO) {
            if(apiKey.isBlank()) return@withContext emptyList()
            val request=Request.Builder().url("$endpoint?api_key=$apiKey&limit=24&rating=g").build()
            client.newCall(request).execute().use { response ->
                if(!response.isSuccessful) return@withContext emptyList()
                val root=JSONObject(response.body?.string().orEmpty())
                val data=root.optJSONArray("data")?:return@withContext emptyList()
                (0 until data.length()).mapNotNull { i ->
                    val obj=data.optJSONObject(i)?:return@mapNotNull null
                    val images=obj.optJSONObject("images")?:return@mapNotNull null
                    val fixed=images.optJSONObject("fixed_height")?:images.optJSONObject("original")?:return@mapNotNull null
                    val preview=fixed.optString("url")
                    val original=images.optJSONObject("original")?.optString("url").orEmpty().ifBlank{preview}
                    if(preview.isBlank()||original.isBlank()) null else GifItem(obj.optString("id",i.toString()),preview,original,obj.optString("title"))
                }
            }
        }
        override suspend fun download(context:Context,item:GifItem):java.io.File = withContext(Dispatchers.IO) {
            val directory=java.io.File(context.cacheDir,"gifs").apply{mkdirs()}
            val target=java.io.File(directory,item.id.replace(Regex("[^A-Za-z0-9_-]"),"_")+".gif")
            val request=Request.Builder().url(item.contentUrl).build()
            client.newCall(request).execute().use { response ->
                if(!response.isSuccessful) throw java.io.IOException("GIF download failed: HTTP ${response.code}")
                val body=response.body ?: throw java.io.IOException("GIF response was empty")
                body.byteStream().use { input -> target.outputStream().use { output -> input.copyTo(output) } }
            }
            target
        }
    }
}
