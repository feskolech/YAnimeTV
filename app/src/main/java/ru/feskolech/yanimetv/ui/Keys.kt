package ru.feskolech.yanimetv.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val RU = listOf("йцукенгшщзхъ", "фывапролджэ", "ячсмитьбюё")
private val EN = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
private val NUM = listOf("1234567890", "-:!?.,'\"", "&/()+#@*")

/** Клавиатура под пульт: на первом экране только буквы, цифры и знаки за отдельной кнопкой. */
@Composable
fun Keyboard(value: String, modifier: Modifier = Modifier, change: (String) -> Unit) {
    var en by remember { mutableStateOf(false) }; var num by remember { mutableStateOf(false) }
    Column(modifier.width(368.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
        (if (num) NUM else if (en) EN else RU).forEach { r -> Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) { r.forEach { c -> Key("$c", 28) { change(value + c) } } } }
        Row(Modifier.padding(top = 2.dp), Arrangement.spacedBy(4.dp)) {
            Key(if (num) "АБВ" else "123", 46, "num") { num = !num }; Key(if (en) "РУС" else "ENG", 46, "lang") { en = !en; num = false }
            Key("пробел", 104, "space") { change("$value ") }; Key("стереть", 72, "erase") { change(value.dropLast(1)) }; Key("очистить", 84, "clear") { change("") }
        }
    }
}

@Composable
private fun Key(s: String, w: Int, key: String = s, onClick: () -> Unit) { val l = LocalLook.current
    Tap(onClick, key = "key:$key") { on -> Box(Modifier.size(w.dp, 32.dp).background(if (on) l.foc else l.pan, RoundedCornerShape(l.r)).then(if (l.manga) Modifier.border(2.dp, l.ink) else Modifier), Alignment.Center) { T(s, if (s.length > 1) 11.sp else 14.5.sp, color = if (on) l.onFoc else l.fg, w = FontWeight.SemiBold) } }
}

/** Голосовой ввод системы: на пульте с микрофоном слушает пульт. */
@Composable
fun rememberVoice(ui: Ui, prompt: String, done: (String) -> Unit): () -> Unit {
    val go by rememberUpdatedState(done); val pm = LocalContext.current.packageManager
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let { go(it) }
    }
    return {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH).putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU").putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
        // Если распознавателей несколько, система спросит, какой взять. На телевизоре нужен тот, что слушает пульт
        val apps = pm.queryIntentActivities(i, 0).map { it.activityInfo.packageName }.distinct()
        if (apps.size > 1) i.setPackage(apps.firstOrNull { it == "com.google.android.katniss" } ?: apps.first())
        try { launcher.launch(i) } catch (e: ActivityNotFoundException) { ui.say("На этом устройстве нет голосового ввода") } catch (e: SecurityException) { ui.say("Голосовой ввод запрещён в настройках устройства") }
    }
}
