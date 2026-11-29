package com.petcare.app.ui.pet;

import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.navigation.Navigation;

import com.google.android.material.snackbar.Snackbar;
import com.petcare.app.R;
import com.petcare.app.data.FirebaseRepository;
import com.petcare.app.databinding.FragmentPetProfileBinding;
import com.petcare.app.models.Pet;
import com.petcare.app.util.ImageUtils;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Handles both "add a new pet" and "edit an existing pet" - if a Pet was
 * passed in as an argument we're editing, otherwise we're creating one.
 *
 * Photos are compressed and Base64-encoded on-device (see ImageUtils) rather
 * than uploaded to Firebase Storage, since Storage now requires the paid
 * Blaze plan even for free-tier usage. A pet has a single photo (previously
 * up to Pet.MAX_PHOTOS as a thumbnail row - simplified to one, per request).
 * The tile itself is just a preview now - picking, replacing and removing all
 * go through the labelled "Upload/Change picture" and "Remove picture" text
 * actions below it (removing asks to confirm first), matching the profile
 * picture flow on the Profile screen instead of a bare tap on the image.
 */
public class PetProfileFragment extends Fragment {

    private FragmentPetProfileBinding binding;
    private Pet existingPet;
    // Still a List<String> under the hood (Pet.getPhotos()/setPhotos()) for
    // compatibility with existing saved pets, but only ever holds 0 or 1 entry now.
    private final List<String> photos = new ArrayList<>();

    private final ActivityResultLauncher<String> photoPicker =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri != null) {
                    addPhoto(uri);
                }
            });

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                              @Nullable Bundle savedInstanceState) {
        binding = FragmentPetProfileBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        if (getArguments() != null) {
            existingPet = (Pet) getArguments().getSerializable("pet");
        }
        if (existingPet != null) {
            // Only ever keep the first photo now, even if an older save has
            // more than one lingering from before this was single-photo.
            List<String> existingPhotos = existingPet.getPhotos();
            if (existingPhotos != null && !existingPhotos.isEmpty()) {
                photos.add(existingPhotos.get(0));
            }
            prefillFields(existingPet);
        }
        renderPhotoTile();
        refreshPhotoActionsUi();

        // No picture yet -> straight to the picker. There IS one -> confirm first,
        // since picking a new photo overwrites the current one.
        binding.photoActionText.setOnClickListener(v -> {
            if (photos.isEmpty()) {
                photoPicker.launch("image/*");
                return;
            }
            new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.confirm_change_picture_title)
                    .setMessage(R.string.confirm_change_picture_message)
                    .setPositiveButton(R.string.change_picture, (d, w) -> photoPicker.launch("image/*"))
                    .setNegativeButton(R.string.cancel, null)
                    .show();
        });

        binding.photoRemoveText.setOnClickListener(v -> {
            if (photos.isEmpty()) return;
            new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.confirm_remove_picture_title)
                    .setMessage(R.string.confirm_remove_picture_message)
                    .setPositiveButton(R.string.remove_picture, (d, w) -> {
                        photos.clear();
                        renderPhotoTile();
                        refreshPhotoActionsUi();
                    })
                    .setNegativeButton(R.string.cancel, null)
                    .show();
        });

        binding.saveButton.setOnClickListener(v -> savePet());
    }

    /** Keeps the "Upload/Change picture" label and the "Remove picture" action's
     *  visibility in step with whether a photo currently exists. */
    private void refreshPhotoActionsUi() {
        boolean hasPhoto = !photos.isEmpty();
        binding.photoActionText.setText(hasPhoto ? R.string.change_picture : R.string.upload_picture);
        binding.photoRemoveText.setVisibility(hasPhoto ? View.VISIBLE : View.GONE);
    }

    private void addPhoto(Uri uri) {
        try {
            String base64 = ImageUtils.uriToCompressedBase64(requireContext().getContentResolver(), uri);
            photos.clear(); // a new pick always replaces whatever was there - only one allowed
            photos.add(base64);
            renderPhotoTile();
            refreshPhotoActionsUi();
        } catch (IOException e) {
            Snackbar.make(binding.getRoot(), "Couldn't read that photo", Snackbar.LENGTH_SHORT).show();
        }
    }

    /** A single square/circular photo preview tile: empty shows a placeholder,
     *  otherwise the current photo. Purely a preview now - see the
     *  "Upload/Change picture" and "Remove picture" text actions in
     *  onViewCreated() for how the photo is actually picked or removed.
     *  Rebuilt from scratch each time - simplest way to keep it in sync with
     *  the (0 or 1 entry) list. */
    private void renderPhotoTile() {
        binding.photosRow.removeAllViews();
        float density = getResources().getDisplayMetrics().density;
        int sizePx = (int) (96 * density);

        FrameLayout tile = new FrameLayout(requireContext());
        tile.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        de.hdodenhof.circleimageview.CircleImageView imageView =
                new de.hdodenhof.circleimageview.CircleImageView(requireContext());
        imageView.setLayoutParams(new FrameLayout.LayoutParams(sizePx, sizePx));
        imageView.setBorderWidth((int) (1.5 * density));
        imageView.setBorderColor(getResources().getColor(R.color.steel_blue, null));

        boolean hasPhoto = !photos.isEmpty();
        if (hasPhoto) {
            imageView.setImageBitmap(ImageUtils.base64ToBitmap(photos.get(0)));
        } else {
            imageView.setImageResource(R.drawable.ic_pets);
            imageView.setBackgroundColor(getResources().getColor(R.color.pale_blue_tint, null));
        }
        // No click listener here anymore - picking, replacing and removing all
        // go through the labelled text actions below the tile instead.
        tile.addView(imageView);

        binding.photosRow.addView(tile);
    }

    private void prefillFields(Pet pet) {
        binding.nameInput.setText(pet.getName());
        binding.speciesInput.setText(pet.getSpecies());
        binding.breedInput.setText(pet.getBreed());
        binding.ageInput.setText(pet.getAge());
        binding.weightInput.setText(pet.getWeight());
        binding.dietInput.setText(pet.getDietaryPreferences());
        binding.allergiesInput.setText(pet.getAllergies());
        binding.vaccinationsInput.setText(pet.getVaccinationHistory());
        binding.toysInput.setText(pet.getFavouriteToys());
        binding.notesInput.setText(pet.getNotes());
    }

    private void savePet() {
        String name = textOf(binding.nameInput);
        if (TextUtils.isEmpty(name)) {
            Snackbar.make(binding.getRoot(), R.string.error_required_fields, Snackbar.LENGTH_SHORT).show();
            return;
        }

        var user = FirebaseRepository.getInstance().getCurrentUser();
        if (user == null) return;

        Pet pet = existingPet != null ? existingPet : new Pet();
        pet.setOwnerId(user.getUid());
        pet.setName(name);
        pet.setSpecies(textOf(binding.speciesInput));
        pet.setBreed(textOf(binding.breedInput));
        pet.setAge(textOf(binding.ageInput));
        pet.setWeight(textOf(binding.weightInput));
        pet.setDietaryPreferences(textOf(binding.dietInput));
        pet.setAllergies(textOf(binding.allergiesInput));
        pet.setVaccinationHistory(textOf(binding.vaccinationsInput));
        pet.setFavouriteToys(textOf(binding.toysInput));
        pet.setNotes(textOf(binding.notesInput));
        pet.setPhotos(photos);

        setLoading(true);
        FirebaseRepository.getInstance().savePet(pet, new FirebaseRepository.OnCompleteListener() {
            @Override
            public void onSuccess() {
                if (binding == null) return;
                setLoading(false);
                if (getView() != null) {
                    Navigation.findNavController(getView()).navigateUp();
                }
            }

            @Override
            public void onFailure(Exception e) {
                if (binding == null) return;
                setLoading(false);
                Snackbar.make(binding.getRoot(), "Couldn't save: " + e.getMessage(), Snackbar.LENGTH_LONG).show();
            }
        });
    }

    private String textOf(com.google.android.material.textfield.TextInputEditText input) {
        return input.getText() != null ? input.getText().toString().trim() : "";
    }

    private void setLoading(boolean loading) {
        binding.progressBar.setVisibility(loading ? View.VISIBLE : View.GONE);
        binding.saveButton.setEnabled(!loading);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
