package com.petcare.app.ui.expenses;

import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.viewpager2.adapter.FragmentStateAdapter;

import com.petcare.app.models.Pet;

import java.util.ArrayList;
import java.util.List;

/**
 * Feeds the Expenses tab's ViewPager2 one page per pet, each page being that
 * pet's existing ExpensesFragment. Mirrors TasksPagerAdapter.
 */
public class ExpensesPagerAdapter extends FragmentStateAdapter {

    private final List<Pet> pets = new ArrayList<>();

    public ExpensesPagerAdapter(@NonNull Fragment fragment) {
        super(fragment);
    }

    public void setPets(List<Pet> newPets) {
        pets.clear();
        pets.addAll(newPets);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Fragment createFragment(int position) {
        ExpensesFragment fragment = new ExpensesFragment();
        Bundle args = new Bundle();
        args.putSerializable("pet", pets.get(position));
        fragment.setArguments(args);
        return fragment;
    }

    @Override
    public int getItemCount() {
        return pets.size();
    }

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
