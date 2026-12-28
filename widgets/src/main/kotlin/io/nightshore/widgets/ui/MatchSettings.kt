package io.nightshore.widgets.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.nightshore.widgets.data.Badges
import io.nightshore.widgets.data.Fav
import io.nightshore.widgets.data.FootballNews
import io.nightshore.widgets.data.Group
import io.nightshore.widgets.data.Taste
import io.nightshore.widgets.data.TeamDirectory
import io.nightshore.widgets.render.MatchRender
import io.nightshore.widgets.widget.Refresher
import kotlinx.coroutines.launch

/** What the Matches widget and list show: VIP, favourite teams and competitions. */
@Composable
internal fun MatchSettings(rev: Int, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    val taste = remember(rev) { Taste.load(ctx) }
    var pickTeams by remember { mutableStateOf(false) }
    var pickGroups by remember { mutableStateOf(false) }

    // Outlives this screen, so leaving straight after a change does not lose the download it needs.
    fun changed(refetch: Boolean) {
        onChanged()
        Refresher.scope.launch { Refresher.matchesChanged(ctx.applicationContext, refetch); onChanged() }
    }

    if (taste.vipMatters) ToggleRow("VIP", "Only the big international leagues and tournaments. Hides your favourites and regional competitions. Also on the widget.", taste.vip) {
        Taste.setVip(ctx, it)
        changed(refetch = false)
    }

    Label("Favourite teams")
    if (taste.teams.isEmpty()) Text("None yet. With VIP off, their matches always show, whatever the competition.", color = Ui.text2, fontSize = 12.sp, fontFamily = Ui.inter)
    else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        taste.teams.forEach { t ->
            FavChip(t) {
                Taste.setTeams(ctx, taste.teams.filter { it.id != t.id })
                changed(refetch = false)
            }
        }
    }
    SecondaryPill(if (taste.teams.isEmpty()) "Choose teams" else "Change teams") { pickTeams = true }

    Label("Competitions")
    Text("${taste.groups.size} of ${Group.entries.size} on", color = Ui.text2, fontSize = 12.sp, fontFamily = Ui.inter)
    SecondaryPill("Choose competitions") { pickGroups = true }

    var news by remember(rev) { mutableStateOf(FootballNews.onWidget(ctx)) }
    ToggleRow("Football news", "Big stories on the widget, in the room today\u2019s matches leave free.", news) {
        news = it
        FootballNews.setOnWidget(ctx, it)
        Refresher.scope.launch {
            if (it) runCatching { FootballNews.refresh(ctx.applicationContext, maxAge = 2 * 3_600_000L) }
            changed(refetch = false)
        }
    }

    if (pickTeams) TeamPicker(taste.teams) { chosen ->
        pickTeams = false
        val before = taste.teams.map { it.id }.toSet()
        if (chosen.map { it.id }.toSet() != before) {
            Taste.setTeams(ctx, chosen)
            changed(refetch = chosen.any { it.id !in before })
        }
    }
    if (pickGroups) GroupPicker(taste.groups) { chosen ->
        pickGroups = false
        if (chosen != taste.groups) {
            Taste.setGroups(ctx, chosen)
            changed(refetch = (chosen - taste.groups).isNotEmpty())
        }
    }
}

@Composable
private fun FavChip(t: Fav, onRemove: () -> Unit) {
    Row(
        Modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(50))
            .background(Ui.accent.copy(alpha = 0.12f))
            .border(1.dp, Ui.accent.copy(alpha = 0.35f), RoundedCornerShape(50))
            .clickable(role = Role.Button, onClickLabel = "Remove", onClick = onRemove)
            .semantics { contentDescription = "${t.name}, favourite" }
            .padding(start = 10.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Crest(t, 22)
        Spacer(Modifier.width(8.dp))
        Text(t.short, color = Ui.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, fontFamily = Ui.inter)
        Spacer(Modifier.width(8.dp))
        Text("\u00D7", color = Ui.text2, fontSize = 16.sp, fontFamily = Ui.inter)
    }
}

/** The team's badge, fetched the first time it scrolls into view, or its initials. */
@Composable
private fun Crest(t: Fav, size: Int) {
    val ctx = LocalContext.current
    val badge by produceState<ImageBitmap?>(null, t.id) {
        val side = t.side()
        value = (Badges.get(ctx, side) ?: run { Badges.ensure(ctx, listOf(side)); Badges.get(ctx, side) })?.asImageBitmap()
    }
    Box(Modifier.size(size.dp), contentAlignment = Alignment.Center) {
        badge?.let { Image(it, contentDescription = null, modifier = Modifier.size(size.dp)) } ?: Box(
            Modifier.size(size.dp).clip(CircleShape).background(Ui.accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center,
        ) { Text(MatchRender.initials(t.short), color = Ui.accent, fontSize = (size * 0.38f).sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter) }
    }
}

@Composable
private fun PickerDialog(title: String, onDone: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDone, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxWidth(0.92f)
                .fillMaxHeight(0.82f)
                .clip(RoundedCornerShape(26.dp))
                .background(Ui.sheet)
                .border(1.dp, Ui.border, RoundedCornerShape(26.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = Ui.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter, modifier = Modifier.weight(1f))
                HeaderAction("Done", onClick = onDone)
            }
            content()
        }
    }
}

@Composable
private fun CheckRow(checked: Boolean, onChange: (Boolean) -> Unit, content: @Composable () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (checked) Ui.accent.copy(alpha = 0.10f) else Color.Transparent)
            .toggleable(checked, role = Role.Checkbox, onValueChange = onChange)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) { content() }
        Checkbox(checked, onCheckedChange = null, colors = CheckboxDefaults.colors(checkedColor = Ui.accent, uncheckedColor = Ui.text2, checkmarkColor = Ui.night))
    }
}

/** Closing it, however that happens, keeps what was ticked. */
@Composable
private fun TeamPicker(current: List<Fav>, onDone: (List<Fav>) -> Unit) {
    val ctx = LocalContext.current
    var chosen by remember { mutableStateOf(current) }
    var search by remember { mutableStateOf("") }
    var all by remember { mutableStateOf<List<Fav>?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) { all = null; all = TeamDirectory.load(ctx) }
    val found = remember(all, search) { TeamDirectory.search(all.orEmpty(), search) }
    val list = rememberLazyListState()
    LaunchedEffect(search) { list.scrollToItem(0) }

    PickerDialog(if (chosen.isEmpty()) "Favourite teams" else "Favourite teams (${chosen.size})", onDone = { onDone(chosen) }) {
        OutlinedTextField(
            value = search, onValueChange = { search = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Search a club, country or league", fontFamily = Ui.inter, color = Ui.text2) },
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Ui.text, unfocusedTextColor = Ui.text, focusedBorderColor = Ui.accent, unfocusedBorderColor = Ui.border, cursorColor = Ui.accent,
            ),
            shape = RoundedCornerShape(14.dp),
        )
        when {
            all == null -> Text("Loading teams\u2026", color = Ui.text2, fontSize = 13.sp, fontFamily = Ui.inter)
            all!!.isEmpty() -> {
                Text("Couldn\u2019t load the teams. Check your connection.", color = Ui.cream, fontSize = 13.sp, fontFamily = Ui.inter)
                SecondaryPill("Try again") { attempt++ }
            }
            found.isEmpty() -> Text("No team by that name.", color = Ui.text2, fontSize = 13.sp, fontFamily = Ui.inter)
            else -> LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(found, key = { it.id }) { t ->
                    CheckRow(chosen.any { it.id == t.id }, { on -> chosen = if (on) chosen + t else chosen.filter { it.id != t.id } }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Crest(t, 28)
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(t.name, color = Ui.text, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, fontFamily = Ui.inter, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(TeamDirectory.label(t.group), color = Ui.text2, fontSize = 12.sp, fontFamily = Ui.inter)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupPicker(current: Set<Group>, onDone: (Set<Group>) -> Unit) {
    var chosen by remember { mutableStateOf(current) }
    PickerDialog("Competitions", onDone = { onDone(chosen) }) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            for (niche in listOf(false, true)) {
                Text(
                    if (niche) "Regional \u00B7 hidden by VIP" else "Worldwide", color = Ui.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter,
                    modifier = Modifier.padding(start = 10.dp, top = if (niche) 14.dp else 2.dp, bottom = 4.dp),
                )
                Group.entries.filter { it.niche == niche }.forEach { g ->
                    CheckRow(g in chosen, { on -> chosen = if (on) chosen + g else chosen - g }) {
                        Text(g.label, color = Ui.text, fontSize = 14.sp, fontFamily = Ui.inter)
                    }
                }
            }
            Text(
                "With VIP off, your favourite teams show in every competition, even one that is off here.", color = Ui.text2, fontSize = 12.sp, lineHeight = 17.sp,
                fontFamily = Ui.inter, modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
            )
        }
    }
}
