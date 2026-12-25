package com.surex.surekey

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Toast

class GboardCloneImeService:InputMethodService(){
 private var board:GboardCloneKeyboardView?=null
 private val suggestionProvider by lazy { OfflineSuggestionProvider.fromAssets(this) }
 private val committedBuffer = StringBuilder()
 private var previousCommittedWord: String? = null
 private var lastLetterTime=0L
 private var passwordField=false
 private val recentGesturePoints= mutableListOf<Pair<Float,Float>>()
 override fun onCreateInputView():View{
  val prefs=getSharedPreferences("surekey",Context.MODE_PRIVATE)
  return GboardCloneKeyboardView(this,
   commit={v->currentInputConnection?.commitText(v,1);trackCommittedText(v);if(v.length==1&&v[0].isLetter())lastLetterTime=SystemClock.uptimeMillis()},
   action={a->if(a=="DOUBLE_SPACE")doubleSpace()else if(a=="ENTER")sendEnter()},
   toolbar={a->when(a){
    "⚙"->startActivity(Intent(this,SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    "▤"->pasteClipboard()
    "☻"->Toast.makeText(this,"Emoji panel is being added",Toast.LENGTH_SHORT).show()
   }},
   cursor={delta->moveCursor(delta)},
   delete={whole->delete(whole)}
  ).also{
   board=it
   it.dark=prefs.getBoolean("dark",true)
   it.showKeyBorders=prefs.getBoolean("show_key_borders",true)
   it.accent=try{Color.parseColor(prefs.getString("accent_color","#6750A4"))}catch(_:Exception){Color.rgb(103,80,164)}
   it.language=prefs.getString("keyboard_language","EN")?:"EN"
  }
 }
 override fun onStartInput(attribute:EditorInfo?,restarting:Boolean){
  super.onStartInput(attribute,restarting)
  val type=attribute?.inputType?:0
  val cls=type and android.text.InputType.TYPE_MASK_CLASS
  val variation=type and android.text.InputType.TYPE_MASK_VARIATION
  passwordField=(cls==android.text.InputType.TYPE_CLASS_TEXT&&variation==android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD)||(cls==android.text.InputType.TYPE_CLASS_NUMBER&&variation==android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD)
  board?.mode=if(cls==android.text.InputType.TYPE_CLASS_NUMBER&&!passwordField)KeyboardMode.NUMERIC else KeyboardMode.LETTERS
  val action=attribute?.imeOptions?.and(EditorInfo.IME_MASK_ACTION)?:EditorInfo.IME_ACTION_NONE
  board?.enterLabel=when(action){EditorInfo.IME_ACTION_SEARCH->"⌕";EditorInfo.IME_ACTION_GO->"Go";EditorInfo.IME_ACTION_SEND->"➤";EditorInfo.IME_ACTION_NEXT->"→";EditorInfo.IME_ACTION_DONE->"✓";else->"↵"}
  board?.invalidate()
 }
 private fun trackCommittedText(value:String){
  value.forEach { ch ->
   if(ch.isLetter() || ch == '\'') committedBuffer.append(ch)
   else if(committedBuffer.isNotEmpty()){
    val word=committedBuffer.toString()
    if(!passwordField) suggestionProvider.learnWord(word,previousCommittedWord)
    previousCommittedWord=word
    committedBuffer.clear()
   }
  }
 }
 private fun doubleSpace(){
  val ic=currentInputConnection?:return
  if(SystemClock.uptimeMillis()-lastLetterTime>300){ic.commitText(" ",1);return}
  if(ic.getTextBeforeCursor(1,0)?.toString()==" "){ic.deleteSurroundingText(1,0);ic.commitText(". ",1);board?.shifted=true}else ic.commitText(" ",1)
 }
 private fun sendEnter(){
  val ic=currentInputConnection?:return
  val action=currentInputEditorInfo?.imeOptions?.and(EditorInfo.IME_MASK_ACTION)?:EditorInfo.IME_ACTION_NONE
  if(action!=EditorInfo.IME_ACTION_NONE&&action!=EditorInfo.IME_ACTION_UNSPECIFIED)ic.performEditorAction(action)else ic.commitText("\n",1)
 }
 private fun delete(whole:Boolean){
  val ic=currentInputConnection?:return
  if(whole){val before=ic.getTextBeforeCursor(120,0)?.toString().orEmpty();val n=before.takeLastWhile{!it.isWhitespace()}.length;if(n>0)ic.deleteSurroundingText(n,0)}
  else ic.deleteSurroundingText(1,0)
 }
 private fun moveCursor(delta:Int){
  if(delta==0)return
  val code=if(delta<0)KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
  repeat(kotlin.math.abs(delta).coerceAtMost(40)){currentInputConnection?.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,code));currentInputConnection?.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP,code))}
 }
 private fun pasteClipboard(){
  val cm=getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
  val clip=try{cm.primaryClip}catch(_:SecurityException){null}?:return
  if(clip.itemCount>0)currentInputConnection?.commitText(clip.getItemAt(0).coerceToText(this),1)
 }
 override fun onFinishInput(){recentGesturePoints.clear();super.onFinishInput()}
}