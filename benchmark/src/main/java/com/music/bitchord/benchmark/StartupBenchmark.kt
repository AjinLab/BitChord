package com.music.bitchord.benchmark

import android.content.Intent
import android.os.SystemClock
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Cold-start harness for the download-index change. Runs only on the Linux
 * emulators; the physical phone is deliberately out of scope.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class StartupBenchmark {
    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    @Test
    fun coldStartEmpty() {
        seed("empty", 0)
        startup("empty", iterations = 10)
    }

    @Test
    fun coldStart100() {
        seed("100", 100)
        startup("100", iterations = 10)
    }

    @Test
    fun coldStartLarge() {
        seed("large", 2_000)
        startup("large", iterations = 10)
    }

    @Test
    fun coldStartMediaNotificationIntent() {
        seed("large", 2_000)
        val contentIntent = Intent(Intent.ACTION_MAIN).apply {
            setClassName(PACKAGE, "com.music.bitchord.MainActivity")
            addCategory(Intent.CATEGORY_LAUNCHER)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        benchmarkRule.measureRepeated(
            packageName = PACKAGE,
            metrics = listOf(StartupTimingMetric()),
            compilationMode = CompilationMode.Partial(),
            startupMode = StartupMode.COLD,
            iterations = 5,
            setupBlock = {
                pressHome()
                device.waitForIdle(1_000)
            },
        ) {
            startActivityAndWait(contentIntent)
        }
    }

    private fun startup(scenario: String, iterations: Int) {
        benchmarkRule.measureRepeated(
            packageName = PACKAGE,
            metrics = listOf(StartupTimingMetric()),
            compilationMode = CompilationMode.Partial(),
            startupMode = StartupMode.COLD,
            iterations = iterations,
            setupBlock = {
                pressHome()
                device.waitForIdle(1_000)
            },
        ) {
            startActivityAndWait()
        }
    }

    private fun seed(scenario: String, tracks: Int) {
        shell("pm clear $PACKAGE")
        shell(
            "am broadcast -f 0x20 -n $PACKAGE/$RECEIVER " +
                "-a com.music.bitchord.benchmark.SEED " +
                "--es scenario $scenario --ei tracks $tracks",
        )
        awaitProbe("seed", "SEED scenario=$scenario", 180_000)
        shell("am force-stop $PACKAGE")
        // Leave the package unstopped so CompilationMode.Partial can deliver its
        // profile-install broadcast; measureRepeated still force-stops it for
        // every cold-start iteration.
        shell("am start -W -n $PACKAGE/com.music.bitchord.MainActivity")
        Thread.sleep(1_000)
    }

    private fun awaitProbe(name: String, needle: String, timeoutMs: Long): String {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        val path = "/sdcard/Android/data/$PACKAGE/files/probe/$name.txt"
        val errorPath = "/sdcard/Android/data/$PACKAGE/files/probe/error.txt"
        while (SystemClock.uptimeMillis() < deadline) {
            val out = shell("cat $path 2>/dev/null")
            if (out.contains(needle)) return out
            val error = shell("cat $errorPath 2>/dev/null")
            if (error.isNotEmpty()) error("probe failed: $error")
            Thread.sleep(500)
        }
        error("timed out waiting for probe: $needle")
    }

    private fun shell(command: String): String =
        device.executeShellCommand(command).trim()

    companion object {
        private const val PACKAGE = "com.dev.bitchord.benchmark"
        private const val RECEIVER = "com.music.bitchord.benchmark.BenchmarkProbeReceiver"
    }
}