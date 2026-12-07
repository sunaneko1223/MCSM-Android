package io.github.sunaneko1223.mcsm.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

object Notifier {
    const val EXTRA_SERVER = "server"
    fun createChannels(c: Context) {}
    fun applyMode(c: Context) {}
}
class EventService : android.app.Service() { override fun onBind(i: Intent?) = null }
class BootReceiver : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) {} }
