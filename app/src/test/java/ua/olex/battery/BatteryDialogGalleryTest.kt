package ua.olex.battery

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ua.olex.battery.data.BatterySettings
import ua.olex.battery.ui.Edit
import ua.olex.battery.ui.EditDialogPreview
import ua.olex.family.FamilyTheme
import ua.olex.family.Surfaces

/**
 * The two values typed in a dialog (design capacity, a charger's name), light and dark, at 100 and 200 % font. Robolectric cannot capture
 * a dialog window holding a text field, so the same form is drawn in place on Material's dialog surface (EditDialogPreview).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BatteryDialogGalleryTest {
    @get:Rule val compose = createComposeRule()

    @Test fun rendersBothEditDialogs() {
        val edit = mutableStateOf(Edit.CAPACITY)
        val dark = mutableStateOf(false)
        val font = mutableStateOf(1f)
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, font.value)) {
                FamilyTheme(dark = dark.value) {
                    Box(Modifier.fillMaxSize().background(Surfaces.page), contentAlignment = Alignment.Center) {
                        EditDialogPreview(edit.value, BatterySettings(designMah = 5000), "Desk 45 W")
                    }
                }
            }
        }
        val folder = File("build/reports/battery-gallery").apply { mkdirs() }
        for (theme in listOf(false, true)) for (scale in listOf(1f, 2f)) for (target in Edit.entries) {
            compose.runOnIdle { edit.value = target; dark.value = theme; font.value = scale }
            val image = compose.onRoot().captureToImage().asAndroidBitmap()
            File(folder, "edit-${target.name.lowercase()}-${if (theme) "dark" else "light"}-${scale.toInt()}.png").outputStream()
                .use { out -> check(image.compress(Bitmap.CompressFormat.PNG, 100, out)) }
        }
    }
}
