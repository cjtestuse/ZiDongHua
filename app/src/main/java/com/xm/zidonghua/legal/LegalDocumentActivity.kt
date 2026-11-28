package com.xm.zidonghua.legal

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.SpannableString
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StyleSpan
import android.text.style.TextAppearanceSpan
import android.graphics.Typeface
import androidx.activity.enableEdgeToEdge
import com.xm.zidonghua.core.ui.typography.InterfaceDisplayActivity
import com.xm.zidonghua.core.ui.utils.applySafeDrawingInsets
import com.xm.zidonghua.databinding.ActivityLegalDocumentBinding
import com.xm.zidonghua.R

class LegalDocumentActivity : InterfaceDisplayActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val document = LegalDocument.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_DOCUMENT) }
        if (document == null) {
            finish()
            return
        }
        val binding = ActivityLegalDocumentBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applySafeDrawingInsets()
        setSupportActionBar(binding.topAppBar)
        supportActionBar?.apply {
            setDisplayHomeAsUpEnabled(true)
            setDisplayShowHomeEnabled(true)
            setTitle(document.title)
        }
        binding.documentRevision.text = getString(R.string.legal_document_revision, ConsentStore.CURRENT_VERSION)
        // Keep the document selectable as a whole, and give its section headings
        // the same hierarchy as the rest of the application.
        val text = document.bundledText?.let { asset ->
            SpannableStringBuilder(getText(document.body)).append("\n\n")
                .append(assets.open(asset).bufferedReader(Charsets.UTF_8).use { it.readText() })
        } ?: getText(document.body)
        binding.documentBody.text = SpannableString(text).apply {
            if (text is Spanned) text.getSpans(0, text.length, StyleSpan::class.java).forEach { span ->
                val start = text.getSpanStart(span)
                val end = text.getSpanEnd(span)
                if (span.style == Typeface.BOLD && end - start <= 40 && (start == 0 || text[start - 1] == '\n') &&
                    (end == text.length || text[end] == '\n')) {
                    setSpan(TextAppearanceSpan(this@LegalDocumentActivity, R.style.AppTheme_Type_TitleLarge),
                        start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    companion object {
        private const val EXTRA_DOCUMENT = "legal_document"

        internal fun open(context: Context, document: LegalDocument) {
            context.startActivity(Intent(context, LegalDocumentActivity::class.java)
                .putExtra(EXTRA_DOCUMENT, document.name))
        }
    }
}
