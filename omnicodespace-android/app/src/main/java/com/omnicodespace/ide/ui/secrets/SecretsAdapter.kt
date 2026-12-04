package com.omnicodespace.ide.ui.secrets

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.omnicodespace.ide.R
import com.omnicodespace.ide.security.SecretSlot

class SecretsAdapter(
    private val onDeleteSecret: (key: String) -> Unit
) : RecyclerView.Adapter<SecretsAdapter.VH>() {

    private var slots: List<SecretSlot> = emptyList()

    @SuppressLint("NotifyDataSetChanged")
    fun submitList(items: List<SecretSlot>) {
        slots = items
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_secret_row, parent, false)
        return VH(view)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val slot = slots[position]
        holder.tvKey.text = slot.key
        holder.tvMasked.text = "••••••••"
        holder.btnDelete.setOnClickListener {
            onDeleteSecret(slot.key)
        }
    }

    override fun getItemCount(): Int = slots.size

    class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val tvKey: TextView = itemView.findViewById(R.id.tvSecretKeyName)
        val tvMasked: TextView = itemView.findViewById(R.id.tvSecretMaskedPreview)
        val btnDelete: TextView = itemView.findViewById(R.id.btnSecretDelete)
    }
}
