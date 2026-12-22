package io.github.mbaliga.fylz

import android.app.Application
import com.asystemofcells.crashrecovery.CrashRecovery
import io.github.mbaliga.fylz.model.StoreChanges
import io.github.mbaliga.fylz.widget.FylzWidgets
import io.github.mbaliga.fylz.operations.OperationRunner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Installs the shared Hyle-constellation crash-recovery handler (com.asystemofcells:crash-recovery,
 * wired via the hyle-design-system submodule + includeBuild). A crash is captured to an
 * app-private file only; nothing is ever transmitted anywhere. [MainActivity] checks for a
 * pending report first thing in `onCreate` and shows the recovery screen instead of its
 * normal content when one exists.
 */
class FylzApplication : Application() {

    /** Outlives every Activity/composable (P0.5, A3): a copy, move, extract, recycle or PDF job
     * launched through [operationRunner] keeps running across rotation, folding or resizing
     * instead of dying with whatever `rememberCoroutineScope()` started it. */
    val operationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val operationRunner: OperationRunner by lazy { OperationRunner(operationScope) }

    override fun onCreate() {
        super.onCreate()
        CrashRecovery.install(this, appLabel = "Fylz")
        // Store writes redraw the home-screen widgets (docs/widgets.md). Installed here, once per
        // process, so the stores never depend on the widget package.
        StoreChanges.listener = FylzWidgets::onStoreChanged
    }
}
