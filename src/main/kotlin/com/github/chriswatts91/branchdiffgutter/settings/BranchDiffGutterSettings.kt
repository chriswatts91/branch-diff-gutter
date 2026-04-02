package com.github.chriswatts91.branchdiffgutter.settings

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import java.awt.Color

/**
 * Persistent storage for BranchDiffGutter configuration
 */
@State(
    name = "BranchDiffGutterSettings",
    storages = [Storage("BranchDiffGutter.xml")]
)
class BranchDiffGutterSettings : PersistentStateComponent<BranchDiffGutterSettings.State> {

    /**
     * Plugin persistent state
     */
    class State {
        var compareBranch: String = "master"
        var gutterColorRGB: Int = Color(138, 43, 226).rgb
    }

    private var myState = State()

    override fun getState(): State = myState

    override fun loadState(state: State) {
        myState = state
    }

    companion object {
        fun getInstance(): BranchDiffGutterSettings =
            ApplicationManager.getApplication().getService(BranchDiffGutterSettings::class.java)
    }
}