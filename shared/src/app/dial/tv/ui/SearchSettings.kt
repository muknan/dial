package app.dial.tv.ui

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.foundation.text.BasicTextField
import app.dial.tv.device.Scroller
import app.dial.tv.device.Device
import app.dial.tv.device.OnBack
import app.dial.tv.device.Press
import app.dial.tv.device.press
import app.dial.tv.device.rememberVoice
import app.dial.tv.device.typed
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.dial.tv.core.Channel
import app.dial.tv.core.Places
import app.dial.tv.core.Region
import app.dial.tv.data.Kind
import app.dial.tv.data.Match
import app.dial.tv.data.Title
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class Results(val channels: List<Channel>, val on: List<Match>, val movies: List<Title>, val shows: List<Title>) {
    private val rows = listOf("ch" to channels.map { it.key }, "on" to on.indices.map { "$it" }, "mv" to movies.map { it.key }, "sh" to shows.map { it.key }).filter { it.second.isNotEmpty() }
    val none get() = rows.isEmpty()
    /** The row and place of an answer like "ch/cbc", or null when it isn't there any more. */
    fun place(id: String?): Pair<Int, Int>? {
        val kind = id?.substringBefore('/') ?: return null
        val row = rows.indexOfFirst { it.first == kind }.takeIf { it >= 0 } ?: return null
        return rows[row].second.indexOf(id.substringAfter('/')).takeIf { it >= 0 }?.let { row to it }
    }
}

/** Letters on the left, answers on the right as you type: channels, what's on, movies and shows together. */
@Composable
fun SearchPage() {
    val ui = LocalUi.current; val lib = ui.lib; val refocus = LocalRefocus.current
    val first = remember { FocusRequester() }; val answers = remember { FocusRequester() }; val back = remember { FocusRequester() }
    var found by ui::found; var asked by ui::asked
    // The answer the viewer was last on; going back to the letters forgets it.
    var at by remember { mutableStateOf(ui.spot["search"]) }
    fun on(id: String?) { at = id; if (id == null) ui.spot.remove("search") else ui.spot["search"] = id }
    val query = ui.query
    LaunchedEffect(query, lib.channels, lib.titlesVersion) {
        val q = query.trim()
        if (q.length < 2) { found = null; return@LaunchedEffect }
        delay(220)
        found = withContext(Dispatchers.Default) { Results(lib.findChannels(q), lib.matches(q).filter { it.programme != null }.take(20), lib.db.findTitles(Kind.MOVIE, q, 30), lib.db.findTitles(Kind.SHOW, q, 30)) }; asked = q
    }
    LaunchedEffect(refocus) { if (ui.panel == null) { if (query.trim() == asked && found?.place(at) != null) back.grab() else first.grab() } }
    val speak = rememberVoice("Say a channel, team, movie or show") { ui.query = it }

    val follow: @Composable () -> Unit = {
        if (query.trim().length >= 3) {
            val w = query.trim(); val on = lib.follows.any { it.equals(w, true) }
            Btn(if (on) "Following" else "Follow “${w.take(14)}${if (w.length > 14) "…" else ""}”", { val name = lib.follows.firstOrNull { it.equals(w, true) } ?: w.split(' ').joinToString(" ") { it.replaceFirstChar(Char::uppercase) }; lib.follow(name, !on); ui.say(if (on) "$name is no longer on Home." else "$name now has its own row on Home.") }, Modifier.onArrow(Key.DirectionRight) { runCatching { answers.requestFocus() }; true }, icon = if (on) Icons2.Star else Icons2.StarOff, on = on)
            Txt("Puts its games and episodes on Home.", if (byRemote) Modifier.padding(top = 7.dp, start = 2.dp) else Modifier, Type.small, Ink.faint)
        }
    }
    val results: @Composable () -> Unit = {
        val r = found
        when {
            r == null -> Ideas()
            r.none -> Empty("Nothing found for “$asked”", "Check the spelling, or try fewer letters.", Modifier.padding(top = 4.dp, start = 6.dp))
            else -> Answers(r, asked, at, back, ::on)
        }
    }
    if (!byRemote) {
        Column(Modifier.fillMaxSize().padding(start = 14.dp, top = edgeY)) {
            Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = edgeX), Arrangement.SpaceBetween, Alignment.CenterVertically) { Txt("Search", style = Type.display); StatusLine() }
            Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = edgeX, top = 12.dp, bottom = 10.dp).height(44.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                SearchBox(first, Modifier.width(420.dp)); follow()
            }
            Box(Modifier.weight(1f).fillMaxWidth()) { results() }
        }
        return
    }

    Row(Modifier.fillMaxSize().padding(start = 20.dp, top = edgeY).onPreviewKeyEvent { e ->
        // A real keyboard or a phone remote types straight into the search.
        val c = e.typed
        if (e.type == KeyEventType.KeyDown && (c.isLetterOrDigit())) { ui.query += c; true } else if (e.type == KeyEventType.KeyDown && e.press == Press.ERASE) { ui.query = ui.query.dropLast(1); true } else false
    }) {
        Column(Modifier.width(248.dp).onFocusChanged { if (it.hasFocus) on(null) }.focusGroup()) {
            Box(Modifier.fillMaxWidth().height(44.dp).clip(round).background(Ink.sheet).padding(horizontal = 14.dp), Alignment.CenterStart) { Txt(query.ifEmpty { "Channel, team, movie or show" }, style = Type.item, color = if (query.isEmpty()) Ink.faint else Ink.text) }
            Spacer(Modifier.height(12.dp))
            if (speak != null) { Btn("Speak", { runCatching { speak() }.onFailure { ui.say("Voice search isn't available on this ${Device.kind}.") } }, icon = Icons2.Mic); Spacer(Modifier.height(10.dp)) }
            Keys(first, { ui.query += it }, { ui.query = ui.query.dropLast(1) }, { ui.query = "" })
            Spacer(Modifier.height(14.dp))
            follow()
        }
        Spacer(Modifier.width(28.dp))
        Box(Modifier.weight(1f).fillMaxHeight().focusRequester(answers).focusGroup()) {
            results()
        }
    }
}

@Composable
private fun Answers(r: Results, asked: String, at: String?, back: FocusRequester, on: (String) -> Unit) {
    val ui = LocalUi.current
    // New answers start at the best match; coming back starts at the one that was opened.
    val (row, place) = r.place(at) ?: (0 to 0)
    fun start(kind: String) = if (at?.startsWith("$kind/") == true) place else 0
    fun focus(id: String) = if (id == at) back else null
    LazyColumn(Modifier.fillMaxSize(), remember(asked) { LazyListState(row) }, contentPadding = PaddingValues(bottom = 50.dp)) {
        if (r.channels.isNotEmpty()) { item("ch") { Row1("Channels", asked, start("ch")) { itemsIndexed(r.channels, { _, c -> c.key }) { _, c -> NowCard(c, ui.lib.nowOn(c), focus("ch/${c.key}"), { on("ch/${c.key}") }, lead = false) { ui.watch(c, r.channels) } } } } }
        if (r.on.isNotEmpty()) item("on") { Row1("On TV", asked, start("on")) { itemsIndexed(r.on, { i, _ -> i }) { i, m ->
            NowCard(m.channel, m.programme, focus("on/$i"), { on("on/$i") }) { ui.programme(m.channel, m.programme!!, listOf(m.channel)) }
        } } }
        if (r.movies.isNotEmpty()) item("mv") { Row1("Movies", asked, start("mv")) { itemsIndexed(r.movies, { _, t -> t.key }) { _, t -> Poster(t, focus("mv/${t.key}"), { on("mv/${t.key}") }) } } }
        if (r.shows.isNotEmpty()) item("sh") { Row1("Shows", asked, start("sh")) { itemsIndexed(r.shows, { _, t -> t.key }) { _, t -> Poster(t, focus("sh/${t.key}"), { on("sh/${t.key}") }) } } }
    }
}

/** A box to type in, for devices with a real keyboard or one on the glass. */
@Composable
private fun SearchBox(focus: FocusRequester, modifier: Modifier) {
    val ui = LocalUi.current; val manager = LocalFocusManager.current
    var box by remember { mutableStateOf(TextFieldValue(ui.query, TextRange(ui.query.length))) }
    if (box.text != ui.query) box = TextFieldValue(ui.query, TextRange(ui.query.length))
    BasicTextField(box, { box = it; ui.query = it.text }, modifier.focusRequester(focus).onArrow(Key.DirectionDown) { manager.moveFocus(FocusDirection.Down) }.semantics { contentDescription = "Search" },
        textStyle = Type.item.copy(color = Ink.text), singleLine = true, cursorBrush = SolidColor(Ink.live)) { inner ->
        Row(Modifier.fillMaxWidth().height(44.dp).clip(round).background(Ink.raised).padding(start = 14.dp, end = 3.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Glyph(Icons2.Search, tint = Ink.soft)
            Box(Modifier.weight(1f)) { if (box.text.isEmpty()) Txt("Channel, team, movie or show", style = Type.item, color = Ink.faint); inner() }
            if (box.text.isNotEmpty()) Round(Icons2.Close, "Clear") { ui.query = ""; runCatching { focus.requestFocus() } }
        }
    }
}

/** Before anything is typed: what search can find, and a few good places to start. */
@Composable
private fun Ideas() {
    val ui = LocalUi.current; val lib = ui.lib
    val on = lib.onNow?.let { o -> (o.picks + o.movies).filter { it.programme != null && lib.now < it.programme.stop }.distinctBy { it.channel.key }.take(10) }.orEmpty()
    var movies by remember { mutableStateOf<List<Title>>(emptyList()) }
    LaunchedEffect(lib.titlesVersion) { movies = withContext(Dispatchers.IO) { newest(ui, Kind.MOVIE) } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 50.dp)) {
        item("say") { Txt("Find a channel, a team, a movie or a show. Two letters are enough to start.", Modifier.padding(start = 6.dp, top = 12.dp, bottom = 10.dp), Type.body, Ink.soft, lines = 2) }
        if (on.isNotEmpty()) item("on") { Row1("On now") { itemsIndexed(on, { _, x -> x.channel.key }) { _, x -> NowCard(x.channel, x.programme, null, {}) { ui.watch(x.channel, on.map { it.channel }) } } } }
        if (movies.isNotEmpty()) item("mv") { Row1("New movies") { itemsIndexed(movies, { _, t -> t.key }) { _, t -> Poster(t, null, {}) } } }
    }
}

@Composable
private fun Row1(title: String, fresh: String = "", start: Int = 0, items: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) = Column {
    val lead = with(LocalDensity.current) { 6.dp.toPx() }
    Txt(title, Modifier.padding(start = 6.dp, top = 6.dp, bottom = 11.dp), Type.heading)
    Pivoted(0f, lead) { SideRow(Modifier.fillMaxWidth().focusGroup(), remember(fresh) { LazyListState(start) }, contentPadding = PaddingValues(start = 6.dp, end = edgeX, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), content = items) }
}

@Composable
private fun Keys(first: FocusRequester, type: (String) -> Unit, delete: () -> Unit, clear: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (line in listOf("abcdef", "ghijkl", "mnopqr", "stuvwx", "yz1234", "567890")) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (c in line) Pressable({ type("$c") }, Modifier.size(38.dp, 36.dp), rest = Ink.sheet, focus = if (c == 'a') first else null, label = "$c") { Txt("$c", Modifier.align(Alignment.Center), Type.item) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Pressable({ type(" ") }, Modifier.size(80.dp, 36.dp), rest = Ink.sheet, label = "Space") { Glyph(Icons2.Space, Modifier.align(Alignment.Center)) }
            Pressable(delete, Modifier.size(80.dp, 36.dp), onLong = clear, rest = Ink.sheet, label = "Delete") { Glyph(Icons2.Delete, Modifier.align(Alignment.Center)) }
            Pressable(clear, Modifier.size(80.dp, 36.dp), rest = Ink.sheet) { Txt("Clear", Modifier.align(Alignment.Center), Type.small) }
        }
    }
}

// ---- Settings ----

private class Setting(val id: String, val label: String, val value: String = "", val about: String = "", val section: String = "", val act: () -> Unit)

@Composable
fun SettingsPage() {
    val ui = LocalUi.current; val lib = ui.lib; val p = lib.prefs; val refocus = LocalRefocus.current
    var countries by remember { mutableStateOf(false) }
    if (countries) { Countries(first = false, cancel = { countries = false }) { countries = false; ui.say("Your channels are sorted again.") }; OnBack { countries = false }; return }
    fun onOff(b: Boolean) = if (b) "On" else "Off"
    fun <T> pick(title: String, say: String, options: List<Pair<T, String>>, now: T, set: (T) -> Unit) = ui.ask(Panel(title, say, options.map { (v, l) -> Choice(l, chosen = v == now) { set(v) } }))
    fun resort(then: () -> Unit) { then(); lib.refreshInBackground() }

    val all = buildList {
        add(Setting("countries", "Countries", p.places.joinToString(", ") { if (it == Places.ANY) "Everything else" else Places.named(it) }, "Only these show up, in this order.", "Channels") { countries = true })
        add(Setting("pick", "Pick your channels", facts(if (lib.chosen.isEmpty()) null else count(lib.chosen.size, "list"), if (lib.favs.isEmpty()) null else count(lib.favs.size, "favourite")).ifEmpty { "None yet" }, "Ready-made lists such as Sports and Movies, and your favourites.") { ui.open(Page.Favourites) })
        add(Setting("region", "Your part of Canada", p.region?.label ?: "Not set", "Puts your local stations and regional sports first.") { pick("Your part of Canada", "Local stations and regional sports feeds from here come first.", Region.entries.map { it to it.label } + (null to "Not set"), p.region) { r -> resort { p.region = r } } })
        add(Setting("hidden", "Hidden channels", if (lib.hidden.isEmpty()) "None" else count(lib.hidden.size, "channel"), "Pick one to bring it back.") {
            if (lib.hidden.isEmpty()) ui.say("No channels are hidden. ${Say.more("a channel")} to hide it.")
            else ui.ask(Panel("Hidden channels", "Pick one to bring it back.", listOf(Choice("Bring all back") { lib.unhideAll(); ui.say("All channels are back.") }) + lib.hidden.mapNotNull(lib.byKey::get).map { c -> Choice(c.name, Places.named(c.place)) { lib.hide(c.key, false); ui.say("${c.name} is back.") } }, start = 0))
        })
        add(Setting("following", "Following", if (lib.follows.isEmpty()) "Nothing yet" else lib.follows.joinToString(", "), "Teams and shows with their own row on Home.") {
            if (lib.follows.isEmpty()) ui.go(Tab.SEARCH) else ui.ask(Panel("Following", "Pick one to stop following it. Add more from Search.", lib.follows.map { w -> Choice(w) { lib.follow(w, false); ui.say("$w is no longer on Home.") } }, start = 0))
        })
        add(Setting("quality", "Best quality to use", if (p.maxHeight == 0) "Best available" else app.dial.tv.core.Quality.label(p.maxHeight), "Choose a lower one if your internet is slow.", "Picture and sound") { pick("Best quality to use", "Choose a lower one if channels stop to load.", listOf(0 to "Best available", 1080 to "Full HD", 720 to "HD", 480 to "SD"), p.maxHeight) { p.maxHeight = it } })
        add(Setting("preview", "Corner preview", onOff(p.preview), "Plays the channel you're on while you browse.") { p.preview = !p.preview; if (!p.preview && !ui.play.fullScreen) ui.play.stop() })
        if (p.preview) add(Setting("previewSound", "Preview sound", onOff(p.previewSound)) { p.previewSound = !p.previewSound })
        add(Setting("captions", "Captions", onOff(p.captions), "Turned on whenever a channel or movie has them.") { p.captions = !p.captions })
        add(Setting("auto", "Play the next episode", onOff(p.autoNext)) { p.autoNext = !p.autoNext })
        add(Setting("large", "Larger text", onOff(p.largeText), "Makes everything on screen a little bigger.", "Screen and help") { p.largeText = !p.largeText })
        add(Setting("remote", if (byRemote) "How the remote works" else if (byMouse) "Mouse and keyboard" else "How to get around", "", if (byRemote) "What each button does in Dial." else "Shortcuts worth knowing.") { ui.open(Page.Remote) })
        add(Setting("pictures", "Pictures for what's on", onOff(p.webPictures), "Looks up the name of a show on TVmaze, a free TV database, when your provider has no picture for it.") { p.webPictures = !p.webPictures; lib.covers.forget() })
        if (byRemote) add(Setting("tvhome", "Show on the ${Device.kind}'s home screen", onOff(p.onTvHome), "Your channels and what you're halfway through, outside Dial.") { p.onTvHome = !p.onTvHome })
        add(Setting("start", "When Dial opens", if (p.startOnLastChannel) "Last channel" else "Home", section = "Guide and start") { p.startOnLastChannel = !p.startOnLastChannel })
        if (ui.window != null) add(Setting("close", "When you close the window", if (p.staysOpen) "Stay near the clock" else "Quit", "Staying means Dial opens at once and reminders still come. Nothing plays.") { p.staysOpen = !p.staysOpen })
        add(Setting("shift", "Guide times", if (p.guideShift == 0) "As sent by your provider" else "%+.1f hours".format(p.guideShift / 60f).replace(".0", ""), "Fix a guide that runs early or late. The ${Device.kind}'s own time is ${clock(lib.now)}.") {
            pick("Guide times", "If a 7:00 show is listed at 6:00, choose +1 hour.", (-8..8).map { it * 60 to if (it == 0) "As sent by your provider" else "%+d %s".format(it, if (it == 1 || it == -1) "hour" else "hours") }, p.guideShift) { lib.shiftGuide(it) }
        })
        add(Setting("history", "Clear watch history", "", "Recently watched and Continue watching.", "Privacy") { ui.ask(Panel("Clear watch history?", "Recently watched and Continue watching will be emptied. Favourites stay.", listOf(Choice("Cancel") {}, Choice("Clear", danger = true) { lib.clearHistory(); ui.say("Watch history is cleared.") }))) })
        add(Setting("adult", "Adult channels", if (p.adult) "Shown" else "Hidden", "Needs a PIN to turn on.") { adult(ui) })
        val s = lib.sync
        add(Setting("refresh", if (s != null) s.say else "Refresh lists now", if (p.syncedAt > 0) "Last done ${day(p.syncedAt, lib.now).lowercase().replaceFirstChar { if (day(p.syncedAt, lib.now) in setOf("Today", "Yesterday")) it else it.uppercaseChar() }} at ${clock(p.syncedAt)}" else "", "Happens by itself twice a day.", "Your service") { if (s == null) ui.scope.launch { try { lib.refresh(); ui.say("Everything is up to date.") } catch (e: app.dial.tv.data.ProviderError) { ui.say(e.say) } } })
        add(Setting("account", "Subscription", if (p.expires > 0) "Until ${date(p.expires)}" else "No end date", if (p.connections > 0) "${count(p.connections, "stream")} at a time." else "") { ui.say(if (p.expires > 0) "Your provider says it runs until ${date(p.expires)}." else "Your provider didn't give an end date.") })
        add(Setting("out", "Sign out", "", "Removes the sign-in, favourites and history from this ${Device.kind}.") { ui.ask(Panel("Sign out?", "The sign-in, favourites, history and lists are removed from this ${Device.kind}. This can't be undone.", listOf(Choice("Cancel") {}, Choice("Sign out", danger = true) { ui.play.stop(); ui.scope.launch { lib.signOut(); ui.go(Tab.HOME) } }))) })
        add(Setting("about", "Dial ${Device.version}", "", "Plays the service you already have. It has no channels of its own.") { ui.say("You're on version ${Device.version}.") })
    }
    val focus = remember { FocusRequester() }; var at by remember { mutableStateOf(ui.spot["settings"] ?: "") }; if (all.none { it.id == at }) at = all[0].id; val state = rememberLazyListState()
    LaunchedEffect(refocus) { if (ui.panel == null) { state.show(all.indexOfFirst { it.id == at }); focus.grab() } }
    Column(Modifier.fillMaxSize().padding(start = 20.dp, end = edgeX, top = edgeY)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Txt("Settings", style = Type.display); StatusLine() }
        Spacer(Modifier.height(12.dp))
        Pivoted(.4f) { Box(Modifier.fillMaxSize()) {
            Scroller(state)
            LazyColumn(Modifier.fillMaxSize().focusGroup(), state, contentPadding = PaddingValues(bottom = 50.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                itemsIndexed(all, { _, x -> x.id }) { _, x ->
                    Column(Modifier.width(680.dp)) {
                        if (x.section.isNotEmpty()) Txt(x.section, Modifier.padding(start = 14.dp, top = 18.dp, bottom = 7.dp), Type.small, Ink.faint)
                        Pressable(x.act, Modifier.fillMaxWidth(), focus = if (x.id == at) focus else null, onFocus = { if (it) { at = x.id; ui.spot["settings"] = x.id } }) {
                            Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) { Txt(x.label, style = Type.item); if (x.about.isNotEmpty()) Soft(x.about, lines = 2) }
                                if (x.value.isNotEmpty()) Txt(x.value, Modifier.width(270.dp), Type.body, LocalSoft.current, 2, align = androidx.compose.ui.text.style.TextAlign.End)
                            }
                        }
                    }
                }
            }
        } }
    }
}

private fun adult(ui: Ui) {
    val p = ui.lib.prefs
    fun set(on: Boolean) { p.adult = on; ui.ask(null); ui.say(if (on) "Adult channels will show after the lists refresh." else "Adult channels are hidden."); ui.lib.refreshInBackground() }
    when {
        p.adult -> set(false)
        p.pin.isEmpty() -> ui.ask(Panel("Choose a PIN", "You'll need these four digits to show adult channels.", emptyList(), 0, pin = { typed ->
            ui.ask(Panel("Type it again", "To make sure it's the one you meant.", emptyList(), 0, pin = { again -> if (again == typed) { p.pin = typed; set(true); null } else "That didn't match. Try again." })); null
        }))
        else -> ui.ask(Panel("Enter your PIN", "To show adult channels.", emptyList(), 0, pin = { typed -> if (typed == p.pin) { set(true); null } else "That's not the PIN." }))
    }
}
