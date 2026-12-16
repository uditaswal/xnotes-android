package com.xnotes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.xnotes.R
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.delay

/**
 * The mini player for [ReadAloud]: Back and Forward by sentence, Play or Pause, the speed (a tap
 * steps 0.75 to 2x), the voice, and Stop, over the sentence being read. It floats at the foot of
 * the screen without taking focus, so the note stays usable under it. With no offline voice
 * installed it says how to add one instead.
 */
@Composable
internal fun ReadAloudPill() {
    if (!ReadAloud.active) return
    LaunchedEffect(Unit) {
        while (true) {
            ReadAloud.checkDocument()
            delay(1000)
        }
    }
    val palette = LocalPalette.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val shape = RoundedCornerShape(26.dp)
    val lift = with(density) { 84.dp.roundToPx() }
    Popup(
        alignment = Alignment.BottomCenter,
        offset = IntOffset(0, -lift),
        properties = PopupProperties(focusable = false, clippingEnabled = false),
    ) {
        Column(
            Modifier.padding(horizontal = 12.dp).widthIn(max = 460.dp).testTag("read-aloud-pill")
                .background(palette.panel.toComposeColor(), shape)
                .border(1.dp, palette.border.toComposeColor(), shape)
                .clip(shape)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            when {
                ReadAloud.noVoice -> NoVoice()
                ReadAloud.empty -> Notice(stringResource(R.string.read_aloud_nothing))
                ReadAloud.failed -> NoVoice(failed = true)
                ReadAloud.loading -> Notice(stringResource(R.string.read_aloud_loading))
                else -> Player()
            }
        }
    }
}

@Composable
private fun Notice(text: String) {
    val palette = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(text, Modifier.weight(1f).padding(start = 6.dp), color = palette.text.toComposeColor(), fontSize = 13.sp)
        PillButton(XnotesIcons.close, stringResource(R.string.read_aloud_close), "read-aloud-close") { ReadAloud.stop() }
    }
}

/** No offline voice (or the one in use failed): says so, with the way to the system settings that add one. */
@Composable
private fun NoVoice(failed: Boolean = false) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(Modifier.weight(1f).padding(start = 6.dp)) {
            Text(
                stringResource(if (failed) R.string.read_aloud_failed else R.string.read_aloud_no_voice),
                color = palette.text.toComposeColor(),
                fontSize = 13.sp,
            )
            Text(
                stringResource(R.string.read_aloud_open_settings),
                Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { ReadAloud.openVoiceSettings(context) }
                    .padding(vertical = 6.dp).testTag("read-aloud-settings"),
                color = palette.accent.toComposeColor(),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
        }
        PillButton(XnotesIcons.close, stringResource(R.string.read_aloud_close), "read-aloud-close") { ReadAloud.stop() }
    }
}

@Composable
private fun Player() {
    val palette = LocalPalette.current
    var voiceMenu by remember { mutableStateOf(false) }
    Text(
        ReadAloud.sentence,
        Modifier.padding(horizontal = 6.dp).testTag("read-aloud-sentence"),
        color = palette.textDim.toComposeColor(),
        fontSize = 12.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        PillButton(XnotesIcons.prev, stringResource(R.string.read_aloud_back), "read-aloud-back") { ReadAloud.back() }
        PillButton(
            if (ReadAloud.playing) XnotesIcons.pause else XnotesIcons.play,
            stringResource(if (ReadAloud.playing) R.string.read_aloud_pause else R.string.read_aloud_play),
            "read-aloud-toggle",
        ) { ReadAloud.toggle() }
        PillButton(XnotesIcons.next, stringResource(R.string.read_aloud_forward), "read-aloud-forward") { ReadAloud.forward() }
        val speed = speedText(ReadAloud.rate)
        val speedLabel = stringResource(R.string.read_aloud_speed, speed)
        Text(
            speed,
            Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(20.dp))
                .semantics { contentDescription = speedLabel }
                .clickable(role = Role.Button) { ReadAloud.cycleRate() }
                .padding(horizontal = 12.dp, vertical = 10.dp).testTag("read-aloud-speed"),
            color = palette.text.toComposeColor(),
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
        )
        Box {
            PillButton(XnotesIcons.speaker, stringResource(R.string.read_aloud_voice), "read-aloud-voice") { voiceMenu = true }
            DropdownMenu(expanded = voiceMenu, onDismissRequest = { voiceMenu = false }) {
                // The voice in use is marked, so the menu says what is playing now.
                ChoiceMenuItem(ReadAloud.pickedVoice == null, onClick = { voiceMenu = false; ReadAloud.pickVoice(null) }) { c ->
                    Text(stringResource(R.string.read_aloud_system_voice), color = c)
                }
                for (voice in ReadAloud.voices) {
                    ChoiceMenuItem(ReadAloud.pickedVoice == voice.name, onClick = { voiceMenu = false; ReadAloud.pickVoice(voice.name) }) { c ->
                        Text(voice.label, color = c)
                    }
                }
            }
        }
        PillButton(XnotesIcons.close, stringResource(R.string.read_aloud_close), "read-aloud-close") { ReadAloud.stop() }
    }
}

/** "1x", "1.5x", "0.75x". */
private fun speedText(rate: Float): String {
    val whole = rate == rate.toInt().toFloat()
    return (if (whole) rate.toInt().toString() else rate.toString().trimEnd('0')) + "×"
}

@Composable
private fun PillButton(icon: ImageVector, label: String, tag: String, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Box(
        Modifier.size(40.dp).clip(RoundedCornerShape(20.dp)).testTag(tag)
            .semantics { contentDescription = label }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = palette.text.toComposeColor())
    }
}
