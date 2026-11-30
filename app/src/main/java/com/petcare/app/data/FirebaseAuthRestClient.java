package com.petcare.app.data;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.json.JSONObject;
import com.petcare.app.BuildConfig;

/**
 * My own small wrapper around Firebase's Identity Toolkit REST API, used
 * only for the forgot-password screen. The Firebase Auth SDK can't reset a
 * password for an account I'm not signed into - that always needs one of
 * Firebase's own oobCodes, and the SDK only gets me there via the emailed
 * reset link. Calling these two REST endpoints directly (same project API
 * key that's already in google-services.json) gets me the same oobCode
 * without needing any backend of my own.
 */
public class FirebaseAuthRestClient {

    private static final String API_KEY = BuildConfig.FIREBASE_API_KEY;
    private static final String SEND_OOB_CODE_URL =
            "https://identitytoolkit.googleapis.com/v1/accounts:sendOobCode?key=" + API_KEY;
    private static final String RESET_PASSWORD_URL =
            "https://identitytoolkit.googleapis.com/v1/accounts:resetPassword?key=" + API_KEY;

    private static final ExecutorService executor = Executors.newSingleThreadExecutor();
    private static final android.os.Handler mainHandler = new android.os.Handler(android.os.Looper.getMainLooper());

    public interface Callback {
        void onSuccess();
        void onFailure(String message);
    }

    /** Step 1: asks Firebase to email a password-reset code to this address. */
    public static void sendPasswordResetCode(String email, Callback callback) {
        try {
            JSONObject body = new JSONObject();
            body.put("requestType", "PASSWORD_RESET");
            body.put("email", email);
            post(SEND_OOB_CODE_URL, body, callback);
        } catch (Exception e) {
            callback.onFailure("Couldn't send that request");
        }
    }

    /** Step 2: verifies the code the user entered and sets their new password in one call. */
    public static void confirmPasswordReset(String oobCode, String newPassword, Callback callback) {
        try {
            JSONObject body = new JSONObject();
            body.put("oobCode", oobCode);
            body.put("newPassword", newPassword);
            post(RESET_PASSWORD_URL, body, callback);
        } catch (Exception e) {
            callback.onFailure("Couldn't send that request");
        }
    }

    private static void post(String urlString, JSONObject body, Callback callback) {
        executor.execute(() -> {
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(urlString).openConnection();
                connection.setRequestMethod("POST");
                connection.setRequestProperty("Content-Type", "application/json");
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(15000);
                connection.setDoOutput(true);
                try (OutputStream out = connection.getOutputStream()) {
                    out.write(body.toString().getBytes("UTF-8"));
                }

                int status = connection.getResponseCode();
                boolean ok = status >= 200 && status < 300;
                String responseBody = readStream(ok ? connection.getInputStream() : connection.getErrorStream());

                if (ok) {
                    mainHandler.post(callback::onSuccess);
                } else {
                    String message = friendlyError(responseBody);
                    mainHandler.post(() -> callback.onFailure(message));
                }
            } catch (Exception e) {
                mainHandler.post(() -> callback.onFailure("Network error - check your connection"));
            } finally {
                if (connection != null) connection.disconnect();
            }
        });
    }

    private static String readStream(InputStream in) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int read;
        while ((read = in.read(chunk)) != -1) buffer.write(chunk, 0, read);
        return buffer.toString("UTF-8");
    }

    /** Turns Identity Toolkit's error codes into something a user can actually read. */
    private static String friendlyError(String responseBody) {
        try {
            String code = new JSONObject(responseBody).getJSONObject("error").getString("message");
            if (code.startsWith("WEAK_PASSWORD")) return "Password should be at least 6 characters";
            switch (code) {
                case "EMAIL_NOT_FOUND":
                    return "No account found with that email";
                case "INVALID_OOB_CODE":
                    return "That code isn't valid - check you copied it correctly";
                case "EXPIRED_OOB_CODE":
                    return "That code has expired - request a new one";
                case "TOO_MANY_ATTEMPTS_TRY_LATER":
                    return "Too many attempts - please try again later";
                default:
                    return "Something went wrong - please try again";
            }
        } catch (Exception e) {
            return "Something went wrong - please try again";
        }
    }
}
