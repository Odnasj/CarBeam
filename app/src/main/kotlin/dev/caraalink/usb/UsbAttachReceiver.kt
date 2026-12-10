package dev.caraalink.usb

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import android.util.Log
import androidx.core.content.IntentCompat
import dev.caraalink.connection.ConnectionStateHolder

/**
 * Fires when the phone is plugged into the car's USB port.
 *
 * CONFIRMED by RE pass 1 (claude/roadmap.md): the phone is the USB
 * *accessory*, the head unit is the *host* — so USB_ACCESSORY_ATTACHED is
 * the only action that actually arrives here on real hardware.
 */
class UsbAttachReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "UsbAttachReceiver"
    }

    override fun onReceive(context: Context, intent: Intent) {
        Log.i(TAG, "onReceive: action=${intent.action}")
        val action = intent.action ?: return
        if (action == UsbManager.ACTION_USB_ACCESSORY_ATTACHED) {
            val accessory = IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_ACCESSORY, UsbAccessory::class.java)
            if (accessory != null) {
                Log.i(TAG, "onReceive: attached manufacturer=${accessory.manufacturer} model=${accessory.model} version=${accessory.version}")
                ConnectionStateHolder.update {
                    it.copy(
                        accessoryManufacturer = accessory.manufacturer,
                        accessoryModel = accessory.model,
                    )
                }
            }
        }
        UsbAccessoryHelper.onLiveUsbBroadcast(context, intent)
    }
}
