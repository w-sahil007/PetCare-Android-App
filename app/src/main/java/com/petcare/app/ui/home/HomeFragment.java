package com.petcare.app.ui.home;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.navigation.NavOptions;
import androidx.navigation.Navigation;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.android.material.snackbar.Snackbar;
import com.petcare.app.R;
import com.petcare.app.data.FirebaseRepository;
import com.petcare.app.databinding.FragmentHomeBinding;
import com.petcare.app.models.CareTask;
import com.petcare.app.models.Expense;
import com.petcare.app.models.Pet;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Home screen: a purely informational dashboard. It shows what's going on
 * across every pet at a glance (counts, outstanding tasks, spend) and the
 * pet roster, but nothing here is tappable to "go" anywhere else - browsing
 * or managing a pet's care always happens from the Tasks tab, and adding
 * things happens from the global "+" in the bottom nav. Edit/delete on a
 * pet card are the one exception, since those are direct pet-management
 * actions rather than navigation into a sub-screen.
 *
 * Loading is built to feel instant: pets, tasks and expenses are LIVE
 * listeners (three queries in total, not one-per-pet), so Firestore paints
 * this screen from its on-device cache immediately and then quietly updates
 * it as the server answers - nothing waits on the network, and there's no
 * reload on every resume any more. The stats are computed client-side from
 * those results.
 */
public class HomeFragment extends Fragment implements PetAdapter.Listener {

    private FragmentHomeBinding binding;
    private PetAdapter petAdapter;
    private PendingTaskAdapter pendingTaskAdapter;

    private ListenerRegistration petsRegistration;
    private FirebaseRepository.Subscription tasksSubscription;
    private FirebaseRepository.Subscription expensesSubscription;

    private List<Pet> currentPets = new ArrayList<>();
    private Set<String> dashboardPetIds = new HashSet<>();
    private List<CareTask> latestTasks = new ArrayList<>();
    private List<Expense> latestExpenses = new ArrayList<>();
    private boolean pullToRefreshInFlight = false;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                              @Nullable Bundle savedInstanceState) {
        binding = FragmentHomeBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        petAdapter = new PetAdapter(this);
        binding.petsRecyclerView.setLayoutManager(new LinearLayoutManager(getContext()));
        binding.petsRecyclerView.setAdapter(petAdapter);

        pendingTaskAdapter = new PendingTaskAdapter(this::openTaskDetails);
        binding.pendingTasksRecyclerView.setLayoutManager(new LinearLayoutManager(getContext()));
        binding.pendingTasksRecyclerView.setAdapter(pendingTaskAdapter);

        loadGreetingName();

        // Everything is live, so a pull-to-refresh just restarts the listeners
        // (forcing a fresh server round trip) and stops the spinner on the first answer.
        binding.swipeRefresh.setOnRefreshListener(() -> {
            pullToRefreshInFlight = true;
            stopListening();
            startListening();
        });

        // Direct add-pet entry point on this page too, alongside the
        // global "+" sheet.
        binding.addPetFab.setOnClickListener(v ->
                Navigation.findNavController(view).navigate(R.id.action_home_to_petProfile));
    }

    /** Tapping a Needs Attention row jumps to the Tasks tab, on that task's
     *  own pet, with that task's details dialog opened automatically - see
     *  TasksFragment/CareChecklistFragment for how the pet/task ids get
     *  threaded through. */
    private void openTaskDetails(PendingTaskAdapter.Entry entry) {
        if (getView() == null || entry.task == null || entry.pet == null) return;
        Bundle args = new Bundle();
        args.putString("petId", entry.pet.getId());
        args.putString("taskId", entry.task.getId());
        NavOptions options = new NavOptions.Builder()
                .setLaunchSingleTop(true)
                .setPopUpTo(R.id.nav_graph, false)
                .build();
        Navigation.findNavController(getView()).navigate(R.id.tasksFragment, args, options);
    }

    /** Pulls the saved username (same source as the Profile page) so the
     *  header can say "Welcome back, <name>" instead of a generic greeting
     *  with no name in it. Falls back to the generic greeting if the user
     *  hasn't set a username. */
    private void loadGreetingName() {
        var user = FirebaseRepository.getInstance().getCurrentUser();
        if (user == null) return;
        FirebaseRepository.getInstance().getUserProfile(user.getUid(),
                new FirebaseRepository.OnResultListener<Map<String, Object>>() {
                    @Override
                    public void onSuccess(Map<String, Object> profile) {
                        if (binding == null) return;
                        Object username = profile.get("username");
                        if (username != null && !username.toString().trim().isEmpty()) {
                            binding.greetingText.setText(
                                    getString(R.string.home_greeting_named, username.toString().trim()));
                        }
                    }

                    @Override
                    public void onFailure(Exception e) {
                        // Non-critical - the generic "Welcome back" greeting stays as-is.
                    }
                });
    }

    @Override
    public void onStart() {
        super.onStart();
        startListening();
    }

    @Override
    public void onStop() {
        super.onStop();
        stopListening();
    }

    private void startListening() {
        var user = FirebaseRepository.getInstance().getCurrentUser();
        if (user == null || binding == null || petsRegistration != null) return;

        petsRegistration = FirebaseRepository.getInstance().listenPetsForUser(user.getUid(),
                new FirebaseRepository.OnResultListener<List<Pet>>() {
                    @Override
                    public void onSuccess(List<Pet> result) {
                        if (binding == null) return;
                        finishPullToRefresh();
                        currentPets = result;
                        petAdapter.setPets(result);
                        binding.emptyText.setVisibility(result.isEmpty() ? View.VISIBLE : View.GONE);
                        binding.statPetsCount.setText(String.valueOf(result.size()));
                        restartDashboardListenersIfPetsChanged(result);
                    }

                    @Override
                    public void onFailure(Exception e) {
                        if (binding == null) return;
                        finishPullToRefresh();
                        Snackbar.make(binding.getRoot(), "Couldn't load pets: " + e.getMessage(),
                                Snackbar.LENGTH_LONG).show();
                    }
                });
    }

    private void stopListening() {
        if (petsRegistration != null) {
            petsRegistration.remove();
            petsRegistration = null;
        }
        stopDashboardListeners();
        // dashboardPetIds/latest* are kept on purpose, so coming back to this
        // screen re-shows the last numbers instantly while the listeners re-attach.
    }

    private void stopDashboardListeners() {
        if (tasksSubscription != null) {
            tasksSubscription.remove();
            tasksSubscription = null;
        }
        if (expensesSubscription != null) {
            expensesSubscription.remove();
            expensesSubscription = null;
        }
    }

    private void finishPullToRefresh() {
        if (pullToRefreshInFlight && binding != null) {
            pullToRefreshInFlight = false;
            binding.swipeRefresh.setRefreshing(false);
        }
    }

    /** The task/expense listeners only depend on WHICH pets exist, so they're
     *  only restarted when a pet is added or removed - editing a pet's name
     *  or photo doesn't tear them down. */
    private void restartDashboardListenersIfPetsChanged(List<Pet> pets) {
        Set<String> ids = new HashSet<>();
        for (Pet pet : pets) {
            if (pet.getId() != null) ids.add(pet.getId());
        }
        if (ids.equals(dashboardPetIds) && (tasksSubscription != null || ids.isEmpty())) {
            renderDashboard(); // same pets - just re-render (pet names may have changed)
            return;
        }
        boolean petSetChanged = !ids.equals(dashboardPetIds);
        dashboardPetIds = ids;
        stopDashboardListeners();
        if (petSetChanged) {
            latestTasks = new ArrayList<>();
            latestExpenses = new ArrayList<>();
        }
        renderDashboard();
        if (ids.isEmpty()) return;

        List<String> petIds = new ArrayList<>(ids);
        tasksSubscription = FirebaseRepository.getInstance().listenTasksForPets(petIds,
                new FirebaseRepository.OnResultListener<List<CareTask>>() {
                    @Override
                    public void onSuccess(List<CareTask> tasks) {
                        latestTasks = tasks;
                        renderDashboard();
                    }

                    @Override
                    public void onFailure(Exception e) {
                        // Non-critical - the stats simply stay as they were.
                    }
                });
        expensesSubscription = FirebaseRepository.getInstance().listenExpensesForPets(petIds,
                new FirebaseRepository.OnResultListener<List<Expense>>() {
                    @Override
                    public void onSuccess(List<Expense> expenses) {
                        latestExpenses = expenses;
                        renderDashboard();
                    }

                    @Override
                    public void onFailure(Exception e) {
                        // Non-critical - the stats simply stay as they were.
                    }
                });
    }

    /** Recomputes the "needs attention" list and this month's spend from the latest results. */
    private void renderDashboard() {
        if (binding == null) return;

        Map<String, Pet> petsById = new HashMap<>();
        for (Pet pet : currentPets) petsById.put(pet.getId(), pet);

        List<PendingTaskAdapter.Entry> pendingEntries = new ArrayList<>();
        for (CareTask task : latestTasks) {
            Pet pet = petsById.get(task.getPetId());
            if (!task.isCompleted() && pet != null) {
                pendingEntries.add(new PendingTaskAdapter.Entry(task, pet));
            }
        }
        pendingEntries.sort((a, b) -> Long.compare(b.task.getCreatedAt(), a.task.getCreatedAt()));

        long startOfMonth = startOfCurrentMonthMillis();
        double monthTotal = 0;
        for (Expense expense : latestExpenses) {
            if (expense.getDate() >= startOfMonth) monthTotal += expense.getAmount();
        }

        binding.statPendingCount.setText(String.valueOf(pendingEntries.size()));
        binding.statSpendAmount.setText(formatCurrency(monthTotal));
        binding.pendingTasksSection.setVisibility(pendingEntries.isEmpty() ? View.GONE : View.VISIBLE);
        pendingTaskAdapter.setEntries(pendingEntries);
    }

    private long startOfCurrentMonthMillis() {
        Calendar calendar = Calendar.getInstance();
        calendar.set(Calendar.DAY_OF_MONTH, 1);
        calendar.set(Calendar.HOUR_OF_DAY, 0);
        calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);
        return calendar.getTimeInMillis();
    }

    private String formatCurrency(double amount) {
        return String.format(Locale.getDefault(), "$%.0f", amount);
    }

    @Override
    public void onEditClicked(Pet pet) {
        if (getView() == null) return;
        Bundle args = new Bundle();
        args.putSerializable("pet", pet);
        Navigation.findNavController(getView()).navigate(R.id.action_home_to_petProfile, args);
    }

    @Override
    public void onDeleteClicked(Pet pet) {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Delete " + pet.getName() + "?")
                .setMessage("This will remove the pet and its care history.")
                .setPositiveButton(R.string.delete_task, (dialog, which) ->
                        FirebaseRepository.getInstance().deletePet(pet.getId(), new FirebaseRepository.OnCompleteListener() {
                            @Override
                            public void onSuccess() {
                                // Nothing to do - the live pets listener removes the card by itself.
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
        binding = null;
    }
}
