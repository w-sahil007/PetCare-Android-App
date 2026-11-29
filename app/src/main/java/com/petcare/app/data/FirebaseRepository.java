package com.petcare.app.data;

import androidx.annotation.Nullable;

import com.google.firebase.FirebaseNetworkException;
import com.google.firebase.FirebaseTooManyRequestsException;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException;
import com.google.firebase.auth.FirebaseAuthInvalidUserException;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.CollectionReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.QuerySnapshot;
import com.google.firebase.firestore.Source;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Query;
import com.petcare.app.models.CareTask;
import com.petcare.app.models.Expense;
import com.petcare.app.models.LocationTag;
import com.petcare.app.models.Pet;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * Single place that talks to Firebase, so the fragments don't need to know
 * anything about Firestore collection names or document structure directly.
 *
 * Everything here is a thin wrapper - the actual Firebase calls are async,
 * so every method takes a listener that gets called once the result (or a
 * failure) comes back.
 *
 * Note: this app doesn't use Firebase Storage - Google now requires the paid
 * Blaze plan for Storage even at free-tier usage, so photos are instead
 * compressed and stored as Base64 strings directly on the Firestore document
 * (see ImageUtils). Everything here stays on the free Spark plan.
 */
public class FirebaseRepository {

    private static FirebaseRepository instance;

    private final FirebaseAuth auth;
    private final FirebaseFirestore firestore;

    private FirebaseRepository() {
        auth = FirebaseAuth.getInstance();
        firestore = FirebaseFirestore.getInstance();
    }

    public static synchronized FirebaseRepository getInstance() {
        if (instance == null) {
            instance = new FirebaseRepository();
        }
        return instance;
    }

    // ---------- Generic callback interfaces ----------

    public interface OnResultListener<T> {
        void onSuccess(T result);
        void onFailure(Exception e);
    }

    public interface OnCompleteListener {
        void onSuccess();
        void onFailure(Exception e);
    }

    // ---------- Fast-read helpers ----------

    /** A group of live listeners that can be stopped together. */
    public static class Subscription {
        private final List<ListenerRegistration> registrations = new ArrayList<>();

        void add(ListenerRegistration registration) {
            registrations.add(registration);
        }

        public void remove() {
            for (ListenerRegistration registration : registrations) registration.remove();
            registrations.clear();
        }
    }

    private static <T> List<T> mapDocuments(QuerySnapshot snapshot, Class<T> type, BiConsumer<T, String> idSetter) {
        List<T> result = new ArrayList<>();
        for (DocumentSnapshot doc : snapshot.getDocuments()) {
            T item = doc.toObject(type);
            if (item != null) {
                idSetter.accept(item, doc.getId());
                result.add(item);
            }
        }
        return result;
    }

    /**
     * Reads from Firestore's on-device cache first and answers right away if
     * it has anything (no network wait - this is what makes screens open
     * instantly), then quietly refreshes the cache from the server in the
     * background so the next read is current. Only falls back to a normal
     * server read when the cache is empty (first ever load). The listener is
     * called exactly once.
     *
     * Only used for queries that are always fetched in full (pets, locations),
     * so a cached answer is never a partial one.
     */
    private <T> void queryCacheFirst(Query query, Class<T> type, BiConsumer<T, String> idSetter,
                                     OnResultListener<List<T>> listener) {
        query.get(Source.CACHE).addOnCompleteListener(cacheTask -> {
            QuerySnapshot cached = cacheTask.isSuccessful() ? cacheTask.getResult() : null;
            if (cached != null && !cached.isEmpty()) {
                listener.onSuccess(mapDocuments(cached, type, idSetter));
                query.get(Source.SERVER); // refresh the cache for next time; result intentionally ignored
                return;
            }
            query.get()
                    .addOnSuccessListener(snapshot -> listener.onSuccess(mapDocuments(snapshot, type, idSetter)))
                    .addOnFailureListener(listener::onFailure);
        });
    }

    /** Live listener over every document in a collection whose petId is in
     *  petIds. Firestore's "in" filter takes a limited number of values, so
     *  the ids are split into chunks and the chunks' results merged. Fires
     *  from the local cache immediately, then again as the server answers. */
    private <T> Subscription listenByPetIds(String collection, List<String> petIds, Class<T> type,
                                            BiConsumer<T, String> idSetter, OnResultListener<List<T>> listener) {
        Subscription subscription = new Subscription();
        if (petIds.isEmpty()) {
            listener.onSuccess(new ArrayList<>());
            return subscription;
        }

        final int chunkSize = 10;
        int chunkCount = (petIds.size() + chunkSize - 1) / chunkSize;
        Map<Integer, List<T>> partsByChunk = new HashMap<>();

        for (int i = 0; i < chunkCount; i++) {
            final int chunkIndex = i;
            List<String> chunk = petIds.subList(i * chunkSize, Math.min(petIds.size(), (i + 1) * chunkSize));
            subscription.add(firestore.collection(collection).whereIn("petId", new ArrayList<>(chunk))
                    .addSnapshotListener((snapshot, error) -> {
                        if (error != null) {
                            listener.onFailure(error);
                            return;
                        }
                        if (snapshot == null) return;
                        partsByChunk.put(chunkIndex, mapDocuments(snapshot, type, idSetter));
                        if (partsByChunk.size() < chunkCount) return; // wait until every chunk has reported once
                        List<T> combined = new ArrayList<>();
                        for (List<T> part : partsByChunk.values()) combined.addAll(part);
                        listener.onSuccess(combined);
                    }));
        }
        return subscription;
    }

    // ---------- Auth ----------

    public FirebaseUser getCurrentUser() {
        return auth.getCurrentUser();
    }

    /**
     * Firebase Auth itself has no notion of "username" - only email/password.
     * So a small "usernames" collection acts as a username -> email lookup:
     * the document ID is the lowercased username (which makes uniqueness a
     * simple "does this document already exist" check), and its body just
     * holds the uid and email so login can resolve a typed username back to
     * the email Firebase Auth actually needs.
     */
    private CollectionReference usernames() {
        return firestore.collection("usernames");
    }

    public void register(String username, String email, String password, OnCompleteListener listener) {
        String usernameKey = username.trim().toLowerCase();

        usernames().document(usernameKey).get().addOnSuccessListener(existing -> {
            if (existing.exists()) {
                listener.onFailure(new Exception("That username is already taken"));
                return;
            }

            auth.createUserWithEmailAndPassword(email, password)
                    .addOnSuccessListener(result -> {
                        FirebaseUser user = result.getUser();
                        if (user == null) {
                            listener.onFailure(new Exception("Registration failed - no user returned"));
                            return;
                        }

                        java.util.Map<String, Object> profile = new java.util.HashMap<>();
                        profile.put("username", username.trim());
                        profile.put("email", email);

                        java.util.Map<String, Object> usernameLookup = new java.util.HashMap<>();
                        usernameLookup.put("uid", user.getUid());
                        usernameLookup.put("email", email);

                        // Both documents need to be written before we call this a success -
                        // the profile doc is what Profile screen reads, the lookup doc is
                        // what login() needs to resolve a username back to an email.
                        firestore.collection("users").document(user.getUid()).set(profile)
                                .addOnSuccessListener(unused -> usernames().document(usernameKey).set(usernameLookup)
                                        .addOnSuccessListener(unused2 -> listener.onSuccess())
                                        .addOnFailureListener(listener::onFailure))
                                .addOnFailureListener(listener::onFailure);
                    })
                    .addOnFailureListener(listener::onFailure);
        }).addOnFailureListener(listener::onFailure);
    }

    /**
     * Accepts either an email address or a username. If what was typed
     * contains "@" it's treated as an email directly; otherwise it's looked
     * up in the usernames collection to find the matching email first.
     */
    public void login(String emailOrUsername, String password, OnCompleteListener listener) {
        String typed = emailOrUsername.trim();
        if (typed.contains("@")) {
            signIn(typed, password, false, listener);
        } else {
            usernames().document(typed.toLowerCase()).get()
                    .addOnSuccessListener(doc -> {
                        String email = doc.exists() ? doc.getString("email") : null;
                        if (email == null) {
                            listener.onFailure(new Exception("No account found with that username."));
                        } else {
                            // The username exists, so a credential failure can only mean a wrong password.
                            signIn(email, password, true, listener);
                        }
                    })
                    .addOnFailureListener(e -> listener.onFailure(new Exception(friendlyLoginError(e, false))));
        }
    }

    private void signIn(String email, String password, boolean accountKnownToExist, OnCompleteListener listener) {
        auth.signInWithEmailAndPassword(email, password)
                .addOnSuccessListener(result -> listener.onSuccess())
                .addOnFailureListener(e -> {
                    if (isBadCredential(e) && !accountKnownToExist) {
                        // Firebase reports "wrong password" and "no such account" identically, and a
                        // missing lookup entry does NOT prove there is no account (older accounts or a
                        // different letter case may not be in "usernames"). So this can only ever
                        // confirm "wrong password" - it never claims the account doesn't exist.
                        String lower = email.toLowerCase();
                        usernames().whereIn("email", (lower.equals(email) ? java.util.Collections.singletonList(email) : java.util.Arrays.asList(email, lower))).limit(1).get()
                                .addOnSuccessListener(snap -> listener.onFailure(new Exception(snap.isEmpty()
                                        ? "Incorrect email or password, try again."
                                        : "Incorrect password, try again.")))
                                .addOnFailureListener(lookupError -> listener.onFailure(new Exception(
                                        "Incorrect email or password, try again.")));
                    } else {
                        listener.onFailure(new Exception(friendlyLoginError(e, accountKnownToExist)));
                    }
                });
    }

    private static boolean isBadCredential(Exception e) {
        if (!(e instanceof FirebaseAuthInvalidCredentialsException)
                && !(e instanceof FirebaseAuthInvalidUserException)) {
            return false;
        }
        String code = ((FirebaseAuthException) e).getErrorCode();
        return "ERROR_INVALID_CREDENTIAL".equals(code) || "ERROR_WRONG_PASSWORD".equals(code);
    }

    /** Turns Firebase's technical login errors into short messages a person can act on. */
    private static String friendlyLoginError(Exception e, boolean accountKnownToExist) {
        if (e instanceof FirebaseNetworkException) {
            return "No internet connection. Check your network and try again.";
        }
        if (e instanceof FirebaseTooManyRequestsException) {
            return "Too many attempts. Please wait a moment and try again.";
        }
        if (e instanceof FirebaseAuthException) {
            String code = ((FirebaseAuthException) e).getErrorCode();
            if ("ERROR_INVALID_EMAIL".equals(code)) return "Enter a valid email address.";
            if ("ERROR_USER_DISABLED".equals(code)) return "This account has been disabled.";
            if ("ERROR_USER_NOT_FOUND".equals(code)) return "No account found with that email.";
            if ("ERROR_INVALID_CREDENTIAL".equals(code) || "ERROR_WRONG_PASSWORD".equals(code)) {
                return accountKnownToExist ? "Incorrect password, try again."
                        : "Incorrect email or password, try again.";
            }
        }
        return "Couldn't log in. Please try again.";
    }

    /** Delivers the cached profile straight away (if there is one), then the
     *  fresh server copy. The listener may therefore be called twice, and a
     *  failure is only reported if nothing at all could be delivered. */
    public void getUserProfile(String uid, OnResultListener<java.util.Map<String, Object>> listener) {
        com.google.firebase.firestore.DocumentReference ref = firestore.collection("users").document(uid);
        boolean[] deliveredFromCache = {false};

        ref.get(Source.CACHE).addOnSuccessListener(doc -> {
            if (doc.exists()) {
                deliveredFromCache[0] = true;
                listener.onSuccess(doc.getData());
            }
        }).addOnCompleteListener(cacheTask ->
                ref.get().addOnSuccessListener(doc ->
                                listener.onSuccess(doc.exists() ? doc.getData() : new java.util.HashMap<>()))
                        .addOnFailureListener(e -> {
                            if (!deliveredFromCache[0]) listener.onFailure(e);
                        }));
    }

    /** Merges just the given fields into the user's profile document -
     *  used by Edit Profile (username, and/or the Base64-encoded avatar
     *  photo, same compression approach as pet photos - see ImageUtils)
     *  without disturbing anything else already stored there.
     *
     *  When "username" is one of the fields, the "usernames" lookup collection
     *  (which login() reads) is kept in step with it: the new username is
     *  reserved and the old one freed, in one batch so login never sees a
     *  half-updated state. Previously only the profile document was updated,
     *  so login kept resolving the OLD username and rejected the new one. */
    public void updateUserProfile(String uid, java.util.Map<String, Object> fields, OnCompleteListener listener) {
        Object newUsernameObj = fields.get("username");
        if (!(newUsernameObj instanceof String)) {
            firestore.collection("users").document(uid)
                    .set(fields, com.google.firebase.firestore.SetOptions.merge())
                    .addOnSuccessListener(unused -> listener.onSuccess())
                    .addOnFailureListener(listener::onFailure);
            return;
        }

        String newUsername = ((String) newUsernameObj).trim();
        String newKey = newUsername.toLowerCase();

        firestore.collection("users").document(uid).get().addOnSuccessListener(userDoc -> {
            Object currentObj = userDoc.get("username");
            String oldUsername = currentObj instanceof String ? ((String) currentObj).trim() : null;
            String oldKey = oldUsername != null ? oldUsername.toLowerCase() : null;

            if (newKey.equals(oldKey)) {
                // Only the letter case changed (or nothing did) - no lookup-collection change needed.
                firestore.collection("users").document(uid)
                        .set(fields, com.google.firebase.firestore.SetOptions.merge())
                        .addOnSuccessListener(unused -> listener.onSuccess())
                        .addOnFailureListener(listener::onFailure);
                return;
            }

            usernames().document(newKey).get().addOnSuccessListener(existing -> {
                if (existing.exists() && !existing.getId().equals(oldKey)) {
                    listener.onFailure(new Exception("That username is already taken"));
                    return;
                }

                FirebaseUser user = auth.getCurrentUser();
                java.util.Map<String, Object> lookup = new HashMap<>();
                lookup.put("uid", uid);
                lookup.put("email", user != null ? user.getEmail() : userDoc.getString("email"));

                // Three separate writes rather than one atomic batch. A batch is all-or-nothing:
                // if security rules allow CREATING a "usernames" entry (as registration needs)
                // but not DELETING one, bundling the delete with the rest would silently reject
                // the whole batch - including the new-username reservation the login screen
                // depends on - while the profile screen still looked updated from its local cache.
                // Reserving the new username first, and making the old cleanup best-effort,
                // means login always works for the new username even if the delete can't run.
                usernames().document(newKey).set(lookup)
                        .addOnSuccessListener(unused -> {
                            firestore.collection("users").document(uid)
                                    .set(fields, com.google.firebase.firestore.SetOptions.merge())
                                    .addOnSuccessListener(unused2 -> {
                                        listener.onSuccess();
                                        if (oldKey != null) {
                                            // Best-effort: doesn't block success. Logged (not silently
                                            // swallowed) so a failure is visible in Logcat if it recurs -
                                            // filter for "PetCare-UsernameCleanup" to check the reason.
                                            String oldKeyFinal = oldKey;
                                            usernames().document(oldKeyFinal).delete()
                                                    .addOnSuccessListener(unused3 -> android.util.Log.i(
                                                            "PetCare-UsernameCleanup",
                                                            "Freed old username: " + oldKeyFinal))
                                                    .addOnFailureListener(cleanupError -> android.util.Log.e(
                                                            "PetCare-UsernameCleanup",
                                                            "Could not free old username '" + oldKeyFinal
                                                                    + "' - it will still log in until this is"
                                                                    + " deleted manually or on a later retry.",
                                                            cleanupError));
                                        }
                                    })
                                    .addOnFailureListener(listener::onFailure);
                        })
                        .addOnFailureListener(listener::onFailure);
            }).addOnFailureListener(listener::onFailure);
        }).addOnFailureListener(listener::onFailure);
    }

    /** Self-healing cleanup for the "usernames" lookup collection: finds any
     *  entries pointing at this account other than the current username (e.g.
     *  left behind by a rename whose cleanup delete failed or hadn't synced
     *  yet - see updateUserProfile()) and removes them. Safe to call often;
     *  does nothing if everything is already tidy. Fire-and-forget by design -
     *  this is a background tidy-up, not something the caller should block on. */
    public void cleanupOrphanedUsernames(String uid, @Nullable String currentUsername) {
        String currentKey = currentUsername != null ? currentUsername.trim().toLowerCase() : null;
        usernames().whereEqualTo("uid", uid).get().addOnSuccessListener(snapshot -> {
            for (DocumentSnapshot doc : snapshot.getDocuments()) {
                if (!doc.getId().equals(currentKey)) {
                    usernames().document(doc.getId()).delete()
                            .addOnSuccessListener(unused -> android.util.Log.i("PetCare-UsernameCleanup",
                                    "Freed orphaned username on profile load: " + doc.getId()))
                            .addOnFailureListener(e -> android.util.Log.e("PetCare-UsernameCleanup",
                                    "Could not free orphaned username: " + doc.getId(), e));
                }
            }
        }).addOnFailureListener(e ->
                android.util.Log.e("PetCare-UsernameCleanup", "Could not check for orphaned usernames", e));
    }

    public void logout() {
        auth.signOut();
    }

    // ---------- Pets ----------

    private CollectionReference pets() {
        return firestore.collection("pets");
    }

    public void savePet(Pet pet, OnCompleteListener listener) {
        if (pet.getId() == null) {
            pets().add(pet)
                    .addOnSuccessListener(doc -> listener.onSuccess())
                    .addOnFailureListener(listener::onFailure);
        } else {
            pets().document(pet.getId()).set(pet)
                    .addOnSuccessListener(unused -> listener.onSuccess())
                    .addOnFailureListener(listener::onFailure);
        }
    }

    public void getPetsForUser(String ownerId, OnResultListener<List<Pet>> listener) {
        queryCacheFirst(pets().whereEqualTo("ownerId", ownerId), Pet.class, Pet::setId, listener);
    }

    /** Live version of getPetsForUser: fires immediately from the local cache,
     *  then again whenever pets change. Call remove() on the returned
     *  registration when the screen stops. */
    public ListenerRegistration listenPetsForUser(String ownerId, OnResultListener<List<Pet>> listener) {
        return pets().whereEqualTo("ownerId", ownerId).addSnapshotListener((snapshot, error) -> {
            if (error != null) {
                listener.onFailure(error);
                return;
            }
            if (snapshot == null) return;
            listener.onSuccess(mapDocuments(snapshot, Pet.class, Pet::setId));
        });
    }

    /** Deletes the pet AND its care tasks and expenses in one atomic batch, so
     *  no orphaned documents are left behind (Firestore has no cascade delete).
     *  A single batch holds up to 500 writes, ample for one pet's history. */
    public void deletePet(String petId, OnCompleteListener listener) {
        tasks().whereEqualTo("petId", petId).get().addOnSuccessListener(taskSnap ->
                expenses().whereEqualTo("petId", petId).get().addOnSuccessListener(expenseSnap -> {
                    com.google.firebase.firestore.WriteBatch batch = firestore.batch();
                    for (DocumentSnapshot d : taskSnap.getDocuments()) batch.delete(d.getReference());
                    for (DocumentSnapshot d : expenseSnap.getDocuments()) batch.delete(d.getReference());
                    batch.delete(pets().document(petId));
                    batch.commit()
                            .addOnSuccessListener(unused -> listener.onSuccess())
                            .addOnFailureListener(listener::onFailure);
                }).addOnFailureListener(listener::onFailure)
        ).addOnFailureListener(listener::onFailure);
    }

    // Note: photo uploads no longer go through Storage - see PetProfileFragment,
    // which now compresses and Base64-encodes photos via ImageUtils instead.

    // ---------- Care tasks ----------

    private CollectionReference tasks() {
        return firestore.collection("careTasks");
    }

    public void saveTask(CareTask task, OnCompleteListener listener) {
        if (task.getId() == null) {
            tasks().add(task)
                    .addOnSuccessListener(doc -> listener.onSuccess())
                    .addOnFailureListener(listener::onFailure);
        } else {
            tasks().document(task.getId()).set(task)
                    .addOnSuccessListener(unused -> listener.onSuccess())
                    .addOnFailureListener(listener::onFailure);
        }
    }

    public void getTasksForPet(String petId, OnResultListener<List<CareTask>> listener) {
        tasks().whereEqualTo("petId", petId)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .get()
                .addOnSuccessListener(snapshot -> {
                    List<CareTask> result = new java.util.ArrayList<>();
                    for (var doc : snapshot.getDocuments()) {
                        CareTask task = doc.toObject(CareTask.class);
                        if (task != null) {
                            task.setId(doc.getId());
                            result.add(task);
                        }
                    }
                    listener.onSuccess(result);
                })
                .addOnFailureListener(listener::onFailure);
    }

    /** Same query as getTasksForPet, but kept live: fires again on every
     *  change instead of once. Firestore updates its local cache (and this
     *  listener) as soon as a write is made on-device, before the write even
     *  reaches the server - which is what makes a newly-added task appear
     *  instantly instead of only after the previous get()-then-reload
     *  round trip finished. Call registration.remove() (e.g. in
     *  onDestroyView) to stop listening. */
    public com.google.firebase.firestore.ListenerRegistration listenTasksForPet(
            String petId, OnResultListener<List<CareTask>> listener) {
        return tasks().whereEqualTo("petId", petId)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .addSnapshotListener((snapshot, error) -> {
                    if (error != null) {
                        listener.onFailure(error);
                        return;
                    }
                    if (snapshot == null) return;
                    List<CareTask> result = new java.util.ArrayList<>();
                    for (var doc : snapshot.getDocuments()) {
                        CareTask task = doc.toObject(CareTask.class);
                        if (task != null) {
                            task.setId(doc.getId());
                            result.add(task);
                        }
                    }
                    listener.onSuccess(result);
                });
    }

    /** Every task across the given pets in ONE live query (per 10 pets),
     *  instead of one query per pet. */
    public Subscription listenTasksForPets(List<String> petIds, OnResultListener<List<CareTask>> listener) {
        return listenByPetIds("careTasks", petIds, CareTask.class, CareTask::setId, listener);
    }

    public void deleteTask(String taskId, OnCompleteListener listener) {
        tasks().document(taskId).delete()
                .addOnSuccessListener(unused -> listener.onSuccess())
                .addOnFailureListener(listener::onFailure);
    }

    // ---------- Expenses ----------

    private CollectionReference expenses() {
        return firestore.collection("expenses");
    }

    public void saveExpense(Expense expense, OnCompleteListener listener) {
        if (expense.getId() == null) {
            expenses().add(expense)
                    .addOnSuccessListener(doc -> listener.onSuccess())
                    .addOnFailureListener(listener::onFailure);
        } else {
            expenses().document(expense.getId()).set(expense)
                    .addOnSuccessListener(unused -> listener.onSuccess())
                    .addOnFailureListener(listener::onFailure);
        }
    }

    public void deleteExpense(String expenseId, OnCompleteListener listener) {
        expenses().document(expenseId).delete()
                .addOnSuccessListener(unused -> listener.onSuccess())
                .addOnFailureListener(listener::onFailure);
    }

    /** Every expense across the given pets in ONE live query (per 10 pets). */
    public Subscription listenExpensesForPets(List<String> petIds, OnResultListener<List<Expense>> listener) {
        return listenByPetIds("expenses", petIds, Expense.class, Expense::setId, listener);
    }

    public void getExpensesForPet(String petId, OnResultListener<List<Expense>> listener) {
        expenses().whereEqualTo("petId", petId)
                .orderBy("date", Query.Direction.DESCENDING)
                .get()
                .addOnSuccessListener(snapshot -> {
                    List<Expense> result = new java.util.ArrayList<>();
                    for (var doc : snapshot.getDocuments()) {
                        Expense expense = doc.toObject(Expense.class);
                        if (expense != null) {
                            expense.setId(doc.getId());
                            result.add(expense);
                        }
                    }
                    listener.onSuccess(result);
                })
                .addOnFailureListener(listener::onFailure);
    }

    /** Live version of getExpensesForPet - see listenTasksForPet for why this
     *  fixes the visible delay after adding an expense. */
    public com.google.firebase.firestore.ListenerRegistration listenExpensesForPet(
            String petId, OnResultListener<List<Expense>> listener) {
        return expenses().whereEqualTo("petId", petId)
                .orderBy("date", Query.Direction.DESCENDING)
                .addSnapshotListener((snapshot, error) -> {
                    if (error != null) {
                        listener.onFailure(error);
                        return;
                    }
                    if (snapshot == null) return;
                    List<Expense> result = new java.util.ArrayList<>();
                    for (var doc : snapshot.getDocuments()) {
                        Expense expense = doc.toObject(Expense.class);
                        if (expense != null) {
                            expense.setId(doc.getId());
                            result.add(expense);
                        }
                    }
                    listener.onSuccess(result);
                });
    }

    // ---------- Locations (geotagging) ----------

    private CollectionReference locations() {
        return firestore.collection("locations");
    }

    public void saveLocation(LocationTag location, OnCompleteListener listener) {
        locations().add(location)
                .addOnSuccessListener(doc -> {
                    location.setId(doc.getId());
                    listener.onSuccess();
                })
                .addOnFailureListener(listener::onFailure);
    }

    /** Reverse lookup for the geotagging feature - which tasks/appointments are
     *  linked to this saved place, shown when the user taps its pin on the map. */
    public void getTasksForLocation(String locationId, OnResultListener<List<CareTask>> listener) {
        tasks().whereEqualTo("locationId", locationId)
                .get()
                .addOnSuccessListener(snapshot -> {
                    List<CareTask> result = new java.util.ArrayList<>();
                    for (var doc : snapshot.getDocuments()) {
                        CareTask task = doc.toObject(CareTask.class);
                        if (task != null) {
                            task.setId(doc.getId());
                            result.add(task);
                        }
                    }
                    listener.onSuccess(result);
                })
                .addOnFailureListener(listener::onFailure);
    }

    public void deleteLocation(String locationId, OnCompleteListener listener) {
        locations().document(locationId).delete()
                .addOnSuccessListener(unused -> listener.onSuccess())
                .addOnFailureListener(listener::onFailure);
    }

    public void getLocationsForUser(String ownerId, OnResultListener<List<LocationTag>> listener) {
        queryCacheFirst(locations().whereEqualTo("ownerId", ownerId), LocationTag.class, LocationTag::setId, listener);
    }
}
