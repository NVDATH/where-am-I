package com.example.whereami

import android.content.Context
import android.speech.tts.TextToSpeech
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Text
import java.util.Locale
import kotlin.math.roundToInt

private val BUTTON_SHAPE = RoundedCornerShape(24.dp)
private val IDLE_COLOR = Color(0xFF333333)
private val SELECTED_COLOR = Color(0xFF1565C0)

@Composable
fun SettingsButton(
    label: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    description: String? = null,
    onClick: () -> Unit
) {
    // A description replaces the visible text; having both makes TalkBack read twice
    val spoken = if (description == null) {
        Modifier
    } else {
        Modifier.clearAndSetSemantics { contentDescription = description }
    }
    Label(
        label,
        modifier
            .background(IDLE_COLOR, BUTTON_SHAPE)
            .clickable(role = Role.Button, onClick = onClick),
        spoken
    )
}

@Composable
private fun Label(text: String, modifier: Modifier, textModifier: Modifier = Modifier) {
    Box(modifier = modifier.heightIn(min = 48.dp).padding(8.dp), contentAlignment = Alignment.Center) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 16.sp,
            textAlign = TextAlign.Center,
            modifier = textModifier
        )
    }
}

@Composable
private fun Option(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Label(
        label,
        modifier
            .background(if (selected) SELECTED_COLOR else IDLE_COLOR, BUTTON_SHAPE)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
    )
}

@Composable
private fun Stepper(name: String, value: Float, onChange: (Float) -> Unit) {
    val shown = String.format(Locale.US, "%.1f", value)
    fun step(delta: Float) {
        // Rounded to one decimal so repeated steps do not drift
        onChange(((value + delta).coerceIn(0.5f, 3f) * 10).roundToInt() / 10f)
    }
    Text(text = "$name $shown", color = Color.White, fontSize = 16.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsButton("−", Modifier.width(64.dp), "ลด$name ตอนนี้ $shown") { step(-0.1f) }
        SettingsButton("+", Modifier.width(64.dp), "เพิ่ม$name ตอนนี้ $shown") { step(0.1f) }
    }
}

@Composable
fun IntervalPanel(interval: Int, onInterval: (Int) -> Unit) {
    Text(text = "อัปเดตต่อเนื่อง (นาที)", color = Color.White, fontSize = 16.sp)
    Option("ปิด", interval == 0, Modifier.width(72.dp)) { onInterval(0) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(1, 2, 3).forEach {
            Option("$it", interval == it, Modifier.width(48.dp)) { onInterval(it) }
        }
    }
    Option("5", interval == 5, Modifier.width(72.dp)) { onInterval(5) }
}

@Composable
fun SpeechPanel() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    listOf(
        PREF_DISTANCE to "ระยะห่าง",
        PREF_SECOND to "สถานที่แห่งที่สอง",
        PREF_ROAD to "ถนน",
        PREF_AREA to "ตำบลและอำเภอ",
        PREF_PROVINCE to "จังหวัด",
        PREF_DIRECTION to "ทิศทาง",
        PREF_ACCURACY to "เตือนตำแหน่งคลาดเคลื่อน",
        PREF_SKIP_SAME to "ไม่พูดซ้ำเมื่ออยู่ที่เดิม"
    ).forEach { (key, label) ->
        var checked by remember { mutableStateOf(prefs.getBoolean(key, true)) }
        Label(
            if (checked) "☑ $label" else "☐ $label",
            Modifier
                .fillMaxWidth()
                .toggleable(value = checked, role = Role.Checkbox) {
                    checked = it
                    prefs.edit().putBoolean(key, it).apply()
                }
        )
    }
}

@Composable
fun VoicePanel() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    var rate by remember { mutableStateOf(prefs.getFloat(PREF_RATE, 1f)) }
    var pitch by remember { mutableStateOf(prefs.getFloat(PREF_PITCH, 1f)) }
    var engine by remember { mutableStateOf(prefs.getString(PREF_ENGINE, "") ?: "") }
    var engines by remember { mutableStateOf(emptyList<TextToSpeech.EngineInfo>()) }
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }

    DisposableEffect(engine) {
        var created: TextToSpeech? = null
        created = TextToSpeech(context, { status ->
            if (status == TextToSpeech.SUCCESS) {
                engines = created?.engines.orEmpty()
                tts = created
            }
        }, engine.ifEmpty { null })
        onDispose {
            tts = null
            created?.shutdown()
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Stepper("ความเร็วเสียง", rate) {
            rate = it
            prefs.edit().putFloat(PREF_RATE, it).apply()
        }
        Stepper("พิช", pitch) {
            pitch = it
            prefs.edit().putFloat(PREF_PITCH, it).apply()
        }

        Text(text = "เอนจินเสียง", color = Color.White, fontSize = 16.sp)
        val choices = listOf("" to "ค่าเริ่มต้นของเครื่อง") + engines.map { it.name to it.label }
        choices.forEach { (name, label) ->
            Option(label, engine == name, Modifier.fillMaxWidth()) {
                    engine = name
                prefs.edit().putString(PREF_ENGINE, name).apply()
            }
        }

        SettingsButton("ลองฟังเสียง") {
            tts?.let {
                it.language = Locale("th", "TH")
                it.setSpeechRate(rate)
                it.setPitch(pitch)
                it.speak("คุณอยู่ใกล้ร้านสะดวกซื้อ ห่างประมาณ 10 เมตร", TextToSpeech.QUEUE_FLUSH, null, "sample")
            }
        }
    }
}
