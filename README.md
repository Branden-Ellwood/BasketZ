# BasketZ (Android)

Compare grocery prices across stores, by pack size and quantity, and share store prices with friends.

## Build the APK on GitHub (no Android Studio needed)

1. Push this folder to a GitHub repository (the `.github` folder included).
2. Open the repo's **Actions** tab. The "Build APK" run starts by itself (about 3 to 5 minutes).
3. Open the finished run, scroll to **Artifacts**, download `basket-compare-apk`, and unzip it.
4. Send `app-debug.apk` to your phone, tap it, and allow installs from this source when asked.

Or build it in Android Studio: open this folder, let it sync, then Build > Build APK(s).

## Notes

- The app lives in `app/src/main/assets/index.html`. Prices are saved inside the app on the phone.
- Every build is signed with the key in `app/debug.keystore`, so a newer APK installs over an older one and keeps your saved prices. This is a debug key, so keep the repository private.
- Sharing: in the app, Share > Send prices makes a message you can send on WhatsApp. A friend can paste it in, or share it to BasketZ straight from WhatsApp, and sees a preview before anything changes.

## Live sync

The Share tab can create a price circle: a secret code you give to friends. Everyone with the code sees each other's price updates within seconds. Data lives in a small Supabase project (`supabase/migrations`); the tables are locked and reached only through four functions. Notes: free Supabase projects pause after about a week of no use, deleted prices are not synced, and anyone with the code can add prices, so share it only with people you trust.

## Bundles

The Bundles tab compares a multi-buy deal (items for one price at one store) with buying the same items one by one at that store, and with the cheapest store for each item. Bundles stay on your phone and are not part of live sync or price messages.

## Updating

Every push to main builds the APK and publishes it as a GitHub release (tag `build-<versionCode>`). In the app, Manage > App updates > Check for updates downloads the newest release and opens the Android installer. Bump `versionCode` in `app/build.gradle` for each release. The first install of an updater-enabled version must be done by hand.
