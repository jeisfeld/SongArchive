package de.jeisfeld.songarchive.sync

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeNotNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PrivateSongAccessTest {
    @Test
    fun verifiesCompanionFromArchiveProcess() {
        val installed = InstrumentationRegistry.getArguments().getString("pluginInstalled")?.toBooleanStrictOrNull()
        assumeNotNull(installed)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals(installed, hasPrivateSongAccess(context))
    }
}
