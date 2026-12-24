package ru.feskolech.yanimetv

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import ru.feskolech.yanimetv.ui.Root
import ru.feskolech.yanimetv.ui.Ui

class MainActivity : ComponentActivity() {
    private lateinit var ui: Ui
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        ui = Ui(App.of(this))
        if (savedInstanceState == null) open(intent)
        setContent { Root(ui) { finish() } }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); open(intent) }
    /** Карточка с главного экрана телевизора: сразу играем с места остановки, «Назад» ведёт на главную. */
    private fun open(i: Intent?) { val u = i?.data ?: return; if (u.scheme != "yanimetv" || u.host != "play") return; val id = u.lastPathSegment?.toIntOrNull()?.takeIf { it > 0 } ?: return; ui.tab("home"); ui.play(id) }
    override fun onStart() { super.onStart(); ui.app.sync.resume(); ui.update.auto() }
    override fun onStop() { super.onStop(); ui.app.store.flush(); ui.app.sync.flush(); ui.app.shelve() }
    override fun onDestroy() { ui.close(); super.onDestroy() }
}
