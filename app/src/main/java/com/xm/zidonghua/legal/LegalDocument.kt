package com.xm.zidonghua.legal

import androidx.annotation.StringRes
import com.xm.zidonghua.R

/** Bundled documents remain readable before consent, without a network connection. */
internal enum class LegalDocument(@get:StringRes val title: Int, @get:StringRes val body: Int, val bundledText: String? = null) {
    USER_AGREEMENT(R.string.legal_user_agreement, R.string.legal_user_agreement_body),
    PRIVACY_POLICY(R.string.legal_privacy_policy, R.string.legal_privacy_policy_body),
    OPEN_SOURCE(R.string.legal_open_source, R.string.legal_open_source_summary, "legal/OPEN_SOURCE_NOTICES.txt"),
}
