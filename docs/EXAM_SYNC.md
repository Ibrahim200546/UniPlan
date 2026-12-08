# Exam schedule sync

On both devices, update UniPlan, sign into the same account, and use **Profile → Sync**. Exams are included with the manual sync and remain available locally. A fresh install can pull a backup made by another updated device. Older builds never backed up exam rows; export or re-import those entries if no old device still has the local copy.

The exam snapshot is separate from the original study-data snapshot, so an older client cannot overwrite it. First sync merges independently imported rows. Later sync applies changes against the previous exam copy. An untouched exam adopts the remote version; local edits to the same exam win; deleting an exam does not erase a concurrently revised remote entry. The identity is campus start time plus normalized title, not the room. Changes to date/time/title may produce separate rows and require removing the superseded event. Do not clear app data to retry syncing.

Developers: Android Studio and signed releases take versionName from `config/version.txt`. Bump it before publishing a new build. CI owns the monotonic versionCode and signs published APKs; Android Studio debug builds can have a different certificate.
