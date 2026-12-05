package com.omnicodespace.ide.ui.toolchains

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.omnicodespace.ide.R
import com.omnicodespace.ide.data.toolchains.OfficialToolchainSpec

class ToolchainAdapter(
    private val onInstallClick: (OfficialToolchainSpec) -> Unit,
    private val onUninstallClick: (OfficialToolchainSpec) -> Unit
) : RecyclerView.Adapter<ToolchainAdapter.VH>() {

    private var rows: List<ToolchainRowState> = emptyList()

    @SuppressLint("NotifyDataSetChanged")
    fun submitList(items: List<ToolchainRowState>) {
        rows = items
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_toolchain, parent, false)
        return VH(view)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val row = rows[position]
        val spec = row.spec

        holder.tvName.text = spec.name
        val estimatedSize = if (spec.sizeEstimateMb > 0) " · ~${spec.sizeEstimateMb} MB" else ""
        holder.tvMeta.text = "${spec.category} · v${spec.version}$estimatedSize · ${spec.vendorLabel}"
        holder.tvUrl.text = spec.downloadUrl

        if (row.statusText.isNullOrBlank()) {
            holder.tvStatus.visibility = View.GONE
        } else {
            holder.tvStatus.visibility = View.VISIBLE
            holder.tvStatus.text = row.statusText
        }
        val sourceOnly = spec.name.contains("(source archive)", ignoreCase = true)

        if (row.isWorking) {
            holder.progressBar.visibility = View.VISIBLE
            holder.progressBar.progress = row.progressPercent
            holder.btnAction.text = "${row.progressPercent}%"
            holder.btnAction.isEnabled = false
            holder.btnAction.setBackgroundResource(R.drawable.bg_window_unfocused)
            holder.btnAction.setTextColor(holder.itemView.context.getColor(R.color.omni_pure_white))
            holder.btnAction.setOnClickListener(null)
        } else if (row.isInstalled) {
            holder.progressBar.visibility = View.GONE
            holder.btnAction.text = "Remove"
            holder.btnAction.isEnabled = true
            holder.btnAction.setBackgroundResource(R.drawable.bg_window_unfocused)
            holder.btnAction.setTextColor(holder.itemView.context.getColor(R.color.omni_pure_white))
            holder.btnAction.setOnClickListener { onUninstallClick(spec) }
        } else if (sourceOnly) {
            holder.progressBar.visibility = View.GONE
            holder.btnAction.text = "Source only"
            holder.btnAction.isEnabled = false
            holder.btnAction.setBackgroundResource(R.drawable.bg_window_unfocused)
            holder.btnAction.setTextColor(holder.itemView.context.getColor(R.color.omni_muted_text))
            holder.btnAction.setOnClickListener(null)
            if (row.statusText.isNullOrBlank()) {
                holder.tvStatus.visibility = View.VISIBLE
                holder.tvStatus.text = "Source archive requires a native build; it is not an executable runtime."
            }
        } else {
            holder.progressBar.visibility = View.GONE
            holder.btnAction.text = "Install"
            holder.btnAction.isEnabled = true
            holder.btnAction.setBackgroundResource(R.drawable.bg_white_button)
            holder.btnAction.setTextColor(holder.itemView.context.getColor(R.color.omni_pitch_black))
            holder.btnAction.setOnClickListener { onInstallClick(spec) }
        }
    }

    override fun getItemCount(): Int = rows.size

    class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val tvName: TextView = itemView.findViewById(R.id.tvToolchainName)
        val tvMeta: TextView = itemView.findViewById(R.id.tvToolchainMeta)
        val tvUrl: TextView = itemView.findViewById(R.id.tvToolchainSourceUrl)
        val tvStatus: TextView = itemView.findViewById(R.id.tvToolchainStatus)
        val progressBar: ProgressBar = itemView.findViewById(R.id.pbToolchainDownload)
        val btnAction: TextView = itemView.findViewById(R.id.btnToolchainAction)
    }
}
