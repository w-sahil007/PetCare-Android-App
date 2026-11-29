package com.petcare.app.ui.expenses;

import android.content.res.ColorStateList;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputEditText;
import com.petcare.app.R;
import com.petcare.app.data.FirebaseRepository;
import com.petcare.app.databinding.FragmentExpensesBinding;
import com.petcare.app.models.Expense;
import com.petcare.app.models.Pet;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class ExpensesFragment extends Fragment implements ExpenseAdapter.Listener {

    private FragmentExpensesBinding binding;
    private ExpenseAdapter adapter;
    private Pet pet;
    private com.google.firebase.firestore.ListenerRegistration expenseListenerReg;

    /** All expenses for this pet, unfiltered - the toggle only changes what's
     *  summarized in the donut/category breakdown, not what's stored. */
    private List<Expense> allExpenses = new ArrayList<>();

    private boolean showingLast3Months = false;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                              @Nullable Bundle savedInstanceState) {
        binding = FragmentExpensesBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        if (getArguments() != null) {
            pet = (Pet) getArguments().getSerializable("pet");
        }
        if (pet == null) return;

        adapter = new ExpenseAdapter(this);
        binding.expensesRecyclerView.setLayoutManager(new LinearLayoutManager(getContext()));
        binding.expensesRecyclerView.setAdapter(adapter);

        binding.toggleThisMonth.setOnClickListener(v -> setRange(false));
        binding.toggleLast3Months.setOnClickListener(v -> setRange(true));

        binding.addExpenseFab.setOnClickListener(v ->
                openAddExpenseDialog(requireContext(), pet, () -> { /* live listener refreshes the list */ }));

        // Live listener (not a one-shot get()) - Firestore's local cache
        // updates the instant a write happens on-device, so an expense
        // added here OR from the global "+" sheet (AddSheetFragment) shows
        // up right away, without the visible delay a get()-then-reload had.
        startListeningExpenses();
    }

    private void startListeningExpenses() {
        if (pet == null) return;
        expenseListenerReg = FirebaseRepository.getInstance().listenExpensesForPet(pet.getId(),
                new FirebaseRepository.OnResultListener<List<Expense>>() {
                    @Override
                    public void onSuccess(List<Expense> result) {
                        if (binding == null) return;
                        allExpenses = result;
                        adapter.setExpenses(result);
                        binding.emptyExpensesText.setVisibility(result.isEmpty() ? View.VISIBLE : View.GONE);
                        renderSummary();
                    }

                    @Override
                    public void onFailure(Exception e) {
                        if (binding == null) return;
                        Snackbar.make(binding.getRoot(), "Couldn't load expenses: " + e.getMessage(),
                                Snackbar.LENGTH_LONG).show();
                    }
                });
    }

    private void setRange(boolean last3Months) {
        if (showingLast3Months == last3Months) return;
        showingLast3Months = last3Months;

        binding.toggleThisMonth.setBackgroundResource(last3Months ? 0 : R.drawable.bg_toggle_selected);
        binding.toggleThisMonth.setTextColor(getResources().getColor(
                last3Months ? R.color.nav_on_plum_inactive : R.color.navy_dark, null));
        binding.toggleLast3Months.setBackgroundResource(last3Months ? R.drawable.bg_toggle_selected : 0);
        binding.toggleLast3Months.setTextColor(getResources().getColor(
                last3Months ? R.color.navy_dark : R.color.nav_on_plum_inactive, null));

        renderSummary();
    }

    /** Rebuilds the donut chart + category pills for whichever time range is
     *  currently toggled on, from the already-loaded expense list. */
    private void renderSummary() {
        if (binding == null) return;

        long cutoff = rangeCutoffMillis();
        Map<String, Double> totalsByCategory = new LinkedHashMap<>();
        double total = 0;
        for (Expense e : allExpenses) {
            if (e.getDate() < cutoff) continue;
            String category = TextUtils.isEmpty(e.getCategory()) ? "Other" : e.getCategory().trim();
            totalsByCategory.merge(category, e.getAmount(), Double::sum);
            total += e.getAmount();
        }

        binding.donutTotal.setText(String.format(Locale.getDefault(), "$%.0f", total));

        List<DonutChartView.Segment> segments = new ArrayList<>();
        for (Map.Entry<String, Double> entry : totalsByCategory.entrySet()) {
            int color = CategoryColors.colorFor(requireContext(), entry.getKey());
            segments.add(new DonutChartView.Segment(entry.getValue().floatValue(), color));
        }
        binding.donutChart.setSegments(segments);

        binding.categoryRowsContainer.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        List<Map.Entry<String, Double>> entries = new ArrayList<>(totalsByCategory.entrySet());

        for (int i = 0; i < entries.size(); i += 2) {
            LinearLayout row = new LinearLayout(requireContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rowParams.topMargin = dpToPx(8);
            row.setLayoutParams(rowParams);

            row.addView(buildCategoryPill(inflater, row, entries.get(i), total));
            if (i + 1 < entries.size()) {
                View spacer = new View(requireContext());
                spacer.setLayoutParams(new LinearLayout.LayoutParams(dpToPx(10), 0));
                row.addView(spacer);
                row.addView(buildCategoryPill(inflater, row, entries.get(i + 1), total));
            } else {
                // Odd one out - keep it half-width like its neighbours would be
                // instead of stretching across the whole row.
                View spacer = new View(requireContext());
                spacer.setLayoutParams(new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                row.addView(spacer);
            }
            binding.categoryRowsContainer.addView(row);
        }
    }

    private View buildCategoryPill(LayoutInflater inflater, ViewGroup parent,
                                    Map.Entry<String, Double> entry, double total) {
        View pill = inflater.inflate(R.layout.item_category_spend, parent, false);
        TextView name = pill.findViewById(R.id.categoryName);
        TextView amount = pill.findViewById(R.id.categoryAmount);
        TextView percent = pill.findViewById(R.id.categoryPercent);
        View dot = pill.findViewById(R.id.categoryDot);

        name.setText(entry.getKey());
        amount.setText(String.format(Locale.getDefault(), "$%.0f", entry.getValue()));
        int pct = total > 0 ? (int) Math.round(entry.getValue() / total * 100) : 0;
        percent.setText("(" + pct + "%)");
        dot.setBackgroundTintList(ColorStateList.valueOf(
                CategoryColors.colorFor(requireContext(), entry.getKey())));

        return pill;
    }

    private long rangeCutoffMillis() {
        Calendar cal = Calendar.getInstance();
        if (showingLast3Months) {
            cal.add(Calendar.MONTH, -3);
        } else {
            cal.set(Calendar.DAY_OF_MONTH, 1);
            cal.set(Calendar.HOUR_OF_DAY, 0);
            cal.set(Calendar.MINUTE, 0);
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
        }
        return cal.getTimeInMillis();
    }

    private int dpToPx(int dp) {
        return (int) (dp * getResources().getDisplayMetrics().density);
    }

    /** Also used from AddSheetFragment (the global "+" flow) to add an expense
     *  for a chosen pet without needing this fragment to be on screen. */
    public static void openAddExpenseDialog(android.content.Context context, Pet pet, Runnable onSaved) {
        openExpenseDialog(context, pet, null, onSaved);
    }

    private void openEditExpenseDialog(Expense expense) {
        openExpenseDialog(requireContext(), pet, expense, () -> { /* live listener refreshes the list */ });
    }

    private static void openExpenseDialog(android.content.Context context, Pet pet,
                                           @Nullable Expense existing, Runnable onSaved) {
        View view = LayoutInflater.from(context).inflate(R.layout.dialog_add_expense, null);
        TextInputEditText categoryInput = view.findViewById(R.id.categoryInput);
        TextInputEditText amountInput = view.findViewById(R.id.amountInput);
        TextInputEditText noteInput = view.findViewById(R.id.noteInput);

        if (existing != null) {
            categoryInput.setText(existing.getCategory());
            amountInput.setText(String.valueOf(existing.getAmount()));
            noteInput.setText(existing.getNote());
        }

        new MaterialAlertDialogBuilder(context)
                .setTitle(existing == null ? R.string.add_expense : R.string.edit_expense)
                .setView(view)
                .setPositiveButton(R.string.save_expense, (dialog, which) -> {
                    String category = categoryInput.getText() != null ? categoryInput.getText().toString().trim() : "";
                    String amountText = amountInput.getText() != null ? amountInput.getText().toString().trim() : "";
                    String note = noteInput.getText() != null ? noteInput.getText().toString().trim() : "";

                    if (TextUtils.isEmpty(category) || TextUtils.isEmpty(amountText)) return;

                    double amount;
                    try {
                        amount = Double.parseDouble(amountText);
                    } catch (NumberFormatException e) {
                        return;
                    }

                    Expense expense = existing != null ? existing : new Expense(pet.getId(), category, amount, note);
                    if (existing != null) {
                        expense.setCategory(category);
                        expense.setAmount(amount);
                        expense.setNote(note);
                    }

                    FirebaseRepository.getInstance().saveExpense(expense, new FirebaseRepository.OnCompleteListener() {
                        @Override
                        public void onSuccess() {
                            onSaved.run();
                        }

                        @Override
                        public void onFailure(Exception e) {
                            android.widget.Toast.makeText(context, "Couldn't save: " + e.getMessage(),
                                    android.widget.Toast.LENGTH_LONG).show();
                        }
                    });
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    @Override
    public void onEditClicked(Expense expense) {
        openEditExpenseDialog(expense);
    }

    @Override
    public void onDeleteClicked(Expense expense) {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Delete this expense?")
                .setPositiveButton(R.string.delete_task, (dialog, which) ->
                        FirebaseRepository.getInstance().deleteExpense(expense.getId(), new FirebaseRepository.OnCompleteListener() {
                            @Override
                            public void onSuccess() {
                                // Nothing to do - the live expense listener already refreshes the list.
                            }

                            @Override
                            public void onFailure(Exception e) {
                                if (binding == null) return;
                                Snackbar.make(binding.getRoot(), "Couldn't delete: " + e.getMessage(),
                                        Snackbar.LENGTH_LONG).show();
                            }
                        }))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (expenseListenerReg != null) {
            expenseListenerReg.remove();
            expenseListenerReg = null;
        }
        binding = null;
    }
}
