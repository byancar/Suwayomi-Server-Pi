package suwayomi.tachidesk.server.database.migration

/*
 * Copyright (C) Contributors to the Suwayomi project
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/. */

import de.neonew.exposed.migrations.helpers.SQLMigration

@Suppress("ClassName", "unused")
class M0069_LibraryIndexes : SQLMigration() {
    override val sql =
        """
        CREATE INDEX IF NOT EXISTS mangauser_user_library_manga ON MANGAUSER (user_id, in_library, manga);
        CREATE INDEX IF NOT EXISTS chapter_manga_number_order ON CHAPTER (manga, chapter_number DESC, source_order DESC, id);
        """.trimIndent()
}
