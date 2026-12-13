package fr.babas.noir

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.babas.noir.i18n.Lang
import fr.babas.noir.i18n.LocalLang
import fr.babas.noir.i18n.LocalStrings
import fr.babas.noir.i18n.Strings
import kotlinx.coroutines.delay

const val GITHUB_URL = "https://github.com/BabasGames/noir-music"

/** Onboarding steps: the important settings first, then the one permission the app can't work without. */
private enum class Step { LANGUAGE, USAGE, SETUP, ACCESS }

/** Where the phone will live: each answer suggests the settings that suit it. */
private enum class Usage { DESK, CAR, NIGHT, DOCK }

/**
 * One suggested setting. [suggested] is the switch's starting position; [apply] runs when leaving the step,
 * with the final position. Nothing is written before that, so "Skip" leaves every setting as it was.
 */
private class SetupRow(val id: String, val title: String, val sub: String?, val suggested: Boolean, val apply: (Prefs, Boolean) -> Unit)

/**
 * First launch (or "Replay the tutorial"): language, where the phone will be used, the settings that go with
 * it, then notification access. Everything but the access can be skipped. The gestures and buttons are then
 * explained by bubbles on the real player (see TourOverlay).
 */
@Composable
fun TutorialScreen(prefs: Prefs, hasAccess: Boolean, onGrant: () -> Unit, onDone: () -> Unit) {
    val s = LocalStrings.current
    var step by rememberSaveable { mutableStateOf(Step.LANGUAGE) }
    // Bit mask of Usage ordinals: saveable as is across rotation and process death
    var usageMask by rememberSaveable { mutableIntStateOf(0) }
    val usages = Usage.entries.filter { usageMask and (1 shl it.ordinal) != 0 }.toSet()
    val rows = setupRows(usages, prefs, s)
    // Switch positions, reset to the suggestions whenever the chosen usages change
    val checked = remember(usageMask) { mutableStateMapOf<String, Boolean>() }
    val anim = LocalAnimations.current

    BackHandler(enabled = step != Step.LANGUAGE) { step = Step.entries[step.ordinal - 1] }

    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(24.dp),
    ) {
        AnimatedContent(
            step,
            Modifier.weight(1f).fillMaxWidth(),
            transitionSpec = {
                if (!anim) return@AnimatedContent EnterTransition.None togetherWith ExitTransition.None
                val forward = targetState.ordinal > initialState.ordinal
                (slideInHorizontally(tween(300)) { if (forward) it / 4 else -it / 4 } + fadeIn(tween(300))) togetherWith
                    (slideOutHorizontally(tween(300)) { if (forward) -it / 4 else it / 4 } + fadeOut(tween(200)))
            },
            label = "onboarding",
        ) { st ->
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.Center,
            ) {
                Column(Modifier.widthIn(max = 520.dp).align(Alignment.CenterHorizontally)) {
                    when (st) {
                        Step.LANGUAGE -> LanguagePage(prefs)
                        Step.USAGE -> UsagePage(usages) { u -> usageMask = usageMask xor (1 shl u.ordinal) }
                        Step.SETUP -> SetupPage(usages, rows, checked)
                        Step.ACCESS -> AccessPage(prefs, hasAccess, onGrant, onDone)
                    }
                }
            }
        }
        if (step != Step.ACCESS) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                // Straight to the access: the settings stay as they are
                TextButton(onClick = { step = Step.ACCESS }) { Text(s.skip, color = Gray) }
                Spacer(Modifier.weight(1f))
                repeat(Step.entries.size) { i ->
                    Box(
                        Modifier
                            .padding(4.dp)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (i == step.ordinal) Color.White else Dim),
                    )
                }
                Spacer(Modifier.weight(1f))
                OutlinedButton(onClick = {
                    if (step == Step.SETUP) rows.forEach { it.apply(prefs, checked[it.id] ?: it.suggested) }
                    step = Step.entries[step.ordinal + 1]
                }) { Text(s.nextPage, color = Color.White) }
            }
        }
    }
}

@Composable
private fun Title(text: String) {
    Text(text, fontSize = 40.sp, lineHeight = 46.sp, fontWeight = FontWeight.Thin, color = Color.White)
    Spacer(Modifier.height(16.dp))
}

@Composable
private fun Body(text: String) {
    Text(text, fontSize = 17.sp, lineHeight = 25.sp, color = Gray)
    Spacer(Modifier.height(12.dp))
}

/** The language first: everything after it switches right away. */
@Composable
private fun LanguagePage(prefs: Prefs) {
    Column {
        Title(LocalStrings.current.tutoLanguageTitle)
        // French is the original: every other language was translated automatically
        if (LocalLang.current != Lang.FR) Body(LocalStrings.current.machineTranslation)
        LanguageItems(prefs)
    }
}

private fun Usage.icon(): ImageVector = when (this) {
    Usage.DESK -> Icons.Rounded.Computer
    Usage.CAR -> Icons.Rounded.DirectionsCar
    Usage.NIGHT -> Icons.Rounded.Bedtime
    Usage.DOCK -> Icons.Rounded.BatteryChargingFull
}

private fun Usage.label(s: Strings) = when (this) {
    Usage.DESK -> s.usageDesk
    Usage.CAR -> s.usageCar
    Usage.NIGHT -> s.usageNight
    Usage.DOCK -> s.usageDock
}

private fun Usage.sub(s: Strings) = when (this) {
    Usage.DESK -> s.usageDeskSub
    Usage.CAR -> s.usageCarSub
    Usage.NIGHT -> s.usageNightSub
    Usage.DOCK -> s.usageDockSub
}

/** Four big cards, several can be picked, none is fine too (the settings then stay as they are). */
@Composable
private fun UsagePage(usages: Set<Usage>, onToggle: (Usage) -> Unit) {
    val s = LocalStrings.current
    Column {
        Title(s.usageTitle)
        Body(s.usageSub)
        Spacer(Modifier.height(4.dp))
        Usage.entries.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { u -> UsageCard(u, u in usages, Modifier.weight(1f).fillMaxHeight()) { onToggle(u) } }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun UsageCard(usage: Usage, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val s = LocalStrings.current
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier
            .clip(shape)
            .background(if (selected) Color(0xFF161616) else Color.Black)
            .border(if (selected) 1.5.dp else 1.dp, if (selected) Color.White else Color(0xFF333333), shape)
            .clickable(onClick = onClick)
            .padding(16.dp),
    ) {
        Column {
            Icon(usage.icon(), null, Modifier.size(28.dp), tint = if (selected) Color.White else Gray)
            Spacer(Modifier.height(14.dp))
            Text(usage.label(s), fontSize = 17.sp, color = Color.White)
            Spacer(Modifier.height(2.dp))
            Text(usage.sub(s), fontSize = 13.sp, lineHeight = 17.sp, color = Gray)
        }
        if (selected) {
            Icon(Icons.Rounded.CheckCircle, null, Modifier.align(Alignment.TopEnd).size(20.dp), tint = Color.White)
        }
    }
}

/**
 * The settings suggested by the chosen usages. Rows from a usage only act when switched on (switched off,
 * the setting stays as it was). With no usage picked: the essentials as they currently are, to change directly.
 */
private fun setupRows(usages: Set<Usage>, prefs: Prefs, s: Strings): List<SetupRow> {
    if (usages.isEmpty()) return listOf(
        SetupRow("keepOn", s.setupKeepOnPlaying, null, prefs.keepOnMode != Prefs.KEEP_ON_NEVER) { p, on ->
            // On keeps "always" if that's what was chosen before
            if (!on) p.keepOnMode = Prefs.KEEP_ON_NEVER else if (p.keepOnMode == Prefs.KEEP_ON_NEVER) p.keepOnMode = Prefs.KEEP_ON_PLAYING
        },
        SetupRow("standby", s.setupStandby, s.setupStandbySub, prefs.standbyMode != Prefs.STANDBY_OFF) { p, on ->
            if (!on) p.standbyMode = Prefs.STANDBY_OFF else if (p.standbyMode == Prefs.STANDBY_OFF) {
                p.standbyMode = Prefs.STANDBY_CLOCK
                p.standbyDelay = 1
            }
        },
        SetupRow("night", s.setupNightDark, s.setupNightDarkSub, prefs.nightMode != Prefs.NIGHT_OFF) { p, on ->
            if (!on) p.nightMode = Prefs.NIGHT_OFF else if (p.nightMode == Prefs.NIGHT_OFF) p.nightMode = Prefs.NIGHT_DARK
        },
        SetupRow("locked", s.showLocked, s.showLockedSub, prefs.showWhenLocked) { p, on -> p.showWhenLocked = on },
    )
    val desk = Usage.DESK in usages
    val car = Usage.CAR in usages
    val night = Usage.NIGHT in usages
    val dock = Usage.DOCK in usages
    // In the car or on a charging dock, the screen has every reason to stay on even when paused
    val always = car || dock
    return buildList {
        add(SetupRow("keepOn", if (always) s.setupKeepOnAlways else s.setupKeepOnPlaying, null, true) { p, on ->
            if (on) p.keepOnMode = if (always) Prefs.KEEP_ON_ALWAYS else Prefs.KEEP_ON_PLAYING
        })
        if (desk || dock) add(SetupRow("standby", s.setupStandby, s.setupStandbySub, true) { p, on ->
            if (on) {
                p.standbyMode = Prefs.STANDBY_CLOCK
                p.standbyDelay = 1
            }
        })
        if (night) {
            add(SetupRow("night", s.setupNightDark, s.setupNightDarkSub, true) { p, on -> if (on) p.nightMode = Prefs.NIGHT_DARK })
            add(SetupRow("nightBrightness", s.setupNightBrightness, null, true) { p, on -> if (on) p.nightBrightnessOn = true })
        }
        if (night || car) add(SetupRow("locked", s.showLocked, s.showLockedSub, true) { p, on -> if (on) p.showWhenLocked = true })
        // Car mode right away only makes sense when the phone lives in the car
        if (car) add(SetupRow("carNow", s.setupCarNow, s.setupCarNowSub, !desk && !night && !dock) { p, on ->
            if (on) p.carMode = true
        })
    }
}

@Composable
private fun SetupPage(usages: Set<Usage>, rows: List<SetupRow>, checked: MutableMap<String, Boolean>) {
    val s = LocalStrings.current
    val context = LocalContext.current
    Column {
        Title(if (usages.isEmpty()) s.setupTitleNone else s.setupTitle)
        if (usages.isNotEmpty()) {
            Text(usages.sortedBy { it.ordinal }.joinToString("  ·  ") { it.label(s) }, fontSize = 15.sp, color = Color.White)
            Spacer(Modifier.height(8.dp))
        }
        Body(s.setupSub)
        rows.forEach { row ->
            Toggle(row.title, row.sub, checked[row.id] ?: row.suggested) { checked[row.id] = it }
        }
        if (Usage.DOCK in usages) {
            Spacer(Modifier.height(12.dp))
            Text(s.screensaverSub, fontSize = 13.sp, color = Gray)
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = {
                // Some manufacturers hide the screen saver page: fall back to the display settings
                try {
                    context.startActivity(Intent(Settings.ACTION_DREAM_SETTINGS))
                } catch (e: ActivityNotFoundException) {
                    context.startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS))
                }
            }) { Text(s.screensaver, color = Color.White) }
        }
    }
}

/**
 * The one step that can't be skipped: without notification access the app can't see any player. Once the
 * user comes back from Android's settings with access granted, a check mark shows and the player opens.
 */
@Composable
private fun AccessPage(prefs: Prefs, hasAccess: Boolean, onGrant: () -> Unit, onDone: () -> Unit) {
    val s = LocalStrings.current
    LaunchedEffect(hasAccess) {
        if (hasAccess) {
            delay(1300)
            onDone()
        }
    }
    if (hasAccess) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(72.dp).border(1.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Check, null, Modifier.size(36.dp), tint = Color.White) }
            Spacer(Modifier.height(24.dp))
            Text(s.accessDone, fontSize = 34.sp, fontWeight = FontWeight.Thin, color = Color.White)
            Spacer(Modifier.height(8.dp))
            Text(s.accessDoneSub, fontSize = 17.sp, color = Gray)
        }
        return
    }
    Column {
        AccessSketch(prefs)
        Spacer(Modifier.height(28.dp))
        Title(s.accessTitle)
        Body(s.accessBody1)
        Body(s.accessBody2)
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = onGrant,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
        ) { Text(s.openSetting, fontSize = 16.sp) }
        Spacer(Modifier.height(10.dp))
        Text(
            s.accessHint, fontSize = 13.sp, lineHeight = 18.sp, color = Gray, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Music apps → Noir Music: what the access is for, in one picture. */
@Composable
private fun AccessSketch(prefs: Prefs) {
    val style = rememberClockStyle(prefs)
    val time = rememberFormatted(clockPattern(prefs), LocalLang.current.locale)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Spotify", "Deezer", "YouTube Music").forEach {
                Text(
                    it, fontSize = 13.sp, color = Color(0xFFBBBBBB),
                    modifier = Modifier.border(1.dp, Color(0xFF333333), CircleShape).padding(horizontal = 12.dp, vertical = 5.dp),
                )
            }
        }
        Box(Modifier.weight(1f).padding(horizontal = 10.dp).height(1.dp).background(Color(0xFF555555)))
        Box(
            Modifier.border(1.dp, Color.White, RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 18.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(time, fontSize = 30.sp, fontFamily = style.family, fontWeight = style.weight, color = Color.White, maxLines = 1)
        }
    }
}
