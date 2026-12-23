package app.dial.tv.ui

import app.dial.tv.device.Device
import app.dial.tv.device.Journal
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.dial.tv.core.Places
import app.dial.tv.core.Region
import app.dial.tv.data.Login
import app.dial.tv.data.PlaceCount
import app.dial.tv.data.ProviderError
import app.dial.tv.setup.PhoneSetup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** First run: sign in, then say which countries matter. Nothing else is asked. */
@Composable
fun Welcome() {
    val lib = LocalUi.current.lib
    if (lib.api == null) SignIn() else Countries(first = true) {}
}

@Composable
private fun SignIn() {
    val ui = LocalUi.current; val lib = ui.lib; val scope = rememberCoroutineScope()
    var server by remember { mutableStateOf("") }; var user by remember { mutableStateOf("") }; var pass by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }; var problem by remember { mutableStateOf<String?>(null) }
    var address by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    // TV keyboards open over any box that's ready for typing, and would cover the phone code. A box is ready once OK is pressed on it.
    val typing = remember { mutableStateOf(!byRemote) }

    suspend fun attempt(s: String, u: String, p: String): String? {
        val login = Login.parse(s, u, p)
        if (login == null) return "Enter the server address your provider gave you."
        if (login.user.isEmpty() || login.pass.isEmpty()) return "Enter your username and password too."
        return try { lib.signIn(login); null } catch (e: ProviderError) { e.say }
    }
    fun submit() { if (busy) return; busy = true; problem = null; scope.launch { problem = attempt(server, user, pass); busy = false } }

    if (byRemote) DisposableEffect(Unit) {
        val phone = PhoneSetup(ui.scope) { s, u, p -> withContext(Dispatchers.Main) { attempt(s, u, p) } }
        address = phone.start(ui.homeAddress())
        onDispose { phone.stop() }
    }
    LaunchedEffect(Unit) { first.grab() }

    Row(Modifier.fillMaxSize().padding(horizontal = 84.dp, vertical = 44.dp), Arrangement.spacedBy(64.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        Column(if (byRemote) Modifier.weight(1f) else Modifier.width(460.dp)) {
            Txt("Sign in to your TV service", style = Type.display, lines = 2)
            Txt("Use the Xtream Codes details from your provider. ${if (byRemote) "Press OK on a box to type in it." else "They're usually in the email it sent you."}", Modifier.padding(top = 8.dp, bottom = 22.dp), Type.body, Ink.soft, lines = 2)
            Field(typing, "Server address", server, { server = it; problem = null }, KeyboardType.Uri, first, hint = "http://example.com:8080")
            Field(typing, "Username", user, { user = it; problem = null }, KeyboardType.Ascii)
            Field(typing, "Password", pass, { pass = it; problem = null }, KeyboardType.Password, last = true, onDone = ::submit)
            Box(Modifier.height(44.dp), Alignment.CenterStart) { problem?.let { Txt(it, style = Type.small, color = Color(0xFFFF9A85), lines = 2) } }
            Btn(if (busy) "Signing in…" else "Sign in", ::submit, busy = busy, main = true)
        }
        if (byRemote) Column(Modifier.width(270.dp).clip(round).background(Ink.sheet).padding(24.dp)) {
            Txt("Easier on your phone", style = Type.heading)
            val a = address
            if (a == null) Txt("Connect the ${Device.kind} to your Wi-Fi to sign in from your phone instead.", Modifier.padding(top = 6.dp), Type.small, Ink.soft, lines = 4)
            else {
                Txt("Scan this with your phone on the same Wi-Fi, then paste the details there.", Modifier.padding(top = 6.dp, bottom = 16.dp), Type.small, Ink.soft, lines = 4)
                val qr = remember(a) { PhoneSetup.qr(a) }
                Image(qr, "Code that opens the sign-in page on your phone", Modifier.size(170.dp).clip(round).align(Alignment.CenterHorizontally))
                Txt(a.removePrefix("http://"), Modifier.padding(top = 14.dp).align(Alignment.CenterHorizontally), Type.number, Ink.soft)
            }
        }
    }
}

/** A text box for a remote: OK opens the TV's keyboard, and Next on it moves down. */
@Composable
private fun Field(typing: MutableState<Boolean>, label: String, value: String, change: (String) -> Unit, type: KeyboardType, focus: FocusRequester? = null, hint: String = "", last: Boolean = false, onDone: () -> Unit = {}) {
    var focused by remember { mutableStateOf(false) }
    val manager = LocalFocusManager.current; val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(focused, typing.value) { if (focused && typing.value) { withFrameNanos { }; keyboard?.show() } }
    Txt(label, Modifier.padding(bottom = 5.dp), Type.small, if (focused) Ink.text else Ink.soft, weight = FontWeight.Medium)
    BasicTextField(value, change, Modifier.fillMaxWidth().then(if (focus != null) Modifier.focusRequester(focus) else Modifier).onFocusChanged { focused = it.isFocused }
        .onArrow(Key.DirectionDown) { typing.value = !byRemote; manager.moveFocus(FocusDirection.Down) }.onArrow(Key.DirectionUp) { typing.value = !byRemote; manager.moveFocus(FocusDirection.Up); true }
        .onArrow(Key.DirectionCenter) { typing.value = true; keyboard?.show(); true }
        .semantics { contentDescription = label },
        readOnly = !typing.value, textStyle = Type.item.copy(color = if (focused) Ink.page else Ink.text), singleLine = true, cursorBrush = SolidColor(Ink.live),
        visualTransformation = if (type == KeyboardType.Password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, showKeyboardOnFocus = false, keyboardType = type, imeAction = if (last) ImeAction.Go else ImeAction.Next),
        keyboardActions = KeyboardActions(onNext = { manager.moveFocus(FocusDirection.Down); keyboard?.show() }, onGo = { onDone() }),
    ) { inner ->
        Box(Modifier.fillMaxWidth().height(42.dp).clip(round).background(if (focused) Ink.paper else Ink.raised).padding(horizontal = 14.dp), Alignment.CenterStart) {
            if (value.isEmpty() && hint.isNotEmpty()) Txt(hint, Modifier.padding(start = 5.dp), style = Type.item, color = if (focused) Color(0xFF7A7C82) else Ink.faint, weight = FontWeight.Normal)
            inner()
        }
    }
    Spacer(Modifier.height(13.dp))
}

/** Which countries to keep, in the order picked. Used on first run and again from Settings. */
@Composable
fun Countries(first: Boolean, cancel: (() -> Unit)? = null, done: () -> Unit) {
    val ui = LocalUi.current; val lib = ui.lib; val scope = rememberCoroutineScope()
    var all by remember { mutableStateOf<List<PlaceCount>?>(null) }; var problem by remember { mutableStateOf<String?>(null) }; var tries by remember { mutableStateOf(0) }
    val picked = remember { mutableStateListOf<String>() }
    var saving by remember { mutableStateOf(false) }; var reading by remember { mutableStateOf<Job?>(null) }
    val go = remember { FocusRequester() }; val retry = remember { FocusRequester() }
    LaunchedEffect(tries) {
        problem = null
        launch { go.grab() }
        fun show(found: List<PlaceCount>) {
            if (picked.isEmpty()) picked += lib.prefs.places.ifEmpty { Places.suggested() }.filter { p -> found.any { it.code == p } }.ifEmpty { found.take(1).map { it.code } }
            // The suggested ones lead, so the likely answer is already in view.
            all = picked.mapNotNull { p -> found.firstOrNull { it.code == p } } + found.filter { it.code !in picked }
        }
        // The countries hardly change: show the ones from last time at once, and read the list again meanwhile so saving is quick.
        val known = if (first) emptyList() else lib.knownCountries()
        if (known.isNotEmpty()) { show(known); reading = launch { try { lib.countries() } catch (e: ProviderError) { Journal.d("The countries stay as they were: ${e.say}") } }; return@LaunchedEffect }
        try { show(lib.countries()); go.grab() } catch (e: ProviderError) { problem = e.say; retry.grab() }
    }
    fun save() {
        if (saving) return
        if (picked.isEmpty()) { ui.say("Pick at least one country."); return }
        saving = true
        if (first && "CA" in picked && lib.prefs.region == null) lib.prefs.region = Region.of()
        lib.prefs.places = picked.toList()
        scope.launch {
            reading?.join()
            try { lib.refresh { done() } } catch (e: ProviderError) { saving = false; if (first) lib.prefs.places = emptyList(); problem = e.say; retry.grab() }
        }
    }
    LeaveEffect { if (!saving) lib.dropList() }
    Column(Modifier.fillMaxSize().padding(start = if (first) 84.dp else 20.dp, end = if (first) 84.dp else edgeX, top = 40.dp)) {
        val list = all
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Txt("Which channels do you watch?", style = Type.display)
                val n = list?.sumOf { it.channels }
                Txt(if (n == null) "Your provider's list is being read. This can take a minute the first time." else "Your provider has ${count(n, "entry", "entries")}. Pick your countries, favourites first, and the rest stays out of your way.", Modifier.padding(top = 8.dp), Type.body, Ink.soft, lines = 2)
            }
        }
        Spacer(Modifier.height(20.dp))
        if (problem != null) { Txt(problem!!, style = Type.body, color = Color(0xFFFF9A85), lines = 3); Spacer(Modifier.height(14.dp)); Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Btn("Try again", { if (all == null) tries++ else save() }, icon = Icons2.Restart, focus = retry); if (first) Btn("Use different details", { ui.scope.launch { lib.signOut() } }) } }
        else {
            // One button from the start: with nothing to hold the focus while the list is read, it would fall to the side menu.
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Btn(if (list == null) "Reading your provider's list…" else if (saving) lib.sync?.say ?: "Sorting your channels…" else if (first) "Start watching" else "Save", ::save, icon = Icons2.Check, focus = go, busy = saving || list == null, main = true)
                if (!byRemote && cancel != null && !saving) Btn("Cancel", cancel)
                if (list != null) Txt(picked.joinToString(", ") { p -> list.firstOrNull { it.code == p }?.name ?: p }, style = Type.body, color = Ink.soft)
            }
            Spacer(Modifier.height(18.dp))
            if (list != null) LazyVerticalGrid(GridCells.Fixed(4), Modifier.fillMaxWidth().fillMaxHeight().focusGroup(), contentPadding = PaddingValues(bottom = 40.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                itemsIndexed(list, { _, p -> p.code }) { _, p ->
                    val at = picked.indexOf(p.code)
                    Pressable({ if (at >= 0) picked.remove(p.code) else picked.add(p.code) }, Modifier.fillMaxWidth().height(62.dp).then(if (at >= 0) Modifier.border(1.5.dp, Ink.live, round) else Modifier), rest = Ink.sheet, chosen = at >= 0) { focused ->
                        Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) { Txt(p.name, style = Type.item); Soft(count(p.channels, "entry", "entries")) }
                            if (at >= 0) Txt("${at + 1}", style = Type.number, color = if (focused) Ink.page else Ink.live, size = 17.sp, weight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}
