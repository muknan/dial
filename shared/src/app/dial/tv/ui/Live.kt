package app.dial.tv.ui

import androidx.compose.runtime.withFrameNanos
import app.dial.tv.device.Scroller
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dial.tv.core.Channel
import app.dial.tv.core.Quality
import app.dial.tv.data.Programme
import app.dial.tv.player.Status
import kotlinx.coroutines.delay

/** Catches one arrow so a column can decide itself where focus goes next. */
fun Modifier.onArrow(k: Key, act: () -> Boolean) = onPreviewKeyEvent { e -> e.type == KeyEventType.KeyDown && e.key == k && act() }

suspend fun LazyListState.show(i: Int) { if (i >= 0 && layoutInfo.visibleItemsInfo.none { it.index == i }) scrollToItem((i - 3).coerceAtLeast(0)) }

@Composable
fun LivePage() {
    val ui = LocalUi.current; val lib = ui.lib; val refocus = LocalRefocus.current
    val groups = remember(lib.channels, lib.hidden, lib.recents.isEmpty(), lib.prefs.places, lib.chosen) { ui.groups() }
    if (groups.none { it.id == ui.group }) ui.group = ui.firstGroup()
    val group = ui.group
    val channels = remember(group, lib.channels, lib.hidden, if (group == "fav") lib.favs else if (group.startsWith("pack:")) lib.packs else null) { ui.channelsIn(group) }
    // When the channel you were on leaves the list (hidden, no longer a favourite), its neighbour takes over.
    val at = remember(group) { intArrayOf(0) }
    val found = channels.indexOfFirst { it.key == ui.channelIn[group] }
    if (found >= 0) at[0] = found
    val target = channels.getOrNull(if (found >= 0) found else at[0].coerceAtMost(channels.lastIndex))?.key
    val current = channels.firstOrNull { it.key == target }

    val groupFocus = remember { FocusRequester() }; val rowFocus = remember { FocusRequester() }
    val groupList = rememberLazyListState(); val rows = rememberLazyListState()
    var touched by remember { mutableStateOf(group) }

    LaunchedEffect(Unit) { if (lib.prefs.startOnLastChannel && ui.play.item == null && !ui.inChannels) lib.byKey[lib.prefs.lastChannel]?.let { c -> c.key.let { k -> groups.firstOrNull { g -> g.id == "recent" }?.let { ui.group = it.id; ui.channelIn[it.id] = k; ui.inChannels = true } } } }
    LaunchedEffect(ui.inChannels, refocus) {
        if (ui.panel != null) return@LaunchedEffect
        if (ui.inChannels && channels.isEmpty()) { ui.inChannels = false; return@LaunchedEffect }
        // The rows learn which of them is chosen a frame after the page does, and a click changes both at once.
        if (ui.inChannels) { if (Pointing.on) withFrameNanos { }; rows.show(channels.indexOfFirst { it.key == target }); rowFocus.grab() }
        else { groupList.show(groups.indexOfFirst { it.id == ui.group }); groupFocus.grab() }
    }
    // Moving through categories updates the list once you pause on one, not for every step in between.
    LaunchedEffect(touched) { delay(140); if (touched != ui.group) ui.group = touched }
    LaunchedEffect(group) { if (group == "topic:EVENTS") lib.freshenEvents(); rows.scrollToItem((channels.indexOfFirst { it.key == target } - 3).coerceAtLeast(0)) }
    LaunchedEffect(current?.key, ui.inChannels, ui.awake) {
        val c = current ?: return@LaunchedEffect
        if (!ui.inChannels) return@LaunchedEffect
        delay(350); lib.fillGuide(c)
        delay(350); if (lib.prefs.preview) ui.play.live(c)
    }
    LeaveEffect { ui.preview = null }

    val tight = lib.prefs.largeText // bigger letters, so the sides give the channel names some room
    Row(Modifier.fillMaxSize().padding(start = 8.dp, end = edgeX)) {
        Pivoted(.35f) {
            LazyColumn(Modifier.width(if (tight) 160.dp else 176.dp).fillMaxHeight().onArrow(Key.DirectionRight) { if (channels.isNotEmpty()) { ui.group = touched; ui.inChannels = true }; true }.focusGroup(), groupList,
                contentPadding = PaddingValues(top = edgeY, bottom = edgeY), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                itemsIndexed(groups, { _, g -> g.id }) { i, g ->
                    Column {
                        if (g.section.isNotEmpty() && groups.getOrNull(i - 1)?.section != g.section) Txt(g.section, Modifier.padding(start = 12.dp, top = 18.dp, bottom = 6.dp), Type.small, Ink.faint)
                        val here = g.id == group
                        Pressable({ ui.group = g.id; if (ui.channelsIn(g.id).isNotEmpty()) ui.inChannels = !Pointing.on else if (g.id == "fav") ui.open(Page.Favourites) else ui.say("Nothing here yet.") }, Modifier.fillMaxWidth().height(38.dp), rest = if (here && (ui.inChannels || Pointing.on)) Ink.raised else Color.Transparent,
                            focus = if (here) groupFocus else null, chosen = here, onFocus = { if (it) touched = g.id }) { focused ->
                            Txt(g.label, Modifier.align(Alignment.CenterStart).padding(horizontal = 12.dp), Type.item, if (focused) Ink.page else if (here) Ink.text else Ink.soft)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f).fillMaxHeight().onArrow(Key.DirectionLeft) { ui.inChannels = false; true }.onArrow(Key.DirectionRight) { true }) {
            if (channels.isEmpty()) Box(Modifier.padding(top = 70.dp, start = 12.dp)) {
                if (group == "fav") Empty("No favourites yet", (if (byRemote) "Press OK to pick" else "Pick") + " the channels you watch most. They'll be here and first on Home. You can also ${Say.hold("any channel")}.", action = if (byRemote) null else ({ Btn("Pick your channels", { ui.open(Page.Favourites) }, icon = Icons2.Star, main = true) })) else Empty("Nothing here right now", "Pick another category on the left.")
            } else Pivoted(.35f) {
                Scroller(rows)
                LazyColumn(Modifier.fillMaxSize().focusGroup(), rows, contentPadding = PaddingValues(top = edgeY, bottom = edgeY), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    itemsIndexed(channels, { _, c -> c.key }) { _, c ->
                        ChannelRow(c, if (c.key == target) rowFocus else null, playing = ui.play.channel?.key == c.key && !ui.nothingPlaying, onFocus = { ui.channelIn[group] = c.key; if (!ui.inChannels) ui.inChannels = true },
                            onLong = { ui.channelMenu(c, group) }, here = c.key == target && ui.inChannels) {
                            // With a mouse the first click plays it in the corner and the next one fills the screen.
                            if (Pointing.on && lib.prefs.preview && ui.play.channel?.key != c.key) ui.play.live(c) else ui.watch(c, channels)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.width(if (byMouse) 30.dp else 20.dp))
        // Browsing other lists with the mouse leaves what's playing, and its story, where they are.
        val shown = if (Pointing.on && !ui.inChannels) ui.play.channel ?: current else current
        Side(shown, { shown?.let { ui.watch(it, channels.takeIf { l -> it in l }.orEmpty()) } }, Modifier.width(if (tight) 240.dp else 286.dp).fillMaxHeight().padding(top = edgeY, bottom = edgeY))
    }
}

/** A channel in any list: number, logo, name, and what's on with how far along it is. */
@Composable
fun ChannelRow(c: Channel, focus: FocusRequester?, playing: Boolean = false, onFocus: () -> Unit = {}, onLong: (() -> Unit)? = null, here: Boolean = false, onClick: () -> Unit) {
    val lib = LocalUi.current.lib
    val now = lib.nowOn(c)
    Pressable(onClick, Modifier.fillMaxWidth().height(58.dp), onLong, rest = if (here && Pointing.on) Ink.raised else Color.Transparent, focus = focus, label = facts("${c.number}".takeIf { c.number > 0 }, c.name, now?.title), onFocus = { if (it) onFocus() }) { focused ->
        Row(Modifier.fillMaxSize().padding(start = 4.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(38.dp), Alignment.Center) { if (playing) Glyph(Icons2.Play, size = 17.dp, tint = Ink.live) else if (c.number > 0) Txt("${c.number}", style = Type.number, color = if (focused) Color(0xFF4A4D55) else Ink.faint, size = 12.sp) }
            Logo(c.logo, c.mark, Modifier.size(60.dp, 36.dp), focused)
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Txt(c.shown, Modifier.weight(1f, fill = false), Type.item, lines = if (now == null && !c.isEvent) 2 else 1)
                    if (lib.isFav(c)) Glyph(Icons2.Star, size = 13.dp, tint = LocalSoft.current)
                }
                if (c.isEvent) { val u = c.under(lib.now); if (u.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { if (c.liveAt(lib.now)) Dot(size = 6.dp); Soft(u) } }
                else if (now != null) { Soft(now.title); Line(through(now.start, now.stop, lib.now), Modifier.padding(top = 4.dp).fillMaxWidth(), 2.5.dp) }
            }
        }
    }
}

/** The right side of Live TV: the moving picture, and the story around it. */
@Composable
private fun Side(c: Channel?, open: () -> Unit, modifier: Modifier) {
    val ui = LocalUi.current; val lib = ui.lib; val play = ui.play
    Column(modifier) {
        StatusLine(Modifier.align(Alignment.End))
        Spacer(Modifier.height(8.dp))
        val mine = c != null && play.channel?.key == c.key
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9).onGloballyPositioned { ui.preview = it.boundsInRoot() }.then(if (byRemote) Modifier else Modifier.press(onClick = open)), Alignment.Center) {
            val showing = play.item != null && play.status in setOf(Status.PLAYING, Status.WAITING) && (mine || !ui.inChannels)
            if (!showing && c != null) Box(Modifier.fillMaxSize().background(Ink.sheet), Alignment.Center) {
                Logo(c.logo, c.mark, Modifier.size(120.dp, 68.dp), size = 18.sp)
                Box(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
                    when {
                        mine && play.status == Status.FAILED -> Txt(play.problem.orEmpty(), style = Type.small, color = Ink.soft, lines = 3)
                        mine && play.status == Status.OPENING -> Busy("Opening…")
                        !lib.prefs.preview || !byRemote && !mine -> Txt("${Say.press} to watch", style = Type.small, color = Ink.faint)
                    }
                }
            }
            if (showing && !byRemote) Glyph(Icons2.Wide, Modifier.align(Alignment.BottomEnd).padding(8.dp).clip(RoundedCornerShape(7.dp)).background(Color(0xB3000000)).padding(5.dp), tint = Ink.paper)
        }
        if (c == null) return@Column
        Spacer(Modifier.height(16.dp))
        Txt(c.shown, style = Type.heading, lines = 2)
        val height = if (mine && play.height > 0) play.height else lib.ranked(c)[0].height
        Txt(facts(if (c.isEvent) c.under(lib.now) else null, Quality.label(height), if (c.sources.size > 1) "${c.sources.size} streams" else null, if (LocalUi.current.lib.replayDays(c) > 0) "Catch-up" else null), Modifier.padding(top = 2.dp), Type.small, Ink.faint)
        val version = lib.guideVersion
        val list by produceState(emptyList<Programme>(), c.key, version) { value = lib.day(c, lib.clock(), lib.clock() + 8 * 3600_000L) }
        val now = list.firstOrNull { lib.now in it.start until it.stop && it.epgId == lib.epg(c) }
        Spacer(Modifier.height(14.dp))
        if (now != null) {
            val cover = coverOf(c, now); val about = now.about.ifEmpty { cover.title?.plot.orEmpty() }
            Row(horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                if (!cover.empty) Art(cover.poster, now.title, Modifier.size(66.dp, 99.dp).clip(RoundedCornerShape(7.dp)), titled = false)
                Column(Modifier.weight(1f)) {
                    Txt(now.title, style = Type.item, lines = 2)
                    if (now.episode.isNotEmpty()) Txt(now.episode, Modifier.padding(top = 2.dp), Type.small, Ink.soft)
                    Txt(span(now.start, now.stop), Modifier.padding(top = 5.dp), Type.number, Ink.soft, size = 12.5.sp)
                    Line(through(now.start, now.stop, lib.now), Modifier.padding(top = 7.dp).fillMaxWidth())
                }
            }
            if (about.isNotEmpty()) Txt(about, Modifier.padding(top = 9.dp), Type.small, Ink.soft, lines = 3)
        } else if (!c.isEvent) Txt("No guide information for this channel.", style = Type.small, color = Ink.faint, lines = 2)
        val later = list.filter { it.start > lib.now && it.epgId == lib.epg(c) }.take(3)
        Whole(Modifier.weight(1f)) {
            if (later.isNotEmpty()) Spacer(Modifier.height(14.dp))
            for (p in later) Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) { Txt(clock(p.start), Modifier.width(66.dp), Type.number, Ink.faint, size = 12.5.sp); Txt(p.title, style = Type.small, color = Ink.soft) }
        }
        val hint by remember { derivedStateOf { ui.inChannels } }
        if (hint) Txt(if (byRemote) "Hold OK for more" else "Click the picture for full screen. ${Say.more("a channel")} for more.", style = Type.small, color = Ink.faint, weight = FontWeight.Normal, lines = 2)
    }
}
