package com.apkvault.app.ui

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
import com.apkvault.app.model.AppInfo
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AppListAdapter(
    private val onToggleSelect: (String) -> Unit,
    private val onDecompileClick: (AppInfo) -> Unit
) : ListAdapter<AppInfo, AppListAdapter.AppViewHolder>(AppDiffCallback()) {

    inner class AppViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val icon: ImageView = itemView.findViewById(R.id.iv_app_icon)
        val appName: TextView = itemView.findViewById(R.id.tv_app_name)
        val packageName: TextView = itemView.findViewById(R.id.tv_package_name)
        val versionInfo: TextView = itemView.findViewById(R.id.tv_version_info)
        val installDate: TextView = itemView.findViewById(R.id.tv_install_date)
        val checkbox: CheckBox = itemView.findViewById(R.id.cb_select)
        val btnDecompile: ImageButton = itemView.findViewById(R.id.btn_decompile)
        val splitBadge: TextView = itemView.findViewById(R.id.tv_split_badge)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AppViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_app, parent, false)
        return AppViewHolder(view)
    }

    override fun onBindViewHolder(holder: AppViewHolder, position: Int) {
        val app = getItem(position)

        holder.icon.setImageDrawable(app.icon)
        holder.appName.text = app.appName
        holder.packageName.text = app.packageName
        holder.versionInfo.text = "v${app.versionName} (${app.versionCode})"

        val df = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
        holder.installDate.text = "Installed: ${df.format(Date(app.installDate))}"

        holder.checkbox.isChecked = app.isSelected

        // Show split-APK badge if applicable
        if (app.splitApkPaths.isNotEmpty()) {
            holder.splitBadge.visibility = View.VISIBLE
            holder.splitBadge.text = "SPLIT (${app.splitApkPaths.size + 1} APKs)"
        } else {
            holder.splitBadge.visibility = View.GONE
        }

        // Highlight selected rows
        holder.itemView.setBackgroundColor(
            if (app.isSelected)
                ContextCompat.getColor(holder.itemView.context, R.color.selected_row_bg)
            else
                ContextCompat.getColor(holder.itemView.context, android.R.color.transparent)
        )

        holder.itemView.setOnClickListener { onToggleSelect(app.packageName) }
        holder.checkbox.setOnClickListener { onToggleSelect(app.packageName) }
        holder.btnDecompile.setOnClickListener { onDecompileClick(app) }
    }

    class AppDiffCallback : DiffUtil.ItemCallback<AppInfo>() {
        override fun areItemsTheSame(oldItem: AppInfo, newItem: AppInfo) =
            oldItem.packageName == newItem.packageName

        override fun areContentsTheSame(oldItem: AppInfo, newItem: AppInfo) =
            oldItem.isSelected == newItem.isSelected &&
                    oldItem.versionName == newItem.versionName
    }
}
