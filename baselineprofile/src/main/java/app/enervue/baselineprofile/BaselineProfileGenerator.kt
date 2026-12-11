package app.enervue.baselineprofile

import android.content.Intent
import android.util.Base64
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Generates the baseline profile by walking the main user journeys.
 *
 * Pass a GeoCon dashboard link (base64, because `&` would break the device shell) to cover the monitoring
 * screens as well as onboarding:
 * `./gradlew :app:generateBaselineProfile -Pandroid.testInstrumentationRunnerArguments.geoconLink=$(printf '%s' "$LINK" | base64)`
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    private val link: String? = InstrumentationRegistry.getArguments().getString("geoconLink")
        ?.let { String(Base64.decode(it, Base64.DEFAULT)) }

    @Test
    fun generate() = rule.collect(packageName = PACKAGE, maxIterations = 4, stableIterations = 2, includeInStartupProfile = true) {
        pressHome()
        startActivityAndWait()
        device.wait(Until.hasObject(By.text("Overview").pkg(PACKAGE)), 3_000)
        if (device.hasObject(By.text("Welcome to EnerVue")) && link != null) connect(link)
        if (device.hasObject(By.text("Overview"))) browseMainScreens() else typeIntoSetup()
    }

    private fun MacrobenchmarkScope.connect(link: String) {
        val intent = Intent(Intent.ACTION_SEND).setClassName(PACKAGE, "$PACKAGE.MainActivity").setType("text/plain").putExtra(Intent.EXTRA_TEXT, link)
        startActivityAndWait(intent)
        device.findObject(By.scrollable(true))?.scroll(Direction.DOWN, 1f)
        device.wait(Until.findObject(By.textStartsWith("Connect")), 5_000)?.click()
        device.wait(Until.hasObject(By.text("Overview")), 30_000)
    }

    private fun MacrobenchmarkScope.typeIntoSetup() {
        device.findObject(By.clazz("android.widget.EditText"))?.text = "https://example.com/public/dash?sno=PROFILE1&nn=Profile&dc=3&ac=3&lat=10&lon=79"
        device.waitForIdle()
    }

    private fun MacrobenchmarkScope.browseMainScreens() {
        device.wait(Until.hasObject(By.textContains("kWh")), 15_000)
        scrollThrough()
        for (tab in listOf("Analytics", "Events", "Settings", "Overview")) {
            device.findObject(By.text(tab))?.click()
            device.wait(Until.hasObject(By.textContains("kWh")), 20_000)
            device.waitForIdle()
            scrollThrough()
        }
    }

    // Lists recompose as data arrives, so look the list up again for every gesture.
    private fun MacrobenchmarkScope.scrollThrough() {
        repeat(3) { fling(Direction.DOWN) }
        repeat(3) { fling(Direction.UP) }
    }

    private fun MacrobenchmarkScope.fling(direction: Direction) {
        try {
            device.findObject(By.scrollable(true))?.apply { setGestureMargin(device.displayWidth / 5) }?.fling(direction)
        } catch (_: StaleObjectException) {
            device.waitForIdle()
        }
        device.waitForIdle()
    }

    private companion object {
        const val PACKAGE = "app.enervue"
    }
}
