# Privacy

Sift keeps your bank statements on your phone. This page describes what the app actually does.

## What stays on your phone

- **Statements.** PDFs you add are read on the phone. They are never uploaded.
- **Your records.** The transactions, categories, budgets and notes made from them are stored in the app's private database on the phone.
- **PDF passwords**, only if you turn on "Remember PDF passwords". They are encrypted and stored on this phone only.
- **Settings**, including your UPI ID.
- **Crash log.** If the app crashes, the last crash is saved as a file in the app's private storage. It has class names and code locations only, never messages, amounts or payees. It is never sent anywhere. It leaves the phone only if you tap "Share last crash" in Settings.

## What leaves your phone

- **Updates.** Sift asks the GitHub API (`api.github.com`) for the list of releases, and downloads an update from GitHub only when you choose to install it. These requests carry no account or personal information. GitHub's own privacy policy covers those servers.
- **Sync (optional).** Sync is off unless you sign in with Google and turn it on for a profile. Before anything is uploaded, the profile's records are encrypted on your phone. The encrypted data is stored in Google Firebase (Firestore), so your other devices can read it. Sign-in is handled by Firebase Authentication. The encryption keys are created on your phones, not on the server. Some things are not encrypted, because sharing needs them: the email addresses of the people in a shared profile and of those invited, account IDs, each device's name and public key, and when and how much was uploaded.
- **QR code photo.** A picture you choose for the payment code is copied into the app's private storage. It leaves the phone only inside a bill you share.
- **Payment links.** If you add a UPI ID, reminders can include a link to `jithintm.github.io/sift/pay/`. The UPI ID is in the part of the link after `#`. Browsers do not send that part to the server. Share the link only if you want to.

Sift includes no analytics, advertising or crash-reporting services.

## Permissions

- **Internet**: updates and optional sync.
- **Biometrics**: the app lock uses your fingerprint or phone PIN.
- **Notifications**: bill reminders, budget and double charge alerts, monthly splits, and the always-on summary if you turn it on. The summary hides amounts on the lock screen.
- **Run at startup**: restores bill reminders and the summary notification after the phone restarts.
- **Install apps**: lets you install an update you downloaded. Android asks you to confirm.

Sift does not read SMS, contacts or your bank login.

## Deleting your data

- **Forget saved PDF passwords**: turn off "Remember PDF passwords" in Settings under Safety.
- **Forget remembered categories**: Settings, then Remembered categories, then Forget.
- **Delete a synced profile**: this removes its encrypted copy from the cloud.
- **Delete the crash log**: it is removed when the app's data is cleared or the app is uninstalled. It is otherwise replaced by the next crash.
- **Delete everything on this phone**: uninstall Sift, or use Android Settings, then Apps, then Sift, then Storage, then Clear storage. Android's own cloud backup is turned off for Sift.
- **Files you saved**: backups you saved are locked with your password. CSV exports are not password protected, and the copies you saved are yours to delete.
