package com.github.chriswatts91.branchdiffgutter.render

import com.github.chriswatts91.branchdiffgutter.model.DiffHunk
import com.github.chriswatts91.branchdiffgutter.model.HunkType
import com.github.chriswatts91.branchdiffgutter.settings.BranchDiffGutterSettings
import com.intellij.diff.DiffContentFactory
import com.intellij.diff.DiffManager
import com.intellij.diff.comparison.ComparisonManager
import com.intellij.diff.comparison.ComparisonPolicy
import com.intellij.diff.requests.SimpleDiffRequest
import com.intellij.icons.AllIcons
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.editor.*
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.editor.ex.EditorEx
import com.intellij.openapi.editor.markup.*
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.progress.EmptyProgressIndicator
import com.intellij.openapi.ui.popup.JBPopup
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.openapi.util.Key
import com.intellij.openapi.util.TextRange
import com.intellij.ui.EditorTextField
import com.intellij.ui.JBColor
import com.intellij.ui.awt.RelativePoint
import com.intellij.ui.components.JBPanel
import com.intellij.util.ui.JBUI
import java.awt.*
import java.awt.event.MouseEvent
import java.io.File
import javax.swing.BoxLayout
import javax.swing.JButton
import javax.swing.Icon

/**
 * Key used to track the line currently under the mouse cursor in the gutter
 */
val HOVERED_LINE_KEY = Key.create<Int>("branchdiffgutter.hoveredLine")

/**
 * Handles rendering and interaction for branch difference markers in the editor gutter
 */
class BranchDiffGutterRenderer(
    private val hunk: DiffHunk,
    private val allHunks: List<DiffHunk>
) : ActiveGutterRenderer, LineMarkerRendererEx {

    /**
     * Determines the horizontal position of the renderer within the gutter
     */
    override fun getPosition(): LineMarkerRendererEx.Position = LineMarkerRendererEx.Position.RIGHT

    /**
     * Draws the diff markers in the editor gutter
     */
    override fun paint(editor: Editor, g: Graphics, r: Rectangle) {
        val editorEx = editor as? EditorEx ?: return
        val g2 = g as Graphics2D
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)

        val hoveredLine = editor.getUserData(HOVERED_LINE_KEY) ?: -1
        val isHoveredRange = hoveredLine in hunk.startLine..hunk.endLine

        val width = if (isHoveredRange) 7 else 4
        val xOffset = editorEx.gutterComponentEx.whitespaceSeparatorOffset - width + 1

        val settings = BranchDiffGutterSettings.getInstance().state
        g2.color = Color(settings.gutterColorRGB)

        if (hunk.type == HunkType.DELETED) {
            val thickness = 4
            g2.fillRoundRect(xOffset, r.y + r.height - thickness, width, thickness, 2, 2)
        } else {
            g2.fillRoundRect(xOffset, r.y, width, r.height, 4, 4)
        }
    }

    /**
     * Shows the diff popup when a gutter marker is clicked
     */
    override fun doAction(editor: Editor, e: MouseEvent) {
        e.consume()
        showHunkPopup(editor as EditorEx, hunk)
    }

    /**
     * Builds and displays the floating popup containing the diff preview and toolbar
     */
    private fun showHunkPopup(editor: EditorEx, currentHunk: DiffHunk) {
        var popup: JBPopup? = null
        val peekBg = JBColor.namedColor("Editor.peekPanelBackground", JBColor(0xF2F2F2, 0x1E1F22))

        val panel = JBPanel<JBPanel<*>>().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            background = peekBg
            border = JBUI.Borders.customLine(JBColor.border(), 1)

            add(JBPanel<JBPanel<*>>().apply {
                layout = FlowLayout(FlowLayout.LEFT, 2, 0)
                isOpaque = true
                background = peekBg
                border = JBUI.Borders.empty(2, 4)

                add(createIconButton(AllIcons.Actions.MoveUp) {
                    allHunks.getOrNull(allHunks.indexOf(currentHunk) - 1)?.let {
                        popup?.cancel()
                        handleNavigation(editor, it)
                    }
                })
                add(createIconButton(AllIcons.Actions.MoveDown) {
                    allHunks.getOrNull(allHunks.indexOf(currentHunk) + 1)?.let {
                        popup?.cancel()
                        handleNavigation(editor, it)
                    }
                })
                add(createIconButton(AllIcons.Actions.Rollback) {
                    handleRollback(editor, currentHunk)
                    popup?.cancel()
                })
                add(createIconButton(AllIcons.Actions.Diff) {
                    popup?.cancel()
                    handleOpenFullDiff(editor)
                })
            })
            add(createNativeDiffEditor(editor, currentHunk, peekBg))
        }

        val y = editor.logicalPositionToXY(LogicalPosition(currentHunk.startLine, 0)).y
        popup = JBPopupFactory.getInstance().createComponentPopupBuilder(panel, null)
            .setRequestFocus(true)
            .setCancelOnClickOutside(true)
            .setShowBorder(false)
            .createPopup()

        popup.show(RelativePoint(editor.gutterComponentEx, Point(editor.gutterComponentEx.width, y)))
    }

    /**
     * Creates the embedded editor used to preview the original content of a hunk
     */
    private fun createNativeDiffEditor(parentEditor: Editor, hunk: DiffHunk, diffBg: Color): EditorTextField {
        val oldText = hunk.originalContent.trimEnd()
        val doc = EditorFactory.getInstance().createDocument(oldText)

        return object : EditorTextField(doc, parentEditor.project, parentEditor.virtualFile.fileType, true, false) {
            override fun createEditor(): EditorEx {
                val editor = super.createEditor()
                editor.backgroundColor = diffBg
                editor.settings.apply {
                    isCaretRowShown = false
                    isIndentGuidesShown = false
                    isRightMarginShown = false
                }
                return editor
            }
        }.apply {
            border = JBUI.Borders.empty(4, 8)
            setOneLineMode(false)
            background = diffBg

            addSettingsProvider { editor ->
                editor.isViewer = true
                editor.settings.isLineNumbersShown = false

                val scheme = editor.colorsScheme
                val deletedAttr = scheme.getAttributes(TextAttributesKey.find("DIFF_DELETED"))
                val modifiedAttr = scheme.getAttributes(TextAttributesKey.find("DIFF_MODIFIED"))

                if (oldText.isNotEmpty()) {
                    editor.markupModel.addRangeHighlighter(0, oldText.length, HighlighterLayer.CARET_ROW - 2, deletedAttr, HighlighterTargetArea.LINES_IN_RANGE)
                    val newText = fetchNewContentFromEditor(parentEditor, hunk).trimEnd()

                    ComparisonManager.getInstance().compareWords(oldText, newText, ComparisonPolicy.DEFAULT, EmptyProgressIndicator()).forEach {
                        editor.markupModel.addRangeHighlighter(it.startOffset1, it.endOffset1, HighlighterLayer.CARET_ROW - 1, modifiedAttr, HighlighterTargetArea.EXACT_RANGE)
                    }
                }
            }
        }
    }

    /**
     * Extracts current editor content for a specific hunk line range
     */
    private fun fetchNewContentFromEditor(editor: Editor, hunk: DiffHunk): String {
        if (hunk.type == HunkType.DELETED) return ""
        val doc = editor.document
        val start = hunk.startLine.coerceIn(0, doc.lineCount - 1)
        val end = hunk.endLine.coerceIn(0, doc.lineCount - 1)

        return try {
            doc.getText(TextRange(doc.getLineStartOffset(start), doc.getLineEndOffset(end)))
        } catch (e: Exception) { "" }
    }

    /**
     * Reverts hunk changes by replacing current text with original content
     */
    private fun handleRollback(editor: EditorEx, hunk: DiffHunk) {
        WriteCommandAction.runWriteCommandAction(editor.project) {
            val doc = editor.document
            if (doc.lineCount == 0) return@runWriteCommandAction

            if (hunk.type == HunkType.DELETED) {
                val insertionLine = (hunk.startLine + 1).coerceAtMost(doc.lineCount)
                val offset = if (insertionLine < doc.lineCount) doc.getLineStartOffset(insertionLine) else doc.textLength
                doc.insertString(offset, hunk.originalContent)
            } else {
                val startOffset = doc.getLineStartOffset(hunk.startLine.coerceIn(0, doc.lineCount - 1))
                val endLine = hunk.endLine.coerceIn(0, doc.lineCount - 1)
                val endOffset = if (endLine + 1 < doc.lineCount) doc.getLineStartOffset(endLine + 1) else doc.textLength
                doc.replaceString(startOffset, endOffset, hunk.originalContent)
            }
        }
    }

    /**
     * Opens the standard side-by-side diff window
     */
    private fun handleOpenFullDiff(editor: EditorEx) {
        val project = editor.project ?: return
        val factory = DiffContentFactory.getInstance()
        val baseText = fetchFullOriginalContent(editor)
        val request = SimpleDiffRequest(
            "Branch Comparison",
            factory.create(project, baseText, editor.virtualFile.fileType),
            factory.create(project, editor.document.text, editor.virtualFile.fileType),
            "Base Branch",
            "Current"
        )

        DiffManager.getInstance().showDiff(project, request)
    }

    /**
     * Retrieves the full original file content via Git CLI
     */
    private fun fetchFullOriginalContent(editor: EditorEx): String {
        val basePath = editor.project?.basePath ?: return ""
        val file = FileDocumentManager.getInstance().getFile(editor.document) ?: return ""
        val relativePath = file.path.removePrefix(basePath).trimStart('/', File.separatorChar)
        val branch = BranchDiffGutterSettings.getInstance().state.compareBranch

        return try {
            ProcessBuilder("git", "-C", basePath, "show", "$branch:$relativePath")
                .start()
                .inputStream.bufferedReader().readText()
        } catch (e: Exception) { "" }
    }

    /**
     * Scrolls to a target hunk and opens its preview popup
     */
    private fun handleNavigation(editor: EditorEx, target: DiffHunk) {
        editor.scrollingModel.scrollTo(LogicalPosition(target.startLine, 0), ScrollType.CENTER)

        showHunkPopup(editor, target)
    }

    /**
     * Creates a styled transparent button for the popup toolbar
     */
    private fun createIconButton(icon: Icon, action: () -> Unit) = JButton(icon).apply {
        isBorderPainted = false
        isContentAreaFilled = false
        isFocusable = false
        preferredSize = Dimension(26, 26)
        cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)

        addActionListener { action() }
    }

    /**
     * Signals that this renderer supports gutter actions
     */
    override fun canDoAction(editor: Editor, e: MouseEvent) = true
}