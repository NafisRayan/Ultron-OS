package app

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import app.res.*
import io.github.vinceglb.filekit.FileKit
import org.jetbrains.compose.resources.painterResource

fun main() {
    FileKit.init(appId = "app.assistant")
    application {
        Window(::exitApplication, rememberWindowState(size = DpSize(1240.dp, 820.dp)), title = PRODUCT, icon = painterResource(Res.drawable.icon)) {
            window.minimumSize = java.awt.Dimension(360, 560)
            window.background = java.awt.Color(9, 9, 9)
            App()
        }
    }
}
