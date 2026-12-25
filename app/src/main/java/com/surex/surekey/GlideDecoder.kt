package com.surex.surekey
interface GlideDecoder { fun onGesture(points:List<Pair<Float,Float>>,callback:(String?)->Unit) }
object NoOpGlideDecoder:GlideDecoder { override fun onGesture(points:List<Pair<Float,Float>>,callback:(String?)->Unit)=callback(null) }
