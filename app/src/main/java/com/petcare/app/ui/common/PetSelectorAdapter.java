package com.petcare.app.ui.common;

import android.graphics.Typeface;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.card.MaterialCardView;
import com.petcare.app.R;
import com.petcare.app.models.Pet;
import com.petcare.app.util.ImageUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The horizontal row of pet "cards" used to switch which pet's checklist or
 * expenses are shown (Tasks tab and Expenses tab). Previously this was a
 * ChipGroup where every chip looked identical whether selected or not, which
 * made it genuinely unclear which pet you were looking at or how to switch -
 * this version gives the selected card an obviously different look (colored
 * border + tint + bold name) instead of relying on the chip's own (invisible)
 * checked state.
 *
 * Pairs with a ViewPager2 in the hosting fragment: tapping a card here moves
 * the pager to that pet, and swiping the pager updates which card is
 * highlighted here (see setSelectedPetId).
 */
public class PetSelectorAdapter extends RecyclerView.Adapter<PetSelectorAdapter.ViewHolder> {

    public interface Listener {
        void onPetClicked(Pet pet, int position);
    }

    private final List<Pet> pets = new ArrayList<>();
    private final Listener listener;
    private String selectedPetId;

    public PetSelectorAdapter(Listener listener) {
        this.listener = listener;
    }

    public void setPets(List<Pet> newPets, String selectedPetId) {
        pets.clear();
        pets.addAll(newPets);
        this.selectedPetId = selectedPetId;
        notifyDataSetChanged();
    }

    /** Called when the pager swipes to a different pet, so the highlighted
     *  card follows along even though the user didn't tap a card directly.
     *  Only rebinds the previously-selected and newly-selected cards
     *  instead of the whole list - a full notifyDataSetChanged() here was
     *  forcing every visible card (photo decode included) to rebind on
     *  every single swipe frame, which was a big part of the swipe lag. */
    public void setSelectedPetId(String petId) {
        if (Objects.equals(selectedPetId, petId)) return;

        int previousIndex = indexOfPetId(selectedPetId);
        selectedPetId = petId;
        int newIndex = indexOfPetId(selectedPetId);

        if (previousIndex >= 0) notifyItemChanged(previousIndex);
        if (newIndex >= 0) notifyItemChanged(newIndex);
    }

    private int indexOfPetId(String petId) {
        if (petId == null) return -1;
        for (int i = 0; i < pets.size(); i++) {
            if (petId.equals(pets.get(i).getId())) return i;
        }
        return -1;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_pet_selector, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Pet pet = pets.get(position);
        holder.name.setText(pet.getName());

        ImageUtils.loadInto(holder.photo, pet.getMainPhoto(), R.drawable.ic_pets);

        boolean selected = pet.getId() != null && pet.getId().equals(selectedPetId);
        android.content.Context context = holder.itemView.getContext();
        if (selected) {
            // Flat soft-tinted pill for the selected pet - no hard border,
            // just a gold-tinted background so it reads as "active" without
            // looking like a boxed-in card.
            holder.card.setStrokeWidth(0);
            holder.card.setCardBackgroundColor(ContextCompat.getColor(context, R.color.red_tint));
            holder.name.setTextColor(ContextCompat.getColor(context, R.color.navy_dark));
            holder.name.setTypeface(null, Typeface.BOLD);
        } else {
            // Unselected pets sit flush with the page background - no
            // card outline at all - so only the selected one visually pops.
            holder.card.setStrokeWidth(0);
            holder.card.setCardBackgroundColor(android.graphics.Color.TRANSPARENT);
            holder.name.setTextColor(ContextCompat.getColor(context, R.color.steel_blue));
            holder.name.setTypeface(null, Typeface.NORMAL);
        }

        holder.itemView.setOnClickListener(v -> listener.onPetClicked(pet, holder.getBindingAdapterPosition()));
    }

    @Override
    public int getItemCount() {
        return pets.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        MaterialCardView card;
        de.hdodenhof.circleimageview.CircleImageView photo;
        TextView name;

        ViewHolder(View itemView) {
            super(itemView);
            card = itemView.findViewById(R.id.selectorCard);
            photo = itemView.findViewById(R.id.selectorPetPhoto);
            name = itemView.findViewById(R.id.selectorPetName);
        }
    }
}
