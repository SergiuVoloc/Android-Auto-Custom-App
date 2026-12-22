package com.sergiuvoloc.carlauncher.apps

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.sergiuvoloc.carlauncher.databinding.ItemAppBinding

class AppGridAdapter(
    private val onClick: (AppEntry) -> Unit,
    private val onLongClick: (AppEntry) -> Unit,
) : RecyclerView.Adapter<AppGridAdapter.Holder>() {

    class Holder(val binding: ItemAppBinding) : RecyclerView.ViewHolder(binding.root)

    private var apps: List<AppEntry> = emptyList()

    @Suppress("NotifyDataSetChanged") // Only changes when an app is installed or removed.
    fun submit(list: List<AppEntry>) {
        apps = list
        notifyDataSetChanged()
    }

    override fun getItemCount() = apps.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemAppBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val app = apps[position]
        holder.binding.icon.setImageDrawable(app.icon)
        holder.binding.label.text = app.label
        holder.binding.root.setOnClickListener { onClick(app) }
        holder.binding.root.setOnLongClickListener { onLongClick(app); true }
    }
}
