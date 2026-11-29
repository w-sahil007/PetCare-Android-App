package com.petcare.app.ui.map;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.IntentSenderRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.location.LocationManagerCompat;
import androidx.fragment.app.Fragment;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.common.api.ResolvableApiException;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.LocationSettingsRequest;
import com.google.android.gms.location.Priority;
import com.google.android.gms.tasks.CancellationTokenSource;
import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.OnMapReadyCallback;
import com.google.android.gms.maps.SupportMapFragment;
import com.google.android.gms.maps.model.BitmapDescriptorFactory;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.Marker;
import com.google.android.gms.maps.model.MarkerOptions;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputEditText;
import com.petcare.app.R;
import com.petcare.app.data.FirebaseRepository;
import com.petcare.app.databinding.FragmentMapBinding;
import com.petcare.app.models.CareTask;
import com.petcare.app.models.LocationTag;
import com.petcare.app.models.Pet;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The "desirable feature" for this assignment - geotagging. Shows saved
 * clinics/groomers/parks/stores/shelters as pins, lets the user tap the map
 * to save a new one, opens centered on the user's own location, and - since
 * tasks can now be linked to a saved place - tapping a pin shows which care
 * tasks/appointments are linked to it.
 *
 * There is no search bar here anymore (removed on request) - it depended on
 * the Places API being enabled/billed separately from the Maps SDK, which
 * was a common source of confusing silent failures. Places are added purely
 * by tapping the map.
 */
public class MapFragment extends Fragment implements OnMapReadyCallback {

    private FragmentMapBinding binding;
    private GoogleMap map;
    private FusedLocationProviderClient fusedLocationClient;

    /** Pins from the last "Find nearby vets" search, kept separate from the
     *  user's own saved LocationTag pins so a new search only clears search
     *  results, never anything the user has actually saved. */
    private final java.util.List<Marker> nearbyVetMarkers = new java.util.ArrayList<>();
    private final ExecutorService networkExecutor = Executors.newSingleThreadExecutor();
    private final android.os.Handler mainHandler = new android.os.Handler(android.os.Looper.getMainLooper());

    /** Pet names by id, loaded once, so linked-task rows can show "Vet visit - Max"
     *  rather than just a raw petId. */
    private final Map<String, String> petNamesById = new HashMap<>();

    // ---------- Location gate ----------
    // The map (and every pin on it) is only shown while the app has location permission AND
    // the device's location switch is on. Until then a full-screen prompt explains what is
    // missing and offers the fix; no saved places or vet results are drawn behind it.

    private boolean locationReady = false;      // permission granted AND device location on
    private boolean mapPopulated = false;       // pins currently drawn on the map
    private boolean permissionRequestedOnce = false;
    private boolean settingsPromptedOnce = false;
    private boolean hintShown = false;

    private final ActivityResultLauncher<String[]> locationPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(),
                    result -> applyLocationState());

    /** Result of Google's standard "Turn on location?" system dialog. */
    private final ActivityResultLauncher<IntentSenderRequest> locationSettingsLauncher =
            registerForActivityResult(new ActivityResultContracts.StartIntentSenderForResult(),
                    result -> applyLocationState());

    /** Fires when location is switched on/off (e.g. from the quick-settings panel) while this screen is open. */
    private final BroadcastReceiver locationSwitchReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            applyLocationState();
        }
    };

    private boolean hasLocationPermission() {
        Context context = requireContext();
        return ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
                || ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private boolean isDeviceLocationOn() {
        LocationManager manager = (LocationManager) requireContext().getSystemService(Context.LOCATION_SERVICE);
        return manager != null && LocationManagerCompat.isLocationEnabled(manager);
    }

    private boolean isPermissionPermanentlyDenied() {
        return permissionRequestedOnce && !hasLocationPermission()
                && !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION);
    }

    private void requestLocationPermission() {
        permissionRequestedOnce = true;
        locationPermissionLauncher.launch(new String[]{
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION});
    }

    /** Asks Android to show its own "Turn on location" dialog; falls back to the location settings page. */
    private void requestTurnOnLocation() {
        LocationRequest request = new LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 10000).build();
        LocationSettingsRequest settingsRequest = new LocationSettingsRequest.Builder()
                .addLocationRequest(request)
                .setAlwaysShow(true)
                .build();
        LocationServices.getSettingsClient(requireActivity()).checkLocationSettings(settingsRequest)
                .addOnSuccessListener(response -> applyLocationState())
                .addOnFailureListener(e -> {
                    if (binding == null) return;
                    if (e instanceof ResolvableApiException) {
                        try {
                            locationSettingsLauncher.launch(new IntentSenderRequest.Builder(
                                    ((ResolvableApiException) e).getResolution()).build());
                            return;
                        } catch (Exception ignored) {
                            // fall through to the settings page
                        }
                    }
                    startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
                });
    }

    private void openAppSettings() {
        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", requireContext().getPackageName(), null)));
    }

    /** Re-checks permission + device location and shows either the map or the prompt. Safe to call any time. */
    private void applyLocationState() {
        if (binding == null || !isAdded()) return;

        boolean permission = hasLocationPermission();
        boolean deviceOn = permission && isDeviceLocationOn();

        if (permission && deviceOn) {
            locationReady = true;
            binding.locationGate.setVisibility(View.GONE);
            populateMap();
            return;
        }

        locationReady = false;
        clearMap();
        showLocationGate(permission);

        // Ask automatically the first time the screen needs it; after that the button does it.
        if (!permission && !permissionRequestedOnce) {
            requestLocationPermission();
        } else if (permission && !settingsPromptedOnce) {
            settingsPromptedOnce = true;
            requestTurnOnLocation();
        }
    }

    private void showLocationGate(boolean hasPermission) {
        binding.locationGate.setVisibility(View.VISIBLE);
        if (!hasPermission) {
            binding.locationGateTitle.setText(R.string.location_permission_title);
            binding.locationGateMessage.setText(R.string.location_permission_message);
            binding.locationGateButton.setText(isPermissionPermanentlyDenied()
                    ? R.string.location_open_settings : R.string.location_allow);
        } else {
            binding.locationGateTitle.setText(R.string.location_required_title);
            binding.locationGateMessage.setText(R.string.location_required_message);
            binding.locationGateButton.setText(R.string.location_turn_on);
        }
    }

    /** Draws saved places (and the last vet search) - only ever called once location is fully available. */
    @SuppressLint("MissingPermission")
    private void populateMap() {
        if (map == null || mapPopulated) return;
        mapPopulated = true;

        enableMyLocation();
        centerOnCurrentLocation();
        loadSavedLocations();
        if (cachedVetResults != null) {
            drawVetMarkers(cachedVetResults);
        }
        if (!hintShown && binding != null) {
            hintShown = true;
            Snackbar.make(binding.getRoot(), R.string.add_place, Snackbar.LENGTH_LONG).show();
        }
    }

    /** Removes every pin and the blue "my location" dot, so nothing is visible while location is unavailable. */
    @SuppressLint("MissingPermission")
    private void clearMap() {
        if (map == null || !mapPopulated) return;
        mapPopulated = false;
        map.setMyLocationEnabled(false);
        map.clear();
        nearbyVetMarkers.clear();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                              @Nullable Bundle savedInstanceState) {
        binding = FragmentMapBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(requireActivity());

        binding.locationGateButton.setOnClickListener(v -> {
            if (!hasLocationPermission()) {
                if (isPermissionPermanentlyDenied()) {
                    openAppSettings();
                } else {
                    requestLocationPermission();
                }
            } else {
                requestTurnOnLocation();
            }
        });

        binding.locateMeFab.setOnClickListener(v -> centerOnCurrentLocation());
        binding.findVetsButton.setOnClickListener(v -> findNearbyVets());

        loadPetNames();

        SupportMapFragment mapFragment = (SupportMapFragment) getChildFragmentManager()
                .findFragmentById(R.id.googleMap);
        if (mapFragment != null) {
            mapFragment.getMapAsync(this);
        }
    }

    @Override
    public void onMapReady(@NonNull GoogleMap googleMap) {
        map = googleMap;

        // Neutral starting view; the real content is only added once location is available.
        map.moveCamera(CameraUpdateFactory.newLatLngZoom(new LatLng(20, 0), 2));

        map.setOnMapClickListener(this::openAddPlaceDialog);
        map.setOnMarkerClickListener(this::onMarkerClicked);

        applyLocationState();
    }

    @SuppressLint("MissingPermission")
    private void enableMyLocation() {
        // Lint can't see across method boundaries that onMapReady() and the
        // permission-result callback both only call this after confirming
        // ACCESS_FINE_LOCATION is granted - the check below is what actually
        // guards the call, this annotation just quiets the false-positive warning.
        if (map == null || !locationReady) return;
        map.setMyLocationEnabled(true);
    }

    @SuppressLint("MissingPermission")
    private void centerOnCurrentLocation() {
        if (map == null || !locationReady) return;
        fusedLocationClient.getLastLocation().addOnSuccessListener(location -> {
            if (location != null && map != null) {
                map.animateCamera(CameraUpdateFactory.newLatLngZoom(
                        new LatLng(location.getLatitude(), location.getLongitude()), 14));
            }
        });
    }

    // ---------- Saved places ----------

    private void loadSavedLocations() {
        var user = FirebaseRepository.getInstance().getCurrentUser();
        if (user == null) return;

        FirebaseRepository.getInstance().getLocationsForUser(user.getUid(),
                new FirebaseRepository.OnResultListener<List<LocationTag>>() {
                    @Override
                    public void onSuccess(List<LocationTag> result) {
                        if (map == null) return;
                        for (LocationTag location : result) {
                            addMarker(location);
                        }
                    }

                    @Override
                    public void onFailure(Exception e) {
                        if (binding == null) return;
                        Snackbar.make(binding.getRoot(), "Couldn't load places: " + e.getMessage(),
                                Snackbar.LENGTH_LONG).show();
                    }
                });
    }

    private void loadPetNames() {
        var user = FirebaseRepository.getInstance().getCurrentUser();
        if (user == null) return;
        FirebaseRepository.getInstance().getPetsForUser(user.getUid(),
                new FirebaseRepository.OnResultListener<List<Pet>>() {
                    @Override
                    public void onSuccess(List<Pet> result) {
                        for (Pet pet : result) petNamesById.put(pet.getId(), pet.getName());
                    }

                    @Override
                    public void onFailure(Exception e) {
                        // Non-critical - linked-task rows just fall back to a generic label.
                    }
                });
    }

    private void addMarker(LocationTag location) {
        LatLng position = new LatLng(location.getLatitude(), location.getLongitude());
        Marker marker = map.addMarker(new MarkerOptions()
                .position(position)
                .title(location.getName())
                .snippet(location.getType())
                .icon(BitmapDescriptorFactory.defaultMarker(hueForType(location.getType()))));
        if (marker != null) {
            marker.setTag(location);
        }
    }

    private float hueForType(String type) {
        if (type == null) return BitmapDescriptorFactory.HUE_RED;
        switch (type) {
            case "Vet": return BitmapDescriptorFactory.HUE_RED;
            case "Groomer": return BitmapDescriptorFactory.HUE_VIOLET;
            case "Park": return BitmapDescriptorFactory.HUE_GREEN;
            case "Store": return BitmapDescriptorFactory.HUE_ORANGE;
            case "Shelter": return BitmapDescriptorFactory.HUE_AZURE;
            default: return BitmapDescriptorFactory.HUE_RED;
        }
    }

    // ---------- Geotagging <-> tasks link: tap a pin to see what's linked to it ----------

    private boolean onMarkerClicked(Marker marker) {
        Object tag = marker.getTag();

        if (tag instanceof NearbyVetResult) {
            showSaveVetDialog((NearbyVetResult) tag, marker);
            return true;
        }

        if (!(tag instanceof LocationTag)) return false;
        LocationTag location = (LocationTag) tag;

        if (location.getId() == null) {
            // A place saved moments ago in this same session, before any
            // task could possibly be linked to it yet.
            showLinkedTasksDialog(location, marker, new java.util.ArrayList<>());
            return true;
        }

        FirebaseRepository.getInstance().getTasksForLocation(location.getId(),
                new FirebaseRepository.OnResultListener<List<CareTask>>() {
                    @Override
                    public void onSuccess(List<CareTask> tasks) {
                        showLinkedTasksDialog(location, marker, tasks);
                    }

                    @Override
                    public void onFailure(Exception e) {
                        if (binding == null) return;
                        Snackbar.make(binding.getRoot(), "Couldn't load linked tasks: " + e.getMessage(),
                                Snackbar.LENGTH_LONG).show();
                    }
                });
        return true; // we're handling the click (showing our own dialog instead of the default info window)
    }

    private void showLinkedTasksDialog(LocationTag location, Marker marker, List<CareTask> tasks) {
        if (getContext() == null) return;

        String message;
        if (tasks.isEmpty()) {
            message = getString(R.string.location_no_tasks);
        } else {
            StringBuilder builder = new StringBuilder();
            for (CareTask task : tasks) {
                String petName = petNamesById.getOrDefault(task.getPetId(), "a pet");
                builder.append("\u2022 ").append(task.getTitle())
                        .append(" (").append(task.getCategory()).append(") - ").append(petName)
                        .append("\n");
            }
            message = builder.toString().trim();
        }

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(location.getName() + " - " + getString(R.string.location_tasks_header))
                .setMessage(message)
                .setPositiveButton(android.R.string.ok, null)
                .setNeutralButton(R.string.navigate, (dialog, which) ->
                        openNavigation(location.getLatitude(), location.getLongitude(), location.getName()))
                .setNegativeButton(R.string.delete_place, (dialog, which) -> confirmDeletePlace(location, marker))
                .show();
    }

    private void confirmDeletePlace(LocationTag location, Marker marker) {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Delete " + location.getName() + "?")
                .setMessage("This removes the saved place. Any tasks linked to it will keep their note, just without a place to point to.")
                .setPositiveButton(R.string.delete_task, (dialog, which) -> {
                    if (location.getId() == null) {
                        marker.remove(); // never made it to Firestore, just remove the pin
                        return;
                    }
                    FirebaseRepository.getInstance().deleteLocation(location.getId(), new FirebaseRepository.OnCompleteListener() {
                        @Override
                        public void onSuccess() {
                            marker.remove();
                        }

                        @Override
                        public void onFailure(Exception e) {
                            if (binding == null) return;
                            Snackbar.make(binding.getRoot(), "Couldn't delete: " + e.getMessage(),
                                    Snackbar.LENGTH_LONG).show();
                        }
                    });
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    // ---------- Adding a place ----------

    private void openAddPlaceDialog(LatLng latLng) {
        openAddPlaceDialog(latLng, "");
    }

    private void openAddPlaceDialog(LatLng latLng, String prefillName) {
        View view = LayoutInflater.from(getContext()).inflate(R.layout.dialog_add_place, null);
        TextInputEditText nameInput = view.findViewById(R.id.placeNameInput);
        AutoCompleteTextView typeDropdown = view.findViewById(R.id.placeTypeDropdown);

        if (!TextUtils.isEmpty(prefillName)) {
            nameInput.setText(prefillName);
        }

        String[] types = {"Vet", "Groomer", "Park", "Store", "Shelter"};
        typeDropdown.setAdapter(new ArrayAdapter<>(requireContext(),
                android.R.layout.simple_list_item_1, types));

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.map_title)
                .setView(view)
                .setPositiveButton(R.string.save_place, (dialog, which) -> {
                    String name = nameInput.getText() != null ? nameInput.getText().toString().trim() : "";
                    String type = typeDropdown.getText() != null ? typeDropdown.getText().toString().trim() : "";
                    if (TextUtils.isEmpty(name)) return;
                    savePlace(name, type, latLng);
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void savePlace(String name, String type, LatLng latLng) {
        var user = FirebaseRepository.getInstance().getCurrentUser();
        if (user == null) return;

        LocationTag location = new LocationTag(user.getUid(), name, type, latLng.latitude, latLng.longitude);
        FirebaseRepository.getInstance().saveLocation(location, new FirebaseRepository.OnCompleteListener() {
            @Override
            public void onSuccess() {
                if (map == null) return;
                addMarker(location);
            }

            @Override
            public void onFailure(Exception e) {
                if (binding == null) return;
                Snackbar.make(binding.getRoot(), "Couldn't save place: " + e.getMessage(),
                        Snackbar.LENGTH_LONG).show();
            }
        });
    }

    // ---------- Find nearby vets ----------

    /** A veterinary clinic found via the search, not yet saved by the user -
     *  kept distinct from LocationTag (which is only for places the user has
     *  actually saved) so tapping one offers "save" instead of the saved-place
     *  dialog (linked tasks, delete, etc). */
    private static class NearbyVetResult {
        final String name;
        final double lat;
        final double lon;
        NearbyVetResult(String name, double lat, double lon) {
            this.name = name;
            this.lat = lat;
            this.lon = lon;
        }
    }

    private static final String TAG = "PetCareVets";

    /** Marker message for "we couldn't work out where the user is", so the
     *  failure can be reported as a location problem, not a network one. */
    private static final String NO_LOCATION = "no location";

    /** Public Overpass servers (OpenStreetMap data). Any one of them can be
     *  overloaded or rate-limiting at a given moment, so they're tried in
     *  turn instead of relying on a single instance. */
    private static final String[] OVERPASS_ENDPOINTS = {
            "https://overpass-api.de/api/interpreter",
            "https://overpass.kumi.systems/api/interpreter",
            "https://overpass.private.coffee/api/interpreter"
    };

    /** Overpass asks clients to identify themselves; anonymous default
     *  user-agents are the first thing it throttles or rejects. */
    private static final String USER_AGENT = "PetCareApp/1.0 (student coursework project; Android)";

    /** Search radius in metres - tries close by first, then widens once if nothing turns up. */
    private static final int[] SEARCH_RADII_METRES = {5000, 15000};

    /** Set once a search is in flight, cleared in onVetsSearchComplete, so
     *  the loading UI is only ever turned on/off from a single place. */
    private boolean vetSearchInProgress = false;

    /** Cache of the last successful search, kept at the class (static)
     *  level rather than as an instance field, so it survives the
     *  MapFragment/GoogleMap instance being torn down and recreated when
     *  the user navigates away to another tab and back - the pins stay on
     *  the map without needing to tap "Find nearby vets" again, and only
     *  go away when the app process itself is killed. */
    private static List<NearbyVetResult> cachedVetResults = null;

    private void setVetsLoading(boolean loading) {
        if (binding == null) return;
        vetSearchInProgress = loading;
        binding.vetsLoadingCard.setVisibility(loading ? View.VISIBLE : View.GONE);
        binding.findVetsButton.setEnabled(!loading);
        binding.findVetsButton.setAlpha(loading ? 0.6f : 1f);
    }

    @SuppressLint("MissingPermission")
    private void findNearbyVets() {
        if (map == null || vetSearchInProgress || !locationReady) return;

        setVetsLoading(true);

        // getLastLocation() alone is unreliable - it returns null whenever the
        // device hasn't cached a fix recently (after a reboot, on emulators, when
        // no other app has asked for location), which is what made the search
        // fail with no obvious reason. So: ask for a fresh fix first, then fall
        // back to the last known one, then to wherever the map is pointing.
        CancellationTokenSource cancellation = new CancellationTokenSource();
        mainHandler.postDelayed(cancellation::cancel, 10000); // don't wait forever for a fix

        fusedLocationClient.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, cancellation.getToken())
                .addOnSuccessListener(location -> {
                    if (location != null) {
                        searchVetsNear(location.getLatitude(), location.getLongitude());
                    } else {
                        useLastKnownLocationOrMapCenter();
                    }
                })
                .addOnFailureListener(e -> useLastKnownLocationOrMapCenter());
    }

    @SuppressLint("MissingPermission")
    private void useLastKnownLocationOrMapCenter() {
        if (binding == null) return;
        fusedLocationClient.getLastLocation()
                .addOnSuccessListener(location -> {
                    if (location != null) {
                        searchVetsNear(location.getLatitude(), location.getLongitude());
                    } else {
                        searchNearMapCenterOrFail();
                    }
                })
                .addOnFailureListener(e -> searchNearMapCenterOrFail());
    }

    private void searchNearMapCenterOrFail() {
        // If the user has already panned/zoomed the map to a real area, search there.
        if (map != null && map.getCameraPosition().zoom >= 10) {
            LatLng center = map.getCameraPosition().target;
            searchVetsNear(center.latitude, center.longitude);
        } else {
            onVetsSearchComplete(new java.util.ArrayList<>(), new Exception(NO_LOCATION), false);
        }
    }

    /** Result of one full search attempt (all servers, all radii). */
    private static class VetSearchOutcome {
        final List<NearbyVetResult> vets;
        final Exception failure;   // null when at least one server answered properly
        final boolean serviceBusy; // true when the servers were rate-limiting/overloaded
        VetSearchOutcome(List<NearbyVetResult> vets, Exception failure, boolean serviceBusy) {
            this.vets = vets;
            this.failure = failure;
            this.serviceBusy = serviceBusy;
        }
    }

    /** Runs the OpenStreetMap search on a background thread, then reports on the main thread. */
    private void searchVetsNear(double lat, double lon) {
        if (binding == null) return;

        networkExecutor.execute(() -> {
            VetSearchOutcome outcome = null;
            for (int radius : SEARCH_RADII_METRES) {
                outcome = queryOverpass(lat, lon, radius);
                if (outcome.failure != null || !outcome.vets.isEmpty()) break; // error, or found some
            }
            VetSearchOutcome finalOutcome = outcome;
            mainHandler.post(() -> onVetsSearchComplete(finalOutcome.vets, finalOutcome.failure,
                    finalOutcome.serviceBusy));
        });
    }

    /** Asks Overpass for every veterinary clinic within radiusMetres. Matches
     *  nodes AND ways/relations (many clinics are mapped as building outlines,
     *  which the old node-only query silently missed). Goes through the server
     *  list twice, pausing briefly in between, before giving up. */
    private VetSearchOutcome queryOverpass(double lat, double lon, int radiusMetres) {
        String query = "[out:json][timeout:25];nwr[\"amenity\"=\"veterinary\"](around:" + radiusMetres + ","
                + lat + "," + lon + ");out tags center 60;";

        Exception lastFailure = null;
        boolean sawBusy = false;

        for (int round = 0; round < 2; round++) {
            for (String endpoint : OVERPASS_ENDPOINTS) {
                java.net.HttpURLConnection connection = null;
                try {
                    connection = (java.net.HttpURLConnection) new java.net.URL(endpoint).openConnection();
                    connection.setRequestMethod("POST");
                    connection.setRequestProperty("User-Agent", USER_AGENT);
                    connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                    connection.setConnectTimeout(12000);
                    connection.setReadTimeout(30000);
                    connection.setDoOutput(true);
                    try (java.io.OutputStream out = connection.getOutputStream()) {
                        out.write(("data=" + java.net.URLEncoder.encode(query, "UTF-8")).getBytes("UTF-8"));
                    }

                    int status = connection.getResponseCode();
                    if (status == 200) {
                        return new VetSearchOutcome(parseVets(connection.getInputStream()), null, false);
                    }
                    if (status == 429 || status >= 500) sawBusy = true;
                    android.util.Log.w(TAG, endpoint + " answered HTTP " + status);
                    lastFailure = new java.io.IOException("HTTP " + status);
                } catch (Exception e) {
                    android.util.Log.w(TAG, endpoint + " failed: " + e);
                    lastFailure = e;
                } finally {
                    if (connection != null) connection.disconnect();
                }
            }
            if (round == 0) {
                try {
                    Thread.sleep(1200);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        return new VetSearchOutcome(new java.util.ArrayList<>(), lastFailure, sawBusy);
    }

    private List<NearbyVetResult> parseVets(java.io.InputStream in) throws Exception {
        java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
        try (java.io.InputStream stream = in) {
            byte[] chunk = new byte[4096];
            int read;
            while ((read = stream.read(chunk)) != -1) {
                buffer.write(chunk, 0, read);
            }
        }
        org.json.JSONArray elements = new org.json.JSONObject(buffer.toString("UTF-8")).getJSONArray("elements");

        List<NearbyVetResult> results = new java.util.ArrayList<>();
        for (int i = 0; i < elements.length(); i++) {
            org.json.JSONObject element = elements.getJSONObject(i);

            // Nodes carry lat/lon directly; ways and relations carry a "center" instead.
            double lat;
            double lon;
            if (element.has("lat") && element.has("lon")) {
                lat = element.getDouble("lat");
                lon = element.getDouble("lon");
            } else if (element.has("center")) {
                org.json.JSONObject center = element.getJSONObject("center");
                lat = center.getDouble("lat");
                lon = center.getDouble("lon");
            } else {
                continue;
            }

            org.json.JSONObject tags = element.optJSONObject("tags");
            String name = tags != null && tags.has("name") ? tags.getString("name") : "Veterinary clinic";
            results.add(new NearbyVetResult(name, lat, lon));
        }
        return results;
    }

    private void onVetsSearchComplete(List<NearbyVetResult> results, @Nullable Exception failure,
                                       boolean rateLimited) {
        if (binding == null) return;
        setVetsLoading(false);

        if (rateLimited) {
            Snackbar.make(binding.getRoot(), R.string.vets_search_busy_failed, Snackbar.LENGTH_LONG).show();
            return;
        }

        if (failure != null) {
            boolean locationProblem = NO_LOCATION.equals(failure.getMessage());
            Snackbar.make(binding.getRoot(),
                    locationProblem ? R.string.vets_location_unavailable : R.string.vets_search_failed,
                    Snackbar.LENGTH_LONG).show();
            return;
        }

        for (Marker marker : nearbyVetMarkers) marker.remove();
        nearbyVetMarkers.clear();

        if (results.isEmpty()) {
            Snackbar.make(binding.getRoot(), R.string.no_vets_found, Snackbar.LENGTH_LONG).show();
            cachedVetResults = null;
            return;
        }

        cachedVetResults = results;
        drawVetMarkers(results);
    }

    /** Draws (or redraws, e.g. after returning to this tab) pins for a set
     *  of vet results without touching network/loading state. */
    private void drawVetMarkers(List<NearbyVetResult> results) {
        if (map == null) return;
        for (Marker marker : nearbyVetMarkers) marker.remove();
        nearbyVetMarkers.clear();

        for (NearbyVetResult result : results) {
            Marker marker = map.addMarker(new MarkerOptions()
                    .position(new LatLng(result.lat, result.lon))
                    .title(result.name)
                    .snippet(getString(R.string.save_this_vet))
                    .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_MAGENTA)));
            if (marker != null) {
                marker.setTag(result);
                nearbyVetMarkers.add(marker);
            }
        }
    }

    private void showSaveVetDialog(NearbyVetResult vet, Marker marker) {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(vet.name)
                .setMessage(R.string.save_this_vet)
                .setPositiveButton(R.string.save_place, (dialog, which) -> {
                    savePlace(vet.name, "Vet", new LatLng(vet.lat, vet.lon));
                    nearbyVetMarkers.remove(marker);
                    marker.remove();
                })
                .setNeutralButton(R.string.navigate, (dialog, which) -> openNavigation(vet.lat, vet.lon, vet.name))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /** Hands the pin off to whatever maps app is actually on the device,
     *  rather than drawing directions inside this app. Prefers Google Maps
     *  (turn-by-turn via google.navigation:) and falls back to a plain
     *  geo: link for any other maps app if Google Maps isn't installed. */
    private void openNavigation(double lat, double lon, String label) {
        Intent googleMapsIntent = new Intent(Intent.ACTION_VIEW,
                Uri.parse("google.navigation:q=" + lat + "," + lon));
        googleMapsIntent.setPackage("com.google.android.apps.maps");
        if (googleMapsIntent.resolveActivity(requireContext().getPackageManager()) != null) {
            startActivity(googleMapsIntent);
            return;
        }

        Intent geoIntent = new Intent(Intent.ACTION_VIEW,
                Uri.parse("geo:" + lat + "," + lon + "?q=" + lat + "," + lon + "(" + Uri.encode(label) + ")"));
        if (geoIntent.resolveActivity(requireContext().getPackageManager()) != null) {
            startActivity(geoIntent);
        } else if (binding != null) {
            Snackbar.make(binding.getRoot(), R.string.no_maps_app_found, Snackbar.LENGTH_LONG).show();
        }
    }

    @Override
    public void onStart() {
        super.onStart();
        ContextCompat.registerReceiver(requireContext(), locationSwitchReceiver,
                new IntentFilter(LocationManager.PROVIDERS_CHANGED_ACTION), ContextCompat.RECEIVER_NOT_EXPORTED);
    }

    @Override
    public void onResume() {
        super.onResume();
        // The person may have changed permission/location from Settings or the notification shade.
        applyLocationState();
    }

    @Override
    public void onStop() {
        super.onStop();
        requireContext().unregisterReceiver(locationSwitchReceiver);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
        map = null;
        mapPopulated = false;
        locationReady = false;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        networkExecutor.shutdown(); // lets an in-flight search finish, accepts no new ones
    }
}
