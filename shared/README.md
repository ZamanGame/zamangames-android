`capability.js` and `intent.js` are the shared unit-tested logic modules. They used to be copied from the Windows repo; the
Windows repo no longer has them, so these copies are now the source of truth and are owned by this repo.
`scripts/sync-core.js` wraps them into `app/src/main/assets/www/core/` (generated, committed on purpose) during `build.sh`.
