@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)

package app.word.feature.notes

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import app.word.core.markdown.VerseShorthand
import java.io.File
import kotlinx.coroutines.launch
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.LineHeightStyle
import app.word.core.markdown.VerseInsert
import app.word.core.designsystem.fluidSharedBounds
import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.CompositionLocalProvider
import dev.chrisbanes.haze.rememberHazeState
import app.word.core.designsystem.glassSource
import app.word.core.designsystem.LocalHazeState
import app.word.core.designsystem.FluidTopBar
import app.word.core.designsystem.FluidScaffold
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FormatBold
import androidx.compose.material.icons.outlined.FormatItalic
import androidx.compose.material.icons.outlined.FormatListNumbered
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Title
import androidx.compose.material.icons.outlined.Visibility
import app.word.core.designsystem.fluid.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import app.word.core.designsystem.fluid.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.word.core.designsystem.FluidRadius
import app.word.core.designsystem.FluidSpring
import app.word.core.designsystem.GlassLevel
import app.word.core.designsystem.GlassSurface
import app.word.core.designsystem.ScriptureFontFamily
import app.word.core.designsystem.fluid.AssistChip
import app.word.core.designsystem.fluid.IconButton
import app.word.core.designsystem.fluid.SuggestionChip
import app.word.core.designsystem.fluid.TextButton
import app.word.core.designsystem.fluidPress
import app.word.core.designsystem.fluidTopAppBarColors
import app.word.core.designsystem.glassColors
import app.word.core.markdown.EditState
import app.word.core.markdown.MarkdownDoc
import app.word.core.markdown.MarkdownEdit
import app.word.core.markdown.WikiIndex
import app.word.core.markdown.WikiSyntax
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.MoreVert
import app.word.core.designsystem.fluid.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import app.word.core.model.BibleRef
import app.word.core.model.NoteKind
import kotlinx.coroutines.delay

/**
 * Markdown note editor where the writing is the page: a small title and tag line at the top, then a borderless body
 * that fills the screen, with formatting in a floating glass pill above the keyboard. Preview toggles in place,
 * autosave is debounced, and deleting pops back (the app shows an Undo snackbar). [sharedKey] matches the note card
 * this editor grows out of.
 */
@Composable
fun NoteEditorScreen(
    onBack: () -> Unit,
    onOpenReader: (book: Int, chapter: Int, verse: Int?) -> Unit,
    modifier: Modifier = Modifier,
    sharedKey: Any? = null,
    /** Open another note, or a wiki page (`topic`, `tag`, `graph`) with its argument. */
    onOpenNote: (String) -> Unit = {},
    onOpenWiki: (page: String, arg: String?) -> Unit = { _, _ -> },
    onOpenBook: (bookId: String, section: Int, block: Int) -> Unit = { _, _, _ -> },
    viewModel: NoteEditorViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val index by viewModel.wikiIndex.collectAsStateWithLifecycle()
    val renameOffer by viewModel.renameOffer.collectAsStateWithLifecycle()
    val noteLinks by viewModel.links.collectAsStateWithLifecycle()
    val installedBooks by viewModel.installedBooks.collectAsStateWithLifecycle()
    var menu by remember { mutableStateOf(false) }
    val parser by viewModel.parser.collectAsStateWithLifecycle()
    val suggestions by viewModel.suggestions.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.flush() }
    val saveStatus by viewModel.saveStatus.collectAsStateWithLifecycle()
    var closing by remember { mutableStateOf(false) }
    val leave: () -> Unit = {
        viewModel.flush()
        if (viewModel.saveStatus.value == "Saving…") closing = true else onBack()
    }
    LaunchedEffect(closing, saveStatus) {
        if (closing && saveStatus != "Saving…") {
            closing = false
            if (saveStatus == "Saved") onBack()
        }
    }
    BackHandler { leave() }
    val openRef: (BibleRef) -> Unit = { r -> viewModel.flush(); onOpenReader(r.book, r.chapter, r.verseStart) }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val glassButton = IconButtonDefaults.iconButtonColors(containerColor = glassColors(GlassLevel.Thin).fill)

    FluidScaffold(
        modifier = modifier
            .then(if (sharedKey != null) Modifier.fluidSharedBounds(sharedKey) else Modifier)
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            FluidTopBar(scrollBehavior) {
                TopAppBar(
                    title = {
                        if (saveStatus == "Save failed") {
                            TextButton(onClick = viewModel::flush) { Text("Save failed · Retry") }
                        } else Text(
                            when (state.kind) {
                                NoteKind.VERSE -> "Verse note"
                                NoteKind.CHAPTER -> "Chapter note"
                                NoteKind.BOOK -> "Book note"
                                NoteKind.FREE -> "Note"
                                NoteKind.DAY -> "Daily note"
                                NoteKind.PLAN -> "Plan note"
                            } + if (saveStatus.isEmpty()) "" else " · $saveStatus",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = leave, colors = glassButton) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        IconButton(onClick = viewModel::togglePreview, colors = glassButton) {
                            AnimatedContent(
                                state.preview,
                                transitionSpec = {
                                    (scaleIn(FluidSpring.release(), initialScale = 0.6f) + fadeIn(FluidSpring.gentle()))
                                        .togetherWith(scaleOut(FluidSpring.calm(), targetScale = 0.6f) + fadeOut(FluidSpring.calm()))
                                },
                                label = "previewIcon",
                            ) { preview ->
                                Icon(
                                    if (preview) Icons.Outlined.Edit else Icons.Outlined.Visibility,
                                    contentDescription = if (preview) "Edit" else "Preview",
                                )
                            }
                        }
                        Box {
                            IconButton(onClick = { menu = true }, colors = glassButton) {
                                Icon(Icons.Outlined.MoreVert, contentDescription = "More")
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Local graph") },
                                    leadingIcon = { Icon(Icons.Outlined.AccountTree, null) },
                                    onClick = { menu = false; viewModel.flush(); onOpenWiki("graph", viewModel.noteId) },
                                )
                            }
                        }
                        IconButton(onClick = { viewModel.delete(); onBack() }, colors = glassButton) {
                            Icon(Icons.Outlined.Delete, contentDescription = "Delete note")
                        }
                    },
                    colors = fluidTopAppBarColors(),
                    scrollBehavior = scrollBehavior,
                )
            }
        },
    ) { padding ->
        if (!state.loaded) {
            Column(Modifier.fillMaxSize().padding(padding), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                LoadingIndicator()
            }
            return@FluidScaffold
        }
        if (state.missing) {
            Column(Modifier.fillMaxSize().padding(padding).padding(24.dp), verticalArrangement = Arrangement.Center) {
                Text("This note no longer exists.", style = MaterialTheme.typography.bodyLarge)
                TextButton(onClick = onBack) { Text("Back") }
            }
            return@FluidScaffold
        }
        val openLink: (String) -> Unit = { target ->
            viewModel.flush()
            val page = target.substringBefore('#').trim()
            val id = viewModel.noteIdFor(page)
            if (id != null) onOpenNote(id) else onOpenWiki("topic", page)
        }
        EditorBody(
            state, parser, suggestions, viewModel, openRef, onOpenReader, onOpenBook, installedBooks,
            wiki = WikiEditor(
                index, noteLinks, renameOffer,
                onLink = openLink,
                onTag = { viewModel.flush(); onOpenWiki("tag", it) },
                onOpenNote = { viewModel.flush(); onOpenNote(it) },
                onBookLink = { b -> viewModel.flush(); onOpenBook(b.bookId, b.section, b.start) },
            ),
            topInset = padding.calculateTopPadding(),
            modifier = Modifier.padding(bottom = padding.calculateBottomPadding()),
        )
    }
}

/** What the wiki hands the editor body: the index, this note's links and the taps that leave the editor. */
internal class WikiEditor(
    val index: WikiIndex,
    val links: NoteLinks,
    val rename: RenameOffer?,
    val onLink: (target: String) -> Unit,
    val onTag: (String) -> Unit,
    val onOpenNote: (String) -> Unit,
    val onBookLink: (app.word.core.markdown.WikiSyntax.BookWikiRef) -> Unit,
)

/** Space kept clear under the body so the last lines can scroll above the floating format bar. */
private val TOOLBAR_CLEARANCE = 96.dp

@Composable
private fun EditorBody(
    state: EditorUiState,
    parser: app.word.core.model.ReferenceParser?,
    suggestions: List<String>,
    viewModel: NoteEditorViewModel,
    openRef: (BibleRef) -> Unit,
    onOpenReader: (Int, Int, Int?) -> Unit,
    onOpenBook: (String, Int, Int) -> Unit,
    installedBooks: List<app.word.core.modules.ModuleInfo>,
    wiki: WikiEditor,
    topInset: Dp,
    modifier: Modifier = Modifier,
) {
    // The writing scrolls beneath the frosted top bar and format bar; this source is what the format bar blurs.
    val pageGlass = rememberHazeState()
    var body by remember(state.loaded) { mutableStateOf(TextFieldValue(state.body, TextRange(state.body.length))) }
    var showLink by remember { mutableStateOf(false) }
    var showPassage by remember { mutableStateOf(false) }
    var bodyFocused by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(state.isNew, state.loaded) {
        if (state.isNew && state.kind == NoteKind.FREE) { delay(150); runCatching { focus.requestFocus() } }
    }

    val bookNames by viewModel.bookNames.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    // Slide OCR setup
    var photoUri by remember { mutableStateOf<Uri?>(null) }
    var ocrDialogText by remember { mutableStateOf<String?>(null) }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        if (success) {
            val uri = photoUri ?: return@rememberLauncherForActivityResult
            coroutineScope.launch {
                try {
                    val recognized = SlideOcr.recognize(context, uri)
                    if (recognized.isNotBlank()) {
                        ocrDialogText = recognized
                    }
                } catch (_: Throwable) {}
            }
        }
    }

    fun launchCamera() {
        try {
            val cameraDir = File(context.cacheDir, "camera").apply { mkdirs() }
            val file = File(cameraDir, "slide_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            photoUri = uri
            cameraLauncher.launch(uri)
        } catch (_: Throwable) {}
    }

    // Live sermon speech transcription setup
    val transcriber = remember { LiveSpeechTranscriber(context) }
    DisposableEffect(transcriber) {
        onDispose { transcriber.destroy() }
    }
    val speechState by transcriber.state.collectAsStateWithLifecycle()
    var showTranscriptDrawer by remember { mutableStateOf(false) }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            showTranscriptDrawer = true
            transcriber.startListening()
        }
    }

    fun toggleTranscript() {
        val hasPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasPermission) {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        } else {
            if (!showTranscriptDrawer) {
                showTranscriptDrawer = true
                transcriber.startListening()
            } else {
                transcriber.toggleListening()
            }
        }
    }

    fun apply(edit: (EditState) -> EditState) {
        val v = body
        val r = edit(EditState(v.text, v.selection.min, v.selection.max))
        body = TextFieldValue(r.text, TextRange(r.start, r.end))
        viewModel.onBody(r.text)
    }

    val scheme = MaterialTheme.colorScheme
    val bodyStyle = MaterialTheme.typography.bodyLarge.copy(
        fontSize = 18.sp,
        lineHeight = 30.sp,
        color = scheme.onSurface,
        // Headings render larger than the body inside the same lines: centre them rather than trim their ascent.
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )

    // The note renders as you write: styled text, with the syntax hidden on every line but the one being edited.
    val liveStyles = rememberLiveStyles()
    val editing = editingLines(body, bodyFocused)
    val index = wiki.index
    val noteExists: ((String) -> Boolean)? = remember(index) { { page: String -> index.resolve(page) != null } }
    val live = remember(parser, editing, liveStyles, noteExists) { LiveMarkdownTransformation(parser, editing, liveStyles, noteExists) }

    // `[[` and `#` autocomplete note titles, topics, Bible references and existing tags at the cursor.
    val atCursor = bodyFocused && body.selection.collapsed
    val openLink = if (atCursor) WikiSyntax.openLinkAt(body.text, body.selection.start) else null
    val openTag = if (atCursor && openLink == null) WikiSyntax.openTagAt(body.text, body.selection.start) else null
    val verseQuery = openLink?.query?.trim()?.takeIf { it.isNotEmpty() && it.last().isDigit() }
    val verseCandidate by produceState<RefCandidate?>(null, verseQuery) {
        value = if (verseQuery == null) null else { delay(150); viewModel.resolve(verseQuery) }
    }
    val picks = when {
        openLink != null -> linkPicks(index, openLink.query, verseCandidate, installedBooks)
        openTag != null -> tagPicks(index, openTag.query)
        else -> emptyList()
    }
    var lastPicks by remember { mutableStateOf(picks) }
    LaunchedEffect(picks) { if (picks.isNotEmpty()) lastPicks = picks }

    // A verse reference typed right at the cursor offers to paste its text.
    val typed = remember(body.text, body.selection, parser) {
        if (parser == null || !body.selection.collapsed) null
        else VerseInsert.typedReferenceAt(body.text, body.selection.start, parser)
    }
    val candidate by produceState<RefCandidate?>(null, typed?.ref) {
        val ref = typed?.ref
        value = if (ref == null) null else { delay(250); viewModel.candidate(ref) }
    }
    val offer = typed?.takeIf { bodyFocused && candidate?.ref == it.ref && candidate?.quote?.isNotBlank() == true }
    // Kept while the card animates out, after the offer itself has gone.
    var lastOffer by remember { mutableStateOf<Pair<VerseInsert.Typed, RefCandidate>?>(null) }
    LaunchedEffect(offer, candidate) { if (offer != null) lastOffer = offer to candidate!! }
    val haptics = LocalHapticFeedback.current
    fun insertVerse(t: VerseInsert.Typed, c: RefCandidate) {
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        val quote = VerseInsert.quote(c.quote, if (t.wholeLine) null else c.wikilink)
        apply { VerseInsert.insertBelow(it.text, t, quote) }
    }

    BoxWithConstraints(modifier.fillMaxSize().imePadding()) {
        val viewport = maxHeight
        Column(
            Modifier
                .fillMaxSize()
                .glassSource(pageGlass)
                .verticalScroll(rememberScrollState())
                .padding(top = topInset)
                .padding(horizontal = 24.dp)
                .padding(bottom = TOOLBAR_CLEARANCE + if (showTranscriptDrawer) 180.dp else 0.dp),
        ) {
            NoteHeader(
                state, suggestions, viewModel, onOpenReader, onOpenBook,
                onTitleDone = { runCatching { focus.requestFocus() } },
                onEditPassage = { showPassage = true },
            )
            wiki.rename?.let { RenameBanner(it, onUpdate = viewModel::applyRename, onKeep = viewModel::dismissRename) }

            AnimatedContent(
                state.preview,
                transitionSpec = {
                    (fadeIn(FluidSpring.gentle()) + scaleIn(FluidSpring.morph(), initialScale = 0.98f))
                        .togetherWith(fadeOut(FluidSpring.calm()))
                },
                label = "editorMode",
                modifier = Modifier.padding(top = 20.dp),
            ) { preview ->
                if (preview) {
                    MarkdownView(
                        markdown = state.body,
                        parser = parser,
                        onRef = openRef,
                        onWikiLink = wiki.onLink,
                        onTag = wiki.onTag,
                        onBookLink = wiki.onBookLink,
                        onToggleTask = { line ->
                            val toggled = MarkdownDoc.toggleTask(state.body, line)
                            viewModel.onBody(toggled)
                            body = TextFieldValue(toggled)
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = viewport * 0.6f),
                    )
                } else {
                    BasicTextField(
                        value = body,
                        onValueChange = { newBody ->
                            val p = parser
                            val expanded = if (p != null && newBody.selection.collapsed && newBody.selection.start > 0) {
                                val lastChar = newBody.text[newBody.selection.start - 1]
                                if (lastChar == ' ' || lastChar == '\n') {
                                    VerseShorthand.tryExpand(newBody.text, newBody.selection.start, p) { id -> bookNames[id] ?: "Unknown" }
                                } else null
                            } else null

                            if (expanded != null) {
                                body = TextFieldValue(expanded.text, TextRange(expanded.start, expanded.end))
                                viewModel.onBody(expanded.text)
                            } else {
                                body = newBody
                                viewModel.onBody(newBody.text)
                            }
                        },
                        textStyle = bodyStyle,
                        cursorBrush = SolidColor(scheme.primary),
                        visualTransformation = live,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        modifier = Modifier
                            .fillMaxWidth()
                            // The body is the page: it reaches the bottom of the screen, so a tap anywhere below
                            // the last line lands in it.
                            .heightIn(min = viewport * 0.7f)
                            .focusRequester(focus)
                            .onFocusChanged { bodyFocused = it.isFocused },
                        decorationBox = { inner ->
                            Box {
                                if (body.text.isEmpty()) {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text("Start writing…", style = bodyStyle.copy(color = scheme.onSurfaceVariant.copy(alpha = 0.7f)))
                                        Text(
                                            "Markdown renders as you write. Type a verse like John 3:16 or v5 to expand, and tap Insert to paste its text.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = scheme.onSurfaceVariant.copy(alpha = 0.6f),
                                        )
                                    }
                                }
                                inner()
                            }
                        },
                    )
                }
            }
            LinkedMentions(
                wiki.links, onOpenNote = wiki.onOpenNote, onLink = viewModel::linkMention,
                modifier = Modifier.padding(top = 24.dp),
            )
        }

        // The format bar and live transcript float over the page, frosting the text that scrolls beneath them.
        AnimatedVisibility(
            visible = !state.preview,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(FluidSpring.morph()) { it } + fadeIn(FluidSpring.gentle()),
            exit = slideOutVertically(FluidSpring.morph()) { it } + fadeOut(FluidSpring.calm()),
        ) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                CompositionLocalProvider(LocalHazeState provides pageGlass) {
                    Column(
                        Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AnimatedVisibility(
                            visible = showTranscriptDrawer,
                            enter = slideInVertically(FluidSpring.morph()) { it } + fadeIn(FluidSpring.gentle()),
                            exit = slideOutVertically(FluidSpring.morph()) { it } + fadeOut(FluidSpring.calm()),
                        ) {
                            TranscriptDrawer(
                                state = speechState,
                                onToggleListening = transcriber::toggleListening,
                                onClear = transcriber::clearTranscript,
                                onInsertSentence = { sentence ->
                                    apply { MarkdownEdit.insert(it, sentence + "\n") }
                                },
                                onInsertAll = { allText ->
                                    apply { MarkdownEdit.insert(it, allText + "\n") }
                                },
                                onClose = {
                                    showTranscriptDrawer = false
                                    transcriber.stopListening()
                                },
                            )
                        }

                        AnimatedVisibility(
                            visible = offer != null,
                            enter = fadeIn(FluidSpring.gentle()) + scaleIn(FluidSpring.release(), initialScale = 0.9f) + expandVertically(FluidSpring.morph()),
                            exit = fadeOut(FluidSpring.calm()) + scaleOut(FluidSpring.calm(), targetScale = 0.95f) + shrinkVertically(FluidSpring.morph()),
                        ) {
                            lastOffer?.let { (t, c) -> VerseOffer(c, onInsert = { insertVerse(t, c) }) }
                        }
                        AnimatedVisibility(
                            visible = picks.isNotEmpty(),
                            enter = fadeIn(FluidSpring.gentle()) + expandVertically(FluidSpring.morph()),
                            exit = fadeOut(FluidSpring.calm()) + shrinkVertically(FluidSpring.morph()),
                        ) {
                            WikiPickBar(lastPicks, onPick = { pick ->
                                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                                apply { st ->
                                    when {
                                        openLink != null -> WikiSyntax.replace(st.text, openLink.start, openLink.end, pick.insert)
                                        openTag != null -> WikiSyntax.replace(st.text, openTag.start, st.end, pick.insert)
                                        else -> st
                                    }
                                }
                            })
                        }
                        FormatBar(
                            emphasized = bodyFocused,
                            onFormat = ::apply,
                            onLink = { showLink = true },
                            onCamera = ::launchCamera,
                            onMic = ::toggleTranscript,
                            isTranscribing = speechState.isListening,
                        )
                    }
                }
            }
        }
    }

    if (ocrDialogText != null) {
        SlideOcrDialog(
            initialText = ocrDialogText!!,
            onDismiss = { ocrDialogText = null },
            onPasteText = { text ->
                ocrDialogText = null
                apply { MarkdownEdit.insert(it, text + "\n") }
            },
            onPasteQuote = { text ->
                ocrDialogText = null
                val quote = SlideOcr.asMarkdownQuote(text)
                apply { MarkdownEdit.insert(it, quote + "\n") }
            },
        )
    }

    if (showPassage) {
        PassageDialog(
            viewModel,
            hasPassage = state.anchorStart != null,
            onDismiss = { showPassage = false },
            onAttach = { c -> showPassage = false; viewModel.attach(c) },
            onDetach = { showPassage = false; viewModel.detach() },
        )
    }

    if (showLink) {
        VerseLinkDialog(
            viewModel,
            onDismiss = { showLink = false },
            onInsert = { link -> showLink = false; apply { MarkdownEdit.insert(it, link) } },
            onInsertQuote = { c ->
                showLink = false
                apply { VerseInsert.insertAtCursor(it, VerseInsert.quote(c.quote, c.wikilink)) }
            },
        )
    }
}

/** Reference, quote, title and tags: deliberately small so the body below stays the main event. */
@Composable
private fun NoteHeader(
    state: EditorUiState,
    suggestions: List<String>,
    viewModel: NoteEditorViewModel,
    onOpenReader: (Int, Int, Int?) -> Unit,
    onOpenBook: (String, Int, Int) -> Unit,
    onTitleDone: () -> Unit,
    onEditPassage: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        DatedChips(state)
        if (state.kind == NoteKind.BOOK && !state.bookId.isNullOrBlank()) {
            val bookId = state.bookId!!
            val sec = state.bookSection ?: 0
            val blk = state.bookStart ?: 0
            val base = state.bookTitle?.takeIf { it.isNotBlank() } ?: bookId
            val label = buildString {
                append(base).append(" · §").append(sec + 1)
                if (blk > 0) append(" ¶").append(blk)
            }
            AssistChip(
                onClick = { onOpenBook(bookId, sec, blk) },
                label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                leadingIcon = { Icon(Icons.Outlined.MenuBook, null, Modifier.size(16.dp)) },
            )
            if (!state.bookQuote.isNullOrBlank()) QuoteBlock(state.bookQuote)
        } else if (state.refLabel != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                AssistChip(
                    onClick = {
                        val s = state.anchorStart ?: return@AssistChip
                        onOpenReader(s / 1_000_000, s / 1_000 % 1_000, (s % 1_000).takeIf { it > 0 })
                    },
                    label = {
                        Text(
                            if (state.chapterCount > 1) "${state.refLabel} · ${state.chapterCount} chapters" else state.refLabel,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    },
                    leadingIcon = { Icon(Icons.Outlined.MenuBook, null, Modifier.size(16.dp)) },
                )
                IconButton(onClick = onEditPassage, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Outlined.Edit, contentDescription = "Change passage", modifier = Modifier.size(16.dp))
                }
            }
            if (state.quote.isNotBlank()) QuoteBlock(state.quote)
        } else if (!state.kind.isDated) {
            // Any note can be attached to a passage, or a run of chapters, so it turns up while reading them.
            SuggestionChip(
                onClick = onEditPassage,
                label = { Text("Attach to a passage", style = MaterialTheme.typography.labelMedium) },
                icon = { Icon(Icons.Outlined.Link, null, Modifier.size(16.dp)) },
            )
        }
        BasicTextField(
            value = state.title,
            onValueChange = viewModel::onTitle,
            singleLine = true,
            textStyle = MaterialTheme.typography.titleMedium.copy(color = scheme.onSurface),
            cursorBrush = SolidColor(scheme.primary),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { onTitleDone() }),
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            decorationBox = { inner ->
                Box {
                    if (state.title.isEmpty()) {
                        Text("Title", style = MaterialTheme.typography.titleMedium, color = scheme.onSurfaceVariant.copy(alpha = 0.6f))
                    }
                    inner()
                }
            },
        )
        TagLine(state.tags, suggestions, viewModel)
    }
}

/** The date (and plan day) a daily or plan-day note belongs to. */
@Composable
private fun DatedChips(state: EditorUiState) {
    if (!state.kind.isDated) return
    val date = state.day?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
    val dateText = date?.format(java.time.format.DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy"))
    val text = when {
        state.kind == NoteKind.PLAN && state.planDay != null && dateText != null -> "Plan day ${state.planDay} · $dateText"
        state.kind == NoteKind.PLAN && state.planDay != null -> "Plan day ${state.planDay}"
        else -> dateText
    } ?: return
    Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
}

/** The anchored verse text, two lines until tapped. */
@Composable
private fun QuoteBlock(quote: String) {
    var expanded by remember { mutableStateOf(false) }
    Text(
        quote,
        style = TextStyle(fontFamily = ScriptureFontFamily, fontStyle = FontStyle.Italic, fontSize = 15.sp, lineHeight = 22.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = if (expanded) Int.MAX_VALUE else 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(FluidSpring.morph())
            .clickable(onClickLabel = if (expanded) "Collapse verse" else "Show whole verse") { expanded = !expanded }
            .padding(vertical = 4.dp),
    )
}

/** Tags as small pills on one flowing line, with an inline field to add more; suggestions only while typing a tag. */
@Composable
private fun TagLine(tags: List<String>, suggestions: List<String>, viewModel: NoteEditorViewModel) {
    var draft by remember { mutableStateOf("") }
    var focused by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    fun commit() { viewModel.addTag(draft); draft = "" }
    Column {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            tags.forEach { t -> TagPill(t, onRemove = { viewModel.removeTag(t) }) }
            BasicTextField(
                value = draft,
                onValueChange = { v -> if (v.endsWith(",") || v.endsWith(" ")) { draft = v.dropLast(1); commit() } else draft = v },
                singleLine = true,
                textStyle = MaterialTheme.typography.labelLarge.copy(color = scheme.onSurface),
                cursorBrush = SolidColor(scheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { commit() }),
                modifier = Modifier
                    .widthIn(min = 72.dp)
                    .padding(vertical = 6.dp)
                    .onFocusChanged { focused = it.isFocused; if (!it.isFocused && draft.isNotBlank()) commit() },
                decorationBox = { inner ->
                    Box {
                        if (draft.isEmpty()) {
                            Text("+ tag", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant.copy(alpha = 0.7f))
                        }
                        inner()
                    }
                },
            )
        }
        val unused = suggestions.filter { it !in tags && (draft.isBlank() || it.contains(draft.trim(), ignoreCase = true)) }.take(8)
        AnimatedVisibility(
            visible = focused && unused.isNotEmpty(),
            enter = fadeIn(FluidSpring.gentle()) + expandVertically(FluidSpring.morph()),
            exit = fadeOut(FluidSpring.calm()) + shrinkVertically(FluidSpring.morph()),
        ) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                unused.forEach { SuggestionChip(onClick = { viewModel.addTag(it); draft = "" }, label = { Text("#$it") }) }
            }
        }
    }
}

@Composable
private fun TagPill(tag: String, onRemove: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fluidPress(source)
            .heightIn(min = 28.dp)
            .background(scheme.secondaryContainer, CircleShape)
            .clickable(source, null, onClickLabel = "Remove tag $tag", onClick = onRemove)
            .padding(start = 10.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text("#$tag", style = MaterialTheme.typography.labelMedium, color = scheme.onSecondaryContainer)
        Icon(Icons.Outlined.Close, contentDescription = null, tint = scheme.onSecondaryContainer, modifier = Modifier.size(14.dp))
    }
}

/** "John 3:16 — For God so loved…": one tap pastes the verse text under the reference that was just typed. */
@Composable
private fun VerseOffer(candidate: RefCandidate, onInsert: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    GlassSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(FluidRadius.lg),
        level = GlassLevel.Regular,
        elevation = 12.dp,
    ) {
        Row(
            Modifier
                .clickable(onClickLabel = "Insert the text of ${candidate.label}", role = Role.Button, onClick = onInsert)
                .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Outlined.MenuBook, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f)) {
                Text(candidate.label, style = MaterialTheme.typography.labelLarge, color = scheme.primary)
                Text(
                    candidate.text,
                    style = TextStyle(fontFamily = ScriptureFontFamily, fontSize = 14.sp, lineHeight = 20.sp),
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // Looks like a button; the whole card is the tap target.
            Text(
                "Insert",
                style = MaterialTheme.typography.labelLarge,
                color = scheme.onPrimary,
                modifier = Modifier.background(scheme.primary, CircleShape).padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}

/** Formatting tools in a floating glass pill; it lifts slightly while the body has focus. */
@Composable
private fun FormatBar(
    emphasized: Boolean,
    onFormat: ((EditState) -> EditState) -> Unit,
    onLink: () -> Unit,
    onCamera: () -> Unit,
    onMic: () -> Unit,
    isTranscribing: Boolean,
    modifier: Modifier = Modifier,
) {
    GlassSurface(
        modifier = modifier,
        shape = RoundedCornerShape(FluidRadius.xl),
        level = GlassLevel.Regular,
        elevation = if (emphasized) 18.dp else 10.dp,
    ) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            FormatButton(Icons.Outlined.FormatBold, "Bold") { onFormat(MarkdownEdit::bold) }
            FormatButton(Icons.Outlined.FormatItalic, "Italic") { onFormat(MarkdownEdit::italic) }
            FormatButton(Icons.Outlined.Title, "Heading") { onFormat(MarkdownEdit::heading) }
            FormatButton(Icons.AutoMirrored.Outlined.FormatListBulleted, "Bullet list") { onFormat(MarkdownEdit::bullet) }
            FormatButton(Icons.Outlined.FormatListNumbered, "Numbered list") { onFormat(MarkdownEdit::numbered) }
            FormatButton(Icons.Outlined.Checklist, "Checklist") { onFormat(MarkdownEdit::checklist) }
            FormatButton(Icons.Outlined.FormatQuote, "Quote") { onFormat(MarkdownEdit::quote) }
            FormatButton(Icons.Outlined.Link, "Link to a verse", onClick = onLink)
            if (SlideOcr.available) FormatButton(Icons.Outlined.PhotoCamera, "Scan slide text", onClick = onCamera)
            FormatButton(
                icon = if (isTranscribing) Icons.Outlined.Mic else Icons.Outlined.MicOff,
                label = "Live sermon transcript",
                tint = if (isTranscribing) MaterialTheme.colorScheme.primary else null,
                onClick = onMic,
            )
        }
    }
}

@Composable
private fun FormatButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: androidx.compose.ui.graphics.Color? = null,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick) {
        if (tint != null) {
            Icon(icon, contentDescription = label, tint = tint)
        } else {
            Icon(icon, contentDescription = label)
        }
    }
}

/** The "reference picker": type a reference, see the verse, insert a `[[John 3#16]]` link. */
@Composable
private fun VerseLinkDialog(
    viewModel: NoteEditorViewModel,
    onDismiss: () -> Unit,
    onInsert: (String) -> Unit,
    onInsertQuote: (RefCandidate) -> Unit,
) {
    var input by remember { mutableStateOf("") }
    val candidate by produceState<RefCandidate?>(null, input) {
        delay(150)
        value = viewModel.resolve(input)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Link to a verse") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("Reference") },
                    placeholder = { Text("John 3:16-18") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                val c = candidate
                if (c != null) {
                    Text(
                        if (c.chapters > 1) "${c.label} · ${c.chapters} chapters" else c.label,
                        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                    )
                    if (c.text.isNotBlank()) {
                        Text(c.text, style = MaterialTheme.typography.bodyMedium, maxLines = 5, overflow = TextOverflow.Ellipsis)
                    }
                } else if (input.isNotBlank()) {
                    Text("Not a reference yet", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = { candidate?.let(onInsertQuote) }, enabled = candidate?.quote?.isNotBlank() == true) { Text("Insert text") }
                TextButton(onClick = { candidate?.let { onInsert(it.wikilink) } }, enabled = candidate != null) { Text("Link") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * Attach the note to a passage: a verse, a run of verses (also across chapters, John 3:16-4:2) or a run of whole
 * chapters (Genesis 1-9). The note then appears while reading any chapter it covers.
 */
@Composable
private fun PassageDialog(
    viewModel: NoteEditorViewModel,
    hasPassage: Boolean,
    onDismiss: () -> Unit,
    onAttach: (RefCandidate) -> Unit,
    onDetach: () -> Unit,
) {
    var input by remember { mutableStateOf("") }
    val candidate by produceState<RefCandidate?>(null, input) {
        delay(150)
        value = viewModel.resolve(input)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (hasPassage) "Change passage" else "Attach to a passage") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("Passage") },
                    placeholder = { Text("Genesis 1-9 or John 3:16-4:2") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                val c = candidate
                if (c != null) {
                    Text(c.label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    Text(
                        if (c.chapters > 1) "Shows up in all ${c.chapters} chapters while you read." else "Shows up while you read it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (input.isNotBlank()) {
                    Text("Not a passage yet", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Text(
                        "Try a whole run of chapters, like Genesis 1-9, to link them all at once.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { candidate?.let(onAttach) }, enabled = candidate != null) { Text("Attach") } },
        dismissButton = {
            Row {
                if (hasPassage) TextButton(onClick = onDetach) { Text("Remove passage") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}
