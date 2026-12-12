package com.c1cloudstation.ps5

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Switch
import com.metallic.chiaki.lib.ControllerState
import org.json.JSONObject
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

internal class C1Ps5Hud(
    private val activity: Activity,
    language: String,
    private val onInput: (ControllerState) -> Unit,
    onExit: () -> Unit,
) : FrameLayout(activity) {
    private data class Spec(
        val id: String, val title: String, val x: Float, val y: Float, val size: Int = 40,
        val dx: Int = 0, val dy: Int = 0, val bit: Int = -1,
    )

    private data class Placement(val x: Float, val y: Float, val scale: Float)
    private data class Layout(val places: Map<String, Placement> = emptyMap(), val opacity: Int = 65)

    private val specs = listOf(
        Spec("l2", "L2", .05f, .08f), Spec("l1", "L1", .21f, .08f, bit = 8),
        Spec("r1", "R1", .79f, .08f, bit = 9), Spec("r2", "R2", .95f, .08f),
        Spec("up", "Up", .13f, .50f, dy = -40, bit = 6),
        Spec("left", "Left", .13f, .50f, dx = -40, bit = 4),
        Spec("right", "Right", .13f, .50f, dx = 40, bit = 5),
        Spec("down", "Down", .13f, .50f, dy = 40, bit = 7),
        Spec("triangle", "Triangle", .87f, .50f, dy = -40, bit = 3),
        Spec("square", "Square", .87f, .50f, dx = -40, bit = 2),
        Spec("circle", "Circle", .87f, .50f, dx = 40, bit = 1),
        Spec("cross", "Cross", .87f, .50f, dy = 40, bit = 0),
        Spec("leftStick", "L", .27f, .81f, 78), Spec("rightStick", "R", .73f, .81f, 78),
        Spec("l3", "L3", .36f, .55f, bit = 10), Spec("r3", "R3", .64f, .55f, bit = 11),
        Spec("create", "Create", .5f, .88f, 48, dx = -48, bit = 13),
        Spec("ps", "PS", .5f, .88f, 48, bit = 15),
        Spec("options", "Options", .5f, .88f, 48, dx = 48, bit = 12),
    )
    private val preferences = activity.getSharedPreferences("c1_ps5_hud", Activity.MODE_PRIVATE)
    private val gold = Color.rgb(255, 198, 53)
    private val thai = language == "th"
    private var saved = readLayout()
    private var draft = saved
    private var editing = false
    private var selected: Control? = null
    private val input = ControllerState()
    private val controlsArea = FrameLayout(activity)
    private val controls = specs.map { Control(it) }
    private val actions = LinearLayout(activity)
    private val editor = LinearLayout(activity)
    private val selectedLabel = label("")
    private val opacityLabel = label("")
    private val sizeSlider = SeekBar(activity)
    private val opacitySlider = SeekBar(activity)
    private val touchSwitch = Switch(activity)
    private val moveHint = label(tr("ลากเพื่อย้าย", "Drag to move"))
    private var savedTouchEnabled = preferences.getBoolean("touch_enabled", true)
    private var touchEnabled = savedTouchEnabled

    init {
        clipChildren = false
        addView(controlsArea, LayoutParams(-1, -1).apply {
            leftMargin = dp(26)
            rightMargin = dp(26)
            topMargin = dp(77)
            bottomMargin = dp(10)
        })
        controls.forEach { controlsArea.addView(it, LayoutParams(dp(it.spec.size), dp(it.spec.size))) }
        controlsArea.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) applyLayout()
        }
        actions.gravity = Gravity.CENTER_VERTICAL
        actions.addView(action(tr("ตั้งค่าจอย", "Controller settings"), ::openEditor, compact = true))
        actions.addView(action(tr("จบรอบ", "End session"), onExit, compact = true))
        addView(actions, LayoutParams(-2, dp(44), Gravity.TOP or Gravity.END).apply {
            topMargin = dp(7)
            marginEnd = dp(26)
        })

        editor.orientation = LinearLayout.VERTICAL
        editor.gravity = Gravity.CENTER_HORIZONTAL
        editor.setPadding(dp(8), dp(3), dp(8), dp(3))
        editor.background = background(Color.rgb(20, 25, 42), 12)
        touchSwitch.apply {
            text = tr("แสดงปุ่มบนหน้าจอ", "Show on-screen controls")
            setTextColor(Color.WHITE)
            textSize = 13f
            minHeight = dp(48)
            thumbTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(gold, Color.LTGRAY),
            )
            isChecked = touchEnabled
            setOnCheckedChangeListener { _, enabled ->
                controls.forEach { it.cancelInput() }
                touchEnabled = enabled
                applyTouchVisibility()
            }
        }
        val sliders = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(selectedLabel)
            addView(sizeSlider, LinearLayout.LayoutParams(0, dp(34), 1f))
            addView(opacityLabel)
            addView(opacitySlider, LinearLayout.LayoutParams(0, dp(34), 1f))
        }
        val buttons = LinearLayout(activity).apply {
            gravity = Gravity.CENTER
            addView(moveHint)
            addView(action(tr("ค่าเริ่มต้น", "Reset"), {
                draft = Layout()
                select(selected)
                applyLayout()
            }))
            addView(action(tr("ยกเลิก", "Cancel"), { closeEditor(save = false) }))
            addView(action(tr("บันทึก", "Save"), { closeEditor(save = true) }, primary = true))
        }
        editor.addView(touchSwitch, LinearLayout.LayoutParams(-1, dp(48)))
        editor.addView(sliders, LinearLayout.LayoutParams(-1, dp(35)))
        editor.addView(buttons, LinearLayout.LayoutParams(-1, dp(34)))
        addView(editor, LayoutParams(-1, -2, Gravity.TOP).apply {
            leftMargin = dp(26)
            rightMargin = dp(26)
        })
        editor.visibility = GONE
        initSlider(sizeSlider, 80, tr("ขนาดปุ่มที่เลือก", "Selected control size")) { progress ->
            val control = selected ?: return@initSlider
            val previous = placement(control.spec)
            draft = draft.copy(places = draft.places + (control.spec.id to previous.copy(scale = (progress + 70) / 100f)))
            selectedLabel.text = "${control.spec.title} · ${progress + 70}%"
            applyLayout()
        }
        initSlider(opacitySlider, 75, tr("ความทึบ", "Opacity")) { progress ->
            draft = draft.copy(opacity = progress + 25)
            updateOpacityLabel()
            applyLayout()
        }
        applyTouchVisibility()
    }

    private fun tr(th: String, en: String) = if (thai) th else en
    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
    private fun background(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }
    private fun label(text: String) = TextView(activity).apply {
        this.text = text
        textSize = 13f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
    }
    private fun action(text: String, callback: () -> Unit, primary: Boolean = false, compact: Boolean = false) = label(text).apply {
        gravity = Gravity.CENTER
        val horizontalPadding = dp(if (compact) 8 else 10)
        minHeight = dp(if (compact) 44 else 34)
        if (compact) {
            minWidth = dp(44)
            textSize = 12f
        }
        setTypeface(null, Typeface.BOLD)
        setTextColor(if (primary) Color.BLACK else Color.WHITE)
        val fill = background(if (primary) gold else Color.rgb(32, 39, 58), if (compact) 6 else 9)
        background = if (compact) InsetDrawable(fill, 0, dp(7), 0, dp(7)) else fill
        setPadding(horizontalPadding, 0, horizontalPadding, 0)
        layoutParams = LinearLayout.LayoutParams(-2, -1).apply { marginStart = dp(if (compact) 4 else 6) }
        isFocusable = true
        setOnClickListener { callback() }
        accessibilityDelegate = object : AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = android.widget.Button::class.java.name
            }
        }
    }
    private fun initSlider(slider: SeekBar, maxValue: Int, description: String, change: (Int) -> Unit) {
        slider.max = maxValue
        slider.contentDescription = description
        slider.progressTintList = ColorStateList.valueOf(gold)
        slider.thumbTintList = ColorStateList.valueOf(gold)
        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) change(progress)
            }
            override fun onStartTrackingTouch(bar: SeekBar) {}
            override fun onStopTrackingTouch(bar: SeekBar) {}
        })
    }

    fun dismissEditor(): Boolean {
        if (!editing) return false
        closeEditor(save = false)
        return true
    }

    private fun openEditor() {
        controls.forEach { it.cancelInput() }
        editing = true
        draft = saved
        select(controls.first { it.spec.id == "leftStick" })
        actions.visibility = GONE
        editor.visibility = VISIBLE
        applyLayout()
    }

    private fun applyTouchVisibility() {
        controlsArea.visibility = if (touchEnabled) VISIBLE else INVISIBLE
        sizeSlider.isEnabled = touchEnabled
        opacitySlider.isEnabled = touchEnabled
        moveHint.visibility = if (touchEnabled) VISIBLE else GONE
    }

    private fun closeEditor(save: Boolean) {
        if (save) {
            saved = draft
            val encoded = JSONObject().put("opacity", saved.opacity)
            saved.places.forEach { (id, place) ->
                encoded.put(id, JSONObject().put("x", place.x.toDouble()).put("y", place.y.toDouble()).put("size", place.scale.toDouble()))
            }
            savedTouchEnabled = touchEnabled
            preferences.edit().putString("layout_v1", encoded.toString())
                .putBoolean("touch_enabled", touchEnabled).apply()
        }
        editing = false
        draft = saved
        touchEnabled = savedTouchEnabled
        touchSwitch.isChecked = touchEnabled
        applyTouchVisibility()
        selected = null
        editor.visibility = GONE
        actions.visibility = VISIBLE
        applyLayout()
    }

    private fun readLayout(): Layout {
        val data = try { JSONObject(preferences.getString("layout_v1", "{}") ?: "{}") }
        catch (_: org.json.JSONException) { return Layout() }
        val items = specs.mapNotNull { spec ->
            val stored = data.optJSONObject(spec.id) ?: return@mapNotNull null
            val x = stored.optDouble("x", spec.x.toDouble()).toFloat()
            val y = stored.optDouble("y", spec.y.toDouble()).toFloat()
            val scale = stored.optDouble("size", 1.0).toFloat()
            if (!x.isFinite() || !y.isFinite() || !scale.isFinite()) return@mapNotNull null
            spec.id to Placement(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f), scale.coerceIn(.7f, 1.5f))
        }.toMap()
        return Layout(items, data.optInt("opacity", 65).coerceIn(25, 100))
    }

    private fun placement(spec: Spec): Placement {
        return draft.places[spec.id] ?: Placement(
            spec.x + dp(spec.dx).toFloat() / controlsArea.width.coerceAtLeast(1),
            spec.y + dp(spec.dy).toFloat() / controlsArea.height.coerceAtLeast(1),
            1f,
        )
    }

    private fun select(control: Control?) {
        selected = control
        val item = control ?: return
        val size = (placement(item.spec).scale * 100).roundToInt()
        sizeSlider.progress = size - 70
        opacitySlider.progress = draft.opacity - 25
        updateOpacityLabel()
        selectedLabel.text = "${item.spec.title} · $size%"
        controls.forEach(View::invalidate)
    }

    private fun updateOpacityLabel() {
        opacityLabel.text = "${tr("ความทึบ", "Opacity")} · ${draft.opacity}%"
    }

    private fun applyLayout() {
        val areaParams = controlsArea.layoutParams as LayoutParams
        val top = dp(if (editing) 125 else 77)
        if (areaParams.topMargin != top) {
            areaParams.topMargin = top
            controlsArea.layoutParams = areaParams
        }
        val w = controlsArea.width
        val h = controlsArea.height
        if (w <= 0 || h <= 0) return
        val fit = min(1f, min(w.toFloat() / dp(535), h.toFloat() / dp(225)))
        for (control in controls) {
            val place = placement(control.spec)
            val width = (dp(control.spec.size) * fit * place.scale).roundToInt().coerceAtMost(w)
            val height = width
            val left = (place.x * w - width / 2f).roundToInt().coerceIn(0, w - width)
            val top = (place.y * h - height / 2f).roundToInt().coerceIn(0, (h - height).coerceAtLeast(0))
            val params = control.layoutParams as LayoutParams
            if (params.width != width || params.height != height || params.leftMargin != left || params.topMargin != top) {
                params.width = width
                params.height = height
                params.leftMargin = left
                params.topMargin = top
                control.layoutParams = params
            }
            control.alpha = if (editing) maxOf(.65f, draft.opacity / 100f) else draft.opacity / 100f
        }
    }

    private fun publish() {
        onInput(input.copy())
    }

    private inner class Control(val spec: Spec) : View(activity) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = Path()
        private val typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        private val direction = when (spec.id) {
            "up" -> 0f
            "right" -> 90f
            "down" -> 180f
            "left" -> 270f
            else -> null
        }
        private val capRadius = when (spec.id) {
            "up", "right", "down", "left" -> .25f
            "l1", "l2", "r1", "r2" -> .28f
            "create", "ps", "options" -> .38f
            else -> .5f
        }
        private val systemKey = when (spec.id) {
            "create", "ps", "options" -> true
            else -> false
        }
        private val hasLegend = when (spec.id) {
            "l1", "l2", "l3", "r1", "r2", "r3", "ps" -> true
            else -> false
        }
        private var pointer = MotionEvent.INVALID_POINTER_ID
        private var xAxis = 0f
        private var yAxis = 0f
        private var startRawX = 0f
        private var startRawY = 0f
        private var startPlacement = Placement(0f, 0f, 1f)
        private val stick get() = spec.id == "leftStick" || spec.id == "rightStick"

        init {
            isClickable = true
            isFocusable = true
            contentDescription = when (spec.id) {
                "leftStick" -> tr("อนาล็อกซ้าย", "Left stick")
                "rightStick" -> tr("อนาล็อกขวา", "Right stick")
                "up" -> tr("ทิศขึ้น", "D-pad up")
                "down" -> tr("ทิศลง", "D-pad down")
                "left" -> tr("ทิศซ้าย", "D-pad left")
                "right" -> tr("ทิศขวา", "D-pad right")
                "triangle" -> tr("สามเหลี่ยม", "Triangle")
                "square" -> tr("สี่เหลี่ยม", "Square")
                "circle" -> tr("วงกลม", "Circle")
                "cross" -> tr("กากบาท", "Cross")
                else -> spec.title
            }
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val shortSide = min(w, h)
            // The system row draws a 28 dp cap inside each 48 dp touch target.
            val inset = if (systemKey) shortSide * (10f / 48f) else 0f
            val visibleSize = shortSide - inset * 2
            val radius = visibleSize * capRadius
            val pressed = pointer != MotionEvent.INVALID_POINTER_ID && !editing
            val active = pressed || (selected == this && editing)
            paint.style = Paint.Style.FILL
            paint.color = if (pressed) 0xFF374966.toInt() else 0xFF101827.toInt()
            canvas.drawRoundRect(inset + 1, inset + 1, w - inset - 1, h - inset - 1, radius, radius, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = if (active) dp(2).toFloat() else dp(1).toFloat()
            paint.color = if (active) gold else 0xFF9DAFC7.toInt()
            canvas.drawRoundRect(inset + 2, inset + 2, w - inset - 2, h - inset - 2, radius, radius, paint)

            if (stick) {
                drawStick(canvas, w, h)
            } else if (hasLegend) {
                drawLegend(canvas, w / 2, h / 2, visibleSize * .38f)
            } else {
                drawSymbol(canvas, w / 2, h / 2, visibleSize, pressed)
            }
        }

        private fun drawLegend(canvas: Canvas, x: Float, y: Float, size: Float) {
            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            paint.typeface = typeface
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = min(size, dp(21).toFloat())
            canvas.drawText(spec.title, x, y - (paint.ascent() + paint.descent()) / 2, paint)
        }

        private fun drawStick(canvas: Canvas, w: Float, h: Float) {
            val x = w / 2 + xAxis * w * .24f
            val y = h / 2 + yAxis * h * .24f
            paint.color = 0xFF5C7090.toInt()
            canvas.drawCircle(w / 2, h / 2, w * .34f, paint)
            paint.style = Paint.Style.FILL
            paint.color = 0xFF33445E.toInt()
            canvas.drawCircle(x, y, w * .23f, paint)
            paint.style = Paint.Style.STROKE
            paint.color = 0xFFD9E5F5.toInt()
            canvas.drawCircle(x, y, w * .23f, paint)
            drawLegend(canvas, x, y, h * .23f)
        }

        private fun drawSymbol(canvas: Canvas, x: Float, y: Float, capSize: Float, pressed: Boolean) {
            val iconSize = capSize * .68f
            val scale = iconSize / 24f
            val restore = canvas.save()
            canvas.translate(x - iconSize / 2, y - iconSize / 2)
            canvas.scale(scale, scale)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = if (direction != null) 3.6f else 2.5f
            paint.strokeJoin = Paint.Join.ROUND
            paint.strokeCap = Paint.Cap.ROUND
            paint.color = if (pressed) gold else when (spec.id) {
                "triangle" -> 0xFFA6EED1.toInt()
                "square" -> 0xFFF5C2EC.toInt()
                "circle" -> 0xFFFFB7BB.toInt()
                "cross" -> 0xFFBDD9FF.toInt()
                else -> 0xFFF1F6FF.toInt()
            }
            path.rewind()
            when {
                direction != null -> {
                    canvas.rotate(direction, 12f, 12f)
                    path.moveTo(5f, 14.5f)
                    path.lineTo(12f, 7.5f)
                    path.lineTo(19f, 14.5f)
                    canvas.drawPath(path, paint)
                }
                spec.id == "triangle" -> {
                    path.moveTo(12f, 4.5f)
                    path.lineTo(20f, 18.5f)
                    path.lineTo(4f, 18.5f)
                    path.close()
                    canvas.drawPath(path, paint)
                }
                spec.id == "square" -> {
                    canvas.drawRoundRect(5f, 5f, 19f, 19f, 1.25f, 1.25f, paint)
                }
                spec.id == "circle" -> {
                    canvas.drawCircle(12f, 12f, 7.3f, paint)
                }
                spec.id == "cross" -> {
                    canvas.drawLine(6.25f, 6.25f, 17.75f, 17.75f, paint)
                    canvas.drawLine(17.75f, 6.25f, 6.25f, 17.75f, paint)
                }
                spec.id == "create" -> {
                    canvas.drawLine(12f, 6f, 12f, 12f, paint)
                    canvas.drawLine(4.5f, 11f, 8.5f, 16f, paint)
                    canvas.drawLine(19.5f, 11f, 15.5f, 16f, paint)
                }
                spec.id == "options" -> {
                    for (row in 0..2) {
                        canvas.drawLine(5f, 6.5f + row * 5.5f, 19f, 6.5f + row * 5.5f, paint)
                    }
                }
            }
            canvas.restoreToCount(restore)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            val action = event.actionMasked
            val index = event.actionIndex
            when (action) {
                MotionEvent.ACTION_DOWN -> {
                    pointer = event.getPointerId(index)
                    startRawX = event.rawX
                    startRawY = event.rawY
                    if (editing) {
                        select(this)
                        startPlacement = Placement(
                            (left + width / 2f) / controlsArea.width,
                            (top + height / 2f) / controlsArea.height,
                            placement(spec).scale,
                        )
                    } else update(event.x, event.y)
                }
                MotionEvent.ACTION_MOVE -> {
                    val tracked = event.findPointerIndex(pointer)
                    if (tracked < 0) return true
                    if (editing) {
                        val place = startPlacement.copy(
                            x = (startPlacement.x + (event.rawX - startRawX) / controlsArea.width).coerceIn(0f, 1f),
                            y = (startPlacement.y + (event.rawY - startRawY) / controlsArea.height).coerceIn(0f, 1f),
                        )
                        draft = draft.copy(places = draft.places + (spec.id to place))
                        applyLayout()
                    } else if (stick) update(event.getX(tracked), event.getY(tracked))
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                    if (event.getPointerId(index) == pointer) {
                        cancelInput()
                        super.performClick()
                    }
                }
                MotionEvent.ACTION_CANCEL -> cancelInput()
            }
            invalidate()
            return true
        }

        override fun performClick(): Boolean {
            if (editing) select(this)
            else if (spec.bit >= 0) {
                setButton(true)
                publish()
                postDelayed({ setButton(false); publish() }, 65)
            }
            return super.performClick()
        }

        private fun setButton(pressed: Boolean) {
            if (spec.bit < 0) return
            val mask = 1U shl spec.bit
            input.buttons = if (pressed) input.buttons or mask else input.buttons and mask.inv()
        }

        private fun update(x: Float, y: Float) {
            if (stick) {
                val dx = (x / width - .5f) * 2
                val dy = (y / height - .5f) * 2
                val length = maxOf(1f, hypot(dx, dy))
                xAxis = dx / length
                yAxis = dy / length
                val sx = (xAxis * 32767).roundToInt().toShort()
                val sy = (yAxis * 32767).roundToInt().toShort()
                if (spec.id == "leftStick") { input.leftX = sx; input.leftY = sy }
                else { input.rightX = sx; input.rightY = sy }
            } else when (spec.id) {
                "l2" -> input.l2State = 255U
                "r2" -> input.r2State = 255U
                else -> setButton(true)
            }
            publish()
        }

        fun cancelInput() {
            if (pointer == MotionEvent.INVALID_POINTER_ID) return
            pointer = MotionEvent.INVALID_POINTER_ID
            if (editing) return
            xAxis = 0f
            yAxis = 0f
            when (spec.id) {
                "leftStick" -> { input.leftX = 0; input.leftY = 0 }
                "rightStick" -> { input.rightX = 0; input.rightY = 0 }
                "l2" -> input.l2State = 0U
                "r2" -> input.r2State = 0U
            }
            setButton(false)
            invalidate()
            publish()
        }
    }
}
