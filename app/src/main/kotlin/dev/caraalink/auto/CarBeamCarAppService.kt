package dev.caraalink.auto

import android.content.Intent
import android.content.pm.ApplicationInfo
import androidx.car.app.CarAppService
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.SessionInfo
import androidx.car.app.validation.HostValidator

/**
 * Native Android Auto entry point (`androidx.car.app.CarAppService`) allowing vehicles with
 * built-in Android Auto (without CarbitLink / QDLink mirror) to display CarBeam's Engine OBD-II,
 * Trip computer, Weather, and Voice templates directly on the dashboard screen.
 */
class CarBeamCarAppService : CarAppService() {

    override fun createHostValidator(): HostValidator {
        return if ((applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
        } else {
            HostValidator.Builder(applicationContext)
                .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
                .build()
        }
    }

    override fun onCreateSession(sessionInfo: SessionInfo): Session = CarBeamCarSession()
}

class CarBeamCarSession : Session() {
    override fun onCreateScreen(intent: Intent): Screen = CarBeamCarScreen(carContext)
}
