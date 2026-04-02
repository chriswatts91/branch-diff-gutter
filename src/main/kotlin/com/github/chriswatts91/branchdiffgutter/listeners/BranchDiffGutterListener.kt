package com.github.chriswatts91.branchdiffgutter.listeners

import com.github.chriswatts91.branchdiffgutter.model.DiffHunk
import com.github.chriswatts91.branchdiffgutter.model.HunkType
import com.github.chriswatts91.branchdiffgutter.render.*
import com.github.chriswatts91.branchdiffgutter.settings.BranchDiffGutterSettings
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.editor.VisualPosition
import com.intellij.openapi.editor.event.*
import com.intellij.openapi.editor.ex.EditorEx
import com.intellij.openapi.editor.markup.HighlighterLayer
import com.intellij.openapi.editor.markup.HighlighterTargetArea
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.vcs.changes.ChangeListListener
import com.intellij.openapi.vcs.changes.ChangeListManager
import com.intellij.openapi.vcs.changes.VcsDirtyScopeManager
import com.intellij.openapi.util.Key
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.io.File

/**
 * Manages the lifecycle of gutter markers by listening to editor creation and VCS changes
 */
class BranchDiffGutterListener : EditorFactoryListener {

    /**
     * Initializes markers and listeners when a new editor is created
     */
    override fun editorCreated(event: EditorFactoryEvent) {
        val editor = event.editor as? EditorEx ?: return
        val project = editor.project ?: return

        refreshMarkers(editor)

        // Refresh markers whenever VCS changelists are updated
        val vcsListener = object : ChangeListListener {
            override fun changeListUpdateDone() = refreshMarkers(editor)
        }

        ChangeListManager.getInstance(project).addChangeListListener(vcsListener)
        editor.putUserData(VCS_LISTENER_KEY, vcsListener)

        // Track mouse movement to trigger gutter repaints for hover effects
        val hoverListener = object : MouseAdapter() {
            private fun updateHover(e: MouseEvent, isExited: Boolean) {
                val newLine = if (isExited) -1 else {
                    val visualLine = editor.yToVisualLine(e.y)
                    editor.visualToLogicalPosition(VisualPosition(visualLine, 0)).line
                }

                if (editor.getUserData(HOVERED_LINE_KEY) != newLine) {
                    editor.putUserData(HOVERED_LINE_KEY, newLine)
                    editor.gutterComponentEx.repaint()
                }
            }

            override fun mouseMoved(e: MouseEvent) = updateHover(e, false)
            override fun mouseExited(e: MouseEvent) = updateHover(e, true)
        }

        editor.gutterComponentEx.addMouseMotionListener(hoverListener)
        editor.gutterComponentEx.addMouseListener(hoverListener)
    }

    /**
     * Cleans up VCS listeners when the editor is closed to prevent memory leaks
     */
    override fun editorReleased(event: EditorFactoryEvent) {
        val editor = event.editor
        editor.project?.let { project ->
            editor.getUserData(VCS_LISTENER_KEY)?.let {
                ChangeListManager.getInstance(project).removeChangeListListener(it)
            }
        }
    }

    /**
     * Updates gutter highlighters by fetching fresh diff data from Git
     */
    private fun refreshMarkers(editor: EditorEx) {
        ApplicationManager.getApplication().invokeLater {
            if (editor.isDisposed) return@invokeLater

            val markupModel = editor.markupModel

            // Remove existing highlighters
            markupModel.allHighlighters
                .filter { it.lineMarkerRenderer is BranchDiffGutterRenderer }
                .forEach { markupModel.removeHighlighter(it) }

            val hunks = getDiffHunks(editor) ?: return@invokeLater

            hunks.forEach { hunk ->
                val lineCount = editor.document.lineCount
                if (hunk.startLine !in 0 until lineCount) return@forEach

                val endLine = hunk.endLine.coerceIn(0, lineCount - 1)

                markupModel.addRangeHighlighter(
                    editor.document.getLineStartOffset(hunk.startLine),
                    editor.document.getLineEndOffset(endLine),
                    HighlighterLayer.ADDITIONAL_SYNTAX,
                    null,
                    HighlighterTargetArea.LINES_IN_RANGE
                ).apply {
                    lineMarkerRenderer = BranchDiffGutterRenderer(hunk, hunks)
                }
            }
            editor.gutterComponentEx.repaint()
        }
    }

    /**
     * Executes the Git diff command for the current file
     */
    private fun getDiffHunks(editor: EditorEx): List<DiffHunk>? {
        val docManager = FileDocumentManager.getInstance()
        val virtualFile = docManager.getFile(editor.document) ?: return null
        val project = editor.project ?: return null

        // Sync document to disk to ensure Git sees the latest changes
        docManager.saveDocument(editor.document)
        VcsDirtyScopeManager.getInstance(project).fileDirty(virtualFile)

        val basePath = project.basePath ?: return null
        val relativePath = File(virtualFile.path).relativeTo(File(basePath)).path

        return try {
            val branch = BranchDiffGutterSettings.getInstance().state.compareBranch
            val process = ProcessBuilder("git", "-C", basePath, "diff", "--unified=0", "$branch..HEAD", "--", relativePath)
                .redirectErrorStream(true)
                .start()

            val output = process.inputStream.bufferedReader().use { it.readText() }
            process.waitFor()

            parseDiff(output)
        } catch (e: Exception) { null }
    }

    /**
     * Logic for converting Git diff output into domain hunk objects
     */
    private fun parseDiff(output: String): List<DiffHunk> {
        val hunks = mutableListOf<DiffHunk>()
        var currentHunkStart = -1
        var currentHunkEnd = -1
        var currentNewCount = 0
        val deletedBuffer = StringBuilder()

        /**
         * Add the current hunk to the list if it is valid
         */
        fun addCurrentHunk() {
            if (currentHunkStart == -1) return

            val originalText = deletedBuffer.toString()
            val type = when {
                currentNewCount == 0 -> HunkType.DELETED
                originalText.isNotEmpty() -> HunkType.MODIFIED
                else -> HunkType.ADDED
            }
            hunks.add(DiffHunk(currentHunkStart, currentHunkEnd, originalText, type))
        }

        output.lines().forEach { line ->
            val match = HUNK_HEADER_REGEX.find(line)
            if (match != null) {
                addCurrentHunk()

                val newStartRaw = match.groupValues[3].toInt()
                currentNewCount = match.groupValues[4].takeIf { it.isNotEmpty() }?.toInt() ?: 1

                val isDeletion = currentNewCount == 0
                currentHunkStart = (newStartRaw - 1).coerceAtLeast(0)
                currentHunkEnd = if (isDeletion) currentHunkStart else currentHunkStart + (currentNewCount - 1)

                deletedBuffer.setLength(0)
            } else if (line.startsWith("-") && !line.startsWith("---")) {
                deletedBuffer.append(line.substring(1)).append("\n")
            }
        }

        addCurrentHunk()
        return hunks
    }

    companion object {

        /**
         * Matches unified diff headers to extract line numbers
         */
        private val HUNK_HEADER_REGEX = Regex("""^@@ -(\d+),?(\d+)? \+(\d+),?(\d+)? @@""")

        /**
         * Internal key for storing the VCS listener instance
         */
        private val VCS_LISTENER_KEY = Key.create<ChangeListListener>("branchdiffgutter.vcsListener")
    }
}