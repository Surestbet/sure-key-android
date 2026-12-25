package com.surex.surekey

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Emoji/GIF overlay occupies the IME's existing keyboard container. */
class EmojiGifPanelView(
    context: Context,
    private val onEmojiSelected: (String) -> Unit,
    private val onGifSelected: (GifItem) -> Unit,
    private val onClose: () -> Unit = {},
    private val gifRepository: GifRepository = GifRepository.LocalOffline()
) : LinearLayout(context) {
    private val prefs = context.getSharedPreferences("surekey", Context.MODE_PRIVATE)
    private val search = EditText(context)
    private val grid = RecyclerView(context)
    private val emojiAdapter = EmojiAdapter { emoji ->
        onEmojiSelected(emoji)
        val recent = prefs.getString("recent_emojis", "").orEmpty().split("|").filter(String::isNotBlank)
        prefs.edit().putString("recent_emojis", (listOf(emoji)+recent.filterNot { it==emoji }).take(40).joinToString("|")).apply()
    }
    private val all = loadMap(context)
    private fun dp(v:Int)=(v*resources.displayMetrics.density).toInt()

    init {
        orientation=VERTICAL
        setBackgroundColor(Color.rgb(28,29,34))
        val tabs=LinearLayout(context).apply { gravity=Gravity.CENTER; orientation=HORIZONTAL }
        listOf("Emoji","GIF","ABC").forEach { label ->
            tabs.addView(Button(context).apply {
                text=label
                setOnClickListener { when(label) { "ABC" -> onClose(); "GIF" -> showGifs(); else -> showEmoji() } }
            },LayoutParams(0,dp(42),1f))
        }
        addView(tabs,LayoutParams(LayoutParams.MATCH_PARENT,dp(44)))
        search.hint="Search emoji";search.setSingleLine(true);search.setTextColor(Color.WHITE);search.setHintTextColor(Color.LTGRAY)
        addView(search,LayoutParams(LayoutParams.MATCH_PARENT,dp(40)))
        val categoryScroll=HorizontalScrollView(context)
        val categoryRow=LinearLayout(context).apply { orientation=HORIZONTAL }
        listOf("Recent","Smileys","People","Animals","Food","Travel","Objects","Symbols").forEach { category ->
            categoryRow.addView(Button(context).apply { text=category;setOnClickListener { filterCategory(category) } })
        }
        categoryScroll.addView(categoryRow);addView(categoryScroll,LayoutParams(LayoutParams.MATCH_PARENT,dp(40)))
        grid.layoutManager=GridLayoutManager(context,8);grid.adapter=emojiAdapter
        addView(grid,LayoutParams(LayoutParams.MATCH_PARENT,0,1f))
        search.addTextChangedListener(object:android.text.TextWatcher {
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int)=Unit
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) {
                val q=s?.toString()?.trim()?.lowercase().orEmpty()
                emojiAdapter.submit(all.filter { it.second.contains(q) })
            }
            override fun afterTextChanged(s:android.text.Editable?)=Unit
        })
        filterCategory("Smileys")
    }
    private fun showEmoji(){ search.visibility=VISIBLE;grid.adapter=emojiAdapter;filterCategory("Smileys") }
    private fun showGifs(){
        search.visibility=GONE
        val adapter=GifAdapter(onGifSelected);grid.adapter=adapter
        MainScope().launch { adapter.submit(runCatching { gifRepository.trending() }.getOrDefault(emptyList())) }
    }
    private fun filterCategory(category:String) {
        grid.adapter=emojiAdapter
        val recent=prefs.getString("recent_emojis","").orEmpty().split("|").filter(String::isNotBlank)
        val items=if(category=="Recent") recent.map { it to "recent" } else all.filter { it.second.contains(category.lowercase().removeSuffix("s")) }
        emojiAdapter.submit(if(items.isEmpty() && category=="Recent") all.take(80) else items)
    }
    private class EmojiAdapter(private val click:(String)->Unit):RecyclerView.Adapter<Holder>() {
        private var items:List<Pair<String,String>> = emptyList()
        fun submit(values:List<Pair<String,String>>){items=values;notifyDataSetChanged()}
        override fun onCreateViewHolder(parent:android.view.ViewGroup,viewType:Int)=Holder(TextView(parent.context).apply { gravity=Gravity.CENTER;textSize=25f;setTextColor(Color.WHITE) })
        override fun getItemCount()=items.size
        override fun onBindViewHolder(holder:Holder,position:Int){val emoji=items[position].first;(holder.itemView as TextView).text=emoji;holder.itemView.setOnClickListener{click(emoji)}}
    }
    private class GifAdapter(private val click:(GifItem)->Unit):RecyclerView.Adapter<Holder>() {
        private var items:List<GifItem> = emptyList()
        fun submit(values:List<GifItem>){items=values;notifyDataSetChanged()}
        override fun onCreateViewHolder(parent:android.view.ViewGroup,viewType:Int)=Holder(TextView(parent.context).apply { gravity=Gravity.CENTER;textSize=12f;setTextColor(Color.WHITE) })
        override fun getItemCount()=items.size
        override fun onBindViewHolder(holder:Holder,position:Int){val item=items[position];(holder.itemView as TextView).text="GIF\n"+item.title;holder.itemView.setOnClickListener{click(item)}}
    }
    private class Holder(view:View):RecyclerView.ViewHolder(view)
    companion object {
        private fun loadMap(context:Context):List<Pair<String,String>> = runCatching {
            val obj=JSONObject(context.assets.open("emojis_en.json").bufferedReader().use{it.readText()})
            val out=mutableListOf<Pair<String,String>>();val keys=obj.keys()
            while(keys.hasNext()){val emoji=keys.next();out.add(emoji to obj.optString(emoji).lowercase())};out
        }.getOrDefault(listOf("😀" to "smile","😂" to "laugh","❤️" to "heart","🙏" to "pray"))
    }
}
