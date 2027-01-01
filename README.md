<p align="center"><img src="docs/logo.png" alt="Sift" width="120"></p>

<h1 align="center">Sift</h1>

<p align="center">An Android expense tracker that reads your bank statement PDFs. No SMS or account access:<br>
you add a statement, Sift does the rest on your phone.</p>

<p align="center"><a href="https://jithintm.github.io/sift/"><b>Preview</b></a> · <a href="https://github.com/jithintm/sift/releases/latest"><b>Download</b></a></p>

<p align="center">
<img src="docs/home.png" alt="Home" width="200"> <img src="docs/spends.png" alt="Transactions" width="200">
<img src="docs/calendar.png" alt="Calendar" width="200"> <img src="docs/insights.png" alt="Insights" width="200">
</p>
<p align="center"><sub>Screenshots show made-up data.</sub></p>

- Savings statements from HDFC, SBI, IDFC FIRST and Federal (HDFC is the one checked against a real statement).
- HDFC credit card statements, with refunds matched and the bill payment not counted twice.
- Google Pay statements, for the UPI Lite and card payments no bank lists one by one.
- Categories, budgets, repeating bills, trips, splits (equally, by percent or by amount) and loans.
- Optional end-to-end encrypted sync across your phones, and profiles shared with a partner.

Install the APK from [Releases](https://github.com/jithintm/sift/releases/latest). Later versions are
offered inside the app.

## Update channels

Settings → About picks **Stable** (default) or **Beta**. Every new build is first published as a GitHub
pre-release, which only Beta phones see. Once it has held up, the same release is marked as a normal one and
everyone gets the same APK.

To publish: raise `versionCode` and `versionName` (plain numbers, never a `-beta` suffix), build, and create a
release tagged `v<versionName>` with the APK and **Set as a pre-release** ticked. To promote it, untick that box.

## Privacy

Statements are read on the phone; PDFs and passwords never leave it. The app connects to GitHub to
look for updates, and to Google Firebase only if you sign in to sync. Synced data is encrypted on the
phone before it is sent.

## Building

JDK 17 and the Android SDK:

    ./gradlew :app:testDebugUnitTest :app:assembleRelease

Without `app/google-services.json` (your own Firebase project) the app builds with sync switched off.
Release signing is read from `~/.android-keys/sift.properties`. Security rules are in `firestore.rules`,
with tests in `rules-test/`; randomised model tests are in `tear/`.
