package com.xm.zidonghua.feature.smart.config.ui.action.touch

import com.xm.zidonghua.core.ui.validation.setRequiredField
import com.xm.zidonghua.core.ui.validation.validationError

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.core.widget.doAfterTextChanged
import android.animation.ValueAnimator
import android.view.animation.LinearInterpolator
import com.xm.zidonghua.feature.smart.config.R
import com.xm.zidonghua.core.base.gesture.*
import com.google.android.material.slider.Slider
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.textview.MaterialTextView
import com.google.android.material.color.MaterialColors

/** Inline gesture draft. Recording never writes to the scenario until its parent editor saves. */
class TouchGestureEditor(
    private val context: Context,
    initial: TouchGesture,
    private val onChanged: (TouchGesture) -> Unit,
    private val onRecordRequested: () -> Unit,
    private val hideKeyboardOnFocusLoss: (View) -> Unit,
    private val recordingEnabled: Boolean = true,
) {
    private var gesture = initial
    private var contactIndex = 0
    private var pointIndex = 0
    private var binding = false
    private var dirtyPoint = false
    private lateinit var summary: MaterialTextView
    private lateinit var advancedSection: LinearLayout
    private var advancedExpanded = false
    private var animation: ValueAnimator? = null
    private lateinit var body: LinearLayout
    private lateinit var form: LinearLayout
    private lateinit var pointSection: LinearLayout
    private lateinit var contacts: MaterialAutoCompleteTextView
    private lateinit var points: MaterialAutoCompleteTextView
    private lateinit var time: TextInputEditText
    private lateinit var x: TextInputEditText
    private lateinit var y: TextInputEditText
    private lateinit var dx: TextInputEditText
    private lateinit var dy: TextInputEditText
    private lateinit var speed: TextInputEditText
    private lateinit var error: TextView
    private lateinit var preview: TouchTrajectoryPreview
    private lateinit var progress: Slider
    private val screen by lazy { android.graphics.Point().also {
        @Suppress("DEPRECATION")
        context.getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(0).getRealSize(it)
    } }

    fun createView(): ViewGroup {
        body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        summary = MaterialTextView(context).apply { setTextAppearance(R.style.AppTheme_Type_BodyMedium) }
        body.addView(summary, formLayoutParams())
        preview = TouchTrajectoryPreview(context, screen.x, screen.y)
        body.addView(preview, LinearLayout.LayoutParams(-1, context.resources.getDimensionPixelSize(R.dimen.touch_trajectory_preview_height)))
        progress = Slider(context).apply {
            valueFrom = 0f
            valueTo = 1000f
            stepSize = 1f
            isTickVisible = false
            labelBehavior = com.google.android.material.slider.LabelFormatter.LABEL_GONE
            minimumHeight = context.resources.getDimensionPixelSize(R.dimen.field_min_height)
            contentDescription = context.getString(R.string.recording_touch_preview_progress)
            addOnChangeListener { _, value, _ ->
                preview.timeMs = gesture.durationMs * value.toLong() / 1000
                preview.invalidate()
            }
        }
        body.addView(progress)
        form = body
        button(R.string.recording_touch_preview_play) { playPreview() }
        body.addView(MaterialTextView(context).apply {
            setTextAppearance(R.style.AppTheme_Type_BodySmall)
            setText(R.string.recording_touch_preview_hint)
        }, formLayoutParams())
        val record = MaterialButton(context).apply {
            id = R.id.btn_touch_rerecord
            setText(R.string.recording_touch_rerecord)
            setIconResource(R.drawable.ic_recording)
            setOnClickListener { stopPreview(); onRecordRequested() }
        }
        if (recordingEnabled) body.addView(record, formLayoutParams())
        advancedSection = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        val advancedToggle = MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            id = R.id.btn_touch_advanced
            setText(R.string.recording_touch_advanced)
            setIconResource(R.drawable.ic_chevron_down)
            setOnClickListener {
                advancedExpanded = !advancedExpanded
                advancedSection.visibility = if (advancedExpanded) View.VISIBLE else View.GONE
                setIconResource(if (advancedExpanded) R.drawable.ic_chevron_up else R.drawable.ic_chevron_down)
            }
        }
        body.addView(advancedToggle, formLayoutParams())
        body.addView(advancedSection, LinearLayout.LayoutParams(-1, -2))
        form = advancedSection
        advancedSection.addView(MaterialTextView(context).apply {
            setTextAppearance(R.style.AppTheme_Type_BodySmall)
            setText(R.string.recording_touch_editor_hint)
        }, formLayoutParams())
        dx = field(R.string.recording_touch_offset_x, "0"); dy = field(R.string.recording_touch_offset_y, "0"); speed = field(R.string.recording_touch_speed, "1")
        button(R.string.recording_touch_transform) { if (!dirtyPoint || applyPoint()) applyTransform() }

        pointSection = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        form = pointSection
        contacts = dropdown(R.string.recording_touch_contact_label)
        points = dropdown(R.string.recording_touch_point_label)
        contacts.setOnItemClickListener { _, _, index, _ ->
            if (!binding && index != contactIndex) {
                if (dirtyPoint && !applyPoint()) {
                    val current = gesture.strokes[contactIndex]
                    contacts.setText(context.getString(R.string.recording_touch_contact, current.id + 1, current.startMs, current.endMs), false)
                    return@setOnItemClickListener
                }
                contactIndex = index; pointIndex = 0; render()
            }
        }
        points.setOnItemClickListener { _, _, index, _ ->
            if (!binding && index != pointIndex) {
                if (dirtyPoint && !applyPoint()) {
                    points.setText(context.getString(R.string.recording_touch_point, pointIndex + 1, gesture.strokes[contactIndex].points[pointIndex].timeMs), false)
                    return@setOnItemClickListener
                }
                pointIndex = index; render()
            }
        }
        time = field(R.string.recording_touch_time, "0", false)
        x = field(R.string.recording_touch_x, "0"); y = field(R.string.recording_touch_y, "0")
        listOf(time, x, y).forEach { it.doAfterTextChanged { if (!binding) dirtyPoint = true } }
        button(R.string.recording_touch_apply_point) { applyPoint() }
        button(R.string.recording_touch_add_point) {
            if (dirtyPoint && !applyPoint()) return@button
            val stroke = gesture.strokes[contactIndex]
            val a = stroke.points[pointIndex]; val b = stroke.points.getOrNull(pointIndex + 1)
            val t = if (b == null) a.timeMs + 100 else (a.timeMs + b.timeMs) / 2
            if (t <= a.timeMs) { showError(); return@button }
            val samples = stroke.points.toMutableList().apply { add(pointIndex + 1, if (b == null) a.copy(timeMs = t) else stroke.at(t)) }
            replaceStroke(stroke.copy(points = samples)); pointIndex++; render()
        }
        button(R.string.recording_touch_delete_point) {
            val stroke = gesture.strokes[contactIndex]
            if (stroke.points.size <= 2) { showError(); return@button }
            replaceStroke(stroke.copy(points = stroke.points.toMutableList().apply { removeAt(pointIndex) })); pointIndex = 0; render()
        }
        button(R.string.recording_touch_add_contact) {
            if (dirtyPoint && !applyPoint()) return@button
            val first = gesture.strokes[contactIndex].points.first()
            val contact = TouchStroke((gesture.strokes.maxOf { it.id }) + 1, listOf(first.copy(timeMs = 0, x = (first.x + 40).coerceAtMost(screen.x - 1f)),
                first.copy(timeMs = maxOf(gesture.durationMs, 1), x = (first.x + 40).coerceAtMost(screen.x - 1f))))
            gesture = gesture.copy(strokes = gesture.strokes + contact); contactIndex = gesture.strokes.lastIndex; pointIndex = 0; render()
        }
        button(R.string.recording_touch_delete_contact) {
            if (gesture.strokes.size == 1) { showError(); return@button }
            gesture = gesture.copy(strokes = gesture.strokes.toMutableList().apply { removeAt(contactIndex) })
            val start = gesture.strokes.minOf { it.startMs }
            gesture = gesture.copy(strokes = gesture.strokes.map { s -> s.copy(points = s.points.map { it.copy(timeMs = it.timeMs - start) }) })
            contactIndex = 0; pointIndex = 0; render()
        }
        advancedSection.addView(pointSection, LinearLayout.LayoutParams(-1, -2))
        error = MaterialTextView(context).apply {
            setTextAppearance(R.style.AppTheme_TextAppearance_Body)
            setTextColor(MaterialColors.getColor(this, androidx.appcompat.R.attr.colorError))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setText(R.string.recording_touch_invalid); visibility = View.GONE
        }
        body.addView(error)
        render()
        return body
    }

    fun flushPending(): Boolean = (!dirtyPoint || applyPoint()) && applyTransform()



    fun stopPreview() { animation?.cancel(); animation = null }

    fun setEnabled(enabled: Boolean) {
        fun apply(view: View) {
            view.isEnabled = enabled
            if (view is ViewGroup) for (i in 0 until view.childCount) apply(view.getChildAt(i))
        }
        apply(body)
    }

    private fun playPreview() {
        stopPreview()
        if (!flushPending()) return
        animation = ValueAnimator.ofInt(0, 1000).apply {
            duration = gesture.durationMs.coerceIn(1, 10_000)
            interpolator = LinearInterpolator()
            addUpdateListener { progress.value = (it.animatedValue as Int).toFloat() }
            start()
        }
    }
    private fun field(label: Int, value: String, decimal: Boolean = true): TextInputEditText {
        val layout = TextInputLayout(context, null, com.google.android.material.R.attr.textInputStyle).apply {
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
            hint = context.getString(label)
            setRequiredField(true)
        }
        val input = TextInputEditText(layout.context).apply {
            includeFontPadding = false
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED or if (decimal) InputType.TYPE_NUMBER_FLAG_DECIMAL else 0
            setText(value)
        }
        layout.addView(input, LinearLayout.LayoutParams(-1, -2)); form.addView(layout, formLayoutParams()); hideKeyboardOnFocusLoss(input)
        fun validate() {
            val raw = input.text?.toString().orEmpty()
            val valid = if (decimal) raw.toFloatOrNull()?.isFinite() == true else raw.toLongOrNull() != null
            layout.validationError = context.getString(R.string.config_number_error).takeUnless { valid }
        }
        validate()
        input.doAfterTextChanged { validate() }
        return input
    }
    private fun dropdown(label: Int): MaterialAutoCompleteTextView {
        val layout = LayoutInflater.from(context).inflate(R.layout.item_recording_touch_dropdown, form, false) as TextInputLayout
        layout.hint = context.getString(label)
        form.addView(layout, formLayoutParams())
        return layout.findViewById(R.id.touch_choice)
    }
    private fun button(label: Int, action: () -> Unit) {
        form.addView(MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            setText(label); setOnClickListener { action() }
            minimumHeight = context.resources.getDimensionPixelSize(R.dimen.field_min_height)
        }, formLayoutParams())
    }
    private fun formLayoutParams() = LinearLayout.LayoutParams(-1, -2).apply {
        topMargin = context.resources.getDimensionPixelSize(R.dimen.margin_vertical_default)
    }
    private fun adapter(labels: List<String>) = object : ArrayAdapter<String>(context,
        com.xm.zidonghua.core.ui.R.layout.item_dropdown, com.xm.zidonghua.core.ui.R.id.dropdown_item_text, labels) {
        private val fixedFilter = object : Filter() {
            override fun performFiltering(constraint: CharSequence?) = FilterResults().apply {
                values = labels
                count = labels.size
            }
            override fun publishResults(constraint: CharSequence?, results: FilterResults?) = Unit
        }
        override fun getFilter(): Filter = fixedFilter
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
            super.getView(position, convertView, parent).also {
                it.findViewById<View>(com.xm.zidonghua.core.ui.R.id.dropdown_item_icon).visibility = View.GONE
            }
        override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View =
            getView(position, convertView, parent)
    }
    private fun replaceStroke(stroke: TouchStroke) { gesture = gesture.copy(strokes = gesture.strokes.toMutableList().apply { this[contactIndex] = stroke }) }
    private fun applyPoint(): Boolean {
        val t = time.text.toString().toLongOrNull(); val px = x.text.toString().toFloatOrNull(); val py = y.text.toString().toFloatOrNull()
        if (t == null || px == null || py == null) { showError(); return false }
        val before = gesture
        val stroke = gesture.strokes[contactIndex]
        replaceStroke(stroke.copy(points = stroke.points.toMutableList().apply { this[pointIndex] = TouchPoint(t, px, py) }))
        if (!valid()) { gesture = before; showError(); return false }
        dirtyPoint = false; render(); return true
    }
    private fun applyTransform(): Boolean {
        val offsetX = dx.text.toString().toFloatOrNull(); val offsetY = dy.text.toString().toFloatOrNull(); val rate = speed.text.toString().toFloatOrNull()
        if (offsetX == null || offsetY == null || rate == null || rate !in .1f..10f) { showError(); return false }
        if (offsetX == 0f && offsetY == 0f && rate == 1f) return valid()
        val before = gesture
        gesture = gesture.transformed(offsetX, offsetY, rate)
        if (!valid()) { gesture = before; showError(); return false }
        dx.setText("0"); dy.setText("0"); speed.setText("1"); render(); return true
    }
    private fun valid() = gesture.isValid() && gesture.strokes.all { s -> s.points.all { it.x < screen.x && it.y < screen.y } }
    private fun showError() {
        advancedExpanded = true
        advancedSection.visibility = View.VISIBLE
        body.findViewById<MaterialButton>(R.id.btn_touch_advanced).setIconResource(R.drawable.ic_chevron_up)
        error.visibility = View.VISIBLE
    }
    private fun render() {
        binding = true
        contactIndex = contactIndex.coerceIn(0, gesture.strokes.lastIndex)
        val contactLabels = gesture.strokes.map { context.getString(R.string.recording_touch_contact, it.id + 1, it.startMs, it.endMs) }
        contacts.setAdapter(adapter(contactLabels)); contacts.setText(contactLabels[contactIndex], false)
        val stroke = gesture.strokes[contactIndex]
        pointIndex = pointIndex.coerceIn(0, stroke.points.lastIndex)
        val pointLabels = stroke.points.mapIndexed { index, p -> context.getString(R.string.recording_touch_point, index + 1, p.timeMs) }
        points.setAdapter(adapter(pointLabels)); points.setText(pointLabels[pointIndex], false)
        binding = false; renderPoint()
        preview.gesture = gesture; preview.selectedContact = contactIndex; preview.invalidate()
        error.visibility = if (valid()) View.GONE else View.VISIBLE
        summary.text = context.getString(R.string.recording_touch_summary, gesture.maxPointers, gesture.strokes.size, gesture.durationMs)
        onChanged(gesture)
    }
    // These editable numbers use the same decimal separator accepted by toFloatOrNull().
    @android.annotation.SuppressLint("SetTextI18n")
    private fun renderPoint() {
        binding = true
        val point = gesture.strokes[contactIndex].points[pointIndex]
        time.setText(point.timeMs.toString()); x.setText(point.x.toString()); y.setText(point.y.toString())
        dirtyPoint = false; binding = false
        progress.value = if (gesture.durationMs == 0L) 0f else (point.timeMs * 1000f / gesture.durationMs).coerceIn(0f, 1000f)
    }
}

// Created programmatically with the actual recording dimensions, never inflated from XML.
@android.annotation.SuppressLint("ViewConstructor")
internal class TouchTrajectoryPreview(context: Context, private val screenWidth: Int, private val screenHeight: Int) : View(context) {
    private var paths = emptyList<Path>()
    var gesture: TouchGesture? = null
        set(value) {
            field = value
            paths = value?.strokes?.map { stroke -> Path().apply {
                stroke.points.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }
            } }.orEmpty()
        }
    var selectedContact = 0
    var timeMs = 0L
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val colors = intArrayOf(androidx.appcompat.R.attr.colorPrimary, com.google.android.material.R.attr.colorTertiary,
        com.google.android.material.R.attr.colorSecondary, androidx.appcompat.R.attr.colorError).map {
        MaterialColors.getColor(this, it)
    }.toIntArray()
    private val backgroundColor = MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurfaceContainerHighest)
    override fun onDraw(canvas: Canvas) {
        val scale = minOf(width.toFloat() / screenWidth, height.toFloat() / screenHeight)
        val left = (width - screenWidth * scale) / 2
        val top = (height - screenHeight * scale) / 2
        paint.color = backgroundColor; paint.style = Paint.Style.FILL
        canvas.drawRect(left, top, left + screenWidth * scale, top + screenHeight * scale, paint)
        gesture?.strokes?.forEachIndexed { index, stroke ->
            paint.color = colors[index % colors.size]; paint.strokeWidth = if (index == selectedContact) 5f else 3f; paint.style = Paint.Style.STROKE
            val save = canvas.save()
            canvas.translate(left, top); canvas.scale(scale, scale)
            paint.strokeWidth /= scale
            canvas.drawPath(paths[index], paint)
            canvas.restoreToCount(save)
            paint.style = Paint.Style.FILL
            val p = stroke.at(timeMs)
            if (timeMs in stroke.startMs..stroke.endMs) canvas.drawCircle(left + p.x * scale, top + p.y * scale, 8f, paint)
            val begin = stroke.points.first()
            paint.textSize = 14 * resources.displayMetrics.scaledDensity; canvas.drawText((index + 1).toString(), left + begin.x * scale + 10, top + begin.y * scale - 5, paint)
        }
    }
}
