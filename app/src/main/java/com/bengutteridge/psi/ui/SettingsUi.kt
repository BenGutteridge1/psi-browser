package com.bengutteridge.psi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bengutteridge.psi.BuildConfigFlags
import com.bengutteridge.psi.PsiApp
import com.bengutteridge.psi.core.AppTheme
import com.bengutteridge.psi.core.BarSize
import com.bengutteridge.psi.core.LocalPsi
import com.bengutteridge.psi.core.Presets
import com.bengutteridge.psi.core.Settings

@Composable
fun SettingsScreen(b: Browser) {
    val c = LocalPsi.current
    val s = b.settings
    Column(Modifier.fillMaxSize().screenMotion(fromSide = true).background(c.ground).windowInsetsPadding(WindowInsets.statusBars)
        .verticalScroll(rememberScrollState()).windowInsetsPadding(WindowInsets.navigationBars)
        .padding(horizontal = 14.dp, vertical = 6.dp).testTag("settings")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PsiIconButton(PsiIcons.Back, "Close settings", 40.dp, 21.dp) { b.overlay = Overlay.NONE }
            PsiText("Settings", size = 17.sp, weight = FontWeight.SemiBold)
        }
        Label("Theme")
        Group {
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Presets.forEachIndexed { i, p ->
                    val on = s.preset == i
                    Box(Modifier.size(26.dp).then(if (on) Modifier.border(1.5.dp, c.ink, CircleShape) else Modifier).padding(if (on) 3.dp else 0.dp)
                        .background(Brush.linearGradient(listOf(lerp(p.hue, Color.White, 0.15f), lerp(p.hue, p.tint, 0.45f))), CircleShape)
                        .semantics { contentDescription = "${p.name} theme"; selected = on }
                        .clickable { s.preset = i })
                }
            }
            Segmented(listOf("Dark" to AppTheme.DARK, "Light" to AppTheme.LIGHT, "System" to AppTheme.SYSTEM), s.theme) { s.theme = it }
            Spacer(Modifier.height(10.dp))
        }
        Label("Toolbar")
        Group {
            PsiText("Size of everything", modifier = Modifier.padding(top = 10.dp, bottom = 8.dp))
            Segmented(listOf("Compact" to BarSize.COMPACT, "Regular" to BarSize.REGULAR, "Large" to BarSize.LARGE), s.barSize, "barSize") { b.setSize(it) }
            Toggle("Dock it to the bottom edge", s.dockedBar) { s.dockedBar = it }
            Toggle("Shrink while scrolling", s.shrinkOnScroll) { s.shrinkOnScroll = it }
            Toggle("Swipe bar to switch tabs", s.swipeBarTabs) { s.swipeBarTabs = it }
            Toggle("Labels under menu icons", s.menuLabels) { s.menuLabels = it }
        }
        Label("Links")
        Group {
            PsiText("Open links in apps", modifier = Modifier.padding(top = 10.dp, bottom = 8.dp))
            Segmented(listOf("Ask" to "ask", "Always" to "always", "Never" to "never"), s.openInApps, "openInApps") { s.openInApps = it }
            PsiText(when (s.openInApps) {
                "always" -> "Links an installed app owns (YouTube, Spotify, Maps…) open in that app. Private tabs still ask."
                "never" -> "Links always open in Psi. Links meant only for an app (like an app's own buttons) still open it."
                else -> "Links an installed app owns open in Psi, with a button to open them in the app instead."
            }, size = 11.sp, color = c.ink2, maxLines = 3, modifier = Modifier.padding(bottom = 11.dp))
        }
        Label("New tab")
        NewTabToggles(b)
        Label("Private tabs")
        Group {
            PsiText("Connection", modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
            RouteRow(b, "tor", "Tor", "Hides sites and addresses from your network. Slower.")
            RouteRow(b, "bridge", "Tor with a bridge", "Also hides that you use Tor. Slowest, and slower to connect.")
            RouteRow(b, "dns", "Encrypted DNS only", "Faster. Your network can still see server addresses and most site names.")
            val direct = s.privateDirectSites
            if (direct.isNotEmpty()) {
                PsiText("Faster route on these sites", size = 12.sp, color = c.ink2, modifier = Modifier.padding(top = 6.dp))
                direct.sorted().forEach { h ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        PsiText(h, modifier = Modifier.weight(1f))
                        PsiText("Use Tor", size = 12.sp, color = c.acc, weight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { b.setDirectSite(h, false) })
                    }
                }
            }
            PsiText("Lock after", modifier = Modifier.padding(top = 10.dp, bottom = 8.dp))
            Segmented(listOf("Always" to 0, "1 min" to 1, "5 min" to 5, "15 min" to 15, "Never" to -1), s.privateLockMinutes, "lockAfter") { s.privateLockMinutes = it }
            PsiText("Locking the phone also locks private tabs (unless set to Never).", size = 11.sp, color = c.ink2, maxLines = 2, modifier = Modifier.padding(top = 6.dp))
            Toggle("Remember sign-ins", s.privateRememberSignIns) { s.privateRememberSignIns = it }
            PsiText(if (s.privateRememberSignIns) "Sites you sign in to in private tabs stay signed in until you burn them with the fire icon."
                else "Private tabs' cookies and site data are cleared each time they lock, so you sign in again each time. The tabs stay.",
                size = 11.sp, color = c.ink2, maxLines = 3, modifier = Modifier.padding(bottom = 4.dp))
            Toggle("Close private tabs when Psi closes", s.clearPrivateOnClose) { s.clearPrivateOnClose = it }
            Toggle("Allow screenshots of private tabs", s.privateScreenshots) { s.privateScreenshots = it }
        }
        Label("Video")
        Group {
            Toggle("Keep playing with the screen off", s.keepPlayingScreenOff) { b.setKeepPlaying(it) }
            Toggle("Turn sideways for fullscreen", s.rotateFullscreen) { s.rotateFullscreen = it }
            Toggle("Float when I leave", s.floatOnLeave) { s.floatOnLeave = it; b.pipHost?.refreshPip() }
            val hosts = b.sites.sitePlayerHosts()
            if (hosts.isEmpty()) PsiText("Psi's player is on for every site.", size = 12.sp, color = c.ink2, modifier = Modifier.padding(bottom = 11.dp))
            else hosts.forEach { h ->
                Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    PsiText("$h uses its own player", modifier = Modifier.weight(1f))
                    PsiText("Use Psi's", size = 12.sp, color = c.acc, weight = FontWeight.SemiBold, modifier = Modifier.clickable { b.setSitePlayer(h, false) })
                }
            }
        }
        Label("Extensions")
        Group {
            Row(Modifier.fillMaxWidth().clickable { b.overlay = Overlay.EXTENSIONS }.padding(vertical = 12.dp).testTag("settingsExtensions"),
                verticalAlignment = Alignment.CenterVertically) {
                PsiText("Your extensions", modifier = Modifier.weight(1f))
                PsiText("${(b.app as PsiApp).extensions.list.size}", color = c.ink2)
            }
        }
        Label("Phi+ on your Mac")
        Group {
            Toggle("Send tabs to and from Phi+", s.bridgeEnabled) { s.bridgeEnabled = it; b.bridgeFront(it) }
            if (s.bridgeEnabled) Row(Modifier.fillMaxWidth().clickable { b.overlay = Overlay.BRIDGE }.padding(vertical = 12.dp).testTag("settingsBridge"),
                verticalAlignment = Alignment.CenterVertically) {
                PsiText(if (b.bridge.isPaired) "Paired Mac" else "Pair with Phi+", modifier = Modifier.weight(1f))
                PsiText(if (b.bridge.isPaired) b.bridge.pairedName ?: "" else "", color = c.ink2)
            }
            PsiText(if (s.bridgeEnabled) "A laptop button beside Share sends tabs to your Mac. While Psi is open, tabs sent from Phi+ open here. Only on your Wi-Fi, never from private tabs."
                else "Off: Psi doesn't look for or listen to anything on your network.", size = 11.sp, color = c.ink2, maxLines = 4, modifier = Modifier.padding(bottom = 11.dp))
        }
        Label("Translate")
        TranslateSettings(b)
        Label("Search")
        Group {
            Settings.searchEngines.forEachIndexed { i, (name, _) ->
                Row(Modifier.fillMaxWidth().clickable { s.searchEngine = i }.padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                    Radio(s.searchEngine == i)
                    Spacer(Modifier.width(10.dp))
                    PsiText(name)
                }
            }
            Toggle("Search suggestions", s.searchSuggestions) { s.searchSuggestions = it }
            PsiText(if (s.searchSuggestions && !b.suggest.available(s.searchEngine)) "${Settings.searchEngines[s.searchEngine].first} doesn't offer suggestions to apps, so none are shown."
                else if (s.searchSuggestions) "What you type in normal tabs is sent to ${Settings.searchEngines[s.searchEngine].first} as you type. Never from private tabs."
                else "Off: nothing you type leaves the phone until you press Go.", size = 11.sp, color = c.ink2, maxLines = 3, modifier = Modifier.padding(bottom = 11.dp))
        }
        Label("Privacy")
        Group {
            PsiText("Cookie banners", modifier = Modifier.padding(top = 10.dp, bottom = 8.dp))
            Segmented(listOf("Essential only" to "reject", "Accept all" to "accept", "Ask me" to "off"), s.cookieBanners, "cookieBanners") {
                s.cookieBanners = it; b.app.core.setCookieMode(it)
            }
            PsiText(when (s.cookieBanners) {
                "reject" -> "Psi answers cookie banners for you, refusing everything except the cookies a site needs to work."
                "accept" -> "Psi accepts cookie banners for you. Private tabs still refuse non-essential cookies."
                else -> "Cookie banners are left for you to answer."
            }, size = 11.sp, color = c.ink2, maxLines = 3, modifier = Modifier.padding(bottom = 11.dp))
            PsiText("Tracking protection", modifier = Modifier.padding(top = 10.dp, bottom = 8.dp))
            Segmented(listOf("Strict" to true, "Standard" to false), s.strictTracking, "tracking") { s.strictTracking = it; b.applyTracking() }
            PsiText(if (s.strictTracking) "Blocks trackers, fingerprinting, cryptominers and social trackers everywhere. A few sites may break: turn it off for one site in its shield."
                else "Blocks known trackers in all windows, but lets more through so fewer sites break.",
                size = 11.sp, color = c.ink2, maxLines = 4, modifier = Modifier.padding(top = 6.dp, bottom = 11.dp))
        }
        Label("Clear browsing data")
        ClearData(b)
        Label("About")
        Group {
            val app = b.app
            Row(Modifier.padding(vertical = 11.dp)) { PsiText("Psi 0.2 · GeckoView 161", color = c.ink2) }
            Row(Modifier.padding(bottom = 11.dp)) { PsiText("Tor: ${app.tor.status.lowercase()}", color = c.ink2) }
            Row(Modifier.padding(bottom = 11.dp)) { PsiText("Live tabs: ${b.pool.liveCount()} of ${b.pool.limit}", color = c.ink2) }
        }
        Spacer(Modifier.height(30.dp))
    }
}

@Composable
fun NewTabToggles(b: Browser) {
    val s = b.settings
    Group {
        Toggle("Greeting", s.ntGreeting) { s.ntGreeting = it }
        Toggle("Date and tab count", s.ntDate) { s.ntDate = it }
        Toggle("Favorites", s.ntFavorites) { s.ntFavorites = it }
        if (s.ntFavorites) Row(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
            Segmented(listOf("1 row" to 1, "2 rows" to 2), s.ntFavoriteRows) { s.ntFavoriteRows = it }
        }
        Toggle("Privacy stats", s.ntStats) { s.ntStats = it }
        Toggle("Theme background", s.ntThemeBackground) { s.ntThemeBackground = it }
        Toggle("Open the keyboard on a new tab", s.ntKeyboard) { s.ntKeyboard = it }
        Toggle("Open the keyboard when Psi opens", s.keyboardOnOpen) { s.keyboardOnOpen = it }
    }
}

@Composable
fun NewTabOptionsSheet(b: Browser) {
    FloatingSheet(b, "newTabOptions") {
        PsiText("New tab shows", weight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp, bottom = 6.dp))
        NewTabToggles(b)
    }
}

@Composable
private fun Label(text: String) {
    val c = LocalPsi.current
    PsiText(text.uppercase(), size = 10.5.sp, color = c.ink2, family = MonoLabel, modifier = Modifier.padding(start = 6.dp, top = 16.dp, bottom = 6.dp))
}

@Composable
private fun Group(content: @Composable () -> Unit) {
    val c = LocalPsi.current
    Column(Modifier.fillMaxWidth().background(c.fill, RoundedCornerShape(20.dp)).border(1.dp, c.edge, RoundedCornerShape(20.dp))
        .padding(horizontal = 12.dp)) { content() }
}

@Composable
fun Toggle(label: String, on: Boolean, set: (Boolean) -> Unit) {
    val c = LocalPsi.current
    Row(Modifier.fillMaxWidth().semantics { role = Role.Switch; stateDescription = if (on) "On" else "Off"; contentDescription = label }
        .clickable { set(!on) }.padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        PsiText(label, modifier = Modifier.weight(1f))
        Box(Modifier.size(34.dp, 20.dp).background(if (on) c.hue else c.fill2, RoundedCornerShape(10.dp)).padding(2.dp),
            contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart) {
            Box(Modifier.size(16.dp).background(Color.White, CircleShape))
        }
    }
}

@Composable
private fun Radio(on: Boolean) {
    val c = LocalPsi.current
    Box(Modifier.size(18.dp).border(1.8.dp, if (on) c.acc else c.ink3, CircleShape).padding(4.dp)) {
        if (on) Box(Modifier.fillMaxSize().background(c.acc, CircleShape))
    }
}

@Composable
fun <T> Segmented(options: List<Pair<String, T>>, value: T, tag: String? = null, set: (T) -> Unit) {
    val c = LocalPsi.current
    Row(Modifier.fillMaxWidth().height(32.dp).background(c.fill, RoundedCornerShape(50)).padding(3.dp)) {
        options.forEach { (label, v) ->
            val on = v == value
            Box(Modifier.weight(1f).fillMaxSize().background(if (on) c.sel else Color.Transparent, RoundedCornerShape(50))
                .semantics { selected = on; contentDescription = label }
                .then(if (tag != null) Modifier.testTag("${tag}_$label") else Modifier)
                .clickable { set(v) }, contentAlignment = Alignment.Center) {
                PsiText(label, size = 12.sp, weight = FontWeight.SemiBold, color = if (on) c.ink else c.ink2)
            }
        }
    }
}

@Composable
private fun RouteRow(b: Browser, value: String, title: String, sub: String) {
    val c = LocalPsi.current
    Row(Modifier.fillMaxWidth().clickable { b.setPrivateRoute(value) }.padding(vertical = 9.dp).testTag("route_$value"),
        verticalAlignment = Alignment.CenterVertically) {
        Radio(b.settings.privateRoute == value)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            PsiText(title)
            PsiText(sub, size = 11.sp, color = c.ink2, maxLines = 2)
        }
    }
}

@Composable
private fun TranslateSettings(b: Browser) {
    val c = LocalPsi.current
    val s = b.settings
    var editing by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var typed by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
    var pickTarget by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    Group {
        val key = androidx.compose.runtime.remember(s.deeplKeySealed) { b.translate.key }
        Row(Modifier.fillMaxWidth().padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                PsiText("DeepL key")
                PsiText(if (key.isEmpty()) "Not set: add a DeepL API key (the free plan works)" else "•••• " + key.takeLast(6), size = 11.sp, color = c.ink2)
            }
            PsiText(if (editing) "Cancel" else if (key.isEmpty()) "Add" else "Change", size = 12.sp, color = c.acc, weight = FontWeight.SemiBold,
                modifier = Modifier.testTag("deeplEdit").clickable { editing = !editing; typed = "" })
        }
        if (editing) Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).height(36.dp).background(c.fill2, RoundedCornerShape(50)).padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
                if (typed.isEmpty()) PsiText("Paste your key", color = c.ink3)
                androidx.compose.foundation.text.BasicTextField(typed, { typed = it.trim() }, singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(color = c.ink, fontSize = 13.sp),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(c.acc),
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(autoCorrectEnabled = false,
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Password, imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { b.translate.key = typed; editing = false; b.hideKeyboard() }),
                    modifier = Modifier.fillMaxWidth().testTag("deeplField"))
            }
            Spacer(Modifier.width(8.dp))
            PsiText("Save", size = 12.sp, color = c.acc, weight = FontWeight.SemiBold,
                modifier = Modifier.testTag("deeplSave").clickable { b.translate.key = typed; editing = false; b.say(if (typed.isEmpty()) "Key removed" else "Key saved") })
        }
        if (key.isNotEmpty() && !editing) PsiText("Remove key", size = 12.sp, color = c.warn,
            modifier = Modifier.padding(bottom = 10.dp).clickable { b.translate.key = "" })
        Row(Modifier.fillMaxWidth().clickable { pickTarget = !pickTarget }.padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            PsiText("Translate into", modifier = Modifier.weight(1f))
            PsiText(com.bengutteridge.psi.core.Translate.target(s.translateTarget).name, color = c.ink2)
        }
        if (pickTarget) com.bengutteridge.psi.core.Translate.targets.forEach { t ->
            Row(Modifier.fillMaxWidth().clickable { s.translateTarget = t.deepl; pickTarget = false }.padding(vertical = 8.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Radio(s.translateTarget == t.deepl); Spacer(Modifier.width(10.dp)); PsiText(t.name)
            }
        }
        Toggle("Highlight Translate for other languages", s.translateChip) { s.translateChip = it }
        PsiText("Whole pages are translated on your phone. Selected text goes to DeepL only when you tap Translate, and from private tabs it goes over Tor.",
            size = 11.sp, color = c.ink2, maxLines = 4, modifier = Modifier.padding(bottom = 11.dp))
    }
}

@Composable
private fun ClearData(b: Browser) {
    val c = LocalPsi.current
    var history by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(true) }
    var cookies by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var cache by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(true) }
    var dl by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    Group {
        Toggle("History", history) { history = it }
        Toggle("Cookies and site data (signs you out)", cookies) { cookies = it }
        Toggle("Cached images and files", cache) { cache = it }
        Toggle("Downloads list (files stay)", dl) { dl = it }
        if (cookies) PsiText("Private tabs' cookies are cleared too. Their tabs stay.", size = 11.sp, color = c.ink2, maxLines = 2)
        Box(Modifier.padding(vertical = 10.dp).fillMaxWidth().height(38.dp).background(c.fill2, RoundedCornerShape(50))
            .clickable(enabled = history || cookies || cache || dl) { b.clearBrowsingData(history, cookies, cache, dl) }
            .testTag("clearData"), contentAlignment = Alignment.Center) {
            PsiText("Clear", color = if (history || cookies || cache || dl) c.warn else c.ink3, weight = FontWeight.SemiBold)
        }
    }
}
