<p align="center"><img src="docs/logo.png" alt="Sift" width="120"></p>

<h1 align="center">Sift</h1>

<p align="center">An Android expense tracker built from your statement PDFs: bank, credit card and Google Pay.<br>
No SMS access, no bank login. Add a statement and Sift sorts it on your phone.</p>

<p align="center"><a href="https://jithintm.github.io/sift/"><b>Preview</b></a> · <a href="https://jithintm.github.io/sift/"><b>Download</b></a></p>

<p align="center">
<img src="docs/home.png" alt="Home" width="200"> <img src="docs/spends.png" alt="Transactions" width="200">
<img src="docs/calendar.png" alt="Calendar" width="200"> <img src="docs/insights.png" alt="Insights" width="200">
</p>
<p align="center"><sub>Screenshots show made-up data.</sub></p>

## What it reads

| Statement | Notes |
| --- | --- |
| HDFC savings | Checked against a real statement |
| SBI, IDFC FIRST, Federal savings | Checked only on made-up statements so far |
| HDFC credit card | Refunds are matched, and the bill paid from your bank is not counted twice |
| Google Pay | UPI Lite and card payments, which no bank lists one by one, and payment times |

Overlapping statements are fine: a payment already saved is not added again.

## What you get

- Automatic categories and tags, with a quick review for the ones it isn't sure about.
- Calendar, date filters, search, cash flow, balance history and net worth.
- A recap with your spending habits, biggest and repeating payments, and a page for each category and place.
- Budgets (with rollover or one flexible number), alerts, double charge warnings, bill and card due reminders, an optional always-on summary notification, and savings goals.
- What if: see what a raise, a new EMI or a rent change leaves you each month.
- A Money leaks page: double charges, refunds you are still waiting for, bank fees, autopays and what got dearer.
- Splits (equally, by percent or by amount, also repeating) and loans, with who owes you what, sent as a paper-style bill image with a UPI payment link and a QR code you can style (dot shapes, colours or your own photo).
- Trips or events with their own totals and settle-up.
- Your own category groups, pictures and order, and a Home screen arranged the way you like.
- Several accounts and profiles, dark mode, eight colour themes and app icons, app lock and fifteen home screen widgets.
- A statement folder that lists just your PDFs, and "Share to Sift" from other apps.
- If you turn it on, a daily look in Gmail for bank statements, with a notification when one arrives.
- Password-locked backups and CSV export.
- Optional end-to-end encrypted sync across your phones, and profiles, budgets and goals shared with a partner.

## Install

Get the APK from the [preview page](https://jithintm.github.io/sift/) or
[Releases](https://github.com/jithintm/sift/releases). It needs Android 10 or later. Newer versions are
offered inside the app, with a notification.

## Update channels

Settings → About picks **Stable** (default) or **Beta**. Every new build is first published as a GitHub
pre-release, which only Beta phones see. Once it has held up, the same release is marked as a normal one and
everyone gets the same APK.

To publish: raise `versionCode` and `versionName` (plain numbers, never a `-beta` suffix), build, and create a
release tagged `v<versionName>` with the APK and **Set as a pre-release** ticked. To promote it, untick that box.

## Privacy

Statements are read on the phone; PDFs and passwords never leave it. The app connects to GitHub to
look for updates, and to Google Firebase only if you sign in to sync. Synced data is encrypted on the
phone before it is sent. Details are in [PRIVACY.md](PRIVACY.md).

## Building

JDK 17 and the Android SDK:

    ./gradlew :app:testDebugUnitTest :app:assembleRelease

Without `app/google-services.json` (your own Firebase project) the app builds with sync switched off.
Release signing is read from `~/.android-keys/sift.properties`. Security rules are in `firestore.rules`,
with tests in `rules-test/`; randomised model tests are in `tear/`.
