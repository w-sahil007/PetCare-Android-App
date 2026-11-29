package com.petcare.app;

import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.splashscreen.SplashScreen;
import androidx.fragment.app.FragmentManager;
import androidx.navigation.NavController;
import androidx.navigation.NavOptions;
import androidx.navigation.fragment.NavHostFragment;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.petcare.app.data.FirebaseRepository;
import com.petcare.app.ui.add.AddSheetFragment;
import com.petcare.app.util.ImageUtils;
import com.petcare.app.util.UserAvatarStore;

/**
 * Single Activity that hosts every screen as a Fragment. Home, Tasks, Map
 * and Expenses are four sibling top-level destinations switched between
 * manually (not via NavigationUI.setupWithNavController) so the middle "+"
 * item can be intercepted and shown as a bottom sheet instead of being
 * treated as a real destination. Profile lives behind a toolbar icon at
 * top-right rather than in the bottom nav, so it behaves like a normal
 * sub-screen (back arrow, no tab highlight).
 */
public class MainActivity extends AppCompatActivity {

    private NavController navController;
    private BottomNavigationView bottomNav;
    private MaterialToolbar toolbar;
    private de.hdodenhof.circleimageview.CircleImageView toolbarAvatarView;
    private boolean avatarPrimedThisSession = false;

    // Bottom-bar state. The floating bar and the 92dp gap reserved for it above the
    // content are only wanted on real app screens with the keyboard closed - on the
    // login/register screens (no bar) and while typing, that gap was just dead space
    // that pushed buttons behind the keyboard.
    private boolean onAuthScreen = false;
    private boolean keyboardVisible = false;
    private android.view.View bottomNavCardRef;
    private android.view.View fabAddRef;
    private android.view.View navHostRef;

    private final UserAvatarStore.Listener avatarListener = this::applyAvatarToToolbar;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        SplashScreen.installSplashScreen(this);

        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        // The toolbar always says "PetCare" - it doesn't track the current
        // screen name, that's what the bottom nav's own selected state is for.
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayShowTitleEnabled(true);
            getSupportActionBar().setTitle(R.string.app_name);
        }

        bottomNav = findViewById(R.id.bottom_nav);
        // The plum rounded card that visually contains the bottom nav bar
        // is a sibling of bottom_nav, not an ancestor of just its content -
        // hiding bottomNav alone (below) still left this empty card shell
        // visible on the login/register screens. Hide the card itself too.
        android.view.View bottomNavCard = findViewById(R.id.bottomNavCard);
        bottomNavCardRef = bottomNavCard;
        navHostRef = findViewById(R.id.nav_host_fragment);

        // Gold "+" button sitting inside the plum bar (see activity_main.xml)
        // - sits over the now-invisible addAction menu item and opens the
        // same bottom sheet.
        com.google.android.material.floatingactionbutton.FloatingActionButton fabAdd = findViewById(R.id.fabAdd);
        fabAddRef = fabAdd;
        fabAdd.setOnClickListener(v -> new AddSheetFragment().show(getSupportFragmentManager(), "add_sheet"));
        watchKeyboard();

        FragmentManager fm = getSupportFragmentManager();
        NavHostFragment navHostFragment = (NavHostFragment) fm.findFragmentById(R.id.nav_host_fragment);
        navController = navHostFragment.getNavController();

        // Confirm before actually exiting the app. NavController already
        // handles "back" perfectly well for going up between screens (task
        // details -> tasks list, pet profile -> home, etc) via its own
        // dispatcher - this callback only needs to step in for the very
        // last back press, the one that would otherwise close the app with
        // no destinations left to pop.
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                int currentId = navController.getCurrentDestination() != null
                        ? navController.getCurrentDestination().getId() : 0;
                // These are exactly the four bottom-nav tabs - i.e. there's
                // nowhere further "back" to go within the app from here.
                // (Checking back-stack-entry count instead is unreliable
                // here: every tab switch does setPopUpTo(nav_graph, false),
                // so the graph's own root entry is always sitting behind
                // whichever tab is showing, making a plain "is there a
                // previous entry" check true even on a top-level tab.)
                boolean onTopLevelTab = currentId == R.id.homeFragment
                        || currentId == R.id.tasksFragment
                        || currentId == R.id.mapFragment
                        || currentId == R.id.expensesHubFragment;

                if (!onTopLevelTab && navController.navigateUp()) {
                    return;
                }

                new com.google.android.material.dialog.MaterialAlertDialogBuilder(MainActivity.this)
                        .setTitle(R.string.exit_app_title)
                        .setMessage(R.string.exit_app_message)
                        .setPositiveButton(R.string.exit_app_confirm, (dialog, which) -> finish())
                        .setNegativeButton(R.string.cancel, null)
                        .show();
            }
        });

        bottomNav.setOnItemSelectedListener(item -> {
            int id = item.getItemId();
            if (id == R.id.addAction) {
                new AddSheetFragment().show(getSupportFragmentManager(), "add_sheet");
                return false; // don't change which tab looks selected
            }
            if (navController.getCurrentDestination() != null
                    && navController.getCurrentDestination().getId() == id) {
                return true; // already there
            }
            NavOptions options = new NavOptions.Builder()
                    .setLaunchSingleTop(true)
                    .setPopUpTo(R.id.nav_graph, false)
                    .build();
            navController.navigate(id, null, options);
            return true;
        });

        // Show a back arrow on any screen that isn't one of the four bottom
        // tabs (petProfileFragment, profileFragment) and hide it on the tabs
        // themselves; hide the bottom nav entirely on login/register.
        navController.addOnDestinationChangedListener((controller, destination, arguments) -> {
            boolean isAuthScreen = destination.getId() == R.id.loginFragment
                    || destination.getId() == R.id.registerFragment
                    || destination.getId() == R.id.forgotPasswordFragment;
            boolean isBottomTab = destination.getId() == R.id.homeFragment
                    || destination.getId() == R.id.tasksFragment
                    || destination.getId() == R.id.mapFragment
                    || destination.getId() == R.id.expensesHubFragment;

            onAuthScreen = isAuthScreen;
            updateBottomChrome();

            // Reset so a different account logging in on this same activity
            // instance gets its own avatar primed, not the previous user's.
            if (isAuthScreen) {
                avatarPrimedThisSession = false;
            }

            if (getSupportActionBar() != null) {
                getSupportActionBar().setDisplayHomeAsUpEnabled(!isAuthScreen && !isBottomTab);
            }

            if (isBottomTab && bottomNav.getMenu().findItem(destination.getId()) != null) {
                bottomNav.getMenu().findItem(destination.getId()).setChecked(true);
            }

            // Prime the toolbar avatar once per session the first time we
            // land on a real (non-auth) screen, so a photo saved in an
            // earlier session still shows up without needing a fresh save.
            if (!isAuthScreen && !avatarPrimedThisSession) {
                avatarPrimedThisSession = true;
                primeAvatarFromProfile();
            }

            invalidateOptionsMenu(); // hide the profile icon on login/register
        });

        UserAvatarStore.addListener(avatarListener);

        // If the user is already logged in from a previous session, skip straight to Home.
        if (FirebaseRepository.getInstance().getCurrentUser() != null) {
            navController.navigate(R.id.action_login_to_home);
        }
    }

    /** Detects the on-screen keyboard by how much of the window it covers (works on every
     *  Android version, unlike the IME insets API on older ones). */
    private void watchKeyboard() {
        final android.view.View root = findViewById(R.id.mainRoot);
        root.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            android.graphics.Rect visible = new android.graphics.Rect();
            root.getWindowVisibleDisplayFrame(visible);
            int screenHeight = root.getRootView().getHeight();
            int covered = screenHeight - visible.bottom;
            boolean nowVisible = covered > screenHeight * 0.15f;
            if (nowVisible != keyboardVisible) {
                keyboardVisible = nowVisible;
                updateBottomChrome();
            }
        });
    }

    /** Shows the floating bottom bar only on app screens with the keyboard closed, and gives
     *  the content the space back whenever the bar is hidden. */
    private void updateBottomChrome() {
        if (bottomNav == null || navHostRef == null) return;
        boolean showBar = !onAuthScreen && !keyboardVisible;
        int visibility = showBar ? android.view.View.VISIBLE : android.view.View.GONE;
        bottomNav.setVisibility(visibility);
        bottomNavCardRef.setVisibility(visibility);
        fabAddRef.setVisibility(visibility);

        androidx.coordinatorlayout.widget.CoordinatorLayout.LayoutParams lp =
                (androidx.coordinatorlayout.widget.CoordinatorLayout.LayoutParams) navHostRef.getLayoutParams();
        int wanted = showBar ? Math.round(92 * getResources().getDisplayMetrics().density) : 0;
        if (lp.bottomMargin != wanted) {
            lp.bottomMargin = wanted;
            navHostRef.setLayoutParams(lp);
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.top_menu, menu);
        MenuItem profileItem = menu.findItem(R.id.profileAction);
        if (profileItem != null && profileItem.getActionView() != null) {
            toolbarAvatarView = profileItem.getActionView().findViewById(R.id.toolbarAvatar);
            toolbarAvatarView.setOnClickListener(v -> navController.navigate(R.id.profileFragment));
            applyAvatarToToolbar(UserAvatarStore.get());
        }
        return true;
    }

    /** Renders whichever photo is currently in UserAvatarStore (or the
     *  default person icon if there isn't one) into the toolbar's avatar -
     *  called on menu creation and whenever the store's listener fires, so
     *  a photo saved on the Profile screen shows up here right away. */
    private void applyAvatarToToolbar(String base64Photo) {
        if (toolbarAvatarView == null) return;
        if (base64Photo != null) {
            toolbarAvatarView.setImageBitmap(ImageUtils.base64ToBitmap(base64Photo));
        } else {
            toolbarAvatarView.setImageResource(R.drawable.ic_person);
        }
    }

    private void primeAvatarFromProfile() {
        var user = FirebaseRepository.getInstance().getCurrentUser();
        if (user == null) return;
        FirebaseRepository.getInstance().getUserProfile(user.getUid(),
                new FirebaseRepository.OnResultListener<java.util.Map<String, Object>>() {
                    @Override
                    public void onSuccess(java.util.Map<String, Object> profile) {
                        Object photo = profile.get("photoBase64");
                        if (photo instanceof String) {
                            UserAvatarStore.set((String) photo);
                        }
                    }

                    @Override
                    public void onFailure(Exception e) {
                        // Not worth surfacing - the toolbar just keeps the default icon.
                    }
                });
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        int currentDestId = navController.getCurrentDestination() != null
                ? navController.getCurrentDestination().getId() : 0;
        boolean isAuthScreen = currentDestId == R.id.loginFragment
                || currentDestId == R.id.registerFragment
                || currentDestId == R.id.forgotPasswordFragment;
        MenuItem profileItem = menu.findItem(R.id.profileAction);
        if (profileItem != null) profileItem.setVisible(!isAuthScreen);
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(@androidx.annotation.NonNull MenuItem item) {
        if (item.getItemId() == R.id.profileAction) {
            navController.navigate(R.id.profileFragment);
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public boolean onSupportNavigateUp() {
        return navController.navigateUp() || super.onSupportNavigateUp();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        UserAvatarStore.removeListener(avatarListener);
    }
}
