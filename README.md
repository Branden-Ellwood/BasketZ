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
