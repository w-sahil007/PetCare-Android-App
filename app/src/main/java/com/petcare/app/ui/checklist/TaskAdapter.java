package com.petcare.app.ui.checklist;

import android.graphics.Paint;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.petcare.app.R;
import com.petcare.app.models.CareTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class TaskAdapter extends RecyclerView.Adapter<TaskAdapter.TaskViewHolder> {

    public interface Listener {
        void onToggleCompleted(CareTask task, boolean completed);
        void onDelegateClicked(CareTask task);
        void onEditClicked(CareTask task);
        void onDeleteClicked(CareTask task);
        /** Tapping the card itself (outside the checkbox/icon buttons) - shows
         *  everything filled in for this task, since most of it (notes,
         *  supplies, linked place) doesn't fit in the row itself. */
        void onItemClicked(CareTask task);
    }

    private final List<CareTask> tasks = new ArrayList<>();
    private final Listener listener;
    private Map<String, String> locationNames = new HashMap<>();

    public TaskAdapter(Listener listener) {
        this.listener = listener;
    }

    /** Names of the user's saved places, keyed by id, so a task's locationId
     *  can be shown as a readable chip instead of a raw Firestore id. */
    public void setLocationNames(Map<String, String> locationNames) {
        this.locationNames = locationNames;
        notifyDataSetChanged();
    }

    public void setTasks(List<CareTask> newTasks) {
        tasks.clear();
        tasks.addAll(newTasks);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public TaskViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_task, parent, false);
        return new TaskViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull TaskViewHolder holder, int position) {
        CareTask task = tasks.get(position);

        holder.title.setText(task.getTitle());
        holder.subtitle.setText(task.getCategory() + " - " + task.getSchedule());
        applyCompletedStyle(holder, task.isCompleted());

        String locationName = task.getLocationId() != null ? locationNames.get(task.getLocationId()) : null;
        if (locationName != null) {
            holder.locationChip.setVisibility(View.VISIBLE);
            holder.locationChip.setText(locationName);
        } else {
            holder.locationChip.setVisibility(View.GONE);
        }

        // Clear the listener before setChecked so binding a recycled view
        // doesn't accidentally fire a toggle callback.
        holder.checkbox.setOnCheckedChangeListener(null);
        holder.checkbox.setChecked(task.isCompleted());
        holder.checkbox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            applyCompletedStyle(holder, isChecked);
            listener.onToggleCompleted(task, isChecked);
        });

        holder.delegateButton.setOnClickListener(v -> listener.onDelegateClicked(task));
        holder.editButton.setOnClickListener(v -> listener.onEditClicked(task));
        holder.deleteButton.setOnClickListener(v -> listener.onDeleteClicked(task));
        // The checkbox and the three icon buttons each handle their own taps,
        // so this only fires when the rest of the card is tapped.
        holder.itemView.setOnClickListener(v -> listener.onItemClicked(task));
    }

    private void applyCompletedStyle(TaskViewHolder holder, boolean completed) {
        if (completed) {
            holder.title.setPaintFlags(holder.title.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
        } else {
            holder.title.setPaintFlags(holder.title.getPaintFlags() & ~Paint.STRIKE_THRU_TEXT_FLAG);
        }
    }

    @Override
    public int getItemCount() {
        return tasks.size();
    }

    static class TaskViewHolder extends RecyclerView.ViewHolder {
        CheckBox checkbox;
        TextView title;
        TextView subtitle;
        TextView locationChip;
        ImageButton delegateButton;
        ImageButton editButton;
        ImageButton deleteButton;

        TaskViewHolder(View itemView) {
            super(itemView);
            checkbox = itemView.findViewById(R.id.completedCheckbox);
            title = itemView.findViewById(R.id.taskTitle);
            subtitle = itemView.findViewById(R.id.taskSubtitle);
            locationChip = itemView.findViewById(R.id.taskLocationChip);
            delegateButton = itemView.findViewById(R.id.delegateButton);
            editButton = itemView.findViewById(R.id.editButton);
            deleteButton = itemView.findViewById(R.id.deleteButton);
        }
    }
}
