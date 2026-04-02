package com.github.chriswatts91.branchdiffgutter.model

/**
 * Types of changes relative to the base branch
 */
enum class HunkType {
    ADDED,
    MODIFIED,
    DELETED
}

/**
 * Represents a contiguous block of differences (a hunk) between the current and base branch
 *
 * @property startLine 0-indexed starting line in the current document
 * @property endLine 0-indexed ending line in the current document
 * @property originalContent The text as it exists in the base branch
 * @property type The classification of the change
 */
data class DiffHunk(
    val startLine: Int,
    val endLine: Int,
    val originalContent: String,
    val type: HunkType
)