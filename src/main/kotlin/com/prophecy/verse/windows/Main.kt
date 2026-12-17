package com.prophecy.verse.windows

import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.prophecy.verse.windows.ui.ProphecyWindowsApp

fun main() = application {
    Window(
        onCloseRequest = ::exitApplication,
        title = "ProphecyVerse",
        icon = painterResource("logo.jpg"),
        state = rememberWindowState(width = 1280.dp, height = 800.dp),
    ) {
        ProphecyWindowsApp(onExitApp = ::exitApplication)
    }
}
