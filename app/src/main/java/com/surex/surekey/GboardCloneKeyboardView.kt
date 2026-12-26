package com.surex.surekey

import android.content.Context
import android.graphics.*
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.*
import android.widget.PopupWindow
import kotlin.math.*

class GboardCloneKeyboardView(ctx:Context,
 private val commit:(String)->Unit,
 private val action:(String)->Unit,
 private val toolbar:(String)->Unit,
 private val cursor:(Int)->Unit,
 private val delete:(Boolean)->Unit,
 private val glide:(List<Pair<Float,Float>>, (String?)->Unit)->Unit = { _, done -> done(null) }
):View(ctx) {
 var mode=KeyboardMode.LETTERS; set(v){field=v;invalidate()}
 var shifted=false; set(v){field=v;invalidate()}
 var capsLocked=false; set(v){field=v;invalidate()}
 var showKeyBorders=true; set(v){field=v;invalidate()}
 var dark=true; set(v){field=v;invalidate()}
 var accent=Color.rgb(103,80,164); set(v){field=v;invalidate()}
 var language="EN"; var layoutSet="qwerty"; var enterLabel="↵"
 var suggestions: List<String> = emptyList()
    private set
 fun setSuggestions(value: List<String>) { suggestions = value.take(3); invalidate() }
 private var suggestionHits = mutableListOf<Pair<String, RectF>>()
 private data class Hit(val key:KeySpec,val rect:RectF)
 private val hits= mutableListOf<Hit>()
 private val pointers=mutableMapOf<Int,Hit>()
 private val layoutLoader by lazy { KeyboardLayoutLoader(context) }
 private val p=Paint(Paint.ANTI_ALIAS_FLAG)
 private val handler=Handler(Looper.getMainLooper())
 private val preferences = ctx.getSharedPreferences("surekey", Context.MODE_PRIVATE)
 private val configuredKeySize = preferences.getString("key_size", "extra_large") ?: "extra_large"
 private val configuredKeyStyle = preferences.getString("key_style", "box") ?: "box"
 private var activeLong:Hit?=null
 private var activeLongPointer=-1
 private val downCommitted=mutableSetOf<Int>()
 private var popup:PopupWindow?=null
 private var accentIndex=0
 private var deleteHeld=false
 private var spaceX=0f
 private var cursorRemainder=0f
 private var spaceDrag=false
 private var shiftTap=0L
 private var spaceTap=0L
 private var gestureId=-1
 private var gestureStart:Pair<Float,Float>?=null
 private var gesturePoints=mutableListOf<Pair<Float,Float>>()
 private var gliding=false
 private val trail=mutableListOf<Triple<Float,Float,Long>>()
 var listening=false; private set
 var autoCorrectActive=false; private set
 fun setAutoCorrectActive(value:Boolean){autoCorrectActive=value;invalidate()}
 fun setListening(value:Boolean){listening=value;invalidate()}
 private val deleteTask=object:Runnable{override fun run(){if(deleteHeld){delete(false);handler.postDelayed(this,50)}}}
 private val longTask=Runnable{
  val h=activeLong
  if(h!=null && longOptions(h).isNotEmpty()){
   if(activeLongPointer in downCommitted){delete(false);downCommitted.remove(activeLongPointer)}
   showAccents()
  }
 }
 private fun dp(v:Float)=v*resources.displayMetrics.density
 private val bg get()=if(dark) Color.rgb(30,31,36) else Color.rgb(241,243,248)
 private val normal get()=if(dark) Color.rgb(65,66,73) else Color.WHITE
 private val modifier get()=if(dark) Color.rgb(80,82,91) else Color.rgb(221,225,235)
 private val fg get()=if(dark) Color.WHITE else Color.rgb(32,33,36)
 private val muted get()=if(dark) Color.LTGRAY else Color.DKGRAY
 init{isFocusable=false;isHapticFeedbackEnabled=false;setLayerType(View.LAYER_TYPE_NONE,null)}
 override fun onMeasure(w:Int,h:Int){val desired=dp(260f).toInt();setMeasuredDimension(MeasureSpec.getSize(w),resolveSize(desired,h))}
 override fun onDraw(c:Canvas){
  c.drawColor(bg);hits.clear()
  val now=SystemClock.uptimeMillis();trail.removeAll{now-it.third>280}
  for(i in 1 until trail.size){val a=trail[i-1];val b=trail[i];p.color=accent;p.alpha=(150*(1f-(now-b.third)/280f)).toInt().coerceIn(0,150);p.strokeWidth=dp(2f+4f*i/trail.size);p.strokeCap=Paint.Cap.ROUND;c.drawLine(a.first,a.second,b.first,b.second,p)};p.alpha=255
  val pad=dp(5f);val gap=dp(7f);val rowGap=dp(8f);val top=dp(44f)
  drawToolbar(c,pad,top)
  val sizePreference = configuredKeySize
  val preferredRowHeight = when (sizePreference) { "medium" -> 38f; "large" -> 42f; else -> 46f }
  val rowH=min(dp(preferredRowHeight),(height-top-dp(40f)-dp(24f)-rowGap*2f)/3f)
  var y=top+dp(8f)
  val configuredRows = if (mode == KeyboardMode.LETTERS) layoutLoader.load(layoutSet, shifted || capsLocked) ?: KeyboardLayouts.rows(mode, shifted||capsLocked, layoutSet) else KeyboardLayouts.rows(mode, shifted||capsLocked, layoutSet)
  configuredRows.forEachIndexed{i,row->
   val inset=if(i==1&&mode!=KeyboardMode.NUMERIC)dp(12f) else 0f
   drawRow(c,row,y,rowH,pad+inset,width-pad-inset,gap);y+=rowH+rowGap
  }
  drawBottom(c,y,height-pad,pad,gap)
 }
 private fun drawToolbar(c:Canvas,x:Float,h:Float){
  suggestionHits.clear()
  if(listening){p.color=fg;p.textSize=dp(14f);p.textAlign=Paint.Align.CENTER;c.drawText("Listening…",width/2f,h/2f,p);p.color=accent;c.drawRoundRect(RectF(width*.38f,h-dp(5f),width*.62f,h-dp(2f)),dp(2f),dp(2f),p);return}
  if (suggestions.isNotEmpty()) {
   val usable = (width - 2*x) * .78f
   val w = usable / 3f
   listOfNotNull(suggestions.getOrNull(1), suggestions.getOrNull(0), suggestions.getOrNull(2)).forEachIndexed { i, word ->
    val r = RectF(x+i*w+dp(3f), dp(3f), x+(i+1)*w-dp(3f), h-dp(3f))
    if (i == 1 && autoCorrectActive) { p.color = modifier; c.drawRoundRect(r, dp(12f), dp(12f), p) }
    p.color = fg; p.textSize = dp(15f); p.textAlign = Paint.Align.CENTER
    c.drawText(word, r.centerX(), r.centerY()-(p.ascent()+p.descent())/2, p)
    suggestionHits.add(word to r)
   }
   suggestionHits.forEach { (word, rect) ->
    hits.add(Hit(KeySpec(word, kind=KeyKind.TOOLBAR), rect))
   }
   val aiRect = RectF(x+usable+dp(2f), dp(3f), width-x-dp(3f), h-dp(3f))
   p.color = modifier; c.drawRoundRect(aiRect, dp(12f), dp(12f), p)
   p.color = fg; p.textSize = dp(21f); p.textAlign = Paint.Align.CENTER
   c.drawText("✨", aiRect.centerX(), aiRect.centerY()-(p.ascent()+p.descent())/2, p)
   hits.add(Hit(KeySpec("✨", kind=KeyKind.TOOLBAR), aiRect))
   return
  }
  val labels=listOf("☻","▤","⚙","🎙","✨");val w=(width-2*x)/5
  labels.forEachIndexed{i,s->
   val r=RectF(x+i*w+dp(4f),dp(3f),x+(i+1)*w-dp(4f),h-dp(3f))
   p.color=if(i==2)modifier else Color.TRANSPARENT;c.drawRoundRect(r,dp(18f),dp(18f),p)
   p.color=fg;p.textSize=dp(24f);p.textAlign=Paint.Align.CENTER;c.drawText(s,r.centerX(),r.centerY()- (p.ascent()+p.descent())/2,p)
   hits.add(Hit(KeySpec(s,kind=KeyKind.TOOLBAR),r))
  }
 }
 private fun drawRow(c:Canvas,row:List<KeySpec>,y:Float,h:Float,left:Float,right:Float,gap:Float){
  val total=row.sumOf{it.weight.toDouble()}.toFloat();val available=right-left-gap*(row.size-1);var x=left
  row.forEach{k->val w=available*k.weight/total;drawKey(c,k,RectF(x,y,x+w,y+h));x+=w+gap}
 }
 private fun drawBottom(c:Canvas,y:Float,bottom:Float,pad:Float,gap:Float){
  val row=KeyboardLayouts.bottomRow(mode,language,enterLabel);val total=row.sumOf{it.weight.toDouble()}.toFloat();val available=width-2*pad-gap*(row.size-1);var x=pad
  val sizePreference = configuredKeySize
  val bottomHeight = when (sizePreference) { "medium" -> 34f; "large" -> 37f; else -> 40f }
  val keyTop=max(y,bottom-dp(bottomHeight))
  row.forEach{k->val w=available*k.weight/total;drawKey(c,k,RectF(x,keyTop,x+w,bottom));x+=w+gap}
 }
 private fun drawKey(c:Canvas,k:KeySpec,r:RectF){
  p.color=when(k.kind){KeyKind.ACTION->accent;KeyKind.MODIFIER->modifier;else->normal}
  val keyStyle = configuredKeyStyle
  val corner = when (keyStyle) { "rounded" -> dp(14f); "soft" -> dp(7f); else -> dp(2f) }
  val visualRect=RectF(r.left+dp(2f),r.top+dp(2f),r.right-dp(2f),r.bottom-dp(2f))
  c.drawRoundRect(visualRect,corner,corner,p)
  if(showKeyBorders){p.color=if(dark)0x33FFFFFF else 0x33202020;p.style=Paint.Style.STROKE;p.strokeWidth=dp(.7f);c.drawRoundRect(visualRect,corner,corner,p);p.style=Paint.Style.FILL}
  p.color=fg;p.textAlign=Paint.Align.CENTER;p.textSize=dp(when(k.kind){KeyKind.SPACE->11f;KeyKind.ACTION,KeyKind.MODIFIER->14f;else->23f})
  c.drawText(k.label,r.centerX(),r.centerY()-(p.ascent()+p.descent())/2,p)
  k.hint?.let{p.color=muted;p.textSize=dp(10f);p.textAlign=Paint.Align.RIGHT;c.drawText(it,r.right-dp(5f),r.top+dp(12f),p)}
  if(k.label=="⇧"&&(shifted||capsLocked)){p.color=accent;c.drawCircle(r.centerX(),r.bottom-dp(5f),dp(2f),p)}
  hits.add(Hit(k,r))
 }
 private fun find(x:Float,y:Float)=hits.lastOrNull{it.rect.contains(x,y)}
 override fun onTouchEvent(e:MotionEvent):Boolean{
  when(e.actionMasked){
   MotionEvent.ACTION_DOWN,MotionEvent.ACTION_POINTER_DOWN->{
    val i=e.actionIndex;val id=e.getPointerId(i);val h=find(e.getX(i),e.getY(i))?:return true
    pointers[id]=h
    if(h.key.kind==KeyKind.LETTER){
     gestureId=id;gestureStart=e.getX(i) to e.getY(i);gesturePoints.clear();gesturePoints.add(e.getX(i) to e.getY(i));gliding=false
     // Dispatch letters on touch-down so fast typists do not wait for finger-up.
     dispatch(h.key);downCommitted.add(id)
    }
    if(h.key.label=="⌫"){deleteHeld=true;delete(false);handler.postDelayed(deleteTask,400)}
    else{activeLong=h;activeLongPointer=id;handler.postDelayed(longTask,350);if(h.key.kind==KeyKind.SPACE){spaceX=e.getX(i);cursorRemainder=0f}}
    return true
   }
   MotionEvent.ACTION_MOVE->{
    for(i in 0 until e.pointerCount){val id=e.getPointerId(i);val h=pointers[id]?:continue
     if(id==gestureId && !gliding && gestureStart!=null && h.key.kind==KeyKind.LETTER){val st=gestureStart!!;if(kotlin.math.hypot(e.getX(i)-st.first,e.getY(i)-st.second)>dp(34f)){
      gliding=true
      if(id in downCommitted){delete(false);downCommitted.remove(id)}
     }}
     if(id==gestureId && gliding){gesturePoints.add(e.getX(i) to e.getY(i));trail.add(Triple(e.getX(i),e.getY(i),SystemClock.uptimeMillis()));invalidate()}
     if(h.key.kind==KeyKind.SPACE&&abs(e.getX(i)-spaceX)>dp(3f)){val d=e.getX(i)-spaceX;cursorRemainder+=d/dp(7f);val steps=cursorRemainder.toInt();if(steps!=0){cursor(steps);cursorRemainder-=steps};spaceX=e.getX(i);spaceDrag=true}
     if(activeLong===h&&popup!=null&&longOptions(h).isNotEmpty()){val opts=longOptions(h);accentIndex=((e.getX(i)-h.rect.left)/h.rect.width()*opts.size).toInt().coerceIn(0,opts.lastIndex)}
    };return true
   }
   MotionEvent.ACTION_POINTER_UP,MotionEvent.ACTION_UP->{
    val i=e.actionIndex;val id=e.getPointerId(i);val h=pointers.remove(id)
    handler.removeCallbacks(longTask)
    if(h?.key?.label=="⌫"){deleteHeld=false;handler.removeCallbacks(deleteTask)}
    else if(h!=null){if(id==gestureId && gliding && gesturePoints.size >= 3){val normalized=gesturePoints.map{(it.first/(width/10f)) to ((it.second-dp(56f))/(dp(48f)+dp(8f)))};glide(normalized){word->if(!word.isNullOrBlank())toolbar("GLIDE:"+word)}}else if(popup!=null&&activeLong===h)longOptions(h).getOrNull(accentIndex)?.let(commit) else if((h.key.kind!=KeyKind.SPACE||!spaceDrag) && id !in downCommitted)dispatch(h.key)
     downCommitted.remove(id)
    }
    if(id==gestureId){gestureId=-1;gestureStart=null;gesturePoints.clear();gliding=false}
    popup?.dismiss();popup=null;activeLong=null;activeLongPointer=-1;spaceDrag=false;cursorRemainder=0f;invalidate();return true
   }
   MotionEvent.ACTION_CANCEL->{if(downCommitted.isNotEmpty())delete(false);downCommitted.clear();pointers.clear();gestureId=-1;gestureStart=null;gesturePoints.clear();gliding=false;deleteHeld=false;handler.removeCallbacks(deleteTask);handler.removeCallbacks(longTask);popup?.dismiss();popup=null;activeLong=null;activeLongPointer=-1;return true}
  };return true
 }
 private fun dispatch(k:KeySpec){
  when(k.kind){
   KeyKind.TOOLBAR->toolbar(if (suggestions.contains(k.label)) "SUGGEST:${k.label}" else k.label)
   KeyKind.SPACE->{val now=SystemClock.uptimeMillis();if(now-spaceTap<300)action("DOUBLE_SPACE")else commit(" ");spaceTap=now}
   KeyKind.ACTION->action("ENTER")
   KeyKind.MODIFIER->when(k.label){
    "⇧"->{
     val now=SystemClock.uptimeMillis()
     when {
      capsLocked -> { capsLocked=false; shifted=false }
      shifted && now-shiftTap<450 -> { capsLocked=true; shifted=false }
      shifted -> { shifted=false; capsLocked=false }
      else -> { shifted=true; capsLocked=false }
     }
     shiftTap=now
    }
    "⌫"->delete(false)
    "?123"->{mode=KeyboardMode.SYMBOLS;shifted=false}
    "=\\<"->mode=KeyboardMode.EXTENDED_SYMBOLS
    "ABC"->mode=KeyboardMode.LETTERS
    "🌐"->action("GLOBE")
    else->commit(k.value)
   }
   else->{commit(k.value);if(shifted&&!capsLocked)shifted=false}
  };invalidate()
 }
 private fun longOptions(hit:Hit):List<String> = (listOfNotNull(hit.key.hint) + hit.key.accents).distinct()
 private fun showAccents(){
  val h=activeLong?:return;val options=longOptions(h);if(options.isEmpty())return
  val v=object:View(context){val q=Paint(3);override fun onDraw(c:Canvas){q.color=modifier;c.drawRoundRect(0f,0f,width.toFloat(),height.toFloat(),dp(8f),dp(8f),q);q.color=fg;q.textSize=dp(20f);q.textAlign=Paint.Align.CENTER;options.forEachIndexed{i,s->c.drawText(s,(i+.5f)*this.width/options.size,height*.65f,q)}}}
  popup=PopupWindow(v,dp(220f).toInt(),dp(52f).toInt(),false).apply{isTouchable=false;isClippingEnabled=false;showAtLocation(this@GboardCloneKeyboardView,Gravity.TOP or Gravity.CENTER_HORIZONTAL,0,dp(160f).toInt())}
 }
}