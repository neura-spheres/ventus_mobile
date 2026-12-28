package com.ardia.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.ardia.android.theme.LocalAppDark
import com.ardia.android.theme.LocalMaterialDesign
import com.ardia.android.theme.LocalShownTheme
import com.ardia.android.theme.MaterialType
import com.ardia.design.ArdiaSymbols
import com.ardia.design.ColorSwatch
import com.ardia.design.Corners
import com.ardia.design.LocalProfileLook
import com.ardia.design.ProfileLook
import kotlinx.coroutines.launch

/** Everything about the home screen: what is behind it and what is on it. */
@Composable
internal fun HomeScreenPane() {
    val store = rememberStartPreferences()
    val preferences by store.current.collectAsState()
    HomePreview(preferences)
    SettingsGroup(header = "When to Open It", footer = "The page you were on stays open. Go back to return to it, or pick it in your tabs.") {
        item { SettingsToggleRow("In a New Tab", preferences.newTabs) { on -> store.update { it.copy(newTabs = on) } } }
        item { SettingsToggleRow("When Ventus Opens", preferences.launch) { on -> store.update { it.copy(launch = on) } } }
    }
    WallpaperGroup(store, preferences)
    SettingsGroup(header = "Clock") {
        item { SettingsToggleRow("Clock", preferences.clock) { on -> store.update { it.copy(clock = on) } } }
        if (preferences.clock) {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp).selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ClockStyle.entries.forEach { style ->
                        ChoiceSpecimen(style.label, preferences.clockStyle == style, Modifier.weight(1f), { store.update { it.copy(clockStyle = style) } }) { ClockThumb(style) }
                    }
                }
            }
        }
    }
    SettingsGroup(header = "On the Home Screen") {
        item { SettingsToggleRow("Date", preferences.date) { on -> store.update { it.copy(date = on) } } }
        item { SettingsToggleRow("Greeting", preferences.greeting) { on -> store.update { it.copy(greeting = on) } } }
        item { SettingsToggleRow("Search Box", preferences.search) { on -> store.update { it.copy(search = on) } } }
        item { SettingsToggleRow("Reading List", preferences.readingList) { on -> store.update { it.copy(readingList = on) } } }
        item { SettingsToggleRow("Recent History", preferences.history) { on -> store.update { it.copy(history = on) } } }
        item { SettingsToggleRow("Bookmarks", preferences.bookmarks) { on -> store.update { it.copy(bookmarks = on) } } }
    }
    SettingsGroup(header = "Home") {
        item { SettingsPickerRow("Home Opens", HomeBehavior.entries.map { it to it.label }, preferences.home) { home -> store.update { it.copy(home = home) } } }
    }
}

@Composable
private fun WallpaperGroup(store: StartPreferencesStore, preferences: StartPreferences) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var unreadable by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(PickVisualMedia()) { photo ->
        if (photo != null) {
            scope.launch {
                unreadable = !Wallpapers.keepOwn(context.applicationContext, photo) { own -> store.update { it.copy(wallpaper = own) } }
            }
        }
    }
    val choose = { wallpaper: String ->
        unreadable = false
        store.update { it.copy(wallpaper = wallpaper) }
    }
    val chosen = preferences.wallpaper
    val own = chosen.takeIf(Wallpapers::isOwn)
    val today = rememberNow().toLocalDate()
    SettingsGroup(
        header = "Wallpaper",
        footer = if (unreadable) "That photo couldn’t be opened. Try another one." else "Daily shows a new nature photo every day, the same one as Ventus on your computer. Nature photos are downloaded from Unsplash.",
    ) {
        item {
            LazyRow(
                Modifier.fillMaxWidth().selectableGroup(),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = Wallpapers.DAILY) { WallpaperTile("Daily", chosen == Wallpapers.DAILY, { choose(Wallpapers.DAILY) }) { Photo(Wallpapers.daily(today)) } }
                item(key = "own") {
                    WallpaperTile("Your Photo", own != null, { pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }) {
                        if (own != null) Photo(own) else Symbol(ArdiaSymbols.plus, size = 22.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                item(key = Wallpapers.NONE) { WallpaperTile("Color", chosen == Wallpapers.NONE, { choose(Wallpapers.NONE) }) { ColorTile(preferences) } }
                itemsIndexed(Wallpapers.nature, key = { _, photo -> photo }) { index, photo ->
                    WallpaperTile("Nature ${index + 1}", chosen == photo, { choose(photo) }) { Photo(photo) }
                }
            }
        }
        if (chosen == Wallpapers.NONE) {
            item {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(16.dp).selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SwatchChoice("App Theme", LocalProfileLook.current.swatchColor, preferences.backdropPreset == null) { store.update { it.copy(backdrop = null) } }
                    ProfileLook.Preset.entries.forEach { preset ->
                        SwatchChoice(stringResource(preset.title), ProfileLook.of(preset).swatchColor, preferences.backdropPreset == preset) { store.update { it.copy(backdrop = preset.key) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun SwatchChoice(name: String, color: Color, selected: Boolean, onPick: () -> Unit) {
    ColorSwatch(
        color,
        isSelected = selected,
        modifier = Modifier.clip(CircleShape).selectable(selected, role = Role.RadioButton, onClick = onPick).semantics { contentDescription = name },
    )
}

@Composable
private fun WallpaperTile(name: String, selected: Boolean, onPick: () -> Unit, picture: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.width(HomeLayout.tile.width + 8.dp).selectable(selected, role = Role.RadioButton, onClick = onPick).semantics(mergeDescendants = true) { contentDescription = name },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.border(2.dp, if (selected) scheme.primary else Color.Transparent, Corners.field).padding(4.dp)) {
            Box(Modifier.size(HomeLayout.tile).clip(Corners.tile).background(scheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                picture()
                if (selected) {
                    Box(Modifier.align(Alignment.BottomEnd).padding(6.dp).size(20.dp).clip(CircleShape).background(scheme.primary), contentAlignment = Alignment.Center) {
                        Symbol(ArdiaSymbols.checkmark, size = 12.dp, tint = scheme.onPrimary)
                    }
                }
            }
        }
        Text(name, style = MaterialType.bodySmall, color = if (selected) scheme.onSurface else scheme.onSurfaceVariant, maxLines = 1, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Photo(photo: String, room: DpSize = HomeLayout.tile) {
    val context = LocalContext.current
    val size = with(LocalDensity.current) { IntSize(room.width.roundToPx(), room.height.roundToPx()) }
    val picture by produceState<ImageBitmap?>(null, photo, size) { value = Wallpapers.load(context.applicationContext, photo, size, keep = false) }
    picture?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
}

@Composable
private fun ColorTile(preferences: StartPreferences) {
    val preset = preferences.backdropPreset?.let(ProfileLook::of)
    val look = preset ?: LocalProfileLook.current
    val themed = preset == null
    val material = LocalMaterialDesign.current
    val theme = LocalShownTheme.current.takeIf { themed && !material }
    StartBackdrop(startGradient(look, LocalAppDark.current, false), theme, look.takeIf { themed && material }, Modifier.fillMaxSize())
}

@Composable
private fun ClockThumb(style: ClockStyle) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().height(56.dp).clip(Corners.control).background(scheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
        Text("10:30", style = style.at(22.dp.fixedSp()), color = scheme.onSurface, maxLines = 1, softWrap = false)
    }
}

/** The home screen in small, following every choice below it. */
@Composable
private fun HomePreview(preferences: StartPreferences) {
    val now = rememberNow()
    val dark = LocalAppDark.current
    val photo = Wallpapers.photo(preferences.wallpaper, now.toLocalDate())
    val ink = when {
        photo != null -> Color.White
        preferences.backdropPreset == null && LocalMaterialDesign.current -> MaterialTheme.colorScheme.onSurface
        else -> startInk(dark, false)
    }
    Box(Modifier.fillMaxWidth().padding(vertical = 16.dp).clearAndSetSemantics { contentDescription = "Preview of the home screen" }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(HomeLayout.preview).clip(Corners.panel).border(1.dp, MaterialTheme.colorScheme.outlineVariant, Corners.panel)) {
            ColorTile(preferences)
            if (photo != null) {
                Photo(photo, HomeLayout.preview)
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.26f)))
            }
            Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    if (preferences.date) PreviewLine(dateText(now), ink)
                    if (preferences.clock) Text(clockText(now), style = preferences.clockStyle.at(46.dp.fixedSp()), color = ink, maxLines = 1, softWrap = false)
                    if (preferences.greeting) PreviewLine(greeting(now.hour), ink)
                    if (preferences.search) {
                        Row(
                            Modifier.padding(top = 12.dp).fillMaxWidth().height(24.dp).clip(CircleShape).background(ink.copy(alpha = 0.2f)).padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) { Symbol(ArdiaSymbols.magnifyingglass, size = 10.dp, tint = ink) }
                    }
                }
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(preferences.readingList, preferences.history).forEach { shown -> if (shown) PreviewShelf(ink, 3, 32) }
                    if (preferences.bookmarks) PreviewShelf(ink, 4, 24)
                }
            }
        }
    }
}

@Composable
private fun PreviewLine(text: String, ink: Color) = Text(text, style = MaterialType.labelSmall, color = ink.copy(alpha = 0.88f), maxLines = 1)

@Composable
private fun PreviewShelf(ink: Color, tiles: Int, height: Int) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(tiles) { Box(Modifier.weight(1f).height(height.dp).clip(Corners.control).background(ink.copy(alpha = 0.16f))) }
    }
}

private object HomeLayout {
    val tile = DpSize(84.dp, 136.dp)
    val preview = DpSize(196.dp, 340.dp)
}
