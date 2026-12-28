package com.aria.stream.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.utils.AriaPrefs
import com.aria.stream.utils.PrefsKeys
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class FirstRunHintKind { LONG_PRESS, DRAG }

private data class FirstRunHint(val kind: FirstRunHintKind, val text: String)

private val firstRunHints = listOf(
    FirstRunHint(FirstRunHintKind.LONG_PRESS, "اضغط مطوّلًا على أي بطاقة لعرض خياراتها"),
    FirstRunHint(FirstRunHintKind.DRAG, "اسحب أيقونة التنزيلات النشطة لتغيير مكانها"),
    FirstRunHint(FirstRunHintKind.LONG_PRESS, "اضغط مطوّلًا على زر الإعجاب لعرض من أعجبهم"),
    FirstRunHint(FirstRunHintKind.LONG_PRESS, "اضغط مطوّلًا على أيقونة الحفظ لاختيار حالة المشاهدة")
)

@Composable
fun FirstRunHints(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val prefs = remember { AriaPrefs.get(context) }
    var done by remember {
        mutableStateOf(prefs.getBoolean(PrefsKeys.FIRST_RUN_HINTS_DONE, false))
    }
    if (done) return

    var index by remember { mutableIntStateOf(0) }
    var visible by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        delay(700)
        visible = true
    }

    val finish = {
        prefs.edit().putBoolean(PrefsKeys.FIRST_RUN_HINTS_DONE, true).apply()
        done = true
    }

    val advance = {
        if (index < firstRunHints.lastIndex) {
            index++
        } else {
            finish()
        }
    }

    LaunchedEffect(visible) {
        if (!visible) return@LaunchedEffect
        coroutineScope {
            launch {
                FirstRunHintSignals.longPress.collect {
                    if (firstRunHints[index].kind == FirstRunHintKind.LONG_PRESS) {
                        advance()
                    }
                }
            }
            launch {
                FirstRunHintSignals.downloadsIconDragged.collect {
                    if (firstRunHints[index].kind == FirstRunHintKind.DRAG) {
                        advance()
                    }
                }
            }
        }
    }

    AnimatedVisibility(
        visible = visible,
        modifier = modifier
            .navigationBarsPadding()
            .padding(bottom = 96.dp, start = 24.dp, end = 24.dp),
        enter = fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 2 },
        exit = fadeOut(tween(220))
    ) {
        val shape = RoundedCornerShape(18.dp)
        Row(
            modifier = Modifier
                .widthIn(max = 360.dp)
                .floatingMaterial(
                    shape = shape,
                    color = MaterialTheme.colorScheme.surface,
                    borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                )
                .pressClickable(tier = PressTier.Large) {
                    advance()
                }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = firstRunHints[index].text,
                modifier = Modifier.weight(1f, fill = false),
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onBackground
            )
            AriaIconButton(onClick = finish) {
                Icon(
                    imageVector = AriaIcons.Close,
                    contentDescription = "إغلاق",
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
