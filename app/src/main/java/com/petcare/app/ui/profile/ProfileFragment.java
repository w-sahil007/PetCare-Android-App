package com.petcare.app.ui.profile;

import android.app.Dialog;
import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.navigation.NavOptions;
import androidx.navigation.Navigation;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputEditText;
import com.petcare.app.R;
import com.petcare.app.data.FirebaseRepository;
import com.petcare.app.databinding.FragmentProfileBinding;
import com.petcare.app.util.ImageUtils;
import com.petcare.app.util.UserAvatarStore;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Shows the signed-in user's details and lets them log out. Tapping the
 * avatar here just opens it full-size - actually changing or removing the
 * picture only happens from the Edit Profile dialog, and both of those now
 * ask for confirmation first.
 *
 * The photo uses the exact same approach as pet photos (see ImageUtils /
 * PetProfileFragment): compressed and Base64-encoded on-device, stored
 * directly on the user's Firestore document, since Firebase Storage now
 * needs the paid Blaze plan even for free-tier usage.
 */
public class ProfileFragment extends Fragment {

    /** Larger than pet photos (400px) because this one is also shown full-screen. */
    private static final int PROFILE_PHOTO_MAX_DIMENSION = 720;
    private static final int PROFILE_PHOTO_QUALITY = 80;

    private FragmentProfileBinding binding;
    private String currentUsername;
    private String currentPhotoBase64;

    private final ExecutorService photoExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    // Held only while the edit-profile dialog is open, so a photo change can
    // update the dialog's own avatar and its Upload/Change/Remove labels live.
    private de.hdodenhof.circleimageview.CircleImageView dialogAvatarRef;
    private TextView dialogPictureActionRef;
    private TextView dialogRemoveRef;

    private final ActivityResultLauncher<String> photoPicker =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri == null || binding == null) return;
                processAndSavePhoto(uri);
            });

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                              @Nullable Bundle savedInstanceState) {
        binding = FragmentProfileBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        var user = FirebaseRepository.getInstance().getCurrentUser();
        if (user != null) {
            binding.emailText.setText(user.getEmail());
            loadProfile(user.getUid());
        }

        // With a photo: open it full-screen. Without one there's nothing to view,
        // so tapping goes straight to uploading one.
        binding.profileAvatar.setOnClickListener(v -> {
            if (currentPhotoBase64 != null) {
                openPhotoViewer();
            } else {
                photoPicker.launch("image/*");
            }
        });
        binding.editProfileButton.setOnClickListener(v -> openEditProfileDialog());

        binding.logoutButton.setOnClickListener(v ->
                new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                        .setTitle(R.string.logout_confirm_title)
                        .setMessage(R.string.logout_confirm_message)
                        .setPositiveButton(R.string.logout, (dialog, which) -> {
                            FirebaseRepository.getInstance().logout();
                            UserAvatarStore.clear();
                            NavOptions options = new NavOptions.Builder()
                                    .setPopUpTo(R.id.nav_graph, true)
                                    .build();
                            Navigation.findNavController(view).navigate(R.id.loginFragment, null, options);
                        })
                        .setNegativeButton(R.string.cancel, null)
                        .show());
    }

    private void loadProfile(String uid) {
        FirebaseRepository.getInstance().getUserProfile(uid,
                new FirebaseRepository.OnResultListener<Map<String, Object>>() {
                    @Override
                    public void onSuccess(Map<String, Object> profile) {
                        if (binding == null) return;
                        Object username = profile.get("username");
                        currentUsername = username != null ? username.toString() : null;
                        binding.usernameText.setText(currentUsername != null
                                ? currentUsername : getString(R.string.profile_no_username));

                        // Sweeps up any other "usernames" entries left over from a rename whose
                        // cleanup delete failed or hadn't synced yet - see FirebaseRepository.
                        FirebaseRepository.getInstance().cleanupOrphanedUsernames(uid, currentUsername);

                        Object photo = profile.get("photoBase64");
                        if (photo instanceof String && !((String) photo).isEmpty()) {
                            currentPhotoBase64 = (String) photo;
                            ImageUtils.loadInto(binding.profileAvatar, currentPhotoBase64, R.drawable.ic_person);
                            UserAvatarStore.set(currentPhotoBase64);
                        } else {
                            currentPhotoBase64 = null;
                            binding.profileAvatar.setImageResource(R.drawable.ic_person);
                        }
                    }

                    @Override
                    public void onFailure(Exception e) {
                        if (binding == null) return;
                        binding.usernameText.setText(getString(R.string.profile_no_username));
                    }
                });
    }

    /** Shows the current avatar at full size on a black background, dismissing
     *  on tap - view-only. The window is explicitly sized to the whole screen;
     *  without that a dialog shrinks to its content, which is what made the
     *  picture open tiny. */
    private void openPhotoViewer() {
        if (getContext() == null || currentPhotoBase64 == null) return;
        View viewerView = LayoutInflater.from(getContext()).inflate(R.layout.dialog_photo_viewer, null);
        ImageView fullPhotoView = viewerView.findViewById(R.id.fullPhotoView);
        ImageUtils.loadInto(fullPhotoView, currentPhotoBase64, R.drawable.ic_person);

        Dialog dialog = new Dialog(requireContext(), R.style.FullScreenPhotoDialog);
        dialog.setContentView(viewerView);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }
        viewerView.setOnClickListener(v -> dialog.dismiss());
        dialog.show();
    }

    private void openEditProfileDialog() {
        View view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_edit_profile, null);
        TextInputEditText usernameInput = view.findViewById(R.id.usernameInput);
        usernameInput.setText(currentUsername);

        dialogAvatarRef = view.findViewById(R.id.dialogAvatar);
        dialogPictureActionRef = view.findViewById(R.id.changePictureText);
        dialogRemoveRef = view.findViewById(R.id.removePictureText);
        refreshDialogPhotoUi();

        // No picture yet -> "Upload picture" goes straight to the picker.
        // There IS one -> "Change picture" confirms first, since it overwrites it.
        dialogPictureActionRef.setOnClickListener(v -> {
            if (currentPhotoBase64 == null) {
                photoPicker.launch("image/*");
                return;
            }
            new MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.confirm_change_picture_title)
                    .setMessage(R.string.confirm_change_picture_message)
                    .setPositiveButton(R.string.change_picture, (d, w) -> photoPicker.launch("image/*"))
                    .setNegativeButton(R.string.cancel, null)
                    .show();
        });

        dialogRemoveRef.setOnClickListener(v -> {
            if (currentPhotoBase64 == null) return;
            new MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.confirm_remove_picture_title)
                    .setMessage(R.string.confirm_remove_picture_message)
                    .setPositiveButton(R.string.remove_picture, (d, w) -> removePhoto())
                    .setNegativeButton(R.string.cancel, null)
                    .show();
        });

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.edit_profile_title)
                .setView(view)
                .setPositiveButton(R.string.save, (dialog, which) -> {
                    String newUsername = usernameInput.getText() != null
                            ? usernameInput.getText().toString().trim() : "";
                    if (newUsername.isEmpty() || newUsername.equals(currentUsername)) return;

                    saveProfileFields(java.util.Collections.singletonMap("username", newUsername), () -> {
                        currentUsername = newUsername;
                        binding.usernameText.setText(newUsername);
                    }, error -> {
                        // "That username is already taken" surfaces here via the Toast
                        // saveProfileFields already shows - reopen the dialog so they can retry.
                        openEditProfileDialog();
                    });
                })
                .setNegativeButton(R.string.cancel, null)
                .setOnDismissListener(dialog -> {
                    dialogAvatarRef = null;
                    dialogPictureActionRef = null;
                    dialogRemoveRef = null;
                })
                .show();
    }

    /** Keeps the dialog's avatar and its Upload / Change / Remove controls in
     *  step with whether a picture currently exists. */
    private void refreshDialogPhotoUi() {
        if (dialogAvatarRef == null) return;
        boolean hasPhoto = currentPhotoBase64 != null;
        ImageUtils.loadInto(dialogAvatarRef, currentPhotoBase64, R.drawable.ic_person);
        if (dialogPictureActionRef != null) {
            dialogPictureActionRef.setText(hasPhoto ? R.string.change_picture : R.string.upload_picture);
        }
        if (dialogRemoveRef != null) {
            dialogRemoveRef.setVisibility(hasPhoto ? View.VISIBLE : View.GONE);
        }
    }

    // ---------- Picking / saving the photo ----------

    /** Decoding and compressing a photo is real work, so it runs off the main
     *  thread; the result is shown IMMEDIATELY (not after Firestore confirms
     *  the write) and rolled back with a visible message only if saving fails. */
    private void processAndSavePhoto(Uri uri) {
        Context appContext = requireContext().getApplicationContext();
        ContentResolver resolver = appContext.getContentResolver();

        photoExecutor.execute(() -> {
            try {
                String base64 = ImageUtils.uriToCompressedBase64(resolver, uri,
                        PROFILE_PHOTO_MAX_DIMENSION, PROFILE_PHOTO_QUALITY);
                mainHandler.post(() -> applyNewPhoto(base64, appContext));
            } catch (Exception e) {
                mainHandler.post(() -> Toast.makeText(appContext,
                        "Couldn't use that photo: " + (e.getMessage() != null ? e.getMessage() : "unknown error"),
                        Toast.LENGTH_LONG).show());
            }
        });
    }

    private void applyNewPhoto(String base64, Context appContext) {
        if (binding == null) return;
        String previous = currentPhotoBase64;
        showPhotoEverywhere(base64);

        saveProfileFields(java.util.Collections.singletonMap("photoBase64", base64), null, e -> {
            showPhotoEverywhere(previous); // roll back so the screen matches what's really saved
        });
    }

    private void removePhoto() {
        String previous = currentPhotoBase64;
        showPhotoEverywhere(null);

        Map<String, Object> fields = new HashMap<>();
        fields.put("photoBase64", com.google.firebase.firestore.FieldValue.delete());
        saveProfileFields(fields, null, e -> showPhotoEverywhere(previous));
    }

    /** Updates the profile page avatar, the toolbar avatar and the edit dialog together. */
    private void showPhotoEverywhere(@Nullable String base64) {
        currentPhotoBase64 = base64;
        if (binding != null) {
            ImageUtils.loadInto(binding.profileAvatar, base64, R.drawable.ic_person);
        }
        if (base64 != null) {
            UserAvatarStore.set(base64);
        } else {
            UserAvatarStore.set(null); // notifies the toolbar to go back to the default icon
        }
        refreshDialogPhotoUi();
    }

    private interface FailureCallback {
        void onFailed(Exception e);
    }

    private void saveProfileFields(Map<String, Object> fields, @Nullable Runnable onSaved,
                                   @Nullable FailureCallback onFailed) {
        var user = FirebaseRepository.getInstance().getCurrentUser();
        if (user == null) return;
        Context appContext = requireContext().getApplicationContext();

        FirebaseRepository.getInstance().updateUserProfile(user.getUid(), fields,
                new FirebaseRepository.OnCompleteListener() {
                    @Override
                    public void onSuccess() {
                        if (binding == null) return;
                        if (onSaved != null) onSaved.run();
                    }

                    @Override
                    public void onFailure(Exception e) {
                        // Toast (not Snackbar): a Snackbar would sit behind the edit dialog and never be seen.
                        Toast.makeText(appContext, "Couldn't save: " + e.getMessage(), Toast.LENGTH_LONG).show();
                        if (binding != null && onFailed != null) onFailed.onFailed(e);
                    }
                });
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        photoExecutor.shutdown();
    }
}
