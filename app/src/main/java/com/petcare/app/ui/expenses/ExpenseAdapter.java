package com.petcare.app.ui.expenses;

import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.petcare.app.R;
import com.petcare.app.models.Expense;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class ExpenseAdapter extends RecyclerView.Adapter<ExpenseAdapter.ExpenseViewHolder> {

    public interface Listener {
        void onEditClicked(Expense expense);
        void onDeleteClicked(Expense expense);
    }

    private final List<Expense> expenses = new ArrayList<>();
    private final Listener listener;

    public ExpenseAdapter(Listener listener) {
        this.listener = listener;
    }

    public void setExpenses(List<Expense> newExpenses) {
        expenses.clear();
        expenses.addAll(newExpenses);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ExpenseViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_expense, parent, false);
        return new ExpenseViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ExpenseViewHolder holder, int position) {
        Expense expense = expenses.get(position);
        holder.category.setText(expense.getCategory());
        holder.note.setText(expense.getNote());
        holder.amount.setText(String.format(Locale.getDefault(), "$%.2f", expense.getAmount()));
        int color = CategoryColors.colorFor(holder.itemView.getContext(), expense.getCategory());
        holder.categoryIconBg.setBackgroundTintList(ColorStateList.valueOf(color));
        holder.editButton.setOnClickListener(v -> listener.onEditClicked(expense));
        holder.deleteButton.setOnClickListener(v -> listener.onDeleteClicked(expense));
    }

    @Override
    public int getItemCount() {
        return expenses.size();
    }

    static class ExpenseViewHolder extends RecyclerView.ViewHolder {
        TextView category;
        TextView note;
        TextView amount;
        View categoryIconBg;
        ImageButton editButton;
        ImageButton deleteButton;

        ExpenseViewHolder(View itemView) {
            super(itemView);
            category = itemView.findViewById(R.id.expenseCategory);
            note = itemView.findViewById(R.id.expenseNote);
            amount = itemView.findViewById(R.id.expenseAmount);
            categoryIconBg = itemView.findViewById(R.id.categoryIconBg);
            editButton = itemView.findViewById(R.id.editButton);
            deleteButton = itemView.findViewById(R.id.deleteButton);
        }
    }
}
