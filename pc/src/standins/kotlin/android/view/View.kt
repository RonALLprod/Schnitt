package android.view

import android.graphics.Rect

open class View {
    open var keepScreenOn: Boolean = false
    open fun setLayerType(layerType: Int, paint: android.graphics.Paint?) {}
    companion object {
        const val LAYER_TYPE_NONE = 0
        const val LAYER_TYPE_SOFTWARE = 1
        const val LAYER_TYPE_HARDWARE = 2
        val Desktop = View()
    }
    open var systemGestureExclusionRects: List<Rect> = emptyList()
    open val width: Int get() = 0
    open val height: Int get() = 0
    open fun getWindowVisibleDisplayFrame(outRect: Rect) {
        outRect.left = 0
        outRect.top = 0
        outRect.right = 0
        outRect.bottom = 0
    }
}

open class Window {
    open val decorView: View get() = View()
}
