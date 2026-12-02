package uk.archis.nextdoviaggi

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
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

    @Test fun savedPositionsAndSelection() {
        val a = JSONObject().put("label","Tappa sintetica A").put("address","Strada, Venezia, Italia").put("lat",45.5).put("lon",12.35)
        val b = JSONObject().put("label","Tappa sintetica B").put("address","Street, Los Angeles, CA, USA").put("lat",34.0).put("lon",-118.2)
        val c = JSONObject().put("label","Tappa sintetica C").put("address","Road, Los Angeles, CA, USA").put("lat",34.0).put("lon",-118.2).put("reached",true)
        val invalid = JSONObject().put("label","Senza coordinate")
        var selected by androidx.compose.runtime.mutableStateOf<Int?>(1)
        compose.setContent {
            MaterialTheme(colorScheme=darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                        Text("Roadmap", style=MaterialTheme.typography.headlineSmall)
                        Text("Mappa della giornata")
                        RoadmapMap(listOf(1 to a, 2 to b, 3 to c, 4 to invalid),null,false,selected) { selected=it }
                    }
                }
            }
        }
        compose.onNodeWithContentDescription("Indicatore 1: Tappa sintetica A").assertExists()
        compose.onNodeWithContentDescription("Indicatore 2: Tappa sintetica B").assertExists()
        compose.onNodeWithContentDescription("Indicatore 3: Tappa sintetica C").assertExists()
        compose.onNodeWithContentDescription("Indicatore 4: Senza coordinate").assertDoesNotExist()
        compose.onNodeWithText("Venezia").performClick()
        compose.onNodeWithContentDescription("Indicatore 1: Tappa sintetica A").assertExists()
        compose.onNodeWithContentDescription("Indicatore 2: Tappa sintetica B").assertDoesNotExist()
        compose.onNodeWithText("Los Angeles").performClick()
        compose.onNodeWithContentDescription("Indicatore 2: Tappa sintetica B").performClick()
        compose.runOnIdle{assertEquals(2,selected)}
        compose.onNodeWithContentDescription("Indicatore 3: Tappa sintetica C").performClick()
        compose.runOnIdle{assertEquals(3,selected)}
        compose.onNodeWithText("Panoramica").performClick()
        compose.onNodeWithText("+ Zoom").performClick()
        compose.onNodeWithText("− Zoom").performClick()
        compose.onNodeWithText("Centra").performClick()
        compose.waitForIdle()
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val image=compose.onRoot().captureToImage().asAndroidBitmap()
        File(context.filesDir,"roadmap-visual.png").outputStream().use{image.compress(Bitmap.CompressFormat.PNG,100,it)}
    }

    @Test fun mapTilesLoadAutomatically() {
        val location = JSONObject().put("label","Tappa sintetica").put("lat",45.0).put("lon",10.0)
        val tile = Bitmap.createBitmap(768,768,Bitmap.Config.ARGB_8888)
        var requests=0
        var coordinates=listOf(-1,-1,-1)
        val loader:suspend (Int,Int,Int)->Bitmap={z,x,y->requests++;coordinates=listOf(z,x,y);tile}
        compose.setContent {
            MaterialTheme(colorScheme=darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    RoadmapMap(listOf(1 to location),loader,false,1){}
                }
            }
        }
        compose.waitForIdle()
        compose.runOnIdle{
            assertEquals(1,requests)
            assertEquals(true,coordinates[0] in 0..18)
            assertEquals(true,coordinates[1] in 0 until (1 shl coordinates[0]))
            assertEquals(true,coordinates[2] in 0 until (1 shl coordinates[0]))
        }
        compose.onNodeWithText("Geoapify · © OpenMapTiles · © OpenStreetMap contributors").assertExists()
    }
}
