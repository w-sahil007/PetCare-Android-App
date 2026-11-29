package com.petcare.app.ui.tasks;

import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.viewpager2.adapter.FragmentStateAdapter;

import com.petcare.app.models.Pet;
import com.petcare.app.ui.checklist.CareChecklistFragment;

import java.util.ArrayList;
import java.util.List;

/**
 * Feeds the Tasks tab's ViewPager2 one page per pet, each page being that
 * pet's existing CareChecklistFragment. This is what lets the user swipe
 * left/right between pets in addition to tapping a card in the pet
 * switcher above it.
 */
public class TasksPagerAdapter extends FragmentStateAdapter {

    private final List<Pet> pets = new ArrayList<>();

    /** Set (once) when Home's "Needs attention" list sends the user here to
     *  see one particular task's details. Read once by createFragment then
     *  left as-is by the caller (TasksFragment clears its own copy) - stable
     *  item ids mean createFragment only actually runs again for genuinely
     *  new pages, so this doesn't keep re-triggering on every pet reload. */
    private String pendingTaskId;

    public TasksPagerAdapter(@NonNull Fragment fragment) {
        super(fragment);
    }

    public void setPets(List<Pet> newPets) {
        pets.clear();
        pets.addAll(newPets);
        notifyDataSetChanged();
    }

    public void setPendingTaskId(String taskId) {
        this.pendingTaskId = taskId;
    }

    @NonNull
    @Override
    public Fragment createFragment(int position) {
        CareChecklistFragment fragment = new CareChecklistFragment();
        Bundle args = new Bundle();
        args.putSerializable("pet", pets.get(position));
        args.putString("openTaskId", pendingTaskId);
        fragment.setArguments(args);
        return fragment;
    }

    @Override
    public int getItemCount() {
        return pets.size();
    }

    // Stable ids keyed on the pet's own Firestore id (rather than position)
    // so ViewPager2 doesn't get confused about which page is which when a
    // pet is added, removed, or reordered.
    @Override
    public long getItemId(int position) {
        String id = pets.get(position).getId();
        return id != null ? id.hashCode() : position;
    }

    @Override
    public boolean containsItem(long itemId) {
        for (Pet pet : pets) {
            String id = pet.getId();
            if (id != null && id.hashCode() == itemId) return true;
        }
        return false;
    }
}
