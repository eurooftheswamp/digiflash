package com.digiflash.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import com.digiflash.app.camera.CameraScreen
import com.digiflash.app.diagnostics.DiagnosticsScreen
import com.digiflash.app.ui.DigiFlashTheme
import com.digiflash.app.ui.EditorScreen
import com.digiflash.app.ui.EditorViewModel
import com.digiflash.app.ui.ObsidianBg

private enum class AppRoute { EDITOR, CAMERA, DIAGNOSTICS }

@UnstableApi
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            DigiFlashTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = ObsidianBg) {
                    val vm: EditorViewModel = viewModel()
                    var route by remember { mutableStateOf(AppRoute.EDITOR) }

                    when (route) {
                        AppRoute.EDITOR -> EditorScreen(
                            viewModel = vm,
                            onOpenCamera = { route = AppRoute.CAMERA },
                            onOpenDiagnostics = { route = AppRoute.DIAGNOSTICS },
                        )
                        AppRoute.CAMERA -> CameraScreen(
                            onCaptured = { uri, isVideo ->
                                vm.loadMedia(uri, isVideo)
                                route = AppRoute.EDITOR
                            },
                            onBack = { route = AppRoute.EDITOR },
                        )
                        AppRoute.DIAGNOSTICS -> DiagnosticsScreen(
                            onBack = { route = AppRoute.EDITOR },
                        )
                    }
                }
            }
        }
    }
}
