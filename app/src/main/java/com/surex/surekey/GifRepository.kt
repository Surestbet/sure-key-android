package com.surex.surekey

import android.content.Context
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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

    /** Optional Giphy-compatible HTTP implementation. API key is injected from BuildConfig. */
    class HttpApi(private val apiKey:String,private val endpoint:String="https://api.giphy.com/v1/gifs/trending"):GifRepository {
        override suspend fun trending():List<GifItem> = withContext(Dispatchers.IO) {
            if(apiKey.isBlank()) return@withContext emptyList()
            val connection=URL("$endpoint?api_key=$apiKey&limit=24&rating=g").openConnection() as HttpURLConnection
            try {
                connection.connectTimeout=8000;connection.readTimeout=8000
                val root=JSONObject(connection.inputStream.bufferedReader().use{it.readText()})
                val data=root.optJSONArray("data")?:return@withContext emptyList()
                (0 until data.length()).mapNotNull { i ->
                    val obj=data.optJSONObject(i)?:return@mapNotNull null
                    val images=obj.optJSONObject("images")?:return@mapNotNull null
                    val fixed=images.optJSONObject("fixed_height")?:images.optJSONObject("original")?:return@mapNotNull null
                    val preview=fixed.optString("url")
                    val original=images.optJSONObject("original")?.optString("url").orEmpty().ifBlank{preview}
                    if(preview.isBlank()||original.isBlank()) null else GifItem(obj.optString("id",i.toString()),preview,original,obj.optString("title"))
                }
            } finally { connection.disconnect() }
        }
        override suspend fun download(context:Context,item:GifItem):java.io.File = withContext(Dispatchers.IO) {
            val directory=java.io.File(context.cacheDir,"gifs").apply{mkdirs()}
            val target=java.io.File(directory,item.id.replace(Regex("[^A-Za-z0-9_-]"),"_")+".gif")
            val connection=URL(item.contentUrl).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout=10000;connection.readTimeout=15000
                connection.inputStream.use{input->target.outputStream().use{output->input.copyTo(output)}}
            } finally { connection.disconnect() }
            target
        }
    }
}
