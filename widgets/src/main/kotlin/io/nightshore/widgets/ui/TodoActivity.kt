package io.nightshore.widgets.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.nightshore.widgets.data.Kind
import io.nightshore.widgets.data.Task
import io.nightshore.widgets.data.TodoRepo
import io.nightshore.widgets.render.Ink
import io.nightshore.widgets.widget.Refresher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The whole list: add, tick off, change, move to the top, delete. Opened from the widget, with the keyboard ready after a tap on +. */
class TodoActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Ink.load(this)
        val d = intent.data
        setContent { TodoSheet(d?.getQueryParameter("id")?.toLongOrNull(), adding = d?.getQueryParameter("add") != null, onDismiss = { finish() }) }
    }

    companion object {
        fun intent(ctx: Context, id: Long? = null, add: Boolean = false): Intent =
            Intent(ctx, TodoActivity::class.java).setData(Uri.parse("nightshore://todo" + if (id != null) "?id=$id" else if (add) "?add=1" else ""))
    }
}

@Composable
private fun TodoSheet(openId: Long?, adding: Boolean, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var tasks by remember { mutableStateOf(TodoRepo.load(ctx)) }
    var draft by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    var editing by rememberSaveable { mutableStateOf(openId?.takeIf { id -> tasks.any { it.id == id && !it.done } }) }
    // What was there before the last deletion, for as long as it can be undone.
    var before by remember { mutableStateOf<Pair<String, List<Task>>?>(null) }
    val focus = remember { FocusRequester() }
    val list = rememberLazyListState()

    fun put(changed: List<Task>) {
        tasks = changed
        Refresher.scope.launch { Refresher.redraw(ctx.applicationContext, setOf(Kind.TODO)) }
    }
    fun add() {
        if (draft.text.isBlank()) return
        put(TodoRepo.add(ctx, draft.text))
        draft = TextFieldValue("")
    }
    fun remove(ids: Set<Long>, said: String) {
        before = said to tasks
        put(TodoRepo.remove(ctx, ids))
        editing = null
    }
    LaunchedEffect(Unit) { if (adding) { delay(150); focus.requestFocus() } }
    LaunchedEffect(tasks.firstOrNull()?.id) { list.animateScrollToItem(0) }
    LaunchedEffect(before) { if (before != null) { delay(7_000); before = null } }

    // Leaving keeps what was typed but not yet added, whichever way it happens.
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { if ((ctx as? ComponentActivity)?.isChangingConfigurations != true) add() }
    fun leave() { add(); onDismiss() }
    androidx.activity.compose.BackHandler { if (editing != null) editing = null else leave() }

    Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClick = ::leave), contentAlignment = Alignment.BottomCenter) {
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(0.92f).clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)).background(Ui.sheet)
                .clickable(remember { MutableInteractionSource() }, null) {}.navigationBarsPadding().imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(10.dp))
            Box(Modifier.size(38.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(Ui.accent.copy(alpha = 0.35f)))
            val (left, done) = tasks.partition { !it.done }
            Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 14.dp, top = 12.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("To-do", color = Ui.text, fontSize = 26.sp, fontFamily = Ui.outfit, fontWeight = FontWeight.Light)
                    Text(if (tasks.isEmpty()) "Kept only on this phone" else if (left.isEmpty()) "All done" else "${left.size} left", color = Ui.text2, fontSize = 12.5.sp, fontFamily = Ui.inter)
                }
                if (left.isNotEmpty()) HeaderAction("Share") {
                    runCatching { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, TodoRepo.asText(tasks)), null)) }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(draft, { draft = it }, "Add something to do", focus, Modifier.weight(1f), onDone = ::add)
                TextAction("Add", enabled = draft.text.isNotBlank(), strong = true, onClick = ::add)
            }
            before?.let { (said, old) ->
                Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(said, color = Ui.text2, fontSize = 13.sp, fontFamily = Ui.inter, modifier = Modifier.weight(1f))
                    TextAction("Undo") { put(TodoRepo.restore(ctx, old)); before = null }
                }
            }
            LazyColumn(state = list, modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp).padding(top = 10.dp)) {
                if (tasks.isEmpty()) item { Note("Nothing to do. Type something above, or paste a whole list: every line becomes one task.") }
                items(left, key = { it.id }) { t ->
                    if (editing == t.id) Editor(
                        t, onSave = { put(TodoRepo.edit(ctx, t.id, it)); editing = null }, onTop = { put(TodoRepo.toTop(ctx, t.id)); editing = null },
                        onDelete = { remove(setOf(t.id), "Deleted.") },
                    ) else TaskRow(t, onTick = { put(TodoRepo.toggle(ctx, t.id)) }) { editing = t.id }
                }
                if (done.isNotEmpty()) {
                    item(key = "done") {
                        Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Done", color = Color(Ink.DONE), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter, modifier = Modifier.weight(1f).padding(start = 6.dp))
                            TextAction("Clear") { remove(done.map { it.id }.toSet(), if (done.size == 1) "Cleared 1 task." else "Cleared ${done.size} tasks.") }
                        }
                    }
                    items(done, key = { it.id }) { t -> TaskRow(t, onTick = { put(TodoRepo.toggle(ctx, t.id)) }) { put(TodoRepo.toggle(ctx, t.id)) } }
                }
                item(key = "end") { Spacer(Modifier.height(28.dp)) }
            }
        }
    }
}

@Composable
private fun Field(value: TextFieldValue, onChange: (TextFieldValue) -> Unit, hint: String, focus: FocusRequester, modifier: Modifier, onDone: () -> Unit) {
    BasicTextField(
        value, {
            // Enter on a real keyboard means the same as on the one on the screen; a pasted list keeps its lines.
            if (it.text.length == value.text.length + 1 && it.text.count { c -> c == '\n' } > value.text.count { c -> c == '\n' }) onDone()
            else if (it.text.length <= 20_000) onChange(it)
        },
        maxLines = 5, textStyle = TextStyle(color = Ui.text, fontSize = 15.5.sp, lineHeight = 21.sp, fontFamily = Ui.inter), cursorBrush = SolidColor(Ui.accent),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = modifier.focusRequester(focus),
    ) { inner ->
        Box(Modifier.fillMaxWidth().heightIn(min = 50.dp).clip(RoundedCornerShape(16.dp)).background(Ui.card).border(1.dp, Ui.accent.copy(alpha = 0.35f), RoundedCornerShape(16.dp)).padding(horizontal = 15.dp, vertical = 13.dp), contentAlignment = Alignment.CenterStart) {
            if (value.text.isEmpty()) Text(hint, color = Ui.text2, fontSize = 15.5.sp, fontFamily = Ui.inter)
            inner()
        }
    }
}

@Composable
private fun TextAction(label: String, enabled: Boolean = true, strong: Boolean = false, ink: Color = Ui.accent, onClick: () -> Unit) = Box(
    Modifier.heightIn(min = if (strong) 50.dp else 44.dp).clip(RoundedCornerShape(16.dp)).background(if (strong) ink.copy(alpha = if (enabled) 0.18f else 0.07f) else Color.Transparent)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
    contentAlignment = Alignment.Center,
) { Text(label, color = ink.copy(alpha = if (enabled) 1f else 0.4f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter) }

@Composable
private fun TaskRow(t: Task, onTick: () -> Unit, onOpen: () -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).clip(RoundedCornerShape(14.dp)), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(48.dp).clip(CircleShape).toggleable(t.done, role = Role.Checkbox, onValueChange = { onTick() }), contentAlignment = Alignment.Center) {
        val ink = if (t.done) Color(Ink.DONE) else Ui.accent
        Canvas(Modifier.size(23.dp)) {
            drawCircle(ink.copy(alpha = if (t.done) 0.24f else 0.10f))
            if (!t.done) drawCircle(ink.copy(alpha = 0.85f), radius = size.minDimension / 2 - 1.dp.toPx(), style = Stroke(1.8.dp.toPx()))
            else {
                val s = size.width
                drawLine(ink, Offset(s * 0.28f, s * 0.52f), Offset(s * 0.44f, s * 0.68f), 2.2.dp.toPx(), StrokeCap.Round)
                drawLine(ink, Offset(s * 0.44f, s * 0.68f), Offset(s * 0.73f, s * 0.34f), 2.2.dp.toPx(), StrokeCap.Round)
            }
        }
    }
    Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = if (t.done) "Put back" else "Change", onClick = onOpen).padding(horizontal = 6.dp, vertical = 9.dp), contentAlignment = Alignment.CenterStart) {
        Text(t.text, color = if (t.done) Ui.text2 else Ui.text, fontSize = 15.5.sp, lineHeight = 21.sp, fontFamily = Ui.inter, textDecoration = if (t.done) TextDecoration.LineThrough else null, textAlign = TextAlign.Start)
    }
}

@Composable
private fun Editor(t: Task, onSave: (String) -> Unit, onTop: () -> Unit, onDelete: () -> Unit) {
    var text by rememberSaveable(t.id, stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(t.text, TextRange(t.text.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(t.id) { delay(150); focus.requestFocus() }
    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Field(text, { text = it }, "What is it?", focus, Modifier.fillMaxWidth(), onDone = { onSave(text.text) })
        Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
            TextAction("Delete", ink = Color(0xFFF0848B), onClick = onDelete)
            Spacer(Modifier.weight(1f))
            TextAction("Move to top", onClick = onTop)
            TextAction("Save", onClick = { onSave(text.text) })
        }
    }
}
