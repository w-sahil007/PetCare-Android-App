package com.petcare.app.ui.auth;

import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.navigation.Navigation;

import com.google.android.material.snackbar.Snackbar;
import com.petcare.app.R;
import com.petcare.app.data.FirebaseAuthRestClient;
import com.petcare.app.databinding.FragmentForgotPasswordBinding;

/**
 * Two-step "forgot password": send a code to the account's email, then
 * verify that code and set a new password in the same screen. There's no
 * backend of mine involved - both steps just call FirebaseAuthRestClient,
 * which talks to Firebase's own Identity Toolkit REST API.
 */
public class ForgotPasswordFragment extends Fragment {

    private FragmentForgotPasswordBinding binding;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                              @Nullable Bundle savedInstanceState) {
        binding = FragmentForgotPasswordBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        binding.sendCodeButton.setOnClickListener(v -> sendCode());
        binding.resetPasswordButton.setOnClickListener(v -> resetPassword());
        binding.backToLoginPrompt.setOnClickListener(v -> Navigation.findNavController(view).navigateUp());
    }

    private void sendCode() {
        String email = textOf(binding.emailInput);
        if (TextUtils.isEmpty(email)) {
            Snackbar.make(binding.getRoot(), R.string.error_required_fields, Snackbar.LENGTH_SHORT).show();
            return;
        }

        setSendLoading(true);
        FirebaseAuthRestClient.sendPasswordResetCode(email, new FirebaseAuthRestClient.Callback() {
            @Override
            public void onSuccess() {
                if (binding == null) return;
                setSendLoading(false);
                binding.resetStepGroup.setVisibility(View.VISIBLE);
                binding.sendCodeButton.setText(R.string.resend_code);
                Snackbar.make(binding.getRoot(), R.string.code_sent_message, Snackbar.LENGTH_LONG).show();
            }

            @Override
            public void onFailure(String message) {
                if (binding == null) return;
                setSendLoading(false);
                Snackbar.make(binding.getRoot(), message, Snackbar.LENGTH_LONG).show();
            }
        });
    }

    private void resetPassword() {
        String code = extractCode(textOf(binding.codeInput));
        String newPassword = textOf(binding.newPasswordInput);
        String confirm = textOf(binding.confirmNewPasswordInput);

        if (TextUtils.isEmpty(code) || TextUtils.isEmpty(newPassword) || TextUtils.isEmpty(confirm)) {
            Snackbar.make(binding.getRoot(), R.string.error_required_fields, Snackbar.LENGTH_SHORT).show();
            return;
        }
        if (!newPassword.equals(confirm)) {
            binding.confirmNewPasswordLayout.setError(getString(R.string.error_password_mismatch));
            return;
        }
        binding.confirmNewPasswordLayout.setError(null);

        setResetLoading(true);
        FirebaseAuthRestClient.confirmPasswordReset(code, newPassword, new FirebaseAuthRestClient.Callback() {
            @Override
            public void onSuccess() {
                if (getView() == null) return;
                setResetLoading(false);
                Snackbar.make(binding.getRoot(), R.string.password_reset_success, Snackbar.LENGTH_LONG).show();
                Navigation.findNavController(getView()).navigateUp();
            }

            @Override
            public void onFailure(String message) {
                if (binding == null) return;
                setResetLoading(false);
                Snackbar.make(binding.getRoot(), message, Snackbar.LENGTH_LONG).show();
            }
        });
    }

    /** Most email apps only show the reset link as a tappable button, not
     *  a bare code, so I accept either: if what's pasted looks like that
     *  link, I pull the oobCode straight out of its query string instead
     *  of making the user hunt for just the code themselves. */
    private String extractCode(String input) {
        String trimmed = input.trim();
        if (trimmed.contains("oobCode=")) {
            String code = Uri.parse(trimmed).getQueryParameter("oobCode");
            if (code != null) return code;
        }
        return trimmed;
    }

    private String textOf(com.google.android.material.textfield.TextInputEditText input) {
        return input.getText() != null ? input.getText().toString().trim() : "";
    }

    private void setSendLoading(boolean loading) {
        binding.sendProgressBar.setVisibility(loading ? View.VISIBLE : View.GONE);
        binding.sendCodeButton.setEnabled(!loading);
        binding.emailInput.setEnabled(!loading);
    }

    private void setResetLoading(boolean loading) {
        binding.resetProgressBar.setVisibility(loading ? View.VISIBLE : View.GONE);
        binding.resetPasswordButton.setEnabled(!loading);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
