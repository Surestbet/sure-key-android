package com.surex.surekey

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

class VoiceDictationController(private val context:Context,private val onPartial:(String)->Unit,private val onFinal:(String)->Unit,private val onState:(Boolean)->Unit){
 private var recognizer:SpeechRecognizer?=null
 fun start(){if(!SpeechRecognizer.isRecognitionAvailable(context)){onState(false);return};stop();recognizer=SpeechRecognizer.createSpeechRecognizer(context).also{sr->sr.setRecognitionListener(object:RecognitionListener{
 override fun onReadyForSpeech(params:Bundle?){onState(true)};override fun onBeginningOfSpeech(){};override fun onRmsChanged(rmsdB:Float){};override fun onBufferReceived(buffer:ByteArray?){};override fun onEndOfSpeech(){onState(false)};override fun onError(error:Int){onState(false)}
 override fun onResults(results:Bundle?){results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf{it.isNotBlank()}?.let(onFinal);onState(false)}
 override fun onPartialResults(partialResults:Bundle?){partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf{it.isNotBlank()}?.let(onPartial)};override fun onEvent(eventType:Int,params:Bundle?){}
 });sr.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true).putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,1))}}
 fun stop(){runCatching{recognizer?.cancel();recognizer?.destroy()};recognizer=null;onState(false)}
}