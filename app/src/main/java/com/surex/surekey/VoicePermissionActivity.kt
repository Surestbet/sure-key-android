package com.surex.surekey

import android.app.Activity
import android.os.Bundle
import android.Manifest
import android.content.pm.PackageManager
import android.view.WindowManager
import android.widget.Toast

/** Runtime permission bridge launched from the IME context. */
class VoicePermissionActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawableResource(android.R.color.transparent)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED) finish()
        else requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO),702)
    }
    override fun onRequestPermissionsResult(requestCode:Int,permissions:Array<out String>,grantResults:IntArray) {
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        val granted=requestCode==702 && grantResults.firstOrNull()==PackageManager.PERMISSION_GRANTED
        if(!granted) Toast.makeText(this,"Microphone permission was not granted.",Toast.LENGTH_SHORT).show()
        VoicePermissionResult.callback?.let { if(granted) it() }
        VoicePermissionResult.callback=null
        finish()
    }
}
object VoicePermissionResult { @Volatile var callback:(()->Unit)?=null }
