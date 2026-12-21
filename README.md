# Below the Dead

Zombie survival game for phones (landscape). Works fully offline once loaded.

## Put it online with GitHub Pages
1. Upload ALL these files to the top of a **Public** repository (not inside a folder):
   `index.html`, `manifest.json`, `sw.js`, `icon-180.png`, `icon-192.png`, `icon-512.png`
2. Settings -> Pages -> Source: "Deploy from a branch" -> Branch: `main` / `(root)` -> Save
3. Wait 1-5 minutes, then open the link shown on that Pages page.

## Install as an app
Open the link in Chrome (Android) or Safari (iPhone), tap **GET THE APP** in the menu and follow the steps.

## Updating
Upload the new `index.html` AND `sw.js` over the old ones (the version number inside sw.js makes
installed apps pick up the update). If the app still shows the old version, close it fully and reopen.

## Two builds from this one source (v69)
Never upload this development folder directly. Build first:

    python3 tools/build_dist.py            # -> dist/player and dist/qa

- `dist/player`: the ONLY folder to upload to GitHub Pages / Netlify / the Play Store wrapper.
  QA tools, test mode, unlock-all and the simulated ad/purchase screens are removed from its code.
- `dist/qa`: private QA build (QA panel: 🧪 button or F8). Separate saves and caches.
  **Never upload it to a public website.**

Code between `/*<QA>*/ ... /*</QA>*/` (JS) or `<!--<QA>--> ... <!--</QA>-->` (HTML) exists only in the QA build.

## Release dates for chapters 5-8
In index.html: `const RELEASE = { start: null, everyMonths: 1, chapters: [4, 5, 6, 7] }`.
Set `start: 'YYYY-MM-DD'` (the day chapter 5 opens). While it is null, chapters 5-8 show COMING SOON.

## Automated tests
    bash tests/serve.sh dist/player 8766 ; bash tests/serve.sh dist/qa 8767
    python3 tests/run_all.py http://localhost:8766 http://localhost:8767 [--quick]

## Ads and purchases
They are placeholders (`showRewardedAd()`, `purchaseProduct()`), hidden in the player build (`MONEY` is false)
and simulated in the QA build. Replace them with the real SDK (e.g. AdMob + Play Billing) only when the game is complete.
