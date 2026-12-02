package uk.archis.nextdoviaggi

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertEquals
import java.io.File

@OptIn(ExperimentalTestApi::class)
class RoadmapVisualTest {
    @get:Rule val compose = createComposeRule()

    @Test fun savedPositionsAndNavigation() {
        val a = JSONObject().put("label","Tappa sintetica A").put("lat",45.0).put("lon",10.0)
        val b = JSONObject().put("label","Tappa sintetica B").put("lat",45.01).put("lon",10.02)
        val invalid = JSONObject().put("label","Senza coordinate")
        var navigated = ""
        compose.setContent {
            MaterialTheme(colorScheme=darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                        Text("Roadmap", style=MaterialTheme.typography.headlineSmall)
                        Text("Mappa della giornata")
                        RoadmapMap(listOf(1 to a, 2 to b, 3 to invalid),null,false) {
                            navigated = it.str("label")
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("1. Tappa sintetica A").assertExists()
        compose.onNodeWithText("2. Tappa sintetica B").assertExists()
        compose.onNodeWithText("3. Senza coordinate").assertDoesNotExist()
        compose.onNodeWithText("Carica cartografia Geoapify").assertDoesNotExist()
        compose.onNodeWithText("+ Zoom").performClick()
        compose.onNodeWithText("− Zoom").performClick()
        compose.onNodeWithText("Centra").performClick()
        compose.waitForIdle()
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val directory=context.filesDir
        val image=compose.onRoot().captureToImage().asAndroidBitmap()
        File(directory,"roadmap-visual.png").outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)}
        compose.onAllNodesWithText("Naviga")[0].performScrollTo().performClick()
        compose.runOnIdle{assertEquals("Tappa sintetica A",navigated)}
    }

    @Test fun mapTilesRequireExplicitConsent() {
        val location = JSONObject().put("label", "Tappa sintetica").put("lat", 45.0).put("lon", 10.0)
        val tile = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        var requests = 0
        var coordinates = listOf(-1, -1, -1)
        val loader: (Int, Int, Int, (Bitmap) -> Unit) -> Unit = { z, x, y, done ->
            requests++
            coordinates = listOf(z, x, y)
            done(tile)
        }
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    RoadmapMap(listOf(1 to location), loader, false) {}
                }
            }
        }
        compose.onNodeWithText("Carica cartografia Geoapify").performClick()
        compose.onNodeWithText("Caricare la cartografia?").assertExists()
        compose.onNodeWithText("Annulla").performClick()
        compose.runOnIdle { assertEquals(0, requests) }

        compose.onNodeWithText("Carica cartografia Geoapify").performClick()
        compose.onNodeWithText("Carica").performClick()
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals(1, requests)
            assertEquals(true, coordinates[0] in 0..18)
            assertEquals(true, coordinates[1] in 0 until (1 shl coordinates[0]))
            assertEquals(true, coordinates[2] in 0 until (1 shl coordinates[0]))
        }
        compose.onNodeWithText("Geoapify · © OpenMapTiles · © OpenStreetMap contributors").assertExists()
    }
}
