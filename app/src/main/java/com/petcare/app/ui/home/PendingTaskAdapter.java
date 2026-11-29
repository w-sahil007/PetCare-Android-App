package com.petcare.app.ui.home;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.petcare.app.R;
import com.petcare.app.models.CareTask;
import com.petcare.app.models.Pet;

import java.util.ArrayList;
import java.util.List;

/**
 * Read-only-looking list of outstanding care tasks pulled from every pet
 * the user owns, shown on the dashboard so nothing gets missed without
 * having to open each pet individually. Tapping a row jumps to that
 * task's details on the Tasks tab via onTaskClick.
 */
public class PendingTaskAdapter extends RecyclerView.Adapter<PendingTaskAdapter.ViewHolder> {

    /** A task paired with the pet it belongs to, so the row can show both. */
    public static class Entry {
        public final CareTask task;
        public final Pet pet;

        public Entry(CareTask task, Pet pet) {
            this.task = task;
            this.pet = pet;
        }
    }

    /** Callback fired when a Needs Attention row is tapped. */
    public interface OnTaskClickListener {
        void onTaskClick(Entry entry);
    }

    private final List<Entry> entries = new ArrayList<>();
    private final OnTaskClickListener clickListener;

    public PendingTaskAdapter() {
        this(null);
    }

    public PendingTaskAdapter(OnTaskClickListener clickListener) {
        this.clickListener = clickListener;
    }

    public void setEntries(List<Entry> newEntries) {
        entries.clear();
        entries.addAll(newEntries);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_dashboard_task, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Entry entry = entries.get(position);
        holder.title.setText(entry.task.getTitle());
        holder.subtitle.setText(holder.itemView.getContext().getString(
                R.string.pending_task_subtitle_format, entry.pet.getName(), entry.task.getSchedule()));

        int color = categoryColor(holder, entry.task.getCategory());
        holder.categoryAccent.setBackgroundTintList(android.content.res.ColorStateList.valueOf(color));
        holder.categoryAccent.setImageResource(categoryIcon(entry.task.getCategory()));
        holder.categoryPill.setBackgroundTintList(android.content.res.ColorStateList.valueOf(color));
        holder.categoryPill.setText(entry.task.getCategory() != null ? entry.task.getCategory() : "Task");

        holder.itemView.setOnClickListener(v -> {
            if (clickListener != null) clickListener.onTaskClick(entry);
        });
    }

    private int categoryColor(ViewHolder holder, String category) {
        android.content.Context context = holder.itemView.getContext();
        if (category == null) return context.getColor(R.color.navy);
        switch (category) {
            case "Feeding":
                return context.getColor(R.color.red);
            case "Grooming":
                return context.getColor(R.color.steel_blue);
            case "Medication":
                return context.getColor(R.color.deep_red);
            case "Healthcare":
                return context.getColor(R.color.navy_dark);
            case "Exercise":
            default:
                return context.getColor(R.color.navy);
        }
    }

    /** Matching icon per category so the round badge actually communicates
     *  what kind of task it is, instead of just being a colored dot. */
    private int categoryIcon(String category) {
        if (category == null) return R.drawable.ic_checklist;
        switch (category) {
            case "Feeding":
                return R.drawable.ic_category_feeding;
            case "Grooming":
                return R.drawable.ic_category_grooming;
            case "Medication":
                return R.drawable.ic_category_medication;
            case "Healthcare":
                return R.drawable.ic_category_healthcare;
            case "Exercise":
                return R.drawable.ic_category_exercise;
            default:
                return R.drawable.ic_checklist;
        }
    }

    @Override
    public int getItemCount() {
        return entries.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        android.widget.ImageView categoryAccent;
        android.widget.TextView title;
        android.widget.TextView subtitle;
        android.widget.TextView categoryPill;

        ViewHolder(View itemView) {
            super(itemView);
            categoryAccent = itemView.findViewById(R.id.categoryAccent);
            title = itemView.findViewById(R.id.taskTitle);
            subtitle = itemView.findViewById(R.id.taskSubtitle);
            categoryPill = itemView.findViewById(R.id.categoryPill);
        }
    }
}
