package com.ahmed.island

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView

/** Sends a PendingIntent and asks the system to allow it to open an activity from the background. */
object Launch {
    fun send(ctx: Context, pi: PendingIntent) {
        try {
            val o = ActivityOptions.makeBasic()
            if (Build.VERSION.SDK_INT >= 34) {
                try {
                    o.javaClass.getMethod("setPendingIntentBackgroundActivityStartMode", Int::class.javaPrimitiveType!!)
                        .invoke(o, 1)
                } catch (e: Exception) {
                }
            }
            pi.send(ctx, 0, null, null, null, null, o.toBundle())
        } catch (e: Exception) {
            try {
                pi.send()
            } catch (e2: Exception) {
            }
        }
    }
}

/** Image clipped to a rounded rectangle or a circle. */
fun roundImage(ctx: Context, d: Drawable?, radiusPx: Float, circle: Boolean): ImageView =
    ImageView(ctx).apply {
        setImageDrawable(d)
        scaleType = ImageView.ScaleType.CENTER_CROP
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                val r = if (circle) minOf(view.width, view.height) / 2f else radiusPx
                outline.setRoundRect(0, 0, view.width, view.height, r)
            }
        }
    }

/** Round media button drawn by hand so it looks the same on every phone. */
class GlyphButton(ctx: Context, private val kind: String, private val bg: Int, private val fg: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) / 2f
        p.style = Paint.Style.FILL
        p.color = bg
        c.drawCircle(cx, cy, r, p)
        p.color = fg
        val s = r * 0.42f
        when (kind) {
            "play" -> {
                val path = Path()
                path.moveTo(cx - s * 0.7f, cy - s)
                path.lineTo(cx + s, cy)
                path.lineTo(cx - s * 0.7f, cy + s)
                path.close()
                c.drawPath(path, p)
            }
            "pause" -> {
                val bw = s * 0.62f
                c.drawRoundRect(RectF(cx - s * 0.9f, cy - s, cx - s * 0.9f + bw, cy + s), 4f, 4f, p)
                c.drawRoundRect(RectF(cx + s * 0.9f - bw, cy - s, cx + s * 0.9f, cy + s), 4f, 4f, p)
            }
            "next" -> {
                val path = Path()
                path.moveTo(cx - s, cy - s)
                path.lineTo(cx + s * 0.55f, cy)
                path.lineTo(cx - s, cy + s)
                path.close()
                c.drawPath(path, p)
                c.drawRoundRect(RectF(cx + s * 0.65f, cy - s, cx + s * 1.05f, cy + s), 3f, 3f, p)
            }
            "prev" -> {
                val path = Path()
                path.moveTo(cx + s, cy - s)
                path.lineTo(cx - s * 0.55f, cy)
                path.lineTo(cx + s, cy + s)
                path.close()
                c.drawPath(path, p)
                c.drawRoundRect(RectF(cx - s * 1.05f, cy - s, cx - s * 0.65f, cy + s), 3f, 3f, p)
            }
        }
    }
}


/** Thin circular progress around an icon (downloads etc.). */
class ProgressRing(ctx: Context, private val percent: Int, private val color: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    override fun onDraw(c: Canvas) {
        val sw = minOf(width, height) * 0.09f
        p.strokeWidth = sw
        val box = RectF(sw, sw, width - sw, height - sw)
        p.color = (color and 0x00FFFFFF) or 0x44000000
        c.drawArc(box, 0f, 360f, false, p)
        p.color = color
        c.drawArc(box, -90f, 360f * percent.coerceIn(0, 100) / 100f, false, p)
    }
}
