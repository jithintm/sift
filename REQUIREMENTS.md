# Sift (working name): approved requirements, 2026-12-31

## Statements
- Source of every transaction is an uploaded bank PDF. No manual entry, no SMS.
- Banks: HDFC, SBI, IDFC FIRST, Federal (savings); HDFC credit cards; Google Pay statements. Password-protected PDFs. Preview before saving.
- Upload any time, in any order: overlaps never duplicate, older statements fill gaps, edits survive.
- Missing periods show as "no data", not zero, and do not distort comparisons or subscription detection.

## Organising
- Auto categories and tags; own categories and subcategories; clean payee names.
- Tags, notes, bulk edit, review queue, undo, search by text, amount and date.
- Refunds linked to purchases; spend per shop or person.
- Outside budget: any payment can be excluded from budgets; own list and total; still counts as spent.
- Trips and events: ad hoc, optional dates and budget, suggests payments in the dates, splittable,
  outside monthly budgets unless chosen otherwise.

## People and accounts
- Multiple profiles, each with several bank accounts; together or one at a time.
- Transfers between own accounts excluded.
- Splits, part payments, paid marks, "who owes me", repayment matching. Couple view.

## Calendar and insights
- Calendar: daily spend and money in, tap a day, bills upcoming / overdue / paid.
- Monthly recap, trends, money in / invested / out, category changes, unusual spends, price rises.
- Budgets, month-end forecast, safe to spend today (show the data date; say when too old).

## Safety and extras
- App lock, backup file, CSV/Excel export, statement passwords remembered on the phone only.
- Home screen widget, dark mode, colour themes.
- UX follows Fold's patterns (own branding).

## Sync (Firebase, Google sign-in)
- Per profile: Phone only (default, nothing uploaded) / Sync my devices / Shared (by Google email).
- End-to-end encrypted on the phone; per-device key pair; profile key wrapped for each member.
- New device: approve from an existing one, or a recovery code.
- PDFs and passwords never uploaded. Turning sync off deletes the cloud copy.
- Usable by anyone without signing in; signed-in users cannot read each other's data.

## Not included
Manual cash entry, salary-day month, PhonePe statements, SMS, bank linking, investment prices.

## Approved 2027-01-01, built in batches (each a beta)
1. Budget alerts (80% and over, for this month or last, can be turned off); rollover of unused money, per category,
   from fully covered months only; "what to upload next" on Home; share a PDF to Sift from another app;
   no ₹0 balance for data that has no bank statement.
2. Repeating splits; trip settle-up; merge two names into one person; UPI pay-me link in reminders.
3. Card due date reminder and shortfall warning; flexible budget; "safe until salary".
4. Savings goals, filled by marked or repeating payments; net worth with typed assets and loans;
   money-flow chart.
5. Choose and order Home cards; category groups and icons; a modern home screen widget.

## Added 2027-01-01
- Tapping the total balance opens its history (1M, 3M, 6M, 1Y, All), with no line across days no statement covers.
- A month can be picked from the month name, not only stepped to.
- People who have paid up leave the Owes me list, and can still be shown.
- Categories can be dragged into any order, which is the order they are offered in.
- Money flow is one bar (spent, invested, saved), not a flow diagram: phone screens are narrow. Every screen
  is designed for a phone and should stay uncluttered.

## Asked 2027-01-01, next
- More colour themes, a choice of app icon, and a compact list view. (done in 0.4.3)
- Deeper insights: what changed, category trend, top places, day and time patterns, biggest payments, yearly
  cost of subscriptions, and a page of its own for each category and place. (done in 0.4.5)
- Pick a folder for statements once and list only the PDFs in it (Android does not allow the Download folder itself). (done in 0.4.6)
- Grid view for payments, beside comfortable and compact. (done in 0.4.7)
- What a friend owes is sent as a picture of a paper bill listing each item, with the total. (done in 0.4.9)
- Fixes, cross-links, quieter Home, three widgets, trip budget alerts and a shareable crash log. (done in 0.4.9;
  loan balances only show the EMIs paid since they were set, and a LICENSE is still to be chosen)
- More widgets, including richer ones that could be for a paid version later (nothing is locked now). (done in 0.4.12)
- Optional persistent notification, asked once. (done in 0.4.13)
- Double charge warnings; a nudge to send the bill after a repeating split; a UPI QR code on the bill with
  any amount, designed dots and an optional photo (a Pro candidate, unlocked for now). (done in 0.4.13)
- Money leaks page: fees and charges, refunds being waited for, autopays, price creep. (done in 0.4.15)
- What if (raise, new EMI, changed payment), shared budgets and goals with a partner, and a typewriter face on
  the bill. (done in 0.5.0-beta.1)
- Not wanted for now (2027-01-01): low balance warning, salary day plan, loan payoff, emergency fund; card
  dues, rewards, tax folder, rent receipts, freelancer mode.
- Testing builds are versioned X.Y.Z-beta.N.
- Statements from Gmail: opt-in, off until set up; app password, read-only, checked daily, notification when a
  statement arrives. (done in 0.5.0-beta.2; not yet tried against a real mailbox)
