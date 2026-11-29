package com.petcare.app.ui.add;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.navigation.Navigation;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.petcare.app.R;
import com.petcare.app.data.FirebaseRepository;
import com.petcare.app.models.Pet;
import com.petcare.app.ui.checklist.AddEditTaskDialogFragment;
import com.petcare.app.ui.expenses.ExpensesFragment;

import java.util.List;
import java.util.function.BiConsumer;

/**
 * The sheet shown from the center "+" nav button. "Add Pet" goes straight
 * to the pet profile screen; "Add Task" and "Add Expense" both need a pet
 * chosen first, which means an async Firestore call.
 *
 * IMPORTANT: this fragment calls dismiss() as soon as a row is tapped, so by
 * the time that async call returns, THIS fragment is no longer attached to
 * anything - calling requireActivity() again at that point throws. The
 * activity reference is grabbed once, up front, and threaded through
 * explicitly instead of ever being re-derived from `this` after the sheet
 * has closed.
 *
 * Saving here goes straight to FirebaseRepository with no reference to
 * whichever page happens to be on screen - but CareChecklistFragment and
 * ExpensesFragment both listen to their pet's data live (see
 * FirebaseRepository.listenTasksForPet/listenExpensesForPet), so a task or
 * expense saved from this sheet shows up on those screens immediately with
 * no extra signalling needed from here.
 */
public class AddSheetFragment extends BottomSheetDialogFragment {

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable android.view.ViewGroup container,
                              @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.bottomsheet_add, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        // Captured now, while the fragment is still attached - this is the
        // one reference every later callback uses, never requireActivity() again.
        FragmentActivity activity = requireActivity();

        view.findViewById(R.id.addPetRow).setOnClickListener(v -> {
            dismiss();
            Navigation.findNavController(activity, R.id.nav_host_fragment).navigate(R.id.petProfileFragment);
        });

        view.findViewById(R.id.addTaskRow).setOnClickListener(v -> {
            dismiss();
            choosePetThen(activity, AddSheetFragment::openTaskDialogFor);
        });

        view.findViewById(R.id.addExpenseRow).setOnClickListener(v -> {
            dismiss();
            choosePetThen(activity, AddSheetFragment::openExpenseDialogFor);
        });
    }

    private static void choosePetThen(FragmentActivity activity, BiConsumer<FragmentActivity, Pet> next) {
        var user = FirebaseRepository.getInstance().getCurrentUser();
        if (user == null) return;

        FirebaseRepository.getInstance().getPetsForUser(user.getUid(),
                new FirebaseRepository.OnResultListener<List<Pet>>() {
                    @Override
                    public void onSuccess(List<Pet> pets) {
                        if (activity.isFinishing()) return;
                        if (pets.isEmpty()) {
                            Toast.makeText(activity, R.string.add_pet_first, Toast.LENGTH_LONG).show();
                            return;
                        }
                        if (pets.size() == 1) {
                            next.accept(activity, pets.get(0));
                            return;
                        }
                        String[] names = new String[pets.size()];
                        for (int i = 0; i < pets.size(); i++) names[i] = pets.get(i).getName();

                        new MaterialAlertDialogBuilder(activity)
                                .setTitle(R.string.choose_pet_title)
                                .setItems(names, (dialog, which) -> next.accept(activity, pets.get(which)))
                                .show();
                    }

                    @Override
                    public void onFailure(Exception e) {
                        if (!activity.isFinishing()) {
                            Toast.makeText(activity, "Couldn't load pets: " + e.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    }
                });
    }

    private static void openTaskDialogFor(FragmentActivity activity, Pet pet) {
        AddEditTaskDialogFragment dialog = AddEditTaskDialogFragment.newInstance(pet.getId(), null);
        dialog.setCallback(task -> FirebaseRepository.getInstance().saveTask(task,
                new FirebaseRepository.OnCompleteListener() {
                    @Override
                    public void onSuccess() {
                        Toast.makeText(activity, "Task added for " + pet.getName(), Toast.LENGTH_SHORT).show();
                    }

                    @Override
                    public void onFailure(Exception e) {
                        Toast.makeText(activity, "Couldn't save: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                }));
        dialog.show(activity.getSupportFragmentManager(), "task_dialog");
    }

    private static void openExpenseDialogFor(FragmentActivity activity, Pet pet) {
        ExpensesFragment.openAddExpenseDialog(activity, pet, () ->
                Toast.makeText(activity, "Expense added for " + pet.getName(), Toast.LENGTH_SHORT).show());
    }
}
