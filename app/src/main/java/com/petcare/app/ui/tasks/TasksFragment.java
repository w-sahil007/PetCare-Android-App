package com.petcare.app.ui.tasks;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.viewpager2.widget.ViewPager2;

import com.google.android.material.snackbar.Snackbar;
import com.petcare.app.data.FirebaseRepository;
import com.petcare.app.databinding.FragmentTasksBinding;
import com.petcare.app.models.Pet;
import com.petcare.app.ui.common.PetSelectorAdapter;

import java.util.ArrayList;
import java.util.List;

/**
 * The "Tasks" bottom-nav tab: a pet switcher followed by that pet's care
 * checklist. Expenses now live on their own separate tab (ExpensesHubFragment)
 * rather than sharing this screen, per request - keeps the two concerns apart.
 *
 * The pet switcher is a horizontal row of cards (PetSelectorAdapter) that
 * clearly highlights whichever pet is selected, paired with a ViewPager2 so
 * the checklist itself can also be swiped left/right between pets - tapping
 * a card and swiping both keep each other in sync.
 */
public class TasksFragment extends Fragment implements PetSelectorAdapter.Listener {

    private FragmentTasksBinding binding;
    private List<Pet> pets = new ArrayList<>();
    private String selectedPetId;

    private PetSelectorAdapter petSelectorAdapter;
    private TasksPagerAdapter pagerAdapter;

    // Set when arriving here from Home's "Needs attention" list (tapping a
    // task there should land on that task's details, not just the Tasks
    // tab in general). Consumed once in showPets() below.
    private String pendingTaskId;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                              @Nullable Bundle savedInstanceState) {
        binding = FragmentTasksBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        if (getArguments() != null) {
            String argPetId = getArguments().getString("petId");
            if (argPetId != null) selectedPetId = argPetId;
            pendingTaskId = getArguments().getString("taskId");
        }

        petSelectorAdapter = new PetSelectorAdapter(this);
        binding.petSelectorRecyclerView.setLayoutManager(
                new LinearLayoutManager(getContext(), LinearLayoutManager.HORIZONTAL, false));
        binding.petSelectorRecyclerView.setAdapter(petSelectorAdapter);

        pagerAdapter = new TasksPagerAdapter(this);
        binding.taskViewPager.setAdapter(pagerAdapter);
        binding.taskViewPager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                if (position < 0 || position >= pets.size()) return;
                selectedPetId = pets.get(position).getId();
                petSelectorAdapter.setSelectedPetId(selectedPetId);
                binding.petSelectorRecyclerView.smoothScrollToPosition(position);
            }
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        loadPets();
    }

    private void loadPets() {
        var user = FirebaseRepository.getInstance().getCurrentUser();
        if (user == null || binding == null) return;

        FirebaseRepository.getInstance().getPetsForUser(user.getUid(),
                new FirebaseRepository.OnResultListener<List<Pet>>() {
                    @Override
                    public void onSuccess(List<Pet> result) {
                        if (binding == null) return;
                        pets = result;
                        if (result.isEmpty()) {
                            binding.emptyText.setVisibility(View.VISIBLE);
                            binding.petSelectorRecyclerView.setVisibility(View.GONE);
                            binding.taskViewPager.setVisibility(View.GONE);
                            return;
                        }
                        binding.emptyText.setVisibility(View.GONE);
                        binding.petSelectorRecyclerView.setVisibility(View.VISIBLE);
                        binding.taskViewPager.setVisibility(View.VISIBLE);
                        showPets(result);
                    }

                    @Override
                    public void onFailure(Exception e) {
                        if (binding == null) return;
                        Snackbar.make(binding.getRoot(), "Couldn't load pets: " + e.getMessage(),
                                Snackbar.LENGTH_LONG).show();
                    }
                });
    }

    private void showPets(List<Pet> result) {
        boolean stillExists = selectedPetId != null
                && result.stream().anyMatch(p -> p.getId().equals(selectedPetId));
        if (!stillExists) {
            selectedPetId = result.get(0).getId();
        }

        int selectedIndex = 0;
        for (int i = 0; i < result.size(); i++) {
            if (result.get(i).getId().equals(selectedPetId)) {
                selectedIndex = i;
                break;
            }
        }

        petSelectorAdapter.setPets(result, selectedPetId);
        pagerAdapter.setPendingTaskId(pendingTaskId);
        pendingTaskId = null;
        pagerAdapter.setPets(result);
        // No smooth-scroll animation here - this can run every time the tab
        // resumes (e.g. after adding a pet elsewhere), not just on a real swipe.
        binding.taskViewPager.setCurrentItem(selectedIndex, false);
    }

    @Override
    public void onPetClicked(Pet pet, int position) {
        binding.taskViewPager.setCurrentItem(position, true);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
