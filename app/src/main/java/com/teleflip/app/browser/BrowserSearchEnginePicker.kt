package com.teleflip.app.browser

import android.content.Context
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption
import com.teleflip.app.ui.OptionsMenuDialog
import com.teleflip.app.ui.StatusMessageDispatcher

/**
 * Search-engine picker for the browser menu (Via parity).
 * Kept out of BrowserActivity, which sits at the detekt
 * LargeClass/TooManyFunctions thresholds. D-pad only:
 * OptionsMenuDialog rows, check mark on the current engine.
 */
object BrowserSearchEnginePicker {
    fun show(context: Context) {
        val current = BrowserStorage.getSearchEngine(context)
        val options =
            BrowserSearchEngine.entries.mapIndexed { index, engine ->
                MenuOption(index + 1, if (engine == current) "✓ ${engine.label}" else engine.label) {
                    BrowserStorage.setSearchEngine(context, engine)
                    StatusMessageDispatcher.showStatus(context, "Search engine: ${engine.label}")
                }
            }
        OptionsMenuDialog(context, "Search engine", options).show()
    }
}
