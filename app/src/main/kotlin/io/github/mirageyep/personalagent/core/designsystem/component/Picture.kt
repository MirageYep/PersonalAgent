package io.github.mirageyep.personalagent.core.designsystem.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.mirageyep.personalagent.R

/** A picture in a place whose size [modifier] gives. One that cannot be read shows a small [sign] in the middle instead. */
@Composable
fun Picture(
    model: Any,
    description: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    alpha: Float = 1f,
    sign: Color = MaterialTheme.colorScheme.onSurfaceVariant
) {
    var unreadable by remember(model) { mutableStateOf(false) }
    Box(modifier, contentAlignment = Alignment.Center) {
        AsyncImage(
            model = model,
            contentDescription = description,
            contentScale = contentScale,
            alpha = alpha,
            onSuccess = { unreadable = false },
            onError = { unreadable = true },
            modifier = Modifier.fillMaxSize()
        )
        if (unreadable) {
            Icon(painterResource(R.drawable.ic_broken_image), contentDescription = null, Modifier.size(24.dp), sign)
        }
    }
}
