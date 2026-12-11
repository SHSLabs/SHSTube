# Music schema verification

The v10 baseline was captured before entity edits from the existing generated `SHSTubeDatabase_Impl.kt` (RoomOpenDelegate version 10, identity `43d0918f3916328c8e310cf5e0947e24`) and compared with the checked-in v10 entity declarations. `baseline-v10.sql` is that DDL, not a hand-authored Room JSON export.

KSP schema export is now enabled to this directory. No Gradle/build invocation was permitted for B1, so no new generated v10/v11 JSON or executed migration result is claimed. Preserve the DDL baseline. At the next authorized build, export v11 and run `MusicMigrationTest`: it creates the captured v10 database and opens it through v11 Room with the registered migration, which invokes Room's full generated schema validation. The desktop test uses the same SQL as Android's compat migration. Android keeps its existing 1→10 chain. Desktop supports the previously deployed v10→11 path; older desktop schema versions remain unsupported rather than destructively upgraded.

Release gate: run migration/local-state tests on both supported platforms, capture the generated v11 JSON, and verify old downloaded/task/trash/history/search/subscription/playlist records. No database file was opened or changed during this implementation.
