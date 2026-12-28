package com.aria.stream.ui.components

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

object FirstRunHintSignals {
    private val _longPress = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    val longPress: SharedFlow<Unit> = _longPress
    private val _downloadsIconDragged = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    val downloadsIconDragged: SharedFlow<Unit> = _downloadsIconDragged
    fun longPressed() { _longPress.tryEmit(Unit) }
    fun downloadsIconDragged() { _downloadsIconDragged.tryEmit(Unit) }
}
