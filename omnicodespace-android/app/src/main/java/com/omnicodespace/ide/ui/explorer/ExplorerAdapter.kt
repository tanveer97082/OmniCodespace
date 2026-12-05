package com.omnicodespace.ide.ui.explorer

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.omnicodespace.ide.R
import java.io.File

class ExplorerAdapter(
    private val onFileClicked: (File) -> Unit,
    private val onDirectoryClicked: (String) -> Unit = {}
) : RecyclerView.Adapter<ExplorerAdapter.VH>() {

    private var allNodes: List<ExplorerNode> = emptyList()
    private var nodes: List<ExplorerNode> = emptyList()
    private val collapsedPaths = mutableSetOf<String>()

    @SuppressLint("NotifyDataSetChanged")
    fun submitList(items: List<ExplorerNode>) {
        allNodes = items
        updateVisibleNodes()
        notifyDataSetChanged()
    }

    @SuppressLint("NotifyDataSetChanged")
    fun revealPath(relativePath: String): Int {
        val segments = relativePath.split('/').filter { it.isNotBlank() }
        for (index in segments.indices) {
            collapsedPaths.remove(segments.take(index + 1).joinToString("/"))
        }
        updateVisibleNodes()
        notifyDataSetChanged()
        return nodes.indexOfFirst { it.relativePath == relativePath }
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun updateVisibleNodes() {
        nodes = allNodes.filter { node ->
            val segments = node.relativePath.split('/')
            (1 until segments.size).none { depth ->
                segments.take(depth).joinToString("/") in collapsedPaths
            }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_explorer_node, parent, false)
        return VH(view)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val node = nodes[position]
        val density = holder.itemView.resources.displayMetrics.density
        holder.itemView.setPadding(
            ((10 + node.depth * 12) * density).toInt(),
            0,
            (12 * density).toInt(),
            0
        )

        val isExpanded = node.relativePath !in collapsedPaths
        holder.tvName.text = when {
            node.isDirectory && isExpanded -> "▾ ${node.file.name}/"
            node.isDirectory -> "▸ ${node.file.name}/"
            else -> "  ${node.file.name}"
        }
        holder.tvName.setTextColor(
            holder.itemView.context.getColor(
                if (node.isDirectory) R.color.omni_pure_white else R.color.syntax_default
            )
        )

        holder.tvBadge.text = node.gitStatus.orEmpty()
        holder.tvBadge.setTextColor(
            holder.itemView.context.getColor(
                when (node.gitStatus) {
                    "M" -> R.color.syntax_function
                    "A" -> R.color.syntax_type
                    "U" -> R.color.syntax_string
                    else -> R.color.omni_muted_text
                }
            )
        )

        holder.itemView.setOnClickListener {
            if (node.isDirectory) {
                if (isExpanded) collapsedPaths.add(node.relativePath)
                else collapsedPaths.remove(node.relativePath)
                updateVisibleNodes()
                notifyDataSetChanged()
                onDirectoryClicked(node.relativePath)
            } else {
                onFileClicked(node.file)
            }
        }
    }

    override fun getItemCount(): Int = nodes.size

    class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val tvName: TextView = itemView.findViewById(R.id.tvExplorerName)
        val tvBadge: TextView = itemView.findViewById(R.id.tvExplorerGitBadge)
    }
}
