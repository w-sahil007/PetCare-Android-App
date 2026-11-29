package com.petcare.app.ui.expenses;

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
import com.petcare.app.databinding.FragmentExpensesHubBinding;
import com.petcare.app.models.Pet;
import com.petcare.app.ui.common.PetSelectorAdapter;

import java.util.ArrayList;
import java.util.List;

/**
 * The "Expenses" bottom-nav tab - kept fully separate from Tasks per
 * request, rather than sharing a screen via sub-tabs. Same highlighted
 * pet-card switcher + swipeable pager as TasksFragment (see
 * PetSelectorAdapter / ExpensesPagerAdapter), just hosting ExpensesFragment
 * instead of the checklist.
 */
public class ExpensesHubFragment extends Fragment implements PetSelectorAdapter.Listener {

    private FragmentExpensesHubBinding binding;
    private List<Pet> pets = new ArrayList<>();
    private String selectedPetId;

    private PetSelectorAdapter petSelectorAdapter;
    private ExpensesPagerAdapter pagerAdapter;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                              @Nullable Bundle savedInstanceState) {
        binding = FragmentExpensesHubBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        petSelectorAdapter = new PetSelectorAdapter(this);
        binding.petSelectorRecyclerView.setLayoutManager(
                new LinearLayoutManager(getContext(), LinearLayoutManager.HORIZONTAL, false));
        binding.petSelectorRecyclerView.setAdapter(petSelectorAdapter);

        pagerAdapter = new ExpensesPagerAdapter(this);
        binding.expenseViewPager.setAdapter(pagerAdapter);
        binding.expenseViewPager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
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
                            binding.expenseViewPager.setVisibility(View.GONE);
                            return;
                        }
                        binding.emptyText.setVisibility(View.GONE);
                        binding.petSelectorRecyclerView.setVisibility(View.VISIBLE);
                        binding.expenseViewPager.setVisibility(View.VISIBLE);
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
        pagerAdapter.setPets(result);
        binding.expenseViewPager.setCurrentItem(selectedIndex, false);
    }

    @Override
    public void onPetClicked(Pet pet, int position) {
        binding.expenseViewPager.setCurrentItem(position, true);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
