package com.xm.zidonghua.legal

import android.app.Activity
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.xm.zidonghua.R
import com.xm.zidonghua.databinding.DialogStartupConsentBinding

internal fun Activity.createStartupConsentDialog(onAccepted: () -> Unit): AlertDialog {
    val binding = DialogStartupConsentBinding.inflate(layoutInflater)
    binding.readUserAgreement.setOnClickListener { LegalDocumentActivity.open(this, LegalDocument.USER_AGREEMENT) }
    binding.readPrivacyPolicy.setOnClickListener { LegalDocumentActivity.open(this, LegalDocument.PRIVACY_POLICY) }
    return MaterialAlertDialogBuilder(this)
        .setTitle(R.string.legal_consent_title)
        .setView(binding.root)
        .setCancelable(false)
        .setNegativeButton(R.string.legal_decline_and_exit) { _, _ -> finishAndRemoveTask() }
        .setPositiveButton(R.string.legal_accept_and_continue) { _, _ -> onAccepted() }
        .create()
        .apply { setCanceledOnTouchOutside(false) }
}
