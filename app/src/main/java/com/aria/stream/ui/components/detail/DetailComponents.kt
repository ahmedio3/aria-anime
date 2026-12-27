package com.aria.stream.ui.components.detail

import com.aria.stream.ui.components.shimmerBackground

import com.aria.stream.ui.components.SkeletonItem

import com.aria.stream.ui.components.SkeletonBlock

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.aria.stream.ui.theme.JetBrainsMonoFontFamily
import com.aria.stream.utils.isLatinText
import com.aria.stream.ui.components.AriaButton
import com.aria.stream.ui.components.AriaOutlinedButton
import com.aria.stream.ui.components.pressClickable

/**
 * One cast face with a name under it: extension actor images (full
 * urls) draw in this circle.
 */
@Composable
fun CastCircleCard(name: String, imageUrl: String?, role: String? = null) {
    Column(
        modifier = Modifier.width(66.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            if (!imageUrl.isNullOrBlank()) {
                AsyncImage(
                    model = imageUrl,
                    contentDescription = name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Person,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                    modifier = Modifier
                        .size(24.dp)
                        .align(Alignment.Center)
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = name,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        if (!role.isNullOrBlank()) {
            Text(
                text = role,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
fun DetailSkeleton() {
    // Mirrors DetailHeader's real bounds — full-width backdrop, centred
    // title, meta row, genre chips, action row — so the page does not jump
    // when the data lands (1.4.1). The old skeleton was a padded 200dp box
    // that matched nothing on the page.
    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(290.dp)
                .shimmerBackground()
        )
        Spacer(modifier = Modifier.height(16.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            SkeletonItem(width = 200.dp, height = 30.dp, cornerRadius = 8.dp)
            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SkeletonItem(width = 44.dp, height = 16.dp, cornerRadius = 6.dp)
                SkeletonItem(width = 52.dp, height = 16.dp, cornerRadius = 6.dp)
                SkeletonItem(width = 64.dp, height = 16.dp, cornerRadius = 6.dp)
            }
            Spacer(modifier = Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(3) {
                    SkeletonItem(width = 72.dp, height = 28.dp, cornerRadius = 8.dp)
                }
            }
            Spacer(modifier = Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SkeletonBlock(height = 52.dp, cornerRadius = 14.dp, modifier = Modifier.weight(1.5f))
                SkeletonItem(width = 52.dp, height = 52.dp, cornerRadius = 14.dp)
                SkeletonItem(width = 52.dp, height = 52.dp, cornerRadius = 14.dp)
            }
            Spacer(modifier = Modifier.height(24.dp))
            SkeletonBlock(height = 14.dp, cornerRadius = 6.dp)
            Spacer(modifier = Modifier.height(8.dp))
            SkeletonBlock(height = 14.dp, cornerRadius = 6.dp)
            Spacer(modifier = Modifier.height(8.dp))
            Box(modifier = Modifier.fillMaxWidth(0.7f)) {
                SkeletonBlock(height = 14.dp, cornerRadius = 6.dp)
            }
        }
    }
}

@Composable
fun ErrorContent(msg: String, onRetry: (() -> Unit)? = null) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(200.dp)
            .padding(horizontal = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = msg,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.75f),
                textAlign = TextAlign.Center
            )
            if (onRetry != null) {
                Spacer(modifier = Modifier.height(16.dp))
                AriaOutlinedButton(onClick = onRetry, shape = RoundedCornerShape(50)) {
                    Text(text = "إعادة المحاولة")
                }
            }
        }
    }
}

/**
 * The one primary action button of a detail page ("مشاهدة الآن", "تنزيل
 * المسلسل كاملًا"): MAL and extension pages both draw this.
 */
@Composable
fun DetailPrimaryActionButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fontSize: androidx.compose.ui.unit.TextUnit = 15.sp,
    iconSize: androidx.compose.ui.unit.Dp? = null
) {
    AriaButton(
        onClick = onClick,
        modifier = modifier.height(52.dp),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = if (iconSize != null) Modifier.size(iconSize) else Modifier
            )
            Text(text, color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold, fontSize = fontSize)
        }
    }
}

/**
 * The story block shared by the MAL and extension detail pages: the
 * heading and the overview, Latin text left-to-right in the mono face.
 */
@Composable
fun DetailOverviewSection(
    title: String,
    overview: String?,
    emptyText: String
) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        textAlign = TextAlign.Right,
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(modifier = Modifier.height(6.dp))
    val text = if (overview.isNullOrEmpty()) emptyText else overview
    val latin = isLatinText(overview ?: "")
    // Long stories collapse to a few lines with «عرض المزيد» /
    // «عرض أقل»; the toggle only appears
    // when the text actually overflows the collapsed height.
    var expanded by remember(text) {
        mutableStateOf(false)
    }
    var overflows by remember(text) {
        mutableStateOf(false)
    }
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium.copy(
            lineHeight = 22.sp,
            fontFamily = if (latin) JetBrainsMonoFontFamily else null,
            textDirection = if (latin) TextDirection.Ltr else TextDirection.Unspecified
        ),
        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f),
        textAlign = if (latin) TextAlign.Left else TextAlign.Right,
        maxLines = if (expanded) Int.MAX_VALUE else 4,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { layout ->
            if (!expanded) overflows = layout.hasVisualOverflow
        },
        modifier = Modifier.fillMaxWidth()
    )
    if (overflows || expanded) {
        Text(
            text = if (expanded) "عرض أقل" else "عرض المزيد",
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.bodySmall.copy(
                fontWeight = FontWeight.SemiBold
            ),
            modifier = Modifier
                .padding(top = 4.dp)
                .pressClickable { expanded = !expanded }
                .padding(vertical = 4.dp)
        )
    }
}
