package app.assistant

import android.os.Bundle
import androidx.activity.ComponentActivity
import app.showApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showApp()
    }
}
