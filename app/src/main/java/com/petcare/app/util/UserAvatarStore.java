package com.petcare.app.util;

import java.util.ArrayList;
import java.util.List;

/**
 * Tiny in-memory holder for the signed-in user's profile photo (Base64,
 * same encoding as ImageUtils/pet photos), so that saving a new photo on
 * the Profile screen can immediately update the toolbar avatar without a
 * fresh Firestore round trip, and without wiring a full ViewModel just for
 * one shared value. Cleared on logout.
 */
public final class UserAvatarStore {

    public interface Listener {
        void onAvatarChanged(String base64Photo);
    }

    private static String currentBase64Photo;
    private static final List<Listener> listeners = new ArrayList<>();

    private UserAvatarStore() {}

    public static String get() {
        return currentBase64Photo;
    }

    public static void set(String base64Photo) {
        currentBase64Photo = base64Photo;
        for (Listener l : new ArrayList<>(listeners)) {
            l.onAvatarChanged(base64Photo);
        }
    }

    public static void clear() {
        currentBase64Photo = null;
    }

    public static void addListener(Listener l) {
        listeners.add(l);
    }

    public static void removeListener(Listener l) {
        listeners.remove(l);
    }
}
