package com.paulo.elumem.ui

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.font.FontFamily
import com.paulo.elumem.ui.brand.LocalMarkFrozenTime
import com.paulo.elumem.ui.theme.ElumemTheme
import java.io.File

/** Where screenshot tests write their PNGs (module-relative). */
internal val SHOTS = File("build/shots")

/** Renders [content] in the app theme with the marks frozen at [t] seconds and saves build/shots/[name].png. */
internal fun ComposeContentTestRule.shoot(name: String, t: Float = 1.3f, content: @Composable () -> Unit) {
    mainClock.autoAdvance = true
    setContent {
        CompositionLocalProvider(LocalMarkFrozenTime provides t) {
            ElumemTheme(fonts = FontFamily.Default, reducedMotion = false, content = content)
        }
    }
    waitForIdle()
    save(name)
}

internal fun ComposeContentTestRule.save(name: String) {
    val bmp = onRoot().captureToImage().asAndroidBitmap()
    SHOTS.mkdirs()
    File(SHOTS, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
}
