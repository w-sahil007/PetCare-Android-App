package com.petcare.app.ui.home;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.petcare.app.R;
import com.petcare.app.models.Pet;
import com.petcare.app.util.ImageUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * The pet roster on the dashboard. Deliberately not tappable to "open" a
 * pet - per the app's navigation model, browsing/managing a pet's tasks and
 * expenses always happens through the Tasks tab, so Home stays purely
 * informational. Edit and delete are still here since those are direct
 * pet-management actions, not navigation into another screen.
 */
public class PetAdapter extends RecyclerView.Adapter<PetAdapter.PetViewHolder> {

    public interface Listener {
        void onEditClicked(Pet pet);
        void onDeleteClicked(Pet pet);
    }

    private final List<Pet> pets = new ArrayList<>();
    private final Listener listener;

    public PetAdapter(Listener listener) {
        this.listener = listener;
    }

    public void setPets(List<Pet> newPets) {
        pets.clear();
        pets.addAll(newPets);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public PetViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_pet, parent, false);
        return new PetViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull PetViewHolder holder, int position) {
        Pet pet = pets.get(position);

        holder.name.setText(pet.getName());
        String subtitle = (pet.getSpecies() != null ? pet.getSpecies() : "")
                + (pet.getBreed() != null && !pet.getBreed().isEmpty() ? " - " + pet.getBreed() : "");
        holder.subtitle.setText(subtitle);

        // Decoded off the main thread (and cached), so scrolling/opening Home never stalls on photos.
        ImageUtils.loadInto(holder.photo, pet.getMainPhoto(), R.drawable.ic_pets);

        holder.editButton.setOnClickListener(v -> listener.onEditClicked(pet));
        holder.deleteButton.setOnClickListener(v -> listener.onDeleteClicked(pet));
    }

    @Override
    public int getItemCount() {
        return pets.size();
    }

    static class PetViewHolder extends RecyclerView.ViewHolder {
        de.hdodenhof.circleimageview.CircleImageView photo;
        android.widget.TextView name;
        android.widget.TextView subtitle;
        com.google.android.material.button.MaterialButton editButton;
        com.google.android.material.button.MaterialButton deleteButton;

        PetViewHolder(View itemView) {
            super(itemView);
            photo = itemView.findViewById(R.id.petPhoto);
            name = itemView.findViewById(R.id.petName);
            subtitle = itemView.findViewById(R.id.petSubtitle);
            editButton = itemView.findViewById(R.id.editButton);
            deleteButton = itemView.findViewById(R.id.deleteButton);
        }
    }
}
