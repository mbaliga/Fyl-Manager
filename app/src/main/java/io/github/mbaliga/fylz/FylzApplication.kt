package io.github.mbaliga.fylz

import android.app.Application
import com.asystemofcells.crashrecovery.CrashRecovery

/**
 * Installs the shared Hyle-constellation crash-recovery handler (com.asystemofcells:crash-recovery,
 * wired via the hyle-design-system submodule + includeBuild). A crash is captured to an
 * app-private file only; nothing is ever transmitted anywhere. [MainActivity] checks for a
 * pending report first thing in `onCreate` and shows the recovery screen instead of its
 * normal content when one exists.
 */
class FylzApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashRecovery.install(this, appLabel = "Fylz")
    }
}
