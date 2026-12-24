package com.autodiagi.vehiclemonitor

import android.graphics.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.autodiagi.vehiclemonitor.ui.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertTrue
import java.io.File

class NavigationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun save(name: String, bitmap: Bitmap) {
        val dir = File(compose.activity.filesDir,"listing").apply { mkdirs() }
        File(dir,name+".png").outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) }
    }

    @Test fun closingCoolantReturnsToOriginAndDoesNotReopenOnLive() {
        fun tab(title: String) = compose.onNode(hasText(title) and hasClickAction() and
            SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.Selected))
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Coolant"))
        compose.onNodeWithText("Coolant").performClick()
        compose.onNodeWithText("Sensor 0105").assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        tab("Home").assertIsSelected()
        tab("Health").performClick()
        tab("Live").performClick()
        tab("Live").assertIsSelected()
        compose.onNodeWithText("Sensor 0105").assertDoesNotExist()
    }

    @Test fun portraitDestinations() {
        val icon = requireNotNull(compose.activity.getDrawable(R.drawable.ic_launcher))
        val bitmap = Bitmap.createBitmap(512,512,Bitmap.Config.ARGB_8888)
        icon.setBounds(0,0,512,512)
        icon.draw(Canvas(bitmap))
        save("icon",bitmap)
        val feature = Bitmap.createBitmap(1024,500,Bitmap.Config.ARGB_8888)
        val canvas = Canvas(feature)
        canvas.drawColor(0xff102a43.toInt())
        icon.setBounds(42,109,324,391)
        icon.draw(canvas)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            textSize = 86f
        }
        canvas.drawText("AutoDiag AI",342f,240f,paint)
        paint.color = 0xff60ede1.toInt()
        paint.typeface = Typeface.DEFAULT
        paint.textSize = 32f
        canvas.drawText("Live OBD-II data and trip reports",346f,305f,paint)
        save("feature",feature)
        for (title in listOf("Home","Live","Health","Trips","Garage","OBD","Home")) {
            val tab = hasText(title) and hasClickAction() and
                SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.Selected)
            compose.onNode(tab).performClick()
            compose.waitForIdle()
            compose.onNode(tab).assertIsSelected()
            if (title != "OBD") save(title,compose.onRoot().captureToImage().asAndroidBitmap())
        }
    }
}
