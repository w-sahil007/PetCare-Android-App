# PetCare

A native Android app for managing everything about your pets in one place: profiles, daily care tasks, expenses and the places that matter to them.

Built for the CET343 Android Mobile Development module (University of Sunderland, ISMT Chitwan).

## Features
- **Accounts:** register, log in and reset a forgotten password (Firebase Authentication)
- **Pet profiles:** species, breed, age, weight, diet, allergies, vaccination history, favourite toys, notes and up to 4 photos per pet
- **Care checklist:** add, edit and tick off care tasks, with pending tasks shown on the home screen
- **Delegating:** hand a task, or the whole checklist, to someone else by text message, with the details filled in
- **Expenses:** record pet costs by category and see the spending split in a custom donut chart
- **Map geotagging:** tag useful places (for example vet or park) by tapping the map (Google Maps)
- **Profile:** user profile with avatar

## Tech
| Area | Choice |
|------|--------|
| Language | Java 11 |
| Min / target SDK | 24 / 34 |
| UI | Material Design, ViewBinding, single-activity app with Navigation component and Fragments, ViewPager2 |
| Backend | Firebase Authentication and Cloud Firestore |
| Maps | Google Maps SDK and Fused Location Provider |
| Images | Compressed and stored as Base64 on the Firestore document, which keeps the app on Firebase's free plan (no Storage needed) |

The code is organised into `data` (Firebase access in one repository class), `models`, `ui` (one package per screen) and `util`.

## Run it
1. Open the project in Android Studio and let Gradle sync.
2. Create a Firebase project, enable **Email/Password** sign-in and **Firestore**, and put your `google-services.json` in `app/`.
3. Create `secrets.properties` in the project root:
   ```
   FIREBASE_API_KEY=your_firebase_web_api_key
   MAPS_API_KEY=your_google_maps_key
   ```
4. Run on an emulator or a device.

`google-services.json`, `secrets.properties`, keystores and `local.properties` are git-ignored, so no credentials are in this repository.
