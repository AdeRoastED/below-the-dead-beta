# Below the Dead · Android project (v69.13)

Adeba Studio · package `com.adebastudio.belowthedead` · version name `69.13` · version code `1` · target SDK 36 · min SDK 24

A native Android shell around the finished **Season 1 player build** (chapters 1–4 open, 5–8 COMING SOON). The game files are in `app/src/main/assets/` (fonts bundled). QA tools and simulated purchases are not in the player build.

## 1. GitHub (private repository)
Upload the contents of this folder to the repository's main page (the `.github` folder included). Branch: `main`.

## 2. Signing key (once, already done if you have the 4 secrets)
Actions → **Create signing key (run ONCE)** → Run workflow → download **btd-signing-key** → keep `btd-upload.jks` safe offline → create 4 **Repository secrets** (Settings → Secrets and variables → Actions → *Repository secrets*, not Variables, not Environment secrets):
`BTD_KEYSTORE_BASE64`, `BTD_KEYSTORE_PASSWORD`, `BTD_KEY_ALIAS`, `BTD_KEY_PASSWORD`.
Never run that workflow again once you have uploaded to Google Play: the key must stay the same forever.

## 3. Build
Actions → **Build Below the Dead (Android)** → Run workflow. Download **BelowTheDead-69.13-android**:
- `BelowTheDead-69.13-debug.apk` · for your own phone
- `BelowTheDead-69.13-release.apk` · signed, same as Play will install
- `BelowTheDead-69.13-release.aab` · **upload this to Google Play**

The run is **red (failed)** if the key is missing/wrong or any release check fails; the message says exactly what. The log shows: package, version, target SDK 36, "Release is NOT debuggable", APK and AAB signatures, the upload-key SHA-256, bundletool validation and the 16 KB check.

## 4. Ads (Google AdMob) · currently Google's TEST ads
- Rewarded ads use the game's existing offers only: revive, double blood, free blood (3/day), +3 food (2/day), extra meal, daily double. The reward is given only when Google reports the ad was watched. No ad available / offline / closed early: a message, no reward, the game carries on.
- Interstitial: only after a **won** campaign or defence stage, never before chapter 1 is finished, at most every 4th win, at least 6 minutes apart, never within 3 minutes of a rewarded ad. Change in `maybeInterstitial()` in the game.
- Consent: Google's UMP form appears where the law requires it (EEA/UK/CH). Settings → **Ad privacy choices** appears when Google requires it.
- **Paid items stay off** (QA only). Real purchases need Google Play Billing first.
- **To use real ads** (after your AdMob account is approved): replace the TEST app id in `AndroidManifest.xml` and the two TEST ad unit ids at the top of `MainActivity.java`, create the GDPR message in AdMob → Privacy & messaging, raise `versionCode`, rebuild. Never click your own real ads.

## 5. Play Console declarations for this build
- **Contains ads: Yes.** **Advertising ID: Yes** (used by the AdMob SDK, purpose: advertising/analytics).
- **Data safety** (from the AdMob SDK): device or other IDs; approximate location; app interactions/diagnostics; collected and shared with Google for advertising, encrypted in transit; users can't delete via the app (they reset the advertising ID). Nothing else is collected.
- **Privacy policy URL:** https://aderoasted.github.io/below-the-dead-beta/privacy.html (needs GitHub Pages on), same text as in Settings → Privacy Policy.
- Target audience: not children (13+).

## 6. Releasing a new chapter later
The app has no server date, so a chapter opens **with an app update**: in the game source set `RELEASE.open` (in `index.html`), e.g. `open: [4]` opens chapter 5, `[4, 5]` opens 5 and 6. Rebuild the player build, replace `app/src/main/assets/`, raise `versionCode`, push, upload the new AAB. Saved progress is never touched; players see "NEW CHAPTER!".

## 7. Updates and saved progress
The game always runs from the same internal address, so saved progress stays across updates. After every install/update the app clears the WebView's file cache (not the saves), so no old game file survives. Android backup is on (the progress can come back on a new phone); the privacy policy says so.

## 8. Before sending to testers (on a real phone)
Fresh install; update over the previous version (progress must stay); back button in level/menu/main menu; Home and return; phone call during a level; rewarded ad (watch, close early, aeroplane mode); interstitial after 4 wins (chapter 1 finished); picture save, video save/share, save-code copy and paste, bug report copy/save; offline play; consent form if you test from the EU (VPN).
