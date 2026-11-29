package com.petcare.app.ui.auth;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.navigation.Navigation;

import com.google.android.material.snackbar.Snackbar;
import com.petcare.app.R;
import com.petcare.app.data.FirebaseRepository;
import com.petcare.app.databinding.FragmentRegisterBinding;

public class RegisterFragment extends Fragment {

    private FragmentRegisterBinding binding;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                              @Nullable Bundle savedInstanceState) {
        binding = FragmentRegisterBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        // Live mismatch check - clears itself as soon as the two fields agree again,
        // rather than only complaining once at submit time.
        TextWatcher matchWatcher = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                checkPasswordsMatch();
            }
        };
        binding.passwordInput.addTextChangedListener(matchWatcher);
        binding.confirmPasswordInput.addTextChangedListener(matchWatcher);

        // TextInputLayout.setError() below replaces whatever's in the
        // end-icon slot with its own error icon by default - which is
        // exactly what was making the password-visibility toggle disappear
        // whenever the mismatch error showed. Suppressing the error icon
        // here keeps the toggle in place; the red error text/outline still
        // shows either way.
        binding.confirmPasswordLayout.setErrorIconDrawable(null);

        binding.registerButton.setOnClickListener(v -> attemptRegister());
        binding.loginPrompt.setOnClickListener(v -> Navigation.findNavController(view).navigateUp());
    }

    private boolean checkPasswordsMatch() {
        String password = textOf(binding.passwordInput);
        String confirm = textOf(binding.confirmPasswordInput);
        if (!confirm.isEmpty() && !password.equals(confirm)) {
            binding.confirmPasswordLayout.setError(getString(R.string.error_password_mismatch));
            return false;
        }
        binding.confirmPasswordLayout.setError(null);
        return true;
    }

    private void attemptRegister() {
        String username = textOf(binding.usernameInput);
        String email = textOf(binding.emailInput);
        String password = textOf(binding.passwordInput);
        String confirm = textOf(binding.confirmPasswordInput);

        if (TextUtils.isEmpty(username) || TextUtils.isEmpty(email)
                || TextUtils.isEmpty(password) || TextUtils.isEmpty(confirm)) {
            Snackbar.make(binding.getRoot(), R.string.error_required_fields, Snackbar.LENGTH_SHORT).show();
            return;
        }

        if (!checkPasswordsMatch()) {
            return;
        }

        setLoading(true);
        FirebaseRepository.getInstance().register(username, email, password, new FirebaseRepository.OnCompleteListener() {
            @Override
            public void onSuccess() {
                if (getView() == null) return;
                setLoading(false);
                Navigation.findNavController(getView()).navigate(R.id.action_register_to_home);
            }

            @Override
            public void onFailure(Exception e) {
                if (getView() == null) return;
                setLoading(false);
                Snackbar.make(binding.getRoot(), e.getMessage() != null ? e.getMessage() : "Registration failed",
                        Snackbar.LENGTH_LONG).show();
            }
        });
    }

    private String textOf(com.google.android.material.textfield.TextInputEditText input) {
        return input.getText() != null ? input.getText().toString().trim() : "";
    }

    private void setLoading(boolean loading) {
        binding.progressBar.setVisibility(loading ? View.VISIBLE : View.GONE);
        binding.registerButton.setEnabled(!loading);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
