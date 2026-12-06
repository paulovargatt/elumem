package com.paulo.elumem.ui

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.paulo.elumem.ui.brand.ElumemMark
import com.paulo.elumem.ui.brand.LocalMarkFrozenTime
import com.paulo.elumem.ui.brand.MarkState
import com.paulo.elumem.ui.components.ElumemWordmark
import com.paulo.elumem.ui.theme.Lumen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class MarkShotTest {
    @get:Rule val rule = createComposeRule()

    /** Every state at three moments, both variants, plus the wordmark: compare with Brand-Final §03. */
    @Test fun states() = rule.shoot("mark-states") {
        Column(Modifier.background(Lumen.Ground).padding(16.dp), verticalArrangement = Arrangement.spacedBy(36.dp)) {
            for (t in listOf(0.3f, 0.9f, 2.1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    CompositionLocalProvider(LocalMarkFrozenTime provides t) {
                        for (s in listOf(MarkState.Idle, MarkState.Listening, MarkState.Thinking, MarkState.Responding)) {
                            Box(Modifier.padding(8.dp)) { ElumemMark(s, 64.dp) }
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                ElumemMark(MarkState.Static, 24.dp)
                ElumemMark(MarkState.Static, 32.dp)
                ElumemMark(MarkState.Thinking, 32.dp)
                ElumemMark(MarkState.Responding, 32.dp)
                ElumemMark(MarkState.Static, 150.dp)
            }
            ElumemWordmark(164.dp)
        }
    }
}
