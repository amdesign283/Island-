package com.ahmed.island

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.Chronometer
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/**
 * The island: an overlay window that always hugs the camera cutout.
 *  IDLE     thin ring around the camera (+ unread counter)
 *  COMPACT  live-activity pill (icon left of the camera, label right)
 *  ALERT    incoming notification banner
 *  EXPANDED details of the selected live activity
 *  INBOX    list of unread notifications
 * Top edge in portrait, left/right edge in landscape.
 */
class Island(private val ctx: Context, private val winType: Int) {

    private enum class Mode { NONE, IDLE, COMPACT, ALERT, EXPANDED, INBOX }

    /** edge: 0 top, 1 left, 2 right. cw/ch = pill that exactly covers the camera. off = offset along the edge. */
    private class Geo(val edge: Int, val cw: Int, val ch: Int, val off: Int)

    private class Palette(val bg: Int, val fg: Int, val stroke: Int)

    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private val alerts = ArrayDeque<IslandItem>()
    private var mode = Mode.NONE
    private var geo = Geo(0, 0, 0, 0)
    private var pal = Palette(Color.BLACK, Color.WHITE, 0)
    private var root: FrameLayout? = null
    private var card: LinearLayout? = null
    private var anim: ValueAnimator? = null
    private var curW = 0
    private var curH = 0
    private var curR = 0f
    private var hideTask: Runnable? = null
    private var selKey: String? = null
    private var alertItem: IslandItem? = null
    private var alertExpanded = false
    private var rotation = -1
    private var dl: DisplayManager.DisplayListener? = null

    init {
        geo = computeGeo()
    }

    private fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    // ---------------------------------------------------------------- public API

    fun refresh() {
        handler.post {
            geo = computeGeo()
            registerDisplayListener()
            if (mode == Mode.NONE || mode == Mode.IDLE) evaluate()
        }
    }

    fun enqueue(item: IslandItem) {
        handler.post {
            if (!Prefs.enabled(ctx)) return@post
            alerts.addLast(item)
            if (mode != Mode.ALERT) nextAlert()
        }
    }

    fun activitiesChanged() {
        handler.post { onActivities() }
    }

    fun recentChanged() {
        handler.post {
            when (mode) {
                Mode.IDLE -> showIdle(false)
                Mode.INBOX -> renderInbox(false)
                else -> {}
            }
        }
    }

    fun destroy() {
        handler.removeCallbacksAndMessages(null)
        anim?.cancel()
        dl?.let {
            try {
                ctx.getSystemService(DisplayManager::class.java).unregisterDisplayListener(it)
            } catch (e: Exception) {
            }
        }
        dl = null
        detach()
        alerts.clear()
        mode = Mode.NONE
    }

    // ---------------------------------------------------------------- geometry

    private fun screenW(): Int = try {
        wm.currentWindowMetrics.bounds.width()
    } catch (e: Exception) {
        ctx.resources.displayMetrics.widthPixels
    }

    private fun screenH(): Int = try {
        wm.currentWindowMetrics.bounds.height()
    } catch (e: Exception) {
        ctx.resources.displayMetrics.heightPixels
    }

    private fun computeGeo(): Geo {
        try {
            val d = ctx.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
            val cut = d.cutout
            val t = cut?.boundingRectTop
            val l = cut?.boundingRectLeft
            val r = cut?.boundingRectRight
            if (t != null && t.width() > 0) {
                return Geo(0, t.width() + dp(10), t.bottom + dp(4), t.centerX() - screenW() / 2)
            }
            if (l != null && l.width() > 0) {
                return Geo(1, l.right + dp(4), l.height() + dp(10), l.centerY() - screenH() / 2)
            }
            if (r != null && r.width() > 0) {
                return Geo(2, (screenW() - r.left) + dp(4), r.height() + dp(10), r.centerY() - screenH() / 2)
            }
        } catch (e: Exception) {
        }
        return Geo(0, dp(90), dp(32), 0)
    }

    private fun idleSize(): Pair<Int, Int> {
        val badge = IslandHub.recentCount() > 0 && geo.edge == 0
        return if (badge) Pair(geo.cw + 2 * dp(24), geo.ch) else Pair(geo.cw + dp(4), geo.ch)
    }

    private fun compactSize(): Pair<Int, Int> =
        if (geo.edge == 0) Pair(geo.cw + 2 * dp(46), geo.ch) else Pair(geo.cw + dp(4), geo.ch)

    private fun fullW(): Int =
        if (geo.edge == 0) minOf((screenW() * 0.74f).toInt(), dp(320)) else minOf(screenW() / 2, dp(380))

    private fun registerDisplayListener() {
        if (dl != null) return
        val dm = ctx.getSystemService(DisplayManager::class.java)
        try {
            rotation = dm.getDisplay(Display.DEFAULT_DISPLAY).rotation
        } catch (e: Exception) {
        }
        val l = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) {}
            override fun onDisplayRemoved(displayId: Int) {}
            override fun onDisplayChanged(displayId: Int) {
                if (displayId != Display.DEFAULT_DISPLAY) return
                val rot = try {
                    dm.getDisplay(displayId).rotation
                } catch (e: Exception) {
                    return
                }
                if (rot != rotation) {
                    rotation = rot
                    onRotated()
                }
            }
        }
        dm.registerDisplayListener(l, handler)
        dl = l
    }

    private fun onRotated() {
        anim?.cancel()
        cancelHide()
        if (mode == Mode.ALERT) alertItem?.let { alerts.addFirst(it) }
        alertItem = null
        detach()
        mode = Mode.NONE
        geo = computeGeo()
        evaluate()
    }

    // ---------------------------------------------------------------- state machine

    private fun evaluate() {
        if (!Prefs.enabled(ctx)) {
            alerts.clear()
            cancelHide()
            detach()
            mode = Mode.NONE
            return
        }
        if (alerts.isNotEmpty()) {
            nextAlert()
            return
        }
        val acts = IslandHub.sorted()
        if (acts.isEmpty()) {
            showIdle(true)
            return
        }
        if (acts.none { it.key == selKey }) selKey = acts.first().key
        showCompact(true)
    }

    private fun failedToAttach() {
        alertItem = null
        alerts.clear()
        mode = Mode.NONE
    }

    private fun nextAlert() {
        val item = alerts.removeFirstOrNull()
        if (item == null) {
            evaluate()
            return
        }
        anim?.cancel()
        cancelHide()
        mode = Mode.ALERT
        alertItem = item
        alertExpanded = item.autoExpand
        ensureCard()
        if (card == null) {
            failedToAttach()
            return
        }
        applyPalette(false)
        buzz()
        showContent(item, item.autoExpand, OvershootInterpolator(0.9f), true) {
            if (item.durationMs > 0) {
                scheduleHide(item.durationMs + if (item.autoExpand) 15000 else 0) { endAlert() }
            }
        }
    }

    private fun endAlert() {
        cancelHide()
        alertItem = null
        mode = Mode.NONE
        evaluate()
    }

    private fun showIdle(fade: Boolean) {
        cancelHide()
        mode = Mode.IDLE
        ensureCard()
        if (card == null) {
            mode = Mode.NONE
            return
        }
        applyPalette(true)
        val (w, h) = idleSize()
        val n = IslandHub.recentCount()
        if (n > 0 && geo.edge == 0) {
            swap(buildCompact(IslandItem(title = "", rightText = "$n", rightColor = Color.rgb(255, 149, 0))), fade)
        } else {
            swap(null, false)
        }
        animateTo(w, h, minOf(w, h) / 2f, OvershootInterpolator(0.8f), 300, null)
    }

    private fun showCompact(fade: Boolean) {
        val acts = IslandHub.sorted()
        if (acts.isEmpty()) {
            showIdle(true)
            return
        }
        val act = acts.firstOrNull { it.key == selKey } ?: acts.first()
        selKey = act.key
        mode = Mode.COMPACT
        cancelHide()
        ensureCard()
        if (card == null) {
            mode = Mode.NONE
            return
        }
        applyPalette(false)
        val (w, h) = compactSize()
        if (geo.edge == 0) swap(buildCompact(act.item), fade) else swap(null, false)
        animateTo(w, h, minOf(w, h) / 2f, OvershootInterpolator(0.8f), 320, null)
    }

    private fun expandActivity() {
        val act = IslandHub.sorted().firstOrNull { it.key == selKey } ?: return
        anim?.cancel()
        cancelHide()
        mode = Mode.EXPANDED
        applyPalette(false)
        showContent(act.item, true, OvershootInterpolator(0.7f), true) {
            scheduleHide(9000) { collapse() }
        }
    }

    private fun expandInbox() {
        if (IslandHub.recentCount() == 0) return
        anim?.cancel()
        cancelHide()
        mode = Mode.INBOX
        ensureCard()
        if (card == null) {
            mode = Mode.NONE
            return
        }
        applyPalette(false)
        renderInbox(true)
        scheduleHide(15000) { collapse() }
    }

    private fun renderInbox(fade: Boolean) {
        val items = IslandHub.recentList()
        if (items.isEmpty()) {
            collapse()
            return
        }
        val content = buildInbox(items)
        val fw = fullW()
        content.measure(
            View.MeasureSpec.makeMeasureSpec(fw, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val h = maxOf(content.measuredHeight, geo.ch)
        swap(content, fade)
        animateTo(fw, h, minOf(dp(26).toFloat(), h / 2f), OvershootInterpolator(0.7f), 340, null)
    }

    private fun collapse() {
        cancelHide()
        mode = Mode.NONE
        evaluate()
    }

    private fun cycle(dir: Int) {
        val acts = IslandHub.sorted()
        if (acts.size < 2) return
        val i = acts.indexOfFirst { it.key == selKey }.coerceAtLeast(0)
        selKey = acts[(i + dir + acts.size) % acts.size].key
        if (mode == Mode.EXPANDED) expandActivity() else showCompact(true)
    }

    private fun onActivities() {
        when (mode) {
            Mode.NONE, Mode.IDLE -> evaluate()
            Mode.COMPACT -> {
                if (IslandHub.sorted().isEmpty()) showIdle(true) else showCompact(false)
            }
            Mode.EXPANDED -> {
                val act = IslandHub.sorted().firstOrNull { it.key == selKey }
                if (act == null) collapse() else showContent(act.item, true, DecelerateInterpolator(), false, null)
            }
            Mode.ALERT, Mode.INBOX -> {}
        }
    }

    // ---------------------------------------------------------------- touch

    private fun openAlert(item: IslandItem) {
        item.onTap?.invoke()
        IslandHub.removeRecent(item)
    }

    private fun onTap() {
        when (mode) {
            Mode.IDLE -> expandInbox()
            Mode.COMPACT -> expandActivity()
            Mode.ALERT -> {
                val ai = alertItem ?: return
                openAlert(ai)
                endAlert()
            }
            Mode.EXPANDED -> {
                IslandHub.sorted().firstOrNull { it.key == selKey }?.item?.onTap?.invoke()
                collapse()
            }
            Mode.INBOX -> collapse()
            Mode.NONE -> {}
        }
    }

    private fun onSwipeH(dx: Float) {
        when (mode) {
            Mode.COMPACT, Mode.EXPANDED -> cycle(if (dx > 0) -1 else 1)
            Mode.ALERT -> endAlert()
            else -> {}
        }
    }

    private fun onSwipeV(dy: Float) {
        if (dy < 0) {
            when (mode) {
                Mode.ALERT -> endAlert()
                Mode.EXPANDED, Mode.INBOX -> collapse()
                else -> {}
            }
            return
        }
        when (mode) {
            Mode.ALERT -> {
                val ai = alertItem ?: return
                if (!alertExpanded) {
                    alertExpanded = true
                    cancelHide()
                    showContent(ai, true, OvershootInterpolator(0.7f), false) {
                        if (ai.durationMs > 0) scheduleHide(ai.durationMs + 6000) { endAlert() }
                    }
                }
            }
            Mode.IDLE -> expandInbox()
            Mode.COMPACT -> if (IslandHub.recentCount() > 0) expandInbox() else expandActivity()
            Mode.EXPANDED -> if (IslandHub.recentCount() > 0) expandInbox()
            else -> {}
        }
    }

    private fun swipeListener(tap: () -> Unit, h: (Float) -> Unit, v: (Float) -> Unit): View.OnTouchListener =
        object : View.OnTouchListener {
            var x0 = 0f
            var y0 = 0f
            override fun onTouch(view: View, e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        x0 = e.rawX
                        y0 = e.rawY
                    }
                    MotionEvent.ACTION_UP -> {
                        val dx = e.rawX - x0
                        val dy = e.rawY - y0
                        val slop = dp(22)
                        when {
                            abs(dx) < slop && abs(dy) < slop -> tap()
                            abs(dx) > abs(dy) -> h(dx)
                            else -> v(dy)
                        }
                    }
                }
                return true
            }
        }

    // ---------------------------------------------------------------- views

    private fun palette(): Palette {
        val night = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        return when (Prefs.style(ctx)) {
            1 -> {
                if (night) {
                    Palette(ctx.getColor(android.R.color.system_accent1_800), ctx.getColor(android.R.color.system_accent1_50), 0)
                } else {
                    Palette(ctx.getColor(android.R.color.system_accent1_100), ctx.getColor(android.R.color.system_accent1_900), 0)
                }
            }
            2 -> {
                if (night) {
                    Palette(Color.argb(170, 20, 20, 20), Color.WHITE, Color.argb(70, 255, 255, 255))
                } else {
                    Palette(Color.argb(190, 255, 255, 255), Color.BLACK, Color.argb(60, 0, 0, 0))
                }
            }
            else -> Palette(Color.BLACK, Color.WHITE, 0)
        }
    }

    private fun applyPalette(ring: Boolean) {
        pal = palette()
        (card?.background as? GradientDrawable)?.apply {
            setColor(pal.bg)
            if (ring) {
                setStroke(dp(1) + 1, Color.argb(130, Color.red(pal.fg), Color.green(pal.fg), Color.blue(pal.fg)))
            } else {
                setStroke(if (pal.stroke != 0) dp(1) else 0, pal.stroke)
            }
        }
    }

    private fun fgAlpha(a: Int) = Color.argb(a, Color.red(pal.fg), Color.green(pal.fg), Color.blue(pal.fg))

    private fun tv(t: String, sp: Float, bold: Boolean = false): TextView = TextView(ctx).apply {
        text = t
        textSize = sp
        setTextColor(pal.fg)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        textDirection = View.TEXT_DIRECTION_ANY_RTL
        textAlignment = View.TEXT_ALIGNMENT_TEXT_START
    }

    private fun leftView(item: IslandItem, size: Int = dp(24)): View? {
        item.icon?.let {
            return roundImage(ctx, it, if (item.circleIcon) size / 2f else size * 0.28f, item.circleIcon)
        }
        if (item.emoji.isNotEmpty()) return tv(item.emoji, 16f)
        return null
    }

    private fun rightView(item: IslandItem): View? {
        val base = item.chronoBase
        if (base != null) {
            return Chronometer(ctx).apply {
                this.base = base
                setTextColor(pal.fg)
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                start()
            }
        }
        val r = item.rightText ?: return null
        return tv(r, 12f, true).apply { if (item.rightColor != 0) setTextColor(item.rightColor) }
    }

    private fun lpFor(v: View, gravity: Int): FrameLayout.LayoutParams =
        if (v is ImageView) {
            FrameLayout.LayoutParams(dp(24), dp(24), gravity)
        } else {
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, gravity)
        }

    /** Top strip: icon left of the camera, label right of it, camera in the middle. */
    private fun header(item: IslandItem): LinearLayout {
        val g = Gravity.CENTER_VERTICAL
        val h = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, geo.ch)
        }
        val left = FrameLayout(ctx).apply { setPadding(dp(13), 0, dp(4), 0) }
        leftView(item)?.let { v -> left.addView(v, lpFor(v, Gravity.START or g)) }
        val right = FrameLayout(ctx).apply { setPadding(dp(4), 0, dp(13), 0) }
        rightView(item)?.let { v -> right.addView(v, lpFor(v, Gravity.END or g)) }
        h.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        h.addView(View(ctx), LinearLayout.LayoutParams(geo.cw, 1))
        h.addView(right, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        return h
    }

    private fun buildCompact(item: IslandItem): LinearLayout {
        val c = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        c.addView(header(item))
        return c
    }

    private fun closeAfterAction() {
        when (mode) {
            Mode.ALERT -> endAlert()
            Mode.EXPANDED -> collapse()
            else -> {}
        }
    }

    private fun actionsRow(item: IslandItem): LinearLayout {
        val glyphs = item.actions.any { it.icon != null }
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = if (glyphs) Gravity.CENTER_HORIZONTAL else Gravity.START
            setPadding(0, dp(10), 0, 0)
        }
        item.actions.forEach { a ->
            val click = View.OnClickListener {
                try {
                    a.action()
                } catch (e: Exception) {
                }
                if (!a.keepOpen) closeAfterAction()
            }
            if (a.icon != null) {
                val b = GlyphButton(ctx, a.icon, fgAlpha(40), pal.fg)
                b.setOnClickListener(click)
                val lp = LinearLayout.LayoutParams(dp(46), dp(46))
                lp.marginStart = dp(8)
                lp.marginEnd = dp(8)
                row.addView(b, lp)
            } else {
                val fill = when (a.tint) {
                    1 -> Color.rgb(52, 199, 89)
                    2 -> Color.rgb(255, 59, 48)
                    else -> fgAlpha(40)
                }
                val b = tv(a.label, 13f, true).apply {
                    gravity = Gravity.CENTER
                    setPadding(dp(16), dp(7), dp(16), dp(7))
                    if (a.tint != 0) setTextColor(Color.WHITE)
                    background = GradientDrawable().apply {
                        setColor(fill)
                        cornerRadius = dp(18).toFloat()
                    }
                    setOnClickListener(click)
                }
                val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                lp.marginEnd = dp(8)
                row.addView(b, lp)
            }
        }
        return row
    }

    private fun buildContent(item: IslandItem, expanded: Boolean): LinearLayout {
        val c = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        if (item.title.isNotEmpty()) {
            col.addView(tv(item.title, 14f, true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
        }
        if (item.text.isNotEmpty()) {
            col.addView(tv(item.text, 12f).apply {
                alpha = 0.78f
                maxLines = if (expanded) 6 else 1
                ellipsize = if (expanded) null else TextUtils.TruncateAt.END
            })
        }
        if (expanded && item.actions.isNotEmpty()) col.addView(actionsRow(item))

        if (geo.edge == 0) {
            c.addView(header(item))
            col.setPadding(dp(16), 0, dp(16), dp(11))
            c.addView(col)
        } else {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val pl = if (geo.edge == 1) geo.cw + dp(10) else dp(14)
                val pr = if (geo.edge == 2) geo.cw + dp(10) else dp(14)
                setPadding(pl, dp(10), pr, dp(10))
            }
            leftView(item, dp(34))?.let { v ->
                val lp = if (v is ImageView) {
                    LinearLayout.LayoutParams(dp(34), dp(34))
                } else {
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                }
                lp.marginEnd = dp(10)
                row.addView(v, lp)
            }
            row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            rightView(item)?.let { v ->
                val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                lp.marginStart = dp(8)
                row.addView(v, lp)
            }
            c.addView(row)
        }
        return c
    }

    private fun inboxRow(item: IslandItem): View {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                setColor(fgAlpha(26))
                cornerRadius = dp(18).toFloat()
            }
        }
        item.icon?.let {
            val img = roundImage(ctx, it, dp(9).toFloat(), false)
            val lp = LinearLayout.LayoutParams(dp(34), dp(34))
            lp.marginEnd = dp(10)
            row.addView(img, lp)
        }
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        col.addView(tv(item.title, 13f, true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        if (item.text.isNotEmpty()) {
            col.addView(tv(item.text, 12f).apply {
                alpha = 0.78f
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            })
        }
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.setOnTouchListener(
            swipeListener(
                { openAlert(item); collapse() },
                { IslandHub.removeRecent(item) },
                { }
            )
        )
        return row
    }

    private fun buildInbox(items: List<IslandItem>): LinearLayout {
        val c = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        if (geo.edge == 0) {
            c.addView(header(IslandItem(title = "", emoji = "🔔", rightText = "${items.size}")))
        }
        val list = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val pl = if (geo.edge == 1) geo.cw + dp(8) else dp(10)
            val pr = if (geo.edge == 2) geo.cw + dp(8) else dp(10)
            setPadding(pl, if (geo.edge == 0) 0 else dp(10), pr, dp(8))
        }
        items.take(4).forEach { it ->
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.bottomMargin = dp(6)
            list.addView(inboxRow(it), lp)
        }
        c.addView(list)
        val clear = tv("مسح الكل", 12f, true).apply {
            gravity = Gravity.CENTER
            alpha = 0.7f
            setPadding(0, 0, 0, dp(10))
            setOnClickListener {
                IslandHub.clearRecent()
                collapse()
            }
        }
        c.addView(clear, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return c
    }

    private fun swap(v: View?, fade: Boolean) {
        val c = card ?: return
        c.removeAllViews()
        if (v == null) return
        c.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (fade) {
            v.alpha = 0f
            v.animate().alpha(1f).setStartDelay(110).setDuration(220).start()
        }
    }

    private fun showContent(
        item: IslandItem, expanded: Boolean, interp: TimeInterpolator, fade: Boolean, after: (() -> Unit)?
    ) {
        if (card == null) return
        val content = buildContent(item, expanded)
        val fw = fullW()
        content.measure(
            View.MeasureSpec.makeMeasureSpec(fw, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val h = maxOf(content.measuredHeight, geo.ch)
        swap(content, fade)
        animateTo(fw, h, minOf(dp(26).toFloat(), h / 2f), interp, 340, after)
    }

    // ---------------------------------------------------------------- window / animation

    private fun ensureCard() {
        if (card != null) return
        pal = palette()
        val (iw, ih) = idleSize()
        val shape = GradientDrawable().apply {
            setColor(pal.bg)
            cornerRadius = minOf(iw, ih) / 2f
        }
        val c = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            background = shape
            outlineProvider = ViewOutlineProvider.BACKGROUND
            clipToOutline = true
            layoutParams = FrameLayout.LayoutParams(iw, ih)
            setOnTouchListener(swipeListener({ onTap() }, { onSwipeH(it) }, { onSwipeV(it) }))
        }
        val r = FrameLayout(ctx).apply { addView(c) }
        try {
            attach(r)
        } catch (e: Exception) {
            // no permission to draw overlays yet
            return
        }
        root = r
        card = c
        curW = iw
        curH = ih
        curR = minOf(iw, ih) / 2f
    }

    private fun attach(r: View) {
        val lp = WindowManager.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            winType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        when (geo.edge) {
            1 -> {
                lp.gravity = Gravity.LEFT or Gravity.CENTER_VERTICAL
                lp.y = geo.off
            }
            2 -> {
                lp.gravity = Gravity.RIGHT or Gravity.CENTER_VERTICAL
                lp.y = geo.off
            }
            else -> {
                lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                lp.x = geo.off
            }
        }
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        lp.title = "island"
        wm.addView(r, lp)
    }

    private fun detach() {
        anim?.cancel()
        root?.let {
            try {
                wm.removeView(it)
            } catch (e: Exception) {
            }
        }
        root = null
        card = null
    }

    private fun animateTo(w: Int, h: Int, r: Float, interp: TimeInterpolator, dur: Long, end: (() -> Unit)?) {
        val c = card ?: return
        anim?.cancel()
        val w1 = curW
        val h1 = curH
        val r1 = curR
        val a = ValueAnimator.ofFloat(0f, 1f)
        a.duration = dur
        a.interpolator = interp
        a.addUpdateListener { v ->
            val f = v.animatedValue as Float
            curW = maxOf(1, (w1 + (w - w1) * f).toInt())
            curH = maxOf(1, (h1 + (h - h1) * f).toInt())
            curR = maxOf(0f, r1 + (r - r1) * f)
            val lp = c.layoutParams
            lp.width = curW
            lp.height = curH
            c.layoutParams = lp
            (c.background as? GradientDrawable)?.cornerRadius = curR
            c.invalidateOutline()
        }
        a.addListener(object : AnimatorListenerAdapter() {
            private var cancelled = false
            override fun onAnimationCancel(animation: Animator) {
                cancelled = true
            }

            override fun onAnimationEnd(animation: Animator) {
                if (!cancelled) end?.invoke()
            }
        })
        anim = a
        a.start()
    }

    private fun scheduleHide(ms: Long, action: () -> Unit) {
        cancelHide()
        val t = Runnable { action() }
        hideTask = t
        handler.postDelayed(t, ms)
    }

    private fun cancelHide() {
        hideTask?.let { handler.removeCallbacks(it) }
        hideTask = null
    }

    private fun buzz() {
        try {
            card?.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
        } catch (e: Exception) {
        }
    }
}
