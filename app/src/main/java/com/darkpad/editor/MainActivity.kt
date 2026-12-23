package com.darkpad.editor

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.text.Editable
import android.text.TextWatcher
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class MainActivity : AppCompatActivity() {

    enum class ViewMode(val label: String) {
        EDIT("Edit"),
        PREVIEW("Preview"),
        SPLIT("Split")
    }

    private lateinit var rootLayout: LinearLayout
    private lateinit var toolbar: Toolbar
    private lateinit var findBar: LinearLayout
    private lateinit var findInput: EditText
    private lateinit var replaceInput: EditText
    private lateinit var findCount: TextView
    private lateinit var editorContainer: ScrollView
    private lateinit var editor: CodeEditText
    private lateinit var splitDivider: View
    private lateinit var previewWebView: WebView
    private lateinit var statusBar: LinearLayout
    private lateinit var statusLeft: TextView
    private lateinit var statusRight: TextView

    private val prefs by lazy { getSharedPreferences("darkpad_prefs", MODE_PRIVATE) }
    private val undoManager = UndoRedoManager()
    private val handler = Handler(Looper.getMainLooper())

    private var currentUri: Uri? = null
    private var currentFileName: String? = null
    private var isModified = false
    private var viewMode = ViewMode.EDIT
    private var docTypeOverride: DocType? = null

    private var currentTheme = AppTheme.OLED
    private var allowHtmlJs = false
    private var showLineNumbers = true
    private var wordWrap = true
    private var monospace = true
    private var syntaxHighlight = true
    private var fontSizeSp = 15f

    private var webPreviewLoaded = false
    private var pendingPreviewRender = false
    private var htmlJsHintShown = false
    private var matchIndices = listOf<Int>()
    private var currentMatchIdx = -1

    private val highlightRunnable = Runnable { applySyntaxHighlight() }
    private val previewRunnable = Runnable { updatePreview() }

    private val openFileLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            tryTakePersistable(it)
            loadFromUri(it)
        }
    }

    private val saveAsLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        uri?.let {
            tryTakePersistable(it)
            writeToUri(it)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        loadPreferences()
        setTheme(ThemeManager.styleRes(currentTheme))
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bindViews()
        setupInsets()
        setupToolbar()
        setupEditor()
        setupWebView()
        setupFindBar()
        applyThemeToViews()
        applyEditorSettings()

        if (!restoreDraftSession()) {
            handleIncomingIntent(intent)
        }
        if (undoManager.canUndo().not() && editor.text?.isEmpty() == true) {
            undoManager.reset("", 0)
        }

        updateTitleAndStatus()
        updateViewModeUI()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    findBar.visibility == View.VISIBLE -> findBar.visibility = View.GONE
                    viewMode == ViewMode.PREVIEW && currentFileName != null -> {
                        viewMode = ViewMode.EDIT
                        updateViewModeUI()
                    }
                    isModified -> confirmDiscard { finish() }
                    else -> finish()
                }
            }
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onPause() {
        super.onPause()
        saveDraftSession()
    }

    private fun bindViews() {
        rootLayout = findViewById(R.id.rootLayout)
        toolbar = findViewById(R.id.toolbar)
        findBar = findViewById(R.id.findBar)
        findInput = findViewById(R.id.findInput)
        replaceInput = findViewById(R.id.replaceInput)
        findCount = findViewById(R.id.findCount)
        editorContainer = findViewById(R.id.editorContainer)
        editor = findViewById(R.id.editor)
        splitDivider = findViewById(R.id.splitDivider)
        previewWebView = findViewById(R.id.previewWebView)
        statusBar = findViewById(R.id.statusBar)
        statusLeft = findViewById(R.id.statusLeft)
        statusRight = findViewById(R.id.statusRight)
    }

    private fun setupInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(rootLayout) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
    }

    private fun setupToolbar() {
        setSupportActionBar(toolbar)
        supportActionBar?.title = "Untitled"
    }

    private fun setupEditor() {
        editor.onSelectionChangedListener = { _, _ -> updateCursorStatus() }
        editor.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (undoManager.isApplying) return
                val textStr = s?.toString().orEmpty()
                undoManager.record(textStr, editor.selectionStart.coerceAtLeast(0))
                isModified = true
                invalidateOptionsMenu()
                updateTitleAndStatus()

                handler.removeCallbacks(highlightRunnable)
                if (syntaxHighlight) handler.postDelayed(highlightRunnable, 220)

                if (viewMode == ViewMode.SPLIT) {
                    handler.removeCallbacks(previewRunnable)
                    handler.postDelayed(previewRunnable, 300)
                }
            }
        })
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        previewWebView.settings.apply {
            allowFileAccess = false
            allowContentAccess = false
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
        }
        previewWebView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                if (url?.startsWith("file:///android_asset/preview.html") == true) {
                    webPreviewLoaded = true
                    if (pendingPreviewRender) {
                        pendingPreviewRender = false
                        renderPreviewViaAsset()
                    }
                }
            }
        }
    }

    private fun setupFindBar() {
        findInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) { runFind(jumpToFirst = true) }
        })
        findViewById<Button>(R.id.btnNextMatch).setOnClickListener { stepFind(1) }
        findViewById<Button>(R.id.btnPrevMatch).setOnClickListener { stepFind(-1) }
        findViewById<Button>(R.id.btnCloseFind).setOnClickListener { findBar.visibility = View.GONE }
        findViewById<Button>(R.id.btnReplaceOne).setOnClickListener { replaceCurrent() }
        findViewById<Button>(R.id.btnReplaceAll).setOnClickListener { replaceAll() }
    }

    private fun applyThemeToViews() {
        val p = ThemeManager.palette(currentTheme)
        rootLayout.setBackgroundColor(p.bg)
        toolbar.setBackgroundColor(p.surface)
        toolbar.setTitleTextColor(p.text)
        findBar.setBackgroundColor(p.surfaceAlt)
        findInput.setTextColor(p.text)
        findInput.setHintTextColor(p.mutedText)
        replaceInput.setTextColor(p.text)
        replaceInput.setHintTextColor(p.mutedText)
        findCount.setTextColor(p.mutedText)
        splitDivider.setBackgroundColor(p.divider)
        statusBar.setBackgroundColor(p.surface)
        statusLeft.setTextColor(p.mutedText)
        statusRight.setTextColor(p.accent)
        editorContainer.setBackgroundColor(p.bg)
        editor.applyPalette(p)
        previewWebView.setBackgroundColor(p.bg)

        @Suppress("DEPRECATION")
        window.statusBarColor = p.surface
        @Suppress("DEPRECATION")
        window.navigationBarColor = p.bg
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = p.isLight
            isAppearanceLightNavigationBars = p.isLight
        }
    }

    private fun applyEditorSettings() {
        editor.showLineNumbers = showLineNumbers
        editor.wordWrapEnabled = wordWrap
        editor.setEditorFont(monospace, fontSizeSp)
        if (syntaxHighlight) {
            applySyntaxHighlight()
        } else {
            editor.text?.let { SyntaxHighlighter.clear(it) }
        }
    }

    private fun effectiveDocType(): DocType =
        docTypeOverride ?: SyntaxHighlighter.detectType(currentFileName, editor.text?.toString().orEmpty())

    private fun applySyntaxHighlight() {
        val ed = editor.text ?: return
        if (!syntaxHighlight) return
        val isLight = ThemeManager.palette(currentTheme).isLight
        SyntaxHighlighter.highlight(ed, effectiveDocType(), isLight)
    }

    private fun updateViewModeUI() {
        when (viewMode) {
            ViewMode.EDIT -> {
                editorContainer.visibility = View.VISIBLE
                splitDivider.visibility = View.GONE
                previewWebView.visibility = View.GONE
            }
            ViewMode.PREVIEW -> {
                editorContainer.visibility = View.GONE
                splitDivider.visibility = View.GONE
                previewWebView.visibility = View.VISIBLE
                updatePreview()
            }
            ViewMode.SPLIT -> {
                editorContainer.visibility = View.VISIBLE
                splitDivider.visibility = View.VISIBLE
                previewWebView.visibility = View.VISIBLE
                updatePreview()
            }
        }
        invalidateOptionsMenu()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun updatePreview() {
        val type = effectiveDocType()
        val content = editor.text?.toString().orEmpty()

        if (type == DocType.HTML) {
            webPreviewLoaded = false
            previewWebView.settings.javaScriptEnabled = allowHtmlJs
            previewWebView.settings.domStorageEnabled = allowHtmlJs
            previewWebView.loadDataWithBaseURL(null, content, "text/html", "UTF-8", null)

            if (!allowHtmlJs && !htmlJsHintShown && content.contains("<script", ignoreCase = true)) {
                htmlJsHintShown = true
                Toast.makeText(
                    this,
                    "JavaScript is off — enable \"Allow JavaScript in HTML Viewer\" in Settings to run scripts",
                    Toast.LENGTH_LONG
                ).show()
            }
        } else {
            previewWebView.settings.javaScriptEnabled = true
            previewWebView.settings.domStorageEnabled = false
            if (!webPreviewLoaded) {
                pendingPreviewRender = true
                previewWebView.loadUrl("file:///android_asset/preview.html")
            } else {
                renderPreviewViaAsset()
            }
        }
    }

    private fun renderPreviewViaAsset() {
        val type = effectiveDocType().name
        val content = JSONObject.quote(editor.text?.toString().orEmpty())
        val themeKey = JSONObject.quote(currentTheme.key)
        previewWebView.evaluateJavascript("window.renderContent($content, '$type', $themeKey);", null)
    }

    private fun updateTitleAndStatus() {
        val name = currentFileName ?: "Untitled"
        supportActionBar?.title = if (isModified) "* $name" else name
        statusRight.text = effectiveDocType().label
        updateCursorStatus()
    }

    private fun updateCursorStatus() {
        val txt = editor.text?.toString().orEmpty()
        val pos = editor.selectionStart.coerceIn(0, txt.length)
        var ln = 1
        var lastNl = -1
        for (i in 0 until pos) {
            if (txt[i] == '\n') {
                ln++
                lastNl = i
            }
        }
        val col = pos - lastNl
        statusLeft.text = "Ln $ln, Col $col  •  ${txt.length} chars"
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main_menu, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(R.id.action_undo)?.isEnabled = undoManager.canUndo()
        menu.findItem(R.id.action_redo)?.isEnabled = undoManager.canRedo()
        menu.findItem(R.id.action_view_mode)?.title = when (viewMode) {
            ViewMode.EDIT -> "View"
            ViewMode.PREVIEW -> "Split"
            ViewMode.SPLIT -> "Edit"
        }
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.action_undo -> undoManager.undo()?.let { applySnapshot(it) }
            R.id.action_redo -> undoManager.redo()?.let { applySnapshot(it) }
            R.id.action_view_mode -> {
                viewMode = when (viewMode) {
                    ViewMode.EDIT -> ViewMode.PREVIEW
                    ViewMode.PREVIEW -> ViewMode.SPLIT
                    ViewMode.SPLIT -> ViewMode.EDIT
                }
                updateViewModeUI()
            }
            R.id.action_save -> saveCurrentOrPrompt()
            R.id.action_new -> confirmDiscard { createNewFile() }
            R.id.action_open -> confirmDiscard { openFileLauncher.launch(arrayOf("*/*")) }
            R.id.action_recent -> showRecentFilesDialog()
            R.id.action_save_as -> saveAsLauncher.launch(currentFileName ?: "note.txt")
            R.id.action_find -> {
                findBar.visibility = if (findBar.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                if (findBar.visibility == View.VISIBLE) findInput.requestFocus()
            }
            R.id.action_file_type -> showFileTypeDialog()
            R.id.action_share -> shareCurrentText()
            R.id.action_settings -> showSettingsDialog()
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    private fun applySnapshot(snap: UndoRedoManager.Snapshot) {
        undoManager.isApplying = true
        editor.setText(snap.text)
        editor.setSelection(snap.cursor.coerceIn(0, snap.text.length))
        undoManager.isApplying = false
        isModified = true
        applySyntaxHighlight()
        updateTitleAndStatus()
        if (viewMode != ViewMode.EDIT) updatePreview()
        invalidateOptionsMenu()
    }

    private fun createNewFile() {
        currentUri = null
        currentFileName = null
        docTypeOverride = null
        htmlJsHintShown = false
        undoManager.isApplying = true
        editor.setText("")
        undoManager.isApplying = false
        undoManager.reset("", 0)
        isModified = false
        viewMode = ViewMode.EDIT
        updateViewModeUI()
        updateTitleAndStatus()
        invalidateOptionsMenu()
    }

    private fun saveCurrentOrPrompt() {
        val uri = currentUri
        if (uri != null) {
            writeToUri(uri)
        } else {
            saveAsLauncher.launch(currentFileName ?: "note.txt")
        }
    }

    private fun loadFromUri(uri: Uri) {
        try {
            val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
            val name = queryFileName(uri)
            currentUri = uri
            currentFileName = name
            docTypeOverride = null
            htmlJsHintShown = false

            undoManager.isApplying = true
            editor.setText(text)
            undoManager.isApplying = false
            undoManager.reset(text, 0)
            isModified = false

            addRecentFile(uri, name ?: "File")
            applySyntaxHighlight()
            updateTitleAndStatus()
            if (viewMode != ViewMode.EDIT) updatePreview()
            invalidateOptionsMenu()
        } catch (e: Exception) {
            Toast.makeText(this, "Could not open file: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun writeToUri(uri: Uri) {
        try {
            contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use {
                it.write(editor.text?.toString().orEmpty())
            }
            val name = queryFileName(uri)
            currentUri = uri
            if (name != null) currentFileName = name
            isModified = false
            addRecentFile(uri, currentFileName ?: "File")
            updateTitleAndStatus()
            invalidateOptionsMenu()
            Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Save failed: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun queryFileName(uri: Uri): String? {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0)
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun tryTakePersistable(uri: Uri) {
        try {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (_: Exception) { }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_VIEW, Intent.ACTION_EDIT -> intent.data?.let { loadFromUri(it) }
            Intent.ACTION_SEND -> {
                intent.getStringExtra(Intent.EXTRA_TEXT)?.let { shared ->
                    htmlJsHintShown = false
                    undoManager.isApplying = true
                    editor.setText(shared)
                    undoManager.isApplying = false
                    undoManager.reset(shared, 0)
                    isModified = true
                    updateTitleAndStatus()
                }
            }
        }
    }

    private fun confirmDiscard(onProceed: () -> Unit) {
        if (!isModified) {
            onProceed()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Unsaved Changes")
            .setMessage("Save changes before continuing?")
            .setPositiveButton("Save") { _, _ ->
                saveCurrentOrPrompt()
                if (!isModified) onProceed()
            }
            .setNegativeButton("Discard") { _, _ -> onProceed() }
            .setNeutralButton("Cancel", null)
            .show()
    }

    private fun runFind(jumpToFirst: Boolean) {
        val query = findInput.text?.toString().orEmpty()
        val haystack = editor.text?.toString().orEmpty()
        if (query.isEmpty()) {
            matchIndices = emptyList()
            currentMatchIdx = -1
            findCount.text = "0/0"
            return
        }
        val hits = mutableListOf<Int>()
        var idx = haystack.indexOf(query, 0, ignoreCase = true)
        while (idx >= 0) {
            hits.add(idx)
            idx = haystack.indexOf(query, idx + query.length.coerceAtLeast(1), ignoreCase = true)
        }
        matchIndices = hits
        if (hits.isEmpty()) {
            currentMatchIdx = -1
            findCount.text = "0/0"
        } else {
            if (jumpToFirst || currentMatchIdx !in hits.indices) currentMatchIdx = 0
            selectCurrentMatch(query.length)
        }
    }

    private fun stepFind(delta: Int) {
        if (matchIndices.isEmpty()) return
        currentMatchIdx = (currentMatchIdx + delta + matchIndices.size) % matchIndices.size
        selectCurrentMatch(findInput.text?.length ?: 0)
    }

    private fun selectCurrentMatch(len: Int) {
        if (currentMatchIdx !in matchIndices.indices) return
        val start = matchIndices[currentMatchIdx]
        editor.requestFocus()
        editor.setSelection(start, (start + len).coerceAtMost(editor.length()))
        findCount.text = "${currentMatchIdx + 1}/${matchIndices.size}"
    }

    private fun replaceCurrent() {
        val query = findInput.text?.toString().orEmpty()
        if (query.isEmpty() || currentMatchIdx !in matchIndices.indices) return
        val rep = replaceInput.text?.toString().orEmpty()
        val start = matchIndices[currentMatchIdx]
        val ed = editor.text ?: return
        if (start + query.length <= ed.length) {
            ed.replace(start, start + query.length, rep)
            runFind(jumpToFirst = false)
        }
    }

    private fun replaceAll() {
        val query = findInput.text?.toString().orEmpty()
        if (query.isEmpty()) return
        val rep = replaceInput.text?.toString().orEmpty()
        val original = editor.text?.toString().orEmpty()
        val replaced = original.replace(query, rep, ignoreCase = true)
        if (replaced != original) {
            editor.setText(replaced)
            runFind(jumpToFirst = true)
        }
    }

    private fun showFileTypeDialog() {
        val labels = arrayOf("Auto-detect", "Text", "Markdown", "HTML", "JSON", "CSV", "Code")
        val values = arrayOf(null, DocType.TEXT, DocType.MARKDOWN, DocType.HTML, DocType.JSON, DocType.CSV, DocType.CODE)
        val checked = values.indexOf(docTypeOverride).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("File Type Override")
            .setSingleChoiceItems(labels, checked) { d, which ->
                docTypeOverride = values[which]
                applySyntaxHighlight()
                updateTitleAndStatus()
                if (viewMode != ViewMode.EDIT) updatePreview()
                d.dismiss()
            }
            .show()
    }

    private fun shareCurrentText() {
        val i = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, editor.text?.toString().orEmpty())
        }
        startActivity(Intent.createChooser(i, "Share Text"))
    }

    private fun addRecentFile(uri: Uri, name: String) {
        val arr = JSONArray(prefs.getString("recent_files", "[]"))
        val updated = JSONArray()
        updated.put(JSONObject().apply {
            put("uri", uri.toString())
            put("name", name)
        })
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            if (obj.getString("uri") != uri.toString() && updated.length() < 10) {
                updated.put(obj)
            }
        }
        prefs.edit().putString("recent_files", updated.toString()).apply()
    }

    private fun showRecentFilesDialog() {
        val arr = JSONArray(prefs.getString("recent_files", "[]"))
        if (arr.length() == 0) {
            Toast.makeText(this, "No recent files yet", Toast.LENGTH_SHORT).show()
            return
        }
        val names = Array(arr.length()) { arr.getJSONObject(it).getString("name") }
        AlertDialog.Builder(this)
            .setTitle("Recent Files")
            .setItems(names) { _, which ->
                val uri = Uri.parse(arr.getJSONObject(which).getString("uri"))
                confirmDiscard { loadFromUri(uri) }
            }
            .setNegativeButton("Clear") { _, _ ->
                prefs.edit().remove("recent_files").apply()
            }
            .show()
    }

    private fun showSettingsDialog() {
        val pad = (20 * resources.displayMetrics.density).toInt()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, pad / 2)
        }

        val themeLabel = TextView(this).apply { text = "Theme" }
        val rgTheme = RadioGroup(this)
        AppTheme.entries.forEach { t ->
            rgTheme.addView(RadioButton(this).apply {
                text = t.label
                id = t.ordinal + 100
                isChecked = (t == currentTheme)
            })
        }

        val cbLineNum = CheckBox(this).apply { text = "Show Line Numbers"; isChecked = showLineNumbers }
        val cbWrap = CheckBox(this).apply { text = "Word Wrap"; isChecked = wordWrap }
        val cbMono = CheckBox(this).apply { text = "Monospace Font"; isChecked = monospace }
        val cbSyntax = CheckBox(this).apply { text = "Syntax Highlighting"; isChecked = syntaxHighlight }
        val cbHtmlJs = CheckBox(this).apply { text = "Allow JavaScript in HTML Viewer"; isChecked = allowHtmlJs }

        val sizeLabel = TextView(this).apply { text = "Font Size: ${fontSizeSp.toInt()}sp" }
        val sizeBar = SeekBar(this).apply {
            max = 14 // 10sp to 24sp
            progress = (fontSizeSp.toInt() - 10).coerceIn(0, 14)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    sizeLabel.text = "Font Size: ${p + 10}sp"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                override fun onStopTrackingTouch(sb: SeekBar?) = Unit
            })
        }

        listOf(themeLabel, rgTheme, cbLineNum, cbWrap, cbMono, cbSyntax, cbHtmlJs, sizeLabel, sizeBar)
            .forEach { container.addView(it) }

        val scroll = ScrollView(this).apply { addView(container) }

        AlertDialog.Builder(this)
            .setTitle("Settings")
            .setView(scroll)
            .setPositiveButton("Apply") { _, _ ->
                val newTheme = AppTheme.entries[(rgTheme.checkedRadioButtonId - 100).coerceIn(0, 2)]
                val themeChanged = newTheme != currentTheme

                currentTheme = newTheme
                showLineNumbers = cbLineNum.isChecked
                wordWrap = cbWrap.isChecked
                monospace = cbMono.isChecked
                syntaxHighlight = cbSyntax.isChecked
                allowHtmlJs = cbHtmlJs.isChecked
                if (allowHtmlJs) htmlJsHintShown = false
                fontSizeSp = (sizeBar.progress + 10).toFloat()

                savePreferences()
                if (themeChanged) {
                    saveDraftSession()
                    recreate()
                } else {
                    applyEditorSettings()
                    if (viewMode != ViewMode.EDIT) updatePreview()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun loadPreferences() {
        currentTheme = AppTheme.fromKey(prefs.getString("theme", AppTheme.OLED.key))
        showLineNumbers = prefs.getBoolean("line_numbers", true)
        wordWrap = prefs.getBoolean("word_wrap", true)
        monospace = prefs.getBoolean("monospace", true)
        syntaxHighlight = prefs.getBoolean("syntax_highlight", true)
        allowHtmlJs = prefs.getBoolean("allow_html_js", false)
        fontSizeSp = prefs.getFloat("font_size", 15f)
    }

    private fun savePreferences() {
        prefs.edit()
            .putString("theme", currentTheme.key)
            .putBoolean("line_numbers", showLineNumbers)
            .putBoolean("word_wrap", wordWrap)
            .putBoolean("monospace", monospace)
            .putBoolean("syntax_highlight", syntaxHighlight)
            .putBoolean("allow_html_js", allowHtmlJs)
            .putFloat("font_size", fontSizeSp)
            .apply()
    }

    private fun saveDraftSession() {
        try {
            File(cacheDir, "session_text.tmp").writeText(editor.text?.toString().orEmpty())
            prefs.edit()
                .putString("session_uri", currentUri?.toString())
                .putString("session_name", currentFileName)
                .putBoolean("session_mod", isModified)
                .putString("session_mode", viewMode.name)
                .putBoolean("has_session", true)
                .apply()
        } catch (_: Exception) { }
    }

    private fun restoreDraftSession(): Boolean {
        if (!prefs.getBoolean("has_session", false)) return false
        val file = File(cacheDir, "session_text.tmp")
        if (!file.exists()) return false
        return try {
            val txt = file.readText()
            val uriStr = prefs.getString("session_uri", null)
            currentUri = uriStr?.let { Uri.parse(it) }
            currentFileName = prefs.getString("session_name", null)
            isModified = prefs.getBoolean("session_mod", false)
            viewMode = runCatching {
                ViewMode.valueOf(prefs.getString("session_mode", ViewMode.EDIT.name)!!)
            }.getOrDefault(ViewMode.EDIT)

            undoManager.isApplying = true
            editor.setText(txt)
            undoManager.isApplying = false
            undoManager.reset(txt, 0)
            applySyntaxHighlight()
            true
        } catch (_: Exception) {
            false
        }
    }
}
