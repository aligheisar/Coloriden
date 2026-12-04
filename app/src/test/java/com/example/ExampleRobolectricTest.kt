package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.core.app.ApplicationProvider
import com.example.analysis.CenterColorExtractor
import com.example.analysis.ColorNamingEngine
import com.example.analysis.ImageCropper
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `app name matches Color Iden`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("Color Iden", appName)
  }

  @Test
  fun `color naming and hex conversion are deterministic`() {
    val cobalt = Color.rgb(42, 92, 242)
    assertEquals("#2A5CF2", ColorNamingEngine.toHex(cobalt))
    assertEquals("Cobalt Blue", ColorNamingEngine.nameColor(cobalt))
    assertEquals("COOL", ColorNamingEngine.classifyColorFamily(cobalt))
  }

  @Test
  fun `center crop and palette extraction capture center object colors`() = runTest {
    val bitmap = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
    val coral = Color.rgb(255, 102, 82)
    for (y in 0 until 200) {
      for (x in 0 until 200) {
        val color = if (x in 50 until 150 && y in 50 until 150) coral else Color.BLACK
        bitmap.setPixel(x, y, color)
      }
    }

    val cropped = ImageCropper.cropCenterNormalized(bitmap, 0.45f, 0.45f)
    val swatches = CenterColorExtractor.extractPalette(cropped, maxColors = 3)

    assertTrue(swatches.isNotEmpty())
    assertEquals("Coral Pop", swatches.first().name)
    assertTrue(
      ColorNamingEngine.perceptualDistance(
        Color.rgb(255, 102, 82),
        swatches.first().argb
      ) < 25.0
    )
  }
}
