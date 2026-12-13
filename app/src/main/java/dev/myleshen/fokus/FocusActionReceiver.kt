package dev.myleshen.fokus

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class FocusActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                runCatching {
                    val controller = FocusController.get(context)
                    when (intent.action) {
                        FocusController.ACTION_END -> controller.stop()
                        FocusController.ACTION_EXTEND -> controller.extend(15)
                        FocusController.ACTION_PAUSE -> controller.pause()
                        FocusController.ACTION_RESUME -> controller.resume()
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
