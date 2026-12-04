package de.jeisfeld.songarchive.ui.favoritelists

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.jeisfeld.songarchive.ui.settings.SettingsActivity
import de.jeisfeld.songarchive.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FavoriteListReorderingGestureTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun lastRowCanMoveToTheStartAfterScrollingWhileHeld() {
        val rows = mutableStateListOf<Int>().apply { addAll(0..39) }
        val listState = LazyListState(firstVisibleItemIndex = 39)

        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    AppTheme {
                        Box(Modifier.fillMaxWidth().height(200.dp)) {
                            ReorderableFavoriteList(
                                rows = rows,
                                rowKey = { it },
                                modifier = Modifier.fillMaxSize().testTag("reorder-list"),
                                listState = listState,
                                onMove = { from, to -> rows.add(to, rows.removeAt(from)) }
                            ) { _, item ->
                                Text("Row $item", Modifier.fillMaxWidth().height(40.dp))
                            }
                        }
                    }
                }
            }

            val list = compose.onNodeWithTag("reorder-list")
            val lastRow = compose.onNodeWithText("Row 39")
            val start = lastRow.fetchSemanticsNode().boundsInRoot.center -
                list.fetchSemanticsNode().boundsInRoot.topLeft

            compose.mainClock.autoAdvance = false
            try {
                list.performTouchInput { down(start) }
                compose.mainClock.advanceTimeBy(800)
                list.performTouchInput { moveTo(Offset(start.x, 2f)) }
                compose.mainClock.advanceTimeBy(4_000)
                compose.runOnIdle {
                    assertEquals(0, listState.firstVisibleItemIndex)
                    assertEquals((0..39).toList(), rows.toList())
                }
                list.performTouchInput { up() }
            } finally {
                compose.mainClock.autoAdvance = true
            }
            compose.runOnIdle { assertEquals(listOf(39) + (0..38), rows.toList()) }
        }
    }
}
