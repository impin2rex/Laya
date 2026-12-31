package com.music.laya.ui.screens

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.music.laya.data.settings.LibrarySort
import com.music.laya.data.settings.LibraryViewType
import com.music.laya.data.model.HomeShelf
import com.music.laya.data.model.ShelfItem
import com.music.laya.data.model.UiState
import com.music.laya.ui.AppUi
import com.music.laya.ui.AppUiHost
import com.music.laya.ui.home.HomeDialInputs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals

/** Home's title scrolls off with the page, and the status bar is told what artwork then sits under it. */
@OptIn(ExperimentalMaterial3Api::class)
class HomeTitleTest {
    @Test
    fun darkCoverUnderTheStatusBarIsReported() {
        com.music.laya.data.settings.AppSettings.init(com.russhwolf.settings.MapSettings(), com.music.laya.data.settings.AppSettingsHost())
        AppUi.install(object : AppUiHost {
            override val swipeToPlayNext = MutableStateFlow(false)
            override val homeRecentsViewType = MutableStateFlow(LibraryViewType.GRID)
            override fun setHomeRecentsViewType(value: LibraryViewType) = Unit
            override val pinnedPlaylists = MutableStateFlow(emptyList<String>())
            override val librarySort = MutableStateFlow(LibrarySort.entries.first())
            @Composable
            override fun downloadedIds() = emptySet<String>()
        })
        val art = File.createTempFile("cover", ".png").apply { deleteOnExit() }
        ImageIO.write(
            BufferedImage(300, 300, BufferedImage.TYPE_INT_RGB).apply { createGraphics().run { color = Color(20, 20, 30); fillRect(0, 0, 300, 300) } },
            "png", art,
        )
        val shelves = (1..5).map { s ->
            HomeShelf("Shelf $s", (1..5).map { ShelfItem("Mix $it", "Laya", art.toURI().toString(), null, "PL$s$it") })
        }
        val list = LazyListState()
        var light: Boolean? = null
        val scene = ImageComposeScene(400, 860, Density(1f)) {
            MaterialTheme(lightColorScheme()) {
                Surface {
                    HomeScreen(
                        state = UiState.Success(shelves), listState = list, onItemClick = { _, _ -> }, onRetry = {},
                        refreshing = false, onRefresh = {}, pullState = PullToRefreshState(),
                        contentPadding = PaddingValues(top = 94.dp, bottom = 80.dp), title = "Listen now",
                        dials = HomeDialInputs(emptyList(), null, {}, UiState.Loading, null, null),
                        onTopIsLight = { light = it },
                    )
                }
            }
        }
        fun run(ms: Long, shot: String) {
            val end = System.nanoTime() + ms * 1_000_000
            var image = scene.render(System.nanoTime())
            while (System.nanoTime() < end) { Thread.sleep(16); image = scene.render(System.nanoTime()) }
            System.getenv("HOME_SHOTS")?.let { File(it, "$shot.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes) }
        }
        try {
            run(2500, "home-top")
            assertEquals(true, light, "the title's row is plain background")
            // Onto the first shelf's card, whichever item it is.
            val feed = list.layoutInfo.totalItemsCount - shelves.size
            runBlocking { list.scrollToItem(feed - 1) }
            run(1200, "home-feed-start")
            assertEquals(true, light, "the feed's title is plain background")
            runBlocking { list.scrollToItem(feed, 120) }
            run(1500, "home-scrolled")
            assertEquals(false, light, "a dark cover is under the status bar")
        } finally {
            scene.close()
        }
    }
}
