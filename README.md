# Sift

An Android expense tracker that reads your bank statement PDFs. No SMS or account access: you add a
statement, Sift does the rest on your phone.

- Savings statements from HDFC, SBI, IDFC FIRST and Federal (HDFC is the one checked against a real statement).
- Google Pay statements, for the UPI Lite payments no bank lists.
- Categories, budgets, repeating bills, trips, splits and loans.
- Optional end-to-end encrypted sync across your phones, and profiles shared with a partner.

Install the APK from [Releases](https://github.com/jithintm/sift/releases/latest). Later versions are
offered inside the app.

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
