package com.ardia.android.reading

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import com.ardia.android.ui.tone
import com.ardia.browser.Page
import com.ardia.phone.EdgeHoldHost
import com.ardia.phone.PageFrame

/** The page of a tab. Its summary and its reader close when it goes somewhere else. */
@Composable
fun ReadingPageHost(page: Page, reading: Reading, swipeMode: String, hold: EdgeHoldHost?, onSwipedPastBack: () -> Unit) {
    val view by page.view.collectAsState()
    val surface = MaterialTheme.colorScheme.surface.toArgb()
    LaunchedEffect(page, reading) {
        page.state.collect { reading.sawPage(page.id, it.url, it.isLoading) }
    }
    AndroidView(
        factory = { context -> PageFrame(context).apply { pullToRefresh = true } },
        update = { frame ->
            frame.page = page
            frame.swipeMode = swipeMode
            frame.onSwipedPastBack = onSwipedPastBack
            frame.edgeHold = hold
            frame.pullTone = { it.tone() ?: surface }
            frame.show(view)
        },
        onRelease = { frame -> frame.release() },
        modifier = Modifier.fillMaxSize(),
    )
}
