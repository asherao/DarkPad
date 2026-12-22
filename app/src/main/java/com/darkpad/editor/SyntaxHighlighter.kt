package com.darkpad.editor

import android.graphics.Color
import android.text.Editable
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import java.util.regex.Pattern

enum class DocType(val label: String) {
    TEXT("TEXT"),
    MARKDOWN("MARKDOWN"),
    HTML("HTML"),
    JSON("JSON"),
    CSV("CSV"),
    CODE("CODE")
}

object SyntaxHighlighter {

    private class SyntaxSpan(color: Int) : ForegroundColorSpan(color)

    private val mdHeading = Pattern.compile("(?m)^#{1,6}\\s.*$")
    private val mdCode = Pattern.compile("`[^`\\n]+`")
    private val mdQuote = Pattern.compile("(?m)^>.*$")
    private val mdLink = Pattern.compile("\\[[^\\]]+]\\([^)]+\\)")
    private val mdBold = Pattern.compile("(\\*\\*[^*\\n]+\\*\\*|__[^_\\n]+__)")

    private val xmlTag = Pattern.compile("</?[a-zA-Z0-9:-]+(\\s[^>]*)?/?>")
    private val xmlAttr = Pattern.compile("\\b[a-zA-Z:-]+(?==)")
    private val xmlComment = Pattern.compile("<!--([\\s\\S]*?)-->")

    private val jsonKey = Pattern.compile("\"(?:\\\\.|[^\"\\\\])*\"\\s*(?=:)")
    private val stringLiteral = Pattern.compile("\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'")
    private val numberLiteral = Pattern.compile("\\b-?\\d+(?:\\.\\d+)?\\b")
    private val keywordLiteral = Pattern.compile("\\b(true|false|null|function|const|let|var|return|if|else|for|while|class|import|export|def|val|fun)\\b")
    private val lineComment = Pattern.compile("(?m)//.*$")
    private val blockComment = Pattern.compile("/\\*[\\s\\S]*?\\*/")

    fun detectType(fileName: String?, text: String): DocType {
        val ext = fileName?.substringAfterLast('.', "")?.lowercase().orEmpty()
        return when (ext) {
            "md", "markdown" -> DocType.MARKDOWN
            "html", "htm", "xhtml" -> DocType.HTML
            "xml", "svg" -> DocType.HTML
            "json", "jsonl" -> DocType.JSON
            "csv", "tsv" -> DocType.CSV
            "js", "ts", "css", "kt", "java", "py", "sh", "c", "cpp", "rs", "go", "yml", "yaml" -> DocType.CODE
            "txt", "log", "ini", "conf" -> DocType.TEXT
            else -> {
                val trimmed = text.trimStart()
                when {
                    trimmed.startsWith("<!DOCTYPE", true) || trimmed.startsWith("<html", true) -> DocType.HTML
                    trimmed.startsWith("{") || trimmed.startsWith("[") -> DocType.JSON
                    else -> DocType.TEXT
                }
            }
        }
    }

    fun clear(editable: Editable) {
        val spans = editable.getSpans(0, editable.length, SyntaxSpan::class.java)
        for (s in spans) editable.removeSpan(s)
    }

    fun highlight(editable: Editable, type: DocType, isLight: Boolean) {
        clear(editable)
        if (type == DocType.TEXT || type == DocType.CSV || editable.length > 150_000) return

        val cKeyword = Color.parseColor(if (isLight) "#CF222E" else "#FF7B72")
        val cString = Color.parseColor(if (isLight) "#0A3069" else "#A5D6FF")
        val cTag = Color.parseColor(if (isLight) "#116329" else "#7EE787")
        val cAttr = Color.parseColor(if (isLight) "#0550AE" else "#79C0FF")
        val cNumber = Color.parseColor(if (isLight) "#953800" else "#FFA657")
        val cComment = Color.parseColor(if (isLight) "#6E7781" else "#8B949E")

        when (type) {
            DocType.MARKDOWN -> {
                applyPattern(editable, mdHeading, cAttr)
                applyPattern(editable, mdBold, cNumber)
                applyPattern(editable, mdCode, cTag)
                applyPattern(editable, mdLink, cString)
                applyPattern(editable, mdQuote, cComment)
            }
            DocType.HTML -> {
                applyPattern(editable, xmlTag, cTag)
                applyPattern(editable, xmlAttr, cAttr)
                applyPattern(editable, stringLiteral, cString)
                applyPattern(editable, xmlComment, cComment)
            }
            DocType.JSON -> {
                applyPattern(editable, numberLiteral, cNumber)
                applyPattern(editable, keywordLiteral, cKeyword)
                applyPattern(editable, stringLiteral, cString)
                applyPattern(editable, jsonKey, cAttr)
            }
            DocType.CODE -> {
                applyPattern(editable, numberLiteral, cNumber)
                applyPattern(editable, keywordLiteral, cKeyword)
                applyPattern(editable, stringLiteral, cString)
                applyPattern(editable, lineComment, cComment)
                applyPattern(editable, blockComment, cComment)
            }
            else -> Unit
        }
    }

    private fun applyPattern(editable: Editable, pattern: Pattern, color: Int) {
        val m = pattern.matcher(editable)
        while (m.find()) {
            editable.setSpan(SyntaxSpan(color), m.start(), m.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }
}
