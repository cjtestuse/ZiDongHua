package com.xm.zidonghua.support

import android.os.Bundle
import android.content.res.ColorStateList
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.xm.zidonghua.R
import com.xm.zidonghua.core.ui.typography.InterfaceDisplayActivity
import com.xm.zidonghua.core.ui.utils.applySafeDrawingInsets
import com.xm.zidonghua.databinding.ActivitySupportBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.color.MaterialColors
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

@AndroidEntryPoint
class SupportActivity : InterfaceDisplayActivity() {
    private val model: SupportViewModel by viewModels()
    private lateinit var binding: ActivitySupportBinding
    private var previous: SupportState? = null
    private var transitioning = false
    private var supportConfirmation: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivitySupportBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applySafeDrawingInsets()
        binding.topAppBar.setNavigationOnClickListener { back() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = back()
        })
        binding.supportPrimary.setOnClickListener {
            // The receipt is already committed. Its first tap must never be swallowed by a transition.
            if (model.state.value.enabled) { finish(); return@setOnClickListener }
            if (transitioning || !binding.supportPrimary.isEnabled) return@setOnClickListener
            binding.supportPrimary.isEnabled = false
            val state = model.state.value
            when {
                state.stage == SupportStage.WELCOME -> showSupportConfirmation()
                state.stage == SupportStage.GIFT -> model.activate()
                else -> model.continueJourney()
            }
        }
        binding.supportSecondary.setOnClickListener { if (!transitioning) back() }
        render(model.state.value)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { model.state.collect(::render) }
        }
        if (savedInstanceState?.getBoolean(CONFIRMATION_VISIBLE) == true) showSupportConfirmation()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(CONFIRMATION_VISIBLE, supportConfirmation?.isShowing == true)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        binding.supportStory.animate().withEndAction(null).cancel()
        supportConfirmation?.dismiss()
        supportConfirmation = null
        super.onDestroy()
    }

    private fun showSupportConfirmation() {
        if (isFinishing || isDestroyed || supportConfirmation?.isShowing == true) return
        val state = model.state.value
        if (state.enabled || state.saving || state.stage != SupportStage.WELCOME) return
        binding.supportPrimary.isEnabled = false
        supportConfirmation = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.support_confirm_title)
            .setMessage(R.string.support_confirm_message)
            .setNegativeButton(R.string.support_confirm_cancel, null)
            .setPositiveButton(R.string.support_confirm) { _, _ ->
                if (model.state.value.stage == SupportStage.WELCOME) model.continueJourney()
            }
            .setOnDismissListener {
                supportConfirmation = null
                binding.supportPrimary.isEnabled = !model.state.value.saving && !transitioning
            }
            .show()
    }

    private fun back() {
        supportConfirmation?.takeIf { it.isShowing }?.let { it.cancel(); return }
        binding.supportStory.animate().withEndAction(null).cancel()
        transitioning = false
        if (!model.back()) finish()
    }

    private fun render(state: SupportState) = binding.apply {
        val changedPage = previous?.let { it.stage != state.stage || it.enabled != state.enabled } == true
        supportStory.animate().withEndAction(null).cancel()
        transitioning = false
        supportStory.alpha = 1f
        supportStory.translationY = 0f
        val (title, body) = when {
            state.enabled -> R.string.support_received_title to R.string.support_received_body
            state.stage == SupportStage.WELCOME -> R.string.support_welcome_title to R.string.support_welcome_body
            state.stage == SupportStage.THANKS -> R.string.support_thanks_title to R.string.support_thanks_body
            else -> R.string.support_gift_title to R.string.support_gift_body
        }
        supportTitle.setText(title)
        supportBody.setText(body)
        supportIcon.setImageResource(when {
            state.stage == SupportStage.GIFT && !state.enabled -> R.drawable.ic_support_gift
            else -> R.drawable.ic_support_heart
        })
        supportIcon.imageTintList = ColorStateList.valueOf(
            if (state.stage == SupportStage.GIFT && !state.enabled)
                MaterialColors.getColor(supportIcon, androidx.appcompat.R.attr.colorPrimary)
            else getColor(R.color.support_heart_red)
        )
        supportDetail.visibility = if (state.stage == SupportStage.GIFT && !state.enabled) View.VISIBLE else View.GONE
        supportPrimary.setText(when {
            state.enabled -> R.string.support_finish
            state.saving -> R.string.support_activating
            state.failed -> R.string.support_retry
            state.stage == SupportStage.WELCOME -> R.string.support_continue
            state.stage == SupportStage.THANKS -> R.string.support_reveal
            else -> R.string.support_activate
        })
        supportPrimary.isEnabled = !state.saving && supportConfirmation?.isShowing != true
        // Reserve the secondary action's slot so the primary stays at the same position on every page.
        supportSecondary.visibility = if (state.enabled) View.INVISIBLE else View.VISIBLE
        supportSecondary.setText(if (state.stage == SupportStage.WELCOME) R.string.support_return else R.string.support_back)
        supportSecondary.isEnabled = !state.saving
        supportError.visibility = if (state.failed) View.VISIBLE else View.GONE
        supportProgress.visibility = if (state.saving) View.VISIBLE else View.GONE
        if (changedPage) {
            supportScroll.scrollTo(0, 0)
            supportTitle.sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED)
            if (android.provider.Settings.Global.getFloat(contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f) {
                transitioning = !state.enabled
                supportPrimary.isEnabled = state.enabled
                supportSecondary.isEnabled = state.enabled
                supportStory.alpha = 0f
                supportStory.translationY = 8 * resources.displayMetrics.density
                supportStory.animate().alpha(1f).translationY(0f).setDuration(180)
                    .setInterpolator(android.view.animation.PathInterpolator(.2f, 0f, 0f, 1f))
                    .withEndAction {
                        transitioning = false
                        supportPrimary.isEnabled = !model.state.value.saving && supportConfirmation?.isShowing != true
                        supportSecondary.isEnabled = !model.state.value.saving
                    }.start()
            }
        }
        previous = state
    }

    private companion object {
        const val CONFIRMATION_VISIBLE = "supportConfirmationVisible"
    }
}
