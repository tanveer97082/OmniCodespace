package com.omnicodespace.ide.ui.agents

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.omnicodespace.ide.R
import com.omnicodespace.ide.data.agents.AgentStepEvent
import com.omnicodespace.ide.data.agents.AgentStepStatus

/**
 * RecyclerView adapter displaying live status cards for the 4 collaborating swarm agents.
 */
class AgentStepAdapter : RecyclerView.Adapter<AgentStepAdapter.StepVH>() {

    private val steps = mutableListOf<AgentStepEvent>()

    @SuppressLint("NotifyDataSetChanged")
    fun upsertStep(event: AgentStepEvent) {
        val existingIdx = steps.indexOfFirst { it.role == event.role }
        if (existingIdx >= 0) {
            steps[existingIdx] = event
        } else {
            steps.add(event)
        }
        notifyDataSetChanged()
    }

    @SuppressLint("NotifyDataSetChanged")
    fun clear() {
        steps.clear()
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): StepVH {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_agent_step, parent, false)
        return StepVH(view)
    }

    override fun onBindViewHolder(holder: StepVH, position: Int) {
        val item = steps[position]
        holder.tvRole.text = item.role.label
        holder.tvStatus.text = item.status.name
        holder.tvStatus.setTextColor(
            holder.itemView.context.getColor(
                when (item.status) {
                    AgentStepStatus.COMPLETED -> R.color.syntax_type
                    AgentStepStatus.FAILED -> R.color.syntax_string
                    AgentStepStatus.RUNNING -> R.color.syntax_function
                }
            )
        )
        holder.tvSummary.text = item.summary
    }

    override fun getItemCount(): Int = steps.size

    class StepVH(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val tvRole: TextView = itemView.findViewById(R.id.tvAgentRole)
        val tvStatus: TextView = itemView.findViewById(R.id.tvAgentStatus)
        val tvSummary: TextView = itemView.findViewById(R.id.tvAgentSummary)
    }
}
