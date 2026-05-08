package com.apkvault.app.ui

import android.net.Uri
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.apkvault.app.R
import com.apkvault.app.model.InstallStatus
import com.apkvault.app.model.RestoreItem

class RestoreAdapter(
    private val onToggleSelect: (Uri) -> Unit,
    private val onInstallClick: (RestoreItem) -> Unit
) : ListAdapter<RestoreItem, RestoreAdapter.RestoreViewHolder>(RestoreDiffCallback()) {

    inner class RestoreViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val checkbox: CheckBox = itemView.findViewById(R.id.cb_restore_select)
        val ivStatus: ImageView = itemView.findViewById(R.id.iv_restore_status)
        val tvName: TextView = itemView.findViewById(R.id.tv_restore_name)
        val tvPackage: TextView = itemView.findViewById(R.id.tv_restore_package)
        val tvVersion: TextView = itemView.findViewById(R.id.tv_restore_version)
        val tvDate: TextView = itemView.findViewById(R.id.tv_restore_date)
        val tvSize: TextView = itemView.findViewById(R.id.tv_restore_size)
        val tvSplitBadge: TextView = itemView.findViewById(R.id.tv_restore_split_badge)
        val btnInstall: ImageButton = itemView.findViewById(R.id.btn_install_single)
        val tvStatusLabel: TextView = itemView.findViewById(R.id.tv_install_status)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RestoreViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_restore, parent, false)
        return RestoreViewHolder(view)
    }

    override fun onBindViewHolder(holder: RestoreViewHolder, position: Int) {
        val item = getItem(position)

        holder.tvName.text = item.displayName
        holder.tvPackage.text = item.packageName.ifEmpty { "Package unknown" }
        holder.tvVersion.text = "v${item.versionName}"
        holder.tvDate.text = "Backed up: ${item.backupDate}"
        holder.tvSize.text = formatSize(item.fileSizeBytes)

        holder.tvSplitBadge.visibility = if (item.isSplitBundle) View.VISIBLE else View.GONE

        holder.checkbox.isChecked = item.isSelected

        // Status indicator
        val ctx = holder.itemView.context
        when (item.installStatus) {
            InstallStatus.IDLE -> {
                holder.ivStatus.setImageResource(android.R.drawable.ic_menu_upload)
                holder.ivStatus.setColorFilter(ContextCompat.getColor(ctx, R.color.vault_blue))
                holder.tvStatusLabel.visibility = View.GONE
                holder.btnInstall.isEnabled = true
                holder.itemView.alpha = 1f
            }
            InstallStatus.INSTALLING -> {
                holder.ivStatus.setImageResource(android.R.drawable.ic_media_play)
                holder.ivStatus.setColorFilter(ContextCompat.getColor(ctx, R.color.vault_accent))
                holder.tvStatusLabel.text = "Installing…"
                holder.tvStatusLabel.visibility = View.VISIBLE
                holder.btnInstall.isEnabled = false
                holder.itemView.alpha = 0.7f
            }
            InstallStatus.SUCCESS -> {
                holder.ivStatus.setImageResource(android.R.drawable.ic_menu_info_details)
                holder.ivStatus.setColorFilter(ContextCompat.getColor(ctx, android.R.color.holo_green_dark))
                holder.tvStatusLabel.text = "Installed ✓"
                holder.tvStatusLabel.setTextColor(ContextCompat.getColor(ctx, android.R.color.holo_green_dark))
                holder.tvStatusLabel.visibility = View.VISIBLE
                holder.btnInstall.isEnabled = false
                holder.itemView.alpha = 0.8f
            }
            InstallStatus.FAILED -> {
                holder.ivStatus.setImageResource(android.R.drawable.ic_delete)
                holder.ivStatus.setColorFilter(ContextCompat.getColor(ctx, android.R.color.holo_red_dark))
                holder.tvStatusLabel.text = "Failed — tap to retry"
                holder.tvStatusLabel.setTextColor(ContextCompat.getColor(ctx, android.R.color.holo_red_dark))
                holder.tvStatusLabel.visibility = View.VISIBLE
                holder.btnInstall.isEnabled = true
                holder.itemView.alpha = 1f
            }
            InstallStatus.ALREADY_INSTALLED -> {
                holder.ivStatus.setImageResource(android.R.drawable.ic_menu_info_details)
                holder.ivStatus.setColorFilter(ContextCompat.getColor(ctx, android.R.color.holo_blue_dark))
                holder.tvStatusLabel.text = "Already installed"
                holder.tvStatusLabel.setTextColor(ContextCompat.getColor(ctx, android.R.color.holo_blue_dark))
                holder.tvStatusLabel.visibility = View.VISIBLE
                holder.btnInstall.isEnabled = true   // Still allow reinstall
                holder.itemView.alpha = 0.85f
            }
        }

        // Row selection highlight
        holder.itemView.setBackgroundColor(
            if (item.isSelected)
                ContextCompat.getColor(ctx, R.color.selected_row_bg)
            else
                ContextCompat.getColor(ctx, android.R.color.transparent)
        )

        holder.itemView.setOnClickListener { onToggleSelect(item.fileUri) }
        holder.checkbox.setOnClickListener { onToggleSelect(item.fileUri) }
        holder.btnInstall.setOnClickListener { onInstallClick(item) }
    }

    private fun formatSize(bytes: Long): String {
        return when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> "${bytes / 1024} KB"
            else -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
        }
    }

    class RestoreDiffCallback : DiffUtil.ItemCallback<RestoreItem>() {
        override fun areItemsTheSame(oldItem: RestoreItem, newItem: RestoreItem) =
            oldItem.fileUri == newItem.fileUri

        override fun areContentsTheSame(oldItem: RestoreItem, newItem: RestoreItem) =
            oldItem.isSelected == newItem.isSelected &&
                    oldItem.installStatus == newItem.installStatus
    }
}
