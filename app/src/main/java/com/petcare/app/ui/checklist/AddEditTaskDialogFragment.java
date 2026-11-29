package com.petcare.app.ui.checklist;

import android.app.Dialog;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.view.LayoutInflater;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.DialogFragment;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.petcare.app.R;
import com.petcare.app.data.FirebaseRepository;
import com.petcare.app.models.CareTask;
import com.petcare.app.models.LocationTag;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A dialog for creating a new care task or editing an existing one. Pass an
 * existing CareTask via newInstance(petId, task) to edit it, or
 * newInstance(petId, null) to create a fresh one.
 *
 * Covers the full "create a pet care routine" requirement: category,
 * title, schedule, notes, required supplies (multi-select + a free-text
 * "Other"), and an optional link to a saved place from the geotagging
 * feature. (No photo field here anymore - a task's photo added little
 * value and made the dialog longer than it needed to be; tap a task card
 * in the checklist to see everything that was filled in for it.)
 */
public class AddEditTaskDialogFragment extends DialogFragment {

    private static final String ARG_PET_ID = "petId";
    private static final String ARG_TASK = "task";

    private static final String[] SUPPLY_OPTIONS = {
            "Food", "Water bowl", "Leash", "Treats", "Grooming tools",
            "Medication", "Litter", "Toys", "Bed", "Other"
    };

    public interface Callback {
        void onTaskSaved(CareTask task);
    }

    private Callback callback;
    private String petId;
    private CareTask existingTask;

    private AutoCompleteTextView categoryDropdown;
    private TextInputEditText titleInput;
    private TextInputEditText scheduleInput;
    private TextInputEditText notesInput;
    private ChipGroup suppliesChipGroup;
    private TextInputLayout otherSupplyLayout;
    private TextInputEditText otherSupplyInput;
    private AutoCompleteTextView locationDropdown;

    // Maps the visible dropdown text back to the LocationTag's Firestore id ("None" -> null)
    private final Map<String, String> locationNameToId = new LinkedHashMap<>();

    public static AddEditTaskDialogFragment newInstance(String petId, @Nullable CareTask task) {
        AddEditTaskDialogFragment fragment = new AddEditTaskDialogFragment();
        Bundle args = new Bundle();
        args.putString(ARG_PET_ID, petId);
        args.putSerializable(ARG_TASK, task);
        fragment.setArguments(args);
        return fragment;
    }

    public void setCallback(Callback callback) {
        this.callback = callback;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        if (getArguments() != null) {
            petId = getArguments().getString(ARG_PET_ID);
            existingTask = (CareTask) getArguments().getSerializable(ARG_TASK);
        }

        View view = LayoutInflater.from(getContext()).inflate(R.layout.dialog_add_task, null);
        categoryDropdown = view.findViewById(R.id.categoryDropdown);
        titleInput = view.findViewById(R.id.titleInput);
        scheduleInput = view.findViewById(R.id.scheduleInput);
        notesInput = view.findViewById(R.id.notesInput);
        suppliesChipGroup = view.findViewById(R.id.suppliesChipGroup);
        otherSupplyLayout = view.findViewById(R.id.otherSupplyLayout);
        otherSupplyInput = view.findViewById(R.id.otherSupplyInput);
        locationDropdown = view.findViewById(R.id.locationDropdown);

        String[] categories = {"Feeding", "Exercise", "Grooming", "Medication", "Healthcare"};
        categoryDropdown.setAdapter(new ArrayAdapter<>(requireContext(),
                android.R.layout.simple_list_item_1, categories));

        setUpSupplyChips();
        loadLocationsForDropdown();

        if (existingTask != null) {
            categoryDropdown.setText(existingTask.getCategory(), false);
            titleInput.setText(existingTask.getTitle());
            scheduleInput.setText(existingTask.getSchedule());
            notesInput.setText(existingTask.getNotes());
            preSelectSupplyChips(existingTask.getSupplies());
        }

        return new MaterialAlertDialogBuilder(requireContext())
                .setTitle(existingTask != null ? R.string.edit_task : R.string.add_task)
                .setView(view)
                .setPositiveButton(R.string.save_task, (dialog, which) -> saveTask())
                .setNegativeButton(R.string.cancel, null)
                .create();
    }

    private void setUpSupplyChips() {
        ColorStateList background = supplyChipColors(R.color.pale_blue, R.color.pale_blue_tint);
        ColorStateList textColor = supplyChipColors(R.color.navy_dark, R.color.steel_blue);
        ColorStateList strokeColor = supplyChipColors(R.color.navy, R.color.divider);

        for (String option : SUPPLY_OPTIONS) {
            Chip chip = new Chip(requireContext());
            chip.setText(option);
            chip.setCheckable(true);
            // Previously every chip looked identical whether checked or not,
            // so there was no way to tell what was actually selected - this
            // gives checked chips a clearly different color plus a checkmark.
            chip.setCheckedIconVisible(true);
            chip.setChipBackgroundColor(background);
            chip.setTextColor(textColor);
            chip.setChipStrokeColor(strokeColor);
            chip.setChipStrokeWidth(getResources().getDisplayMetrics().density);
            chip.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (option.equals("Other")) {
                    otherSupplyLayout.setVisibility(isChecked ? View.VISIBLE : View.GONE);
                }
            });
            suppliesChipGroup.addView(chip);
        }
    }

    /** A simple two-state color list: first color while checked, second otherwise. */
    private ColorStateList supplyChipColors(int checkedColorRes, int uncheckedColorRes) {
        return new ColorStateList(
                new int[][]{
                        new int[]{android.R.attr.state_checked},
                        new int[]{}
                },
                new int[]{
                        ContextCompat.getColor(requireContext(), checkedColorRes),
                        ContextCompat.getColor(requireContext(), uncheckedColorRes)
                });
    }

    /** When editing a task, re-check whichever chips match its saved supplies,
     *  and anything that doesn't match a predefined option goes in "Other". */
    private void preSelectSupplyChips(List<String> supplies) {
        if (supplies == null) return;
        List<String> remaining = new ArrayList<>(supplies);
        for (int i = 0; i < suppliesChipGroup.getChildCount(); i++) {
            Chip chip = (Chip) suppliesChipGroup.getChildAt(i);
            String text = chip.getText().toString();
            if (!text.equals("Other") && remaining.remove(text)) {
                chip.setChecked(true);
            }
        }
        if (!remaining.isEmpty()) {
            for (int i = 0; i < suppliesChipGroup.getChildCount(); i++) {
                Chip chip = (Chip) suppliesChipGroup.getChildAt(i);
                if (chip.getText().toString().equals("Other")) {
                    chip.setChecked(true);
                }
            }
            otherSupplyInput.setText(TextUtils.join(", ", remaining));
        }
    }

    private void loadLocationsForDropdown() {
        locationNameToId.put(getString(R.string.task_location_none), null);
        var user = FirebaseRepository.getInstance().getCurrentUser();
        if (user == null) return;

        FirebaseRepository.getInstance().getLocationsForUser(user.getUid(),
                new FirebaseRepository.OnResultListener<List<LocationTag>>() {
                    @Override
                    public void onSuccess(List<LocationTag> result) {
                        for (LocationTag location : result) {
                            locationNameToId.put(location.getName(), location.getId());
                        }
                        List<String> names = new ArrayList<>(locationNameToId.keySet());
                        locationDropdown.setAdapter(new ArrayAdapter<>(requireContext(),
                                android.R.layout.simple_list_item_1, names));

                        // Pre-select the currently linked location, if any, once the list has loaded.
                        if (existingTask != null && existingTask.getLocationId() != null) {
                            for (Map.Entry<String, String> entry : locationNameToId.entrySet()) {
                                if (existingTask.getLocationId().equals(entry.getValue())) {
                                    locationDropdown.setText(entry.getKey(), false);
                                    return;
                                }
                            }
                        }
                        locationDropdown.setText(getString(R.string.task_location_none), false);
                    }

                    @Override
                    public void onFailure(Exception e) {
                        // Non-critical - the dropdown just stays on "None" if this fails.
                    }
                });
    }

    private void saveTask() {
        String category = categoryDropdown.getText() != null ? categoryDropdown.getText().toString().trim() : "";
        String title = titleInput.getText() != null ? titleInput.getText().toString().trim() : "";
        String schedule = scheduleInput.getText() != null ? scheduleInput.getText().toString().trim() : "";
        String notes = notesInput.getText() != null ? notesInput.getText().toString().trim() : "";

        if (TextUtils.isEmpty(title)) {
            return; // Keep it simple - just don't save a task with no title
        }

        List<String> supplies = new ArrayList<>();
        for (int i = 0; i < suppliesChipGroup.getChildCount(); i++) {
            Chip chip = (Chip) suppliesChipGroup.getChildAt(i);
            if (chip.isChecked() && !chip.getText().toString().equals("Other")) {
                supplies.add(chip.getText().toString());
            }
        }
        String otherText = otherSupplyInput.getText() != null ? otherSupplyInput.getText().toString().trim() : "";
        if (otherSupplyLayout.getVisibility() == View.VISIBLE && !TextUtils.isEmpty(otherText)) {
            // A user might separate several custom items with commas - split them
            // out individually rather than storing one long combined string.
            for (String part : otherText.split(",")) {
                if (!part.trim().isEmpty()) supplies.add(part.trim());
            }
        }

        String locationName = locationDropdown.getText() != null ? locationDropdown.getText().toString() : "";
        String locationId = locationNameToId.get(locationName);

        CareTask task = existingTask != null ? existingTask : new CareTask();
        if (existingTask == null) {
            task.setCreatedAt(System.currentTimeMillis());
        }
        task.setPetId(petId);
        task.setCategory(category);
        task.setTitle(title);
        task.setSchedule(schedule);
        task.setNotes(notes);
        task.setSupplies(supplies);
        task.setLocationId(locationId);

        if (callback != null) {
            callback.onTaskSaved(task);
        }
    }
}
