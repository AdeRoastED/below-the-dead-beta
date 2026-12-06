# Below the Dead · Android project (v69.3)

Adeba Studio · package `com.adebastudio.belowthedead` · version name `69.3` · version code `1` · target SDK 36 · min SDK 24

This is a native Android shell around the finished **Season 1 player build v69.3** (chapters 1–4 open, 5–8 COMING SOON, food fix included). The game files are copied unchanged into `app/src/main/assets/`. Nothing in the game (gameplay, difficulty, art, progression, translations, humour) was touched. QA tools and simulated purchases are not in the player build, so they are off.

## 1. Put it on GitHub (new PRIVATE repository)
1. Create a new repository, e.g. `below-the-dead-android`, set to **Private**. Do not reuse the Noise Smuggler repo.
2. Upload the **contents** of this folder (including the hidden `.github` folder: on Mac press Cmd+Shift+. to show it). The GitHub website accepts at most 100 files per upload, and this project has about 250 files, so either use **GitHub Desktop** (free, easiest) or upload in a few batches (the `app/src/main/assets/sprites` folder is the big one).
3. Branch name must be `main`.

## 2. One-time: create the signing key for this game
Google Play needs every upload signed with a key. This game gets its own key, separate from Noise Smuggler.
1. GitHub → **Actions** → **Create signing key (run ONCE)** → **Run workflow**.
2. When it is green, open the run, download the artifact **btd-signing-key** (a zip with two files).
3. Keep `btd-upload.jks` somewhere safe and private (cloud drive + USB). Never put it in the repo or send it to anyone.
4. Open `btd-signing-secrets.txt` and create 4 repository secrets (**Settings → Secrets and variables → Actions → New repository secret**), copying the values exactly:
   - `BTD_KEYSTORE_BASE64`
   - `BTD_KEYSTORE_PASSWORD`
   - `BTD_KEY_ALIAS`
   - `BTD_KEY_PASSWORD`
5. Delete the artifact from the run page (it deletes itself after 1 day anyway) and delete `btd-signing-secrets.txt` from your computer.

## 3. Build
GitHub → **Actions** → **Build Below the Dead (Android)** → **Run workflow** (it also runs on every push to `main`). When it is green, download the artifact **BelowTheDead-android**:
- `BelowTheDead-69.3-debug.apk` · install on your phone for personal testing (always built, needs no key).
- `BelowTheDead-69.3-release.apk` · the same app signed with your key.
- `BelowTheDead-69.3-release.aab` · **this is the file for Google Play.**

Without the 4 secrets only the debug APK is built, and the run shows a yellow warning explaining why.
The run log also prints the package, version, target SDK and a 16 KB alignment check for each APK.

## 4. Google Play
- Create the app with package name `com.adebastudio.belowthedead` and upload the `.aab` to a closed testing track. Keep **Play App Signing** on (recommended); your `btd-upload.jks` is then the upload key.
- Every new upload needs a higher version code: change `versionCode 1` to `2`, `3`… in `app/build.gradle` (and `versionName` if you want).
- Data safety / privacy policy: this build asks for the INTERNET permission (the game loads its 4 web fonts from Google Fonts, and the TikTok/Instagram buttons open the browser) and VIBRATE. It has no ads and no purchases.

## 5. Updating the game later
Replace the contents of `app/src/main/assets/` with the new **player** build folder (never the QA build), raise `versionCode`, push.

## How it works
- The game is served from one fixed address inside the app (`https://appassets.androidplatform.net/`). Because that address never changes, saved progress stays in place across app updates.
- It is opened with `?app=1`, which is the game's own "installed app" switch: browser install instructions are not shown.
- The game's browser offline cache (service worker) is switched off inside the app; the files are already local.
- Fullscreen sensor-landscape with hidden system bars and safe margins around camera notches; the screen stays on while the game is open.
- **Back button:** during a level it pauses; on a menu screen it presses that screen's "◀ BACK"; otherwise it asks "Leave Below the Dead?".
- **Pause/resume:** leaving the app pauses a running level and stops music; coming back wakes it up (same events the game already uses).
- No third-party libraries, no native code (so 16 KB page-size support is automatic). Tools: Android Gradle Plugin 8.11.1, Gradle 8.14.3, JDK 17, SDK platform 36, installed by the workflow itself (no wrapper file, no execute-permission problem).

## Not yet bundled: the 4 web fonts
The game uses Barlow, Bebas Neue, Creepster and Special Elite from Google Fonts. They are the only things loaded from the internet. Offline the game falls back to system fonts, so text looks different. To bundle them: download the four free (SIL Open Font) fonts, put them in the game's `fonts/` folder with a `fonts.css`, rebuild the player build, and replace the assets.

## Please test on the Realme 8 before sending testers
1. Fresh install: fullscreen, landscape, no title bar, game starts, saved progress persists after closing/reopening.
2. Install a second build with a higher version code over the first: progress must still be there.
3. Back button in a level, in a menu and on the main menu. Home button during a level (it should pause), then return.
4. Sound and music, vibration, the Settings → Follow us buttons (should open the browser).
5. Offline (aeroplane mode): everything works except the fonts.
6. Features that browsers handle but a WebView may not: save-code copy/paste, the bug-report file, sharing a movie clip. If one does nothing, tell me and I will add a fix.
