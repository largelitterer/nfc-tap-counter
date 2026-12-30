package com.nfccounter.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {

    private var nfcAdapter: NfcAdapter? = null

    private lateinit var statusDot: View
    private lateinit var statusText: TextView
    private lateinit var nfcBanner: TextView
    private lateinit var pairingBanner: LinearLayout
    private lateinit var counterContainer: View
    private lateinit var progressRing: ProgressRingView
    private lateinit var counterValue: TextView
    private lateinit var roundText: TextView
    private lateinit var outOfText: TextView
    private lateinit var feedbackText: TextView
    private lateinit var undoButton: View

    private var transientFeedback: String? = null
    private var transientFeedbackColorRes: Int = R.color.text_secondary
    private val clearFeedbackRunnable = Runnable {
        transientFeedback = null
        renderState(TapCoordinator.getState(this))
    }

    private val readerCallback = NfcAdapter.ReaderCallback { tag: Tag ->
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                processTag(tag)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        NfcHelpers.applySystemBarPadding(findViewById(R.id.mainRoot))

        nfcAdapter = NfcAdapter.getDefaultAdapter(this)

        statusDot = findViewById(R.id.statusDot)
        statusText = findViewById(R.id.statusText)
        nfcBanner = findViewById(R.id.nfcBanner)
        pairingBanner = findViewById(R.id.pairingBanner)
        counterContainer = findViewById(R.id.counterContainer)
        progressRing = findViewById(R.id.progressRing)
        counterValue = findViewById(R.id.counterValue)
        roundText = findViewById(R.id.roundText)
        outOfText = findViewById(R.id.outOfText)
        feedbackText = findViewById(R.id.feedbackText)
        undoButton = findViewById(R.id.undoButton)

        nfcBanner.setOnClickListener {
            if (nfcAdapter != null) {
                startActivity(Intent(Settings.ACTION_NFC_SETTINGS))
            }
        }

        findViewById<View>(R.id.cancelPairingButton).setOnClickListener {
            val state = TapCoordinator.cancelChangeTag(this)
            showTransientFeedback(getString(R.string.feedback_pairing_cancelled), R.color.text_secondary)
            renderState(state)
        }

        undoButton.setOnClickListener {
            val (undone, updated) = TapCoordinator.undoLastTap(this)
            if (undone) {
                NfcHelpers.vibrateTap(this)
                animateCounterPulse()
                showTransientFeedback(
                    getString(R.string.feedback_tap_undone),
                    R.color.text_secondary
                )
            } else {
                showTransientFeedback(
                    getString(R.string.feedback_nothing_to_undo),
                    R.color.text_muted
                )
            }
            renderState(updated)
        }

        findViewById<View>(R.id.historyButton).setOnClickListener {
            startActivity(Intent(this, HistoryActivity::class.java))
        }

        findViewById<View>(R.id.changeTagButton).setOnClickListener {
            confirmChangeTag()
        }

        counterContainer.setOnLongClickListener { view ->
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            confirmResetCounter()
            true
        }

        // Only process launch NFC intent on fresh creation, never on configuration change/rotation.
        if (savedInstanceState == null && NfcHelpers.isNfcIntent(intent)) {
            handleNfcIntent(intent)
        } else {
            renderState(TapCoordinator.getState(this))
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (NfcHelpers.isNfcIntent(intent)) {
            handleNfcIntent(intent)
        }
    }

    override fun onResume() {
        super.onResume()
        updateNfcBanner()
        renderState(TapCoordinator.getState(this))
        NfcHelpers.enableReaderMode(this, nfcAdapter, readerCallback)
    }

    override fun onPause() {
        NfcHelpers.disableReaderMode(this, nfcAdapter)
        super.onPause()
    }

    override fun onDestroy() {
        feedbackText.removeCallbacks(clearFeedbackRunnable)
        super.onDestroy()
    }

    private fun handleNfcIntent(incomingIntent: Intent) {
        val tag = NfcHelpers.extractTag(incomingIntent)
        // Clear the NFC action immediately so it cannot be re-consumed after rotation or resume.
        setIntent(Intent(this, MainActivity::class.java).setAction(Intent.ACTION_MAIN))
        if (tag != null) {
            processTag(tag)
        } else {
            renderState(TapCoordinator.getState(this))
        }
    }

    private fun processTag(tag: Tag) {
        val result = TapCoordinator.handleTagBytes(this, tag.id)
        when (result) {
            is TapResult.FirstTagSavedAndCounted -> {
                NfcHelpers.vibrateTap(this)
                animateCounterPulse()
                showTransientFeedback(
                    getString(R.string.feedback_first_tag_saved),
                    R.color.accent_primary
                )
                renderState(result.state)
            }
            is TapResult.Counted -> {
                animateCounterPulse()
                if (result.entry.isRoundComplete) {
                    NfcHelpers.vibrateRoundComplete(this)
                    showTransientFeedback(
                        getString(R.string.feedback_round_complete, result.entry.round),
                        R.color.success
                    )
                } else {
                    NfcHelpers.vibrateTap(this)
                    showTransientFeedback(
                        getString(R.string.feedback_tap_recorded, result.entry.count),
                        R.color.accent_primary
                    )
                }
                renderState(result.state)
            }
            is TapResult.NewTagPaired -> {
                NfcHelpers.vibratePaired(this)
                showTransientFeedback(
                    getString(R.string.feedback_new_tag_saved),
                    R.color.success
                )
                renderState(result.state)
            }
            is TapResult.IgnoredDifferentTag -> {
                showTransientFeedback(
                    getString(R.string.feedback_ignored_tag),
                    R.color.warning
                )
                renderState(result.state)
            }
            is TapResult.IgnoredDuplicateTap -> {
                // Keep any just-shown confirmation visible without flashing a duplicate notice.
            }
            is TapResult.InvalidTag -> {
                showTransientFeedback(
                    getString(R.string.feedback_unreadable_tag),
                    R.color.warning
                )
                renderState(result.state)
            }
        }
    }

    private fun confirmChangeTag() {
        val current = TapCoordinator.getState(this)
        val messageRes = if (current.savedTagId == null) {
            R.string.change_tag_dialog_message_first
        } else {
            R.string.change_tag_dialog_message
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.change_tag_dialog_title)
            .setMessage(messageRes)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.change_tag_confirm) { _, _ ->
                val updated = TapCoordinator.startChangeTag(this)
                transientFeedback = null
                feedbackText.removeCallbacks(clearFeedbackRunnable)
                renderState(updated)
            }
            .show()
    }

    private fun confirmResetCounter() {
        AlertDialog.Builder(this)
            .setTitle(R.string.reset_dialog_title)
            .setMessage(R.string.reset_dialog_message)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.reset_confirm) { _, _ ->
                val updated = TapCoordinator.resetCount(this)
                NfcHelpers.vibrateTap(this)
                showTransientFeedback(
                    getString(R.string.feedback_counter_reset),
                    R.color.text_secondary
                )
                renderState(updated)
            }
            .show()
    }

    private fun updateNfcBanner() {
        val adapter = nfcAdapter
        when {
            adapter == null -> {
                nfcBanner.text = getString(R.string.nfc_unavailable_message)
                nfcBanner.isClickable = false
                nfcBanner.visibility = View.VISIBLE
            }
            !adapter.isEnabled -> {
                nfcBanner.text = getString(R.string.nfc_disabled_message)
                nfcBanner.isClickable = true
                nfcBanner.visibility = View.VISIBLE
            }
            else -> {
                nfcBanner.visibility = View.GONE
            }
        }
    }

    private fun renderState(state: CounterState) {
        val isComplete = state.currentCount == TapCounterEngine.TAPS_PER_ROUND

        counterValue.text = state.currentCount.toString()
        counterValue.setTextColor(
            getColor(if (isComplete) R.color.success else R.color.text_primary)
        )
        counterContainer.contentDescription = getString(R.string.cd_counter, state.currentCount)

        progressRing.setCount(state.currentCount)

        if (isComplete) {
            roundText.text = getString(R.string.round_complete_label, state.currentRound)
            roundText.setTextColor(getColor(R.color.success))
            outOfText.text = getString(R.string.hint_round_complete, state.currentRound + 1)
        } else {
            roundText.text = getString(R.string.round_label, state.currentRound)
            roundText.setTextColor(getColor(R.color.text_secondary))
            outOfText.text = "${state.currentCount} / ${TapCounterEngine.TAPS_PER_ROUND}"
        }

        pairingBanner.visibility = if (state.isWaitingForNewTag) View.VISIBLE else View.GONE

        val canUndo = TapCoordinator.hasHistory(this)
        undoButton.isEnabled = canUndo
        undoButton.alpha = if (canUndo) 1f else 0.45f

        when {
            state.isWaitingForNewTag -> {
                statusDot.backgroundTintList = ColorStateList.valueOf(getColor(R.color.warning))
                statusText.text = getString(R.string.status_pairing)
            }
            state.savedTagId != null -> {
                statusDot.backgroundTintList = ColorStateList.valueOf(getColor(R.color.success))
                statusText.text = getString(R.string.status_tag_paired)
            }
            else -> {
                statusDot.backgroundTintList = ColorStateList.valueOf(getColor(R.color.status_idle))
                statusText.text = getString(R.string.status_no_tag)
            }
        }

        val currentFeedback = transientFeedback
        if (currentFeedback != null) {
            feedbackText.text = currentFeedback
            feedbackText.setTextColor(getColor(transientFeedbackColorRes))
        } else {
            val defaultHint = when {
                state.isWaitingForNewTag -> getString(R.string.pairing_banner_subtitle)
                state.savedTagId == null -> getString(R.string.hint_first_tap)
                isComplete -> getString(R.string.hint_round_complete, state.currentRound + 1)
                else -> getString(R.string.hint_tap_ready)
            }
            feedbackText.text = defaultHint
            feedbackText.setTextColor(getColor(R.color.text_secondary))
        }
    }

    private fun showTransientFeedback(message: String, colorRes: Int) {
        transientFeedback = message
        transientFeedbackColorRes = colorRes
        feedbackText.removeCallbacks(clearFeedbackRunnable)
        feedbackText.postDelayed(clearFeedbackRunnable, 2800L)
    }

    private fun animateCounterPulse() {
        counterContainer.animate().cancel()
        counterContainer.scaleX = 0.94f
        counterContainer.scaleY = 0.94f
        counterContainer.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(180L)
            .start()
    }
}
