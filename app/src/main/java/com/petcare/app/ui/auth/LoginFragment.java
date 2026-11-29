package com.petcare.app.ui.auth;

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
import com.petcare.app.data.FirebaseRepository;
import com.petcare.app.databinding.FragmentLoginBinding;

public class LoginFragment extends Fragment {

    private FragmentLoginBinding binding;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                              @Nullable Bundle savedInstanceState) {
        binding = FragmentLoginBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        binding.loginButton.setOnClickListener(v -> attemptLogin());
        binding.passwordLayout.setErrorIconDrawable(null);
        binding.identifierLayout.setErrorIconDrawable(null);

        // Clear a shown error as soon as the person starts correcting the field.
        android.text.TextWatcher clearErrors = new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                if (binding == null) return;
                binding.identifierLayout.setError(null);
                binding.passwordLayout.setError(null);
            }
            @Override public void afterTextChanged(android.text.Editable s) { }
        };
        binding.identifierInput.addTextChangedListener(clearErrors);
        binding.passwordInput.addTextChangedListener(clearErrors);

        // "Done" on the keyboard logs in, so the button never has to be reached while typing.
        binding.passwordInput.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        binding.passwordInput.setOnEditorActionListener((tv, actionId, event) -> {
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                attemptLogin();
                return true;
            }
            return false;
        });
        binding.registerPrompt.setOnClickListener(v ->
                Navigation.findNavController(view).navigate(R.id.action_login_to_register));
        binding.forgotPasswordPrompt.setOnClickListener(v ->
                Navigation.findNavController(view).navigate(R.id.action_login_to_forgotPassword));
    }

    private void attemptLogin() {
        // I accept either a username or an email here - FirebaseRepository.login() works out which one it is.
        String identifier = binding.identifierInput.getText() != null ? binding.identifierInput.getText().toString().trim() : "";
        String password = binding.passwordInput.getText() != null ? binding.passwordInput.getText().toString().trim() : "";

        if (TextUtils.isEmpty(identifier) || TextUtils.isEmpty(password)) {
            Snackbar.make(binding.getRoot(), R.string.error_required_fields, Snackbar.LENGTH_SHORT).show();
            return;
        }

        setLoading(true);
        FirebaseRepository.getInstance().login(identifier, password, new FirebaseRepository.OnCompleteListener() {
            @Override
            public void onSuccess() {
                if (getView() == null) return;
                setLoading(false);
                Navigation.findNavController(getView()).navigate(R.id.action_login_to_home);
            }

            @Override
            public void onFailure(Exception e) {
                if (getView() == null) return;
                setLoading(false);
                showLoginError(e.getMessage() != null ? e.getMessage() : "Couldn't log in. Please try again.");
            }
        });
    }

    /** Shows the message right under the field it is about; anything else goes in a snackbar. */
    private void showLoginError(String message) {
        binding.identifierLayout.setError(null);
        binding.passwordLayout.setError(null);
        if (message.startsWith("Incorrect password")) {
            binding.passwordLayout.setError(message);
        } else if (message.startsWith("No account") || message.startsWith("Enter a valid")
                || message.startsWith("Incorrect email")) {
            binding.identifierLayout.setError(message);
        } else {
            Snackbar.make(binding.getRoot(), message, Snackbar.LENGTH_LONG).show();
        }
    }

    private void setLoading(boolean loading) {
        binding.progressBar.setVisibility(loading ? View.VISIBLE : View.GONE);
        binding.loginButton.setEnabled(!loading);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
