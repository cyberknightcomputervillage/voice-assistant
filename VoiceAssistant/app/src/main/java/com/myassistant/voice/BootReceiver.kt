package com.myassistant.voice

import android.content.*

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { ListenService.tryStart(c) }
}
