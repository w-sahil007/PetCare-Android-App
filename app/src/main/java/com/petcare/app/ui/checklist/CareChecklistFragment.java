package com.petcare.app.ui.checklist;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputEditText;
import com.petcare.app.R;
import com.petcare.app.data.FirebaseRepository;
import com.petcare.app.databinding.FragmentChecklistBinding;
import com.petcare.app.models.CareTask;
import com.petcare.app.models.LocationTag;
import com.petcare.app.models.Pet;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class CareChecklistFragment extends Fragment implements TaskAdapter.Listener {

    private FragmentChecklistBinding binding;
    private TaskAdapter adapter;
    private Pet pet;
    private com.google.firebase.firestore.ListenerRegistration taskListenerReg;

    // Set when arrived here (via the Tasks pager) from Home's "Needs
    // attention" list wanting a specific task's details opened - consumed
    // once the matching task shows up in a listener callback, then cleared
    // so it doesn't reopen on a later refresh of the same list.
    private String pendingOpenTaskId;

    // Kept alongside the adapter's own copy so the task-details dialog can
    // also show a linked place by name instead of a raw Firestore id.
    private Map<String, String> locationNames = new HashMap<>();

    // Full LocationTag objects (not just the name) so a delegated task's SMS
    // can include an actual Google Maps link to the linked place, not just
    // its name.
    private Map<String, LocationTag> locationsById = new HashMap<>();

    // The most recently loaded tasks, kept around so "delegate whole checklist"
    // can compile them into one message without a fresh Firestore read.
    private List<CareTask> currentTasks = new ArrayList<>();

    // The signed-in person's display name, used to introduce them in delegated messages.
    // Stays null (and the messages simply leave the name out) until the profile loads.
    private String ownerName;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                              @Nullable Bundle savedInstanceState) {
        binding = FragmentChecklistBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        if (getArguments() != null) {
            pet = (Pet) getArguments().getSerializable("pet");
            pendingOpenTaskId = getArguments().getString("openTaskId");
        }
        if (pet == null) return;

        adapter = new TaskAdapter(this);
        binding.tasksRecyclerView.setLayoutManager(new LinearLayoutManager(getContext()));
        binding.tasksRecyclerView.setAdapter(adapter);
        loadLocationNames();
        loadOwnerName();

        // The global "+" in the bottom nav (AddSheetFragment) can also add a
        // task for any pet; this FAB is the same flow scoped to whichever
        // pet's checklist is on screen right now.
        binding.delegateChecklistButton.setOnClickListener(v -> onDelegateChecklistClicked());

        // Direct add-task entry point on this page too, alongside the
        // global "+" sheet.
        binding.addTaskFab.setOnClickListener(v -> openTaskDialog(null));

        // Live listener (not a one-shot get()) - Firestore's local cache
        // updates the instant a write happens on-device, so a task added
        // here OR from the global "+" sheet (AddSheetFragment) shows up
        // right away, without the visible delay a get()-then-reload had.
        startListeningTasks();
    }

    private void startListeningTasks() {
        if (pet == null || pet.getId() == null) return;
        taskListenerReg = FirebaseRepository.getInstance().listenTasksForPet(pet.getId(),
                new FirebaseRepository.OnResultListener<List<CareTask>>() {
                    @Override
                    public void onSuccess(List<CareTask> result) {
                        if (binding == null) return;
                        currentTasks = result;
                        adapter.setTasks(result);
                        binding.emptyText.setVisibility(result.isEmpty() ? View.VISIBLE : View.GONE);

                        // If we arrived here wanting one specific task's
                        // details open, do that now that the list is in -
                        // then clear it so it doesn't fire again on the
                        // next live-listener update.
                        if (pendingOpenTaskId != null) {
                            for (CareTask task : result) {
                                if (pendingOpenTaskId.equals(task.getId())) {
                                    pendingOpenTaskId = null;
                                    onItemClicked(task);
                                    break;
                                }
                            }
                        }
                    }

                    @Override
                    public void onFailure(Exception e) {
                        if (binding == null) return;
                        Snackbar.make(binding.getRoot(), "Couldn't load tasks: " + e.getMessage(),
                                Snackbar.LENGTH_LONG).show();
                    }
                });
    }

    private void loadLocationNames() {
        var user = FirebaseRepository.getInstance().getCurrentUser();
        if (user == null) return;
        FirebaseRepository.getInstance().getLocationsForUser(user.getUid(),
                new FirebaseRepository.OnResultListener<List<LocationTag>>() {
                    @Override
                    public void onSuccess(List<LocationTag> result) {
                        if (adapter == null) return;
                        Map<String, String> names = new HashMap<>();
                        Map<String, LocationTag> byId = new HashMap<>();
                        for (LocationTag location : result) {
                            names.put(location.getId(), location.getName());
                            byId.put(location.getId(), location);
                        }
                        locationNames = names;
                        locationsById = byId;
                        adapter.setLocationNames(names);
                    }

                    @Override
                    public void onFailure(Exception e) {
                        // Non-critical - tasks just won't show a location chip if this fails.
                    }
                });
    }

    /** Returns the "Location: ..." (and map link) lines for a task's linked place, or "" when it has none. */
    private String locationLinesFor(CareTask task) {
        if (task.getLocationId() == null) return "";
        LocationTag location = locationsById.get(task.getLocationId());
        if (location == null) {
            String name = locationNames.get(task.getLocationId());
            return name != null ? "Location: " + name + "\n" : "";
        }
        return "Location: " + location.getName() + "\n"
                + "Map: " + String.format(java.util.Locale.US, "https://maps.google.com/?q=%.6f,%.6f",
                location.getLatitude(), location.getLongitude()) + "\n";
    }

    private void openTaskDialog(@Nullable CareTask task) {
        AddEditTaskDialogFragment dialog = AddEditTaskDialogFragment.newInstance(pet.getId(), task);
        dialog.setCallback(savedTask -> FirebaseRepository.getInstance().saveTask(savedTask,
                new FirebaseRepository.OnCompleteListener() {
                    @Override
                    public void onSuccess() {
                        // Nothing to do - the live task listener (see
                        // startListeningTasks) already refreshes the list.
                    }

                    @Override
                    public void onFailure(Exception e) {
                        if (binding == null) return;
                        Snackbar.make(binding.getRoot(), "Couldn't save task: " + e.getMessage(),
                                Snackbar.LENGTH_LONG).show();
                    }
                }));
        dialog.show(getChildFragmentManager(), "task_dialog");
    }

    @Override
    public void onToggleCompleted(CareTask task, boolean completed) {
        task.setCompleted(completed);
        FirebaseRepository.getInstance().saveTask(task, new FirebaseRepository.OnCompleteListener() {
            @Override
            public void onSuccess() {
                // nothing else to do - the checkbox already reflects the new state
            }

            @Override
            public void onFailure(Exception e) {
                if (binding == null) return;
                Snackbar.make(binding.getRoot(), "Couldn't update task: " + e.getMessage(),
                        Snackbar.LENGTH_LONG).show();
            }
        });
    }

    // ---------- Delegation ----------
    // The text is only ever handed to the phone's own Messages app, pre-filled, so the
    // person can read it and press Send themselves. The app never sends a text on its own.

    private void loadOwnerName() {
        var user = FirebaseRepository.getInstance().getCurrentUser();
        if (user == null) return;
        FirebaseRepository.getInstance().getUserProfile(user.getUid(),
                new FirebaseRepository.OnResultListener<Map<String, Object>>() {
                    @Override
                    public void onSuccess(Map<String, Object> profile) {
                        Object name = profile.get("username");
                        if (name instanceof String && !((String) name).trim().isEmpty()) {
                            ownerName = ((String) name).trim();
                        }
                    }

                    @Override
                    public void onFailure(Exception e) {
                        // Non-critical - messages just won't mention the sender by name.
                    }
                });
    }

    private String greeting() {
        String petName = pet != null && !TextUtils.isEmpty(pet.getName()) ? pet.getName() : "my pet";
        return ownerName != null
                ? "Hello, this is " + ownerName + ". Could you please help with " + petName + "'s care?"
                : "Hello, could you please help with " + petName + "'s care?";
    }

    private String signOff() {
        return ownerName != null ? "Thank you,\n" + ownerName : "Thank you!";
    }

    /** One task's details as plain "Label: value" lines, skipping anything left blank. */
    private String taskDetails(CareTask task, String indent) {
        StringBuilder sb = new StringBuilder();
        if (!TextUtils.isEmpty(task.getCategory())) sb.append(indent).append("Category: ").append(task.getCategory()).append("\n");
        if (!TextUtils.isEmpty(task.getSchedule())) sb.append(indent).append("When: ").append(task.getSchedule()).append("\n");
        if (task.getSupplies() != null && !task.getSupplies().isEmpty()) {
            sb.append(indent).append("Supplies: ").append(TextUtils.join(", ", task.getSupplies())).append("\n");
        }
        for (String line : locationLinesFor(task).split("\n")) {
            if (!line.isEmpty()) sb.append(indent).append(line).append("\n");
        }
        if (!TextUtils.isEmpty(task.getNotes())) sb.append(indent).append("Notes: ").append(task.getNotes()).append("\n");
        return sb.toString();
    }

    @Override
    public void onDelegateClicked(CareTask task) {
        String message = greeting() + "\n\n"
                + "Task: " + task.getTitle() + "\n"
                + taskDetails(task, "")
                + "\nPlease reply to confirm once it is done.\n"
                + signOff();
        openDelegateDialog(getString(R.string.delegate_title), message);
    }

    private void onDelegateChecklistClicked() {
        if (currentTasks.isEmpty()) {
            Snackbar.make(binding.getRoot(), "Add a task first", Snackbar.LENGTH_SHORT).show();
            return;
        }

        List<CareTask> pending = new ArrayList<>();
        for (CareTask task : currentTasks) {
            if (!task.isCompleted()) pending.add(task);
        }
        if (pending.isEmpty()) {
            Snackbar.make(binding.getRoot(), "All tasks are already done - nothing to delegate",
                    Snackbar.LENGTH_SHORT).show();
            return;
        }

        StringBuilder message = new StringBuilder(greeting())
                .append("\n\nHere ")
                .append(pending.size() == 1 ? "is the pending task" : "are the pending tasks")
                .append(":\n\n");
        for (int i = 0; i < pending.size(); i++) {
            CareTask task = pending.get(i);
            message.append(i + 1).append(". ").append(task.getTitle()).append("\n")
                    .append(taskDetails(task, "    ")).append("\n");
        }
        message.append("Please reply to confirm once ")
                .append(pending.size() == 1 ? "it is done" : "they are done").append(".\n")
                .append(signOff());

        openDelegateDialog(getString(R.string.delegate_checklist_title), message.toString());
    }

    private void openDelegateDialog(String title, String message) {
        View view = LayoutInflater.from(getContext()).inflate(R.layout.dialog_delegate, null);
        com.google.android.material.textfield.TextInputLayout phoneLayout = view.findViewById(R.id.phoneLayout);
        TextInputEditText phoneInput = view.findViewById(R.id.phoneInput);
        ((android.widget.TextView) view.findViewById(R.id.messagePreview)).setText(message);

        androidx.appcompat.app.AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(title)
                .setView(view)
                .setPositiveButton(R.string.send_sms, null) // real handler set below so the dialog can stay open on bad input
                .setNegativeButton(R.string.cancel, null)
                .show();

        dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String typed = phoneInput.getText() != null ? phoneInput.getText().toString().trim() : "";
            String phone = typed.replaceAll("[^+\\d]", "");
            if (phone.replace("+", "").length() < 6) {
                phoneLayout.setError(getString(R.string.error_invalid_phone));
                return;
            }
            phoneLayout.setError(null);
            dialog.dismiss();
            openMessagesApp(message, phone);
        });
    }

    /** Opens the device's Messages app with the number and text filled in. Nothing is sent
     *  until the person presses Send there. */
    private void openMessagesApp(String message, String phone) {
        Intent intent = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(phone)));
        intent.putExtra("sms_body", message);
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            if (binding == null) return;
            Snackbar.make(binding.getRoot(), R.string.no_messaging_app, Snackbar.LENGTH_LONG)
                    .setAction(R.string.copy_text, v -> {
                        android.content.ClipboardManager clipboard = (android.content.ClipboardManager)
                                requireContext().getSystemService(android.content.Context.CLIPBOARD_SERVICE);
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("PetCare message", message));
                    }).show();
        }
    }

    @Override
    public void onEditClicked(CareTask task) {
        openTaskDialog(task);
    }

    // ---------- Task details (tap the card) ----------

    @Override
    public void onItemClicked(CareTask task) {
        StringBuilder message = new StringBuilder();
        message.append(getString(R.string.task_category_hint)).append(": ")
                .append(TextUtils.isEmpty(task.getCategory()) ? "-" : task.getCategory()).append("\n");
        message.append(getString(R.string.task_schedule_hint)).append(": ")
                .append(TextUtils.isEmpty(task.getSchedule()) ? "-" : task.getSchedule()).append("\n");

        if (task.getSupplies() != null && !task.getSupplies().isEmpty()) {
            message.append(getString(R.string.task_supplies_label)).append(": ")
                    .append(TextUtils.join(", ", task.getSupplies())).append("\n");
        }

        if (task.getLocationId() != null) {
            String locationName = locationNames.get(task.getLocationId());
            message.append(getString(R.string.task_location_hint_short)).append(": ")
                    .append(locationName != null ? locationName : getString(R.string.task_location_saved_place))
                    .append("\n");
        }

        if (!TextUtils.isEmpty(task.getNotes())) {
            message.append(getString(R.string.task_notes_hint)).append(": ").append(task.getNotes());
        }

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(task.getTitle())
                .setMessage(message.toString().trim())
                .setPositiveButton(android.R.string.ok, null)
                .setNegativeButton(R.string.edit_task, (dialog, which) -> openTaskDialog(task))
                .show();
    }

    @Override
    public void onDeleteClicked(CareTask task) {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Delete this task?")
                .setPositiveButton(R.string.delete_task, (dialog, which) ->
                        FirebaseRepository.getInstance().deleteTask(task.getId(), new FirebaseRepository.OnCompleteListener() {
                            @Override
                            public void onSuccess() {
                                // Nothing to do - the live task listener already refreshes the list.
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
        if (taskListenerReg != null) {
            taskListenerReg.remove();
            taskListenerReg = null;
        }
        binding = null;
    }
}
