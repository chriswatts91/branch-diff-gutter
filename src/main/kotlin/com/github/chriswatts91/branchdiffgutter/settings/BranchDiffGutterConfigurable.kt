package com.github.chriswatts91.branchdiffgutter.settings

import com.intellij.openapi.options.SearchableConfigurable
import com.intellij.ui.ColorPanel
import com.intellij.util.ui.FormBuilder
import java.awt.Color
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.JTextField

/**
 * BranchDiffGutter settings UI
 */
class BranchDiffGutterConfigurable : SearchableConfigurable {
    private var branchField: JTextField? = null
    private var colorPanel: ColorPanel? = null

    override fun getId() = "branchdiffgutter.settings"
    override fun getDisplayName() = "Branch Diff Gutter"

    override fun createComponent(): JComponent {
        val settings = BranchDiffGutterSettings.getInstance().state

        branchField = JTextField(settings.compareBranch)
        colorPanel = ColorPanel().apply {
            selectedColor = Color(settings.gutterColorRGB)
        }

        return FormBuilder.createFormBuilder()
            .addLabeledComponent("Compare branch:", branchField!!)
            .addLabeledComponent("Gutter color:", colorPanel!!)
            .addComponentFillVertically(JPanel(), 0)
            .panel
    }

    override fun isModified(): Boolean {
        val settings = BranchDiffGutterSettings.getInstance().state
        return branchField?.text != settings.compareBranch ||
                colorPanel?.selectedColor?.rgb != settings.gutterColorRGB
    }

    override fun apply() {
        val settings = BranchDiffGutterSettings.getInstance().state
        settings.compareBranch = branchField?.text ?: "master"
        settings.gutterColorRGB = colorPanel?.selectedColor?.rgb ?: settings.gutterColorRGB
    }

    override fun reset() {
        val settings = BranchDiffGutterSettings.getInstance().state
        branchField?.text = settings.compareBranch
        colorPanel?.selectedColor = Color(settings.gutterColorRGB)
    }
}