package com.timeleaf.ui.shared

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImagePainter
import coil.compose.SubcomposeAsyncImage
import coil.compose.SubcomposeAsyncImageContent
import coil.request.ImageRequest
import com.timeleaf.BuildConfig
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.auth.resolveAvatarImageUrl

@Composable
internal fun AccountAvatar(
    avatarUrl: String?,
    displayName: String?,
    size: Dp,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.secondaryContainer,
    contentDescription: String? = null,
    tag: String = "",
    avatarScope: String? = null,
    initialCount: Int = 1,
) {
    val context = LocalContext.current
    val serverBaseUrl = SessionStore.serverBaseUrl(context, BuildConfig.API_BASE_URL)
    val viewerScope = SessionStore.userId(context)?.let { "$serverBaseUrl|$it" }
    val cacheScope = avatarScope ?: viewerScope ?: serverBaseUrl
    val fallbackUri = avatarUrl?.let(Uri::parse)?.takeIf {
        it.scheme == "file" || it.scheme == "content"
    }
    val model = remember(avatarUrl, serverBaseUrl, cacheScope) {
        when {
            fallbackUri != null -> fallbackUri
            avatarUrl != null -> resolveAvatarImageUrl(avatarUrl, serverBaseUrl)?.let { url ->
                ImageRequest.Builder(context)
                    .data(url)
                    .memoryCacheKey("$cacheScope|$avatarUrl")
                    .diskCacheKey("$cacheScope|$avatarUrl")
                    .build()
            }
            else -> null
        }
    }
    AccountAvatarImage(
        model = model,
        displayName = displayName,
        size = size,
        modifier = modifier,
        color = color,
        contentDescription = contentDescription,
        tag = tag,
        initialCount = initialCount,
    )
}

@Composable
internal fun AccountAvatarImage(
    model: Any?,
    displayName: String?,
    size: Dp,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.secondaryContainer,
    contentDescription: String? = null,
    tag: String = "",
    initialCount: Int = 1,
) {
    val tagged = if (tag.isEmpty()) modifier else modifier.testTag(tag)
    Box(
        modifier = tagged.size(size).clip(CircleShape).background(color),
        contentAlignment = Alignment.Center,
    ) {
        if (model == null) {
            AccountAvatarFallback(displayName, color, tag, initialCount)
        } else {
            SubcomposeAsyncImage(
                model = model,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            ) {
                if (painter.state is AsyncImagePainter.State.Success) {
                    SubcomposeAsyncImageContent(
                        modifier = if (tag.isEmpty()) Modifier else Modifier.testTag("${tag}_image"),
                    )
                } else {
                    AccountAvatarFallback(displayName, color, tag, initialCount)
                }
            }
        }
    }
}

@Composable
private fun AccountAvatarFallback(displayName: String?, color: Color, tag: String, initialCount: Int) {
    val initial = displayName?.trim()?.split(' ')
        ?.filter(String::isNotBlank)
        ?.take(initialCount)
        ?.joinToString("") { it.first().uppercaseChar().toString() }
    val foreground = if (color.luminance() > 0.5f) Color(0xFF18251D) else Color.White
    if (initial.isNullOrBlank()) {
        Icon(
            Icons.Default.Person,
            contentDescription = null,
            tint = foreground,
            modifier = Modifier.size(18.dp).let {
                if (tag.isEmpty()) it else it.testTag("${tag}_fallback")
            },
        )
    } else {
        Text(
            text = initial,
            color = foreground,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = if (tag.isEmpty()) Modifier else Modifier.testTag("${tag}_initial"),
        )
    }
}
