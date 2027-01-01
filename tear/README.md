# Tear models

Model tests ([Tear](https://github.com/anomalyco/tear)) that drive the app's real logic with random
sequences of actions and shrink any failure to a few steps. Nothing here ships in the app.

| Model | Rule it checks |
|---|---|
| `sync` | Two people on three phones edit, sync, invite, remove, leave and lose replies in any order; after a `settle`, all linked phones agree and no newer edit has been thrown away. |
| `import` | Overlapping statement uploads keep each payment once and show the account's real latest balance. |
| `repeats` | A monthly debit pushed by weekends and holidays is found as monthly and next expected near its usual day. |
| `undo` | Undo puts back exactly what was there. |

    ./run.sh --runs 300                 # all of them
    ./run.sh --test sync --runs 2000    # one
    ./run.sh --test sync --replay tpbt1_…

Needs Node, JDK 17 and network access the first time (it fetches Tear at a pinned commit).
`Db.kt` here is the one stand-in: an in-memory copy of the app's SQLite class.
