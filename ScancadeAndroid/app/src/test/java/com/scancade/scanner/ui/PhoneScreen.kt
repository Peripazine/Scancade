package com.scancade.scanner.ui

import android.graphics.Insets
import android.graphics.Rect
import android.view.DisplayCutout
import android.view.View.MeasureSpec
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.view.WindowInsets
import android.view.WindowManager

/**
 * The screen of a phone with its bars, in pixels. The test tool knows no bars and gives every window the size it asks for,
 * so this puts a window where a real phone would: by Android's own rules, which are hidden from apps.
 */
class PhoneScreen(
    val width: Int,
    val height: Int,
    private val status: Int,
    private val navigation: Int,
    /** A camera in the status bar. */
    private val cutout: Boolean = true,
    /** Held sideways, the bar with three buttons is at the right. */
    private val navigationAtRight: Boolean = false,
) {
    /** What nothing covers. */
    val free = Rect(0, status, width - if (navigationAtRight) navigation else 0, height - if (navigationAtRight) 0 else navigation)

    private val layout = Class.forName("android.view.WindowLayout")
    private val stateType = Class.forName("android.view.InsetsState")
    private val framesType = Class.forName("android.window.ClientWindowFrames")

    private val state: Any = stateType.getConstructor().newInstance().also { state ->
        stateType.getMethod("setDisplayFrame", Rect::class.java).invoke(state, Rect(0, 0, width, height))
        fun bar(id: Int, type: Int, at: Rect) {
            val source = stateType.getMethod("getOrCreateSource", Int::class.java, Int::class.java).invoke(state, id, type)!!
            source.javaClass.getMethod("setFrame", Rect::class.java).invoke(source, at)
            source.javaClass.getMethod("setVisible", Boolean::class.java).invoke(source, true)
        }
        bar(1, WindowInsets.Type.statusBars(), Rect(0, 0, width, status))
        bar(2, WindowInsets.Type.navigationBars(), if (navigationAtRight) Rect(width - navigation, 0, width, height) else Rect(0, height - navigation, width, height))
        if (cutout) {
            val camera = Rect(width / 2 - 40, 0, width / 2 + 40, status)
            stateType.getMethod("setDisplayCutout", DisplayCutout::class.java).invoke(state, DisplayCutout(Insets.of(0, status, 0, 0), null, camera, null, null))
        }
    }

    /** Where a window ends up on the screen. */
    fun frameOf(window: Window): Rect {
        val decor = window.decorView
        val frames = framesType.getConstructor().newInstance()
        val safe = Rect().also { stateType.getMethod("getDisplayCutoutSafe", Rect::class.java).invoke(state, it) }
        val compute = layout.methods.first { it.name == "computeFrames" }
        compute.invoke(
            layout.getConstructor().newInstance(), window.attributes, state, safe, Rect(0, 0, width, height), FULLSCREEN,
            decor.measuredWidth, decor.measuredHeight, WindowInsets.Type.systemBars(), 1f, frames,
        )
        return Rect(framesType.getField("frame").get(frames) as Rect)
    }

    /** Lays the window out like a phone does: placed, told about the bars that cover it, and measured. */
    fun show(window: Window, settle: () -> Unit): Rect {
        val decor = window.decorView
        var frame = Rect()
        repeat(3) {
            frame = frameOf(window)
            val calculate = stateType.methods.first { it.name == "calculateInsets" && it.returnType == WindowInsets::class.java }
            val how = listOf(window.attributes.softInputMode, window.attributes.flags, 0, window.attributes.type, 1, null)
            // Before Android 15, it also asks whether the bars are always taken off.
            val flags = List(calculate.parameterCount - 2 - how.size) { false }
            val insets = calculate.invoke(state, frame, null, *flags.toTypedArray(), *how.toTypedArray()) as WindowInsets
            decor.dispatchApplyWindowInsets(insets)
            settle()
            fun spec(wanted: Int, given: Int) = when (wanted) {
                MATCH_PARENT -> MeasureSpec.makeMeasureSpec(given, MeasureSpec.EXACTLY)
                WRAP_CONTENT -> MeasureSpec.makeMeasureSpec(given, MeasureSpec.AT_MOST)
                else -> MeasureSpec.makeMeasureSpec(wanted, MeasureSpec.EXACTLY)
            }
            val asked: WindowManager.LayoutParams = window.attributes
            decor.forceLayout()
            decor.measure(spec(asked.width, frame.width()), spec(asked.height, frame.height()))
            decor.layout(0, 0, decor.measuredWidth, decor.measuredHeight)
        }
        return frame
    }

    private companion object {
        /** WindowConfiguration.WINDOWING_MODE_FULLSCREEN */
        const val FULLSCREEN = 1
    }
}
