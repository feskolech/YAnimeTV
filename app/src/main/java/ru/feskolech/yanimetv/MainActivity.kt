package ru.feskolech.yanimetv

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
        setContent { Root(ui) { finish() } }
    }
    override fun onStart() { super.onStart(); ui.app.sync.resume(); ui.update.auto() }
    override fun onStop() { super.onStop(); ui.app.store.flush(); ui.app.sync.flush() }
    override fun onDestroy() { ui.close(); super.onDestroy() }
}
