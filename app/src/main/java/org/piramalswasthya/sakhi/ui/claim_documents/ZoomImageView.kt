package org.piramalswasthya.sakhi.ui.claim_documents

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.appcompat.widget.AppCompatImageView

/** Shows an image fitted to the view, with pinch or double-tap to zoom and drag to move. */
class ZoomImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : AppCompatImageView(context, attrs) {

    private val zoomMatrix = Matrix()
    private var scale = MIN_SCALE

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoomTo(scale * detector.scaleFactor, detector.focusX, detector.focusY)
                return true
            }
        }
    )

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true

            override fun onDoubleTap(e: MotionEvent): Boolean {
                zoomTo(if (scale > MIN_SCALE) MIN_SCALE else DOUBLE_TAP_SCALE, e.x, e.y)
                return true
            }

            override fun onScroll(
                e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float
            ): Boolean {
                zoomMatrix.postTranslate(-distanceX, -distanceY)
                keepInView()
                return true
            }
        }
    )

    init {
        scaleType = ScaleType.MATRIX
    }

    override fun setImageDrawable(drawable: Drawable?) {
        super.setImageDrawable(drawable)
        fitImage()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        fitImage()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        if (!scaleDetector.isInProgress) gestureDetector.onTouchEvent(event)
        return true
    }

    private fun imageSize(): RectF? = drawable
        ?.takeIf { it.intrinsicWidth > 0 && it.intrinsicHeight > 0 && width > 0 && height > 0 }
        ?.let { RectF(0f, 0f, it.intrinsicWidth.toFloat(), it.intrinsicHeight.toFloat()) }

    private fun fitImage() {
        val image = imageSize() ?: return
        scale = MIN_SCALE
        zoomMatrix.setRectToRect(
            image, RectF(0f, 0f, width.toFloat(), height.toFloat()), Matrix.ScaleToFit.CENTER
        )
        imageMatrix = zoomMatrix
    }

    private fun zoomTo(target: Float, focusX: Float, focusY: Float) {
        val newScale = target.coerceIn(MIN_SCALE, MAX_SCALE)
        zoomMatrix.postScale(newScale / scale, newScale / scale, focusX, focusY)
        scale = newScale
        keepInView()
    }

    /** Stops the image from being dragged off the screen, and centres it when it is smaller. */
    private fun keepInView() {
        val bounds = imageSize() ?: return
        zoomMatrix.mapRect(bounds)
        zoomMatrix.postTranslate(
            correction(bounds.left, bounds.right, width.toFloat()),
            correction(bounds.top, bounds.bottom, height.toFloat())
        )
        imageMatrix = zoomMatrix
    }

    private fun correction(start: Float, end: Float, viewSize: Float): Float = when {
        end - start <= viewSize -> (viewSize - (end - start)) / 2 - start
        start > 0 -> -start
        end < viewSize -> viewSize - end
        else -> 0f
    }

    private companion object {
        const val MIN_SCALE = 1f
        const val DOUBLE_TAP_SCALE = 2.5f
        const val MAX_SCALE = 5f
    }
}
