# BasketZ (Android)

Compare grocery prices across stores, by pack size and quantity, and share store prices with friends.

## Build the APK on GitHub (no Android Studio needed)

1. Push this folder to a GitHub repository (the `.github` folder included).
2. Open the repo's **Actions** tab. The "Build APK" run starts by itself (about 3 to 5 minutes).
3. Open the finished run, scroll to **Artifacts**, download `basket-compare-apk`, and unzip it.
4. Send `app-debug.apk` to your phone, tap it, and allow installs from this source when asked.

Or build it in Android Studio: open this folder, let it sync, then Build > Build APK(s).

## iPhone and iPad

There is no App Store version (that needs a paid Apple account). BasketZ runs as an installable web app instead:

1. Once, in the repository on GitHub: **Settings > Pages > Source: GitHub Actions**. After the next push to `main` the site is at `https://branden-ellwood.github.io/BasketZ/`.
2. On the iPhone, open that address in **Safari**, tap Share, then **Add to Home Screen**.
3. Open BasketZ from the new icon. It works offline.

The installed app keeps its own saved prices, separate from Safari, so install it before entering prices. Use Share > Send prices to move prices between phones. To update, open Items and stores, then About and updates, then Check for updates.

## Updating

- Open the **Items and stores** tab, then **About and updates**, then **Check for updates**. Most updates change only the app page: they download, are checked against a fingerprint, and apply on the next load with no installer. Your prices are left alone and a backup is kept first.
- If an update needs a new APK (the Android part changed), the app downloads it and opens Android's installer. Android asks once to allow installs from BasketZ.
- Once changes reach `main`, each version is published as its own release (v1.4, v1.5 ...) with `BasketZ.apk`, `index.html`, `version.json` and the changelog. **Use built-in version** returns to the page inside your installed APK.
- To publish an update: edit `app/src/main/assets/index.html`, raise `versionName` and `versionCode` in `app/build.gradle`, add a section to `CHANGELOG.md`, and push to main. If the Android code or permissions changed, set `min-apk-code.txt` to the new `versionCode`.
- Updates are checked against a SHA-256 fingerprint published in the same release. That catches damaged downloads but not a compromised GitHub account, so protect your GitHub login with two-step verification.

## Notes

- The app lives in `app/src/main/assets/index.html`. Prices are saved inside the app on the phone.
- Every build is signed with the key in `app/debug.keystore`, so a newer APK installs over an older one and keeps your saved prices. This is a debug key, so keep the repository private.
- Sharing: in the app, Share > Send prices makes a message you can send on WhatsApp. A friend can paste it in, or share it to BasketZ straight from WhatsApp, and sees a preview before anything changes.

## Live sync

The Share tab can create a price circle: a secret code you give to friends. Everyone with the code sees each other's price updates within seconds. Data lives in a small Supabase project (`supabase/migrations`); the tables are locked and reached only through four functions. Notes: free Supabase projects pause after about a week of no use, deleted prices are not synced, and anyone with the code can add prices, so share it only with people you trust.
