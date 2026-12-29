package com.nfccounter.app

import android.app.Activity
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class HistoryActivity : Activity() {

    private var nfcAdapter: NfcAdapter? = null
    private lateinit var adapter: HistoryAdapter
    private lateinit var summaryTotalText: TextView
    private lateinit var summaryRoundsText: TextView
    private lateinit var historyListView: ListView
    private lateinit var emptyState: View

    private val readerCallback = NfcAdapter.ReaderCallback { tag: Tag ->
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                val result = TapCoordinator.handleTagBytes(this, tag.id)
                when (result) {
                    is TapResult.FirstTagSavedAndCounted -> {
                        NfcHelpers.vibrateTap(this)
                        Toast.makeText(this, R.string.feedback_first_tag_saved, Toast.LENGTH_SHORT).show()
                        loadHistory()
                    }
                    is TapResult.Counted -> {
                        if (result.entry.isRoundComplete) {
                            NfcHelpers.vibrateRoundComplete(this)
                            Toast.makeText(
                                this,
                                getString(R.string.feedback_round_complete, result.entry.round),
                                Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            NfcHelpers.vibrateTap(this)
                            Toast.makeText(
                                this,
                                getString(R.string.feedback_tap_recorded, result.entry.count),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        loadHistory()
                    }
                    is TapResult.NewTagPaired -> {
                        NfcHelpers.vibratePaired(this)
                        Toast.makeText(this, R.string.feedback_new_tag_saved, Toast.LENGTH_SHORT).show()
                    }
                    is TapResult.IgnoredDifferentTag -> {
                        Toast.makeText(this, R.string.feedback_ignored_tag, Toast.LENGTH_SHORT).show()
                    }
                    is TapResult.IgnoredDuplicateTap,
                    is TapResult.InvalidTag -> Unit
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_history)

        NfcHelpers.applySystemBarPadding(findViewById(R.id.historyRoot))

        nfcAdapter = NfcAdapter.getDefaultAdapter(this)

        findViewById<View>(R.id.backButton).setOnClickListener {
            finish()
        }

        summaryTotalText = findViewById(R.id.summaryTotalText)
        summaryRoundsText = findViewById(R.id.summaryRoundsText)
        historyListView = findViewById(R.id.historyListView)
        emptyState = findViewById(R.id.emptyState)

        adapter = HistoryAdapter(this)
        historyListView.adapter = adapter
    }

    override fun onResume() {
        super.onResume()
        loadHistory()
        NfcHelpers.enableReaderMode(this, nfcAdapter, readerCallback)
    }

    override fun onPause() {
        NfcHelpers.disableReaderMode(this, nfcAdapter)
        super.onPause()
    }

    private fun loadHistory() {
        val storage = AppStorage.get(this)
        val entries = storage.getHistoryNewestFirst()
        val summary = storage.getHistorySummary()

        summaryTotalText.text = getString(R.string.history_summary_total, summary.totalTaps)
        summaryRoundsText.text = getString(R.string.history_summary_rounds, summary.completedRounds)

        adapter.submit(entries)
        val isEmpty = entries.isEmpty()
        historyListView.visibility = if (isEmpty) View.GONE else View.VISIBLE
        emptyState.visibility = if (isEmpty) View.VISIBLE else View.GONE
    }

    private class HistoryAdapter(private val activity: Activity) : BaseAdapter() {

        private val inflater = LayoutInflater.from(activity)
        private val items = ArrayList<TapHistoryEntry>()
        private val dateFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault())
        private val timeFormatter = if (DateFormat.is24HourFormat(activity)) {
            DateTimeFormatter.ofPattern("HH:mm:ss", Locale.getDefault())
        } else {
            DateTimeFormatter.ofPattern("h:mm:ss a", Locale.getDefault())
        }
        private val zoneId = ZoneId.systemDefault()

        fun submit(newItems: List<TapHistoryEntry>) {
            items.clear()
            items.addAll(newItems)
            notifyDataSetChanged()
        }

        override fun getCount(): Int = items.size

        override fun getItem(position: Int): TapHistoryEntry = items[position]

        override fun getItemId(position: Int): Long = items[position].id

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view: View
            val holder: ViewHolder
            if (convertView == null) {
                view = inflater.inflate(R.layout.item_history, parent, false)
                holder = ViewHolder(
                    rowCard = view.findViewById(R.id.rowCard),
                    countBadge = view.findViewById(R.id.countBadge),
                    roundCountText = view.findViewById(R.id.roundCountText),
                    roundCompletePill = view.findViewById(R.id.roundCompletePill),
                    dateTimeText = view.findViewById(R.id.dateTimeText)
                )
                view.tag = holder
            } else {
                view = convertView
                holder = convertView.tag as ViewHolder
            }

            val entry = items[position]
            val localDateTime = Instant.ofEpochMilli(entry.timestampMillis).atZone(zoneId)
            val dateStr = dateFormatter.format(localDateTime)
            val timeStr = timeFormatter.format(localDateTime)

            holder.countBadge.text = entry.count.toString()
            holder.roundCountText.text = activity.getString(
                R.string.history_row_label,
                entry.round,
                entry.count
            )
            holder.dateTimeText.text = "$dateStr · $timeStr"

            if (entry.isRoundComplete) {
                holder.rowCard.setBackgroundResource(R.drawable.bg_card_complete)
                holder.countBadge.setBackgroundResource(R.drawable.bg_count_circle_complete)
                holder.countBadge.setTextColor(activity.getColor(R.color.on_accent_primary))
                holder.roundCompletePill.visibility = View.VISIBLE
            } else {
                holder.rowCard.setBackgroundResource(R.drawable.bg_card)
                holder.countBadge.setBackgroundResource(R.drawable.bg_count_circle)
                holder.countBadge.setTextColor(activity.getColor(R.color.accent_primary))
                holder.roundCompletePill.visibility = View.GONE
            }

            return view
        }

        private class ViewHolder(
            val rowCard: View,
            val countBadge: TextView,
            val roundCountText: TextView,
            val roundCompletePill: TextView,
            val dateTimeText: TextView
        )
    }
}
