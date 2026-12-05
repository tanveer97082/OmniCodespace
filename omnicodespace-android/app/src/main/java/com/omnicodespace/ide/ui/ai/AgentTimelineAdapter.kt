package com.omnicodespace.ide.ui.ai

import android.graphics.Color
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.omnicodespace.ide.R

data class AgentTimelineStep(
    val id: Long,
    val kind: Kind,
    val title: String,
    val detail: String = "",
    val depth: Int = 0,
    val additions: Int = 0,
    val deletions: Int = 0,
    val expandedByDefault: Boolean = false
) {
    enum class Kind { THOUGHT, READ, SEARCH, EDIT, TERMINAL, INFO }
}

class AgentTimelineAdapter : RecyclerView.Adapter<AgentTimelineAdapter.StepViewHolder>() {
    private val steps = mutableListOf<AgentTimelineStep>()
    private val expanded = mutableSetOf<Long>()

    fun addStep(step: AgentTimelineStep) {
        steps += step
        if (step.expandedByDefault) expanded += step.id
        notifyItemInserted(steps.lastIndex)
    }

    fun updateStep(id: Long, transform: (AgentTimelineStep) -> AgentTimelineStep) {
        val index = steps.indexOfFirst { it.id == id }
        if (index < 0) return
        steps[index] = transform(steps[index])
        notifyItemChanged(index)
    }

    fun clear() {
        steps.clear()
        expanded.clear()
        notifyDataSetChanged()
    }

    fun snapshot(): List<AgentTimelineStep> = steps.toList()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): StepViewHolder =
        StepViewHolder(
            LayoutInflater.from(parent.context)
                .inflate(R.layout.item_agent_timeline_step, parent, false)
        )

    override fun onBindViewHolder(holder: StepViewHolder, position: Int) {
        val step = steps[position]
        val isExpanded = step.id in expanded
        val density = holder.itemView.resources.displayMetrics.density
        holder.itemView.setPadding((step.depth * 12 * density).toInt(), 0, 0, 0)
        holder.title.text = formatTitle(step, isExpanded)
        holder.detail.text = step.detail
        holder.detail.visibility = if (isExpanded && step.detail.isNotBlank()) View.VISIBLE else View.GONE
        holder.itemView.setOnClickListener {
            if (step.detail.isBlank()) return@setOnClickListener
            if (isExpanded) expanded.remove(step.id) else expanded.add(step.id)
            holder.bindingAdapterPosition.takeIf { it >= 0 }?.let(::notifyItemChanged)
        }
    }

    override fun getItemCount(): Int = steps.size

    private fun formatTitle(step: AgentTimelineStep, isExpanded: Boolean): CharSequence {
        val title = when (step.kind) {
            AgentTimelineStep.Kind.THOUGHT -> "${step.title} ${if (isExpanded) "▴" else "▾"}"
            AgentTimelineStep.Kind.READ,
            AgentTimelineStep.Kind.SEARCH,
            AgentTimelineStep.Kind.INFO -> step.title
            AgentTimelineStep.Kind.EDIT -> "${step.title}  +${step.additions} -${step.deletions}"
            AgentTimelineStep.Kind.TERMINAL -> step.title
        }
        if (step.kind != AgentTimelineStep.Kind.EDIT) return title
        val text = SpannableStringBuilder(title)
        val plusStart = title.indexOf("+")
        val minusStart = title.indexOf("-")
        if (plusStart >= 0) {
            text.setSpan(
                ForegroundColorSpan(Color.rgb(90, 200, 120)),
                plusStart,
                title.indexOf(' ', plusStart).takeIf { it >= 0 } ?: title.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        if (minusStart >= 0) {
            text.setSpan(
                ForegroundColorSpan(Color.rgb(240, 100, 100)),
                minusStart,
                title.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        return text
    }

    class StepViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val title: TextView = itemView.findViewById(R.id.tvAgentTimelineTitle)
        val detail: TextView = itemView.findViewById(R.id.tvAgentTimelineDetail)
    }
}
