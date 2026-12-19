# Library storage (T23)

Room 2.7.2 generates the additive 1 to 2 migration from the checked-in v1 export.
Existing documents without a placement remain at the root. Folder names are
unique among siblings after trimming and lowercasing. The top-level view lists
all active documents. Nested views show direct members. Moving, trashing and
renaming never derive or move a file path from display text. Existing preferences
retain favorites, archive and trash. Restore preserves the prior placement and
archive flag. Trash has no automatic purge. Independent duplicates start at root
with a numbered display title and new document, page and file IDs. Display titles
are not keys. Legacy AVB exports include pages and flags but omit folders and tags.

## Search

The app supports API 26+ and opens Room with bundled SQLite 2.5.2. Platform
FTS5 availability alone is therefore not the deciding factor. Room 2.7.2 has
FTS3/4 entity support but no managed FTS5 entity. A manual virtual table would
need driver capability tests, synchronized triggers and a verified rebuild for
existing records and backup imports. No OCR index is created in v2.

Use ^ followed by a literal prefix in Library for indexed GLOB ranges on the
title and tag B-trees. Title prefixes are case sensitive, tags are lowercased.
Ordinary search retains case-insensitive substring and format matches on the
observed list. Home also matches folder names. Size and format rely on local
file metadata. These substring and file filters are linear in library size.

## Recovery

Duplicate files are flushed into a new private batch-UUID directory before the
Room transaction. A process-wide lock serializes copying and startup recovery.
After interruption, only unreferenced flat batch directories are reclaimed.
Unreadable database state defers cleanup. Older scan and restore directories
are never reclaimed by this routine.
