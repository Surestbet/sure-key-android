package com.surex.surekey
interface SuggestionProvider { fun suggestions(prefix:String, callback:(List<String>)->Unit) }
object NoOpSuggestionProvider:SuggestionProvider { override fun suggestions(prefix:String,callback:(List<String>)->Unit)=callback(emptyList()) }
