package com.runstate.mobile.data.local

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/**
 * Version 1 to version 2: durable pause, resume and completion.
 *
 * Written by hand rather than auto-generated, and it only ever adds. Every statement
 * below creates something new; nothing drops, rewrites or reinterprets a version-1 row.
 * Destructive migration is deliberately not an option anywhere in this project — the
 * phone is the source of truth for a run, so rebuilding the database to dodge a
 * migration would delete real runs that exist nowhere else.
 *
 * Two things it pointedly does not do:
 *
 * It does not fill in a finish time. A version-1 database could contain a COMPLETED row,
 * and version 1 had nowhere to record when that run ended. The honest result is null.
 * Deriving one from the checkpoint would look like a repair while actually inventing a
 * fact the app would then present to the runner as a real finish time.
 *
 * It does not manufacture pause or resume events. A version-1 PAUSED row proves the run
 * was paused, not when, and a run that pauses once and a run that pauses six times both
 * look identical in version 1. A fabricated history would make an unknown look measured.
 *
 * All three version-1 states therefore survive as they are: RUNNING and PAUSED rows keep
 * an empty transition history, and a COMPLETED row keeps a null finish.
 *
 * The SQL below has to produce the same structure the exported version-2 schema
 * describes. Room compares the structure, not the text: on open it reads the actual
 * tables, columns, types, indices and foreign keys out of the database and rejects any
 * difference from the schema — so formatting is free, but a missing index or a
 * differently-typed column fails there.
 */
val MIGRATION_1_2 = object : Migration(1, 2) {

    override fun migrate(connection: SQLiteConnection) {

        // Nullable and with no default, so existing rows get null rather than a
        // stand-in value that later code could mistake for a recorded finish.
        connection.execSQL(
            "ALTER TABLE `runs` ADD COLUMN `finish_epoch_millis` INTEGER"
        )

        connection.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `run_transitions` (
                `run_id` TEXT NOT NULL,
                `sequence_number` INTEGER NOT NULL,
                `transition_type` TEXT NOT NULL,
                `occurred_at_epoch_millis` INTEGER NOT NULL,
                PRIMARY KEY(`run_id`, `sequence_number`),
                FOREIGN KEY(`run_id`) REFERENCES `runs`(`run_id`)
                    ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )

        // Named exactly as Room names it, since Room compares index names during
        // validation and treats a differently-named equivalent index as a mismatch.
        connection.execSQL(
            """
            CREATE INDEX IF NOT EXISTS `index_run_transitions_run_id`
                ON `run_transitions` (`run_id`)
            """.trimIndent()
        )
    }
}

/**
 * Version 2 to version 3: completed fixture metrics and timeline provenance.
 *
 * Every addition is nullable and has no SQLite default. Existing rows therefore keep
 * null rather than receiving a guessed distance, source, display unit or claim that
 * their pause/resume history is complete. New version-3 runs write provenance when
 * they are created and finalize metrics only when completion succeeds.
 */
val MIGRATION_2_3 = object : Migration(2, 3) {

    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "ALTER TABLE `runs` ADD COLUMN `final_distance_meters` REAL"
        )
        connection.execSQL(
            "ALTER TABLE `runs` ADD COLUMN `metric_source` TEXT"
        )
        connection.execSQL(
            "ALTER TABLE `runs` ADD COLUMN `telemetry_coverage` TEXT"
        )
        connection.execSQL(
            "ALTER TABLE `runs` ADD COLUMN `display_distance_unit` TEXT"
        )
        connection.execSQL(
            "ALTER TABLE `runs` ADD COLUMN `transition_history_complete` INTEGER"
        )
    }
}

/** Version 4 adds reflection storage without inventing replies for existing runs. */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `run_reflections` (
                `run_id` TEXT NOT NULL,
                `request_id` TEXT NOT NULL,
                `evidence_json` TEXT NOT NULL,
                `selection_deadline_epoch_millis` INTEGER NOT NULL,
                `status` TEXT NOT NULL,
                `selected_branch` TEXT,
                `post_run_energy` TEXT,
                `candidates_json` TEXT,
                `text` TEXT,
                `finalized_at_epoch_millis` INTEGER,
                `is_test_data` INTEGER NOT NULL DEFAULT 1,
                PRIMARY KEY(`run_id`),
                FOREIGN KEY(`run_id`) REFERENCES `runs`(`run_id`)
                    ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
    }
}

/** Version 5 records only a choice the runner actually made before the run. */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(connection: SQLiteConnection) {
        // Earlier versions never recorded this choice. NULL is unknown, not Moderate.
        connection.execSQL("ALTER TABLE `runs` ADD COLUMN `pre_run_energy` TEXT")
    }
}

/** Version 6 separates a run's chosen tracking mode and adds its owned GPS stream. */
val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(connection: SQLiteConnection) {
        // Older runs were not created with a stored mode. Their truth stays unknown.
        connection.execSQL("ALTER TABLE `runs` ADD COLUMN `tracking_mode` TEXT")
        connection.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `run_location_points` (
                `run_id` TEXT NOT NULL,
                `sequence_number` INTEGER NOT NULL,
                `observation_key` TEXT NOT NULL,
                `observed_at_epoch_millis` INTEGER NOT NULL,
                `elapsed_realtime_nanos` INTEGER,
                `latitude` REAL NOT NULL,
                `longitude` REAL NOT NULL,
                `horizontal_accuracy_meters` REAL,
                `altitude_meters` REAL,
                `speed_meters_per_second` REAL,
                `bearing_degrees` REAL,
                `accepted_for_distance` INTEGER NOT NULL,
                `rejection_reason` TEXT,
                `segment_distance_meters` REAL,
                `cumulative_distance_meters` REAL,
                PRIMARY KEY(`run_id`, `sequence_number`),
                FOREIGN KEY(`run_id`) REFERENCES `runs`(`run_id`)
                    ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_run_location_points_run_id` ON `run_location_points` (`run_id`)"
        )
        connection.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_run_location_points_run_id_observation_key` ON `run_location_points` (`run_id`, `observation_key`)"
        )
    }
}

/** Version 7 adds optional media-session evidence without assigning history to old runs. */
val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "ALTER TABLE `runs` ADD COLUMN `music_observation_requested` INTEGER NOT NULL DEFAULT 0"
        )
        connection.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `run_music_observations` (
                `run_id` TEXT NOT NULL,
                `sequence_number` INTEGER NOT NULL,
                `observation_key` TEXT NOT NULL,
                `observed_at_epoch_millis` INTEGER NOT NULL,
                `elapsed_realtime_nanos` INTEGER,
                `source_package` TEXT NOT NULL,
                `title` TEXT,
                `artist` TEXT,
                `playback_state` TEXT NOT NULL,
                `event_kind` TEXT NOT NULL,
                PRIMARY KEY(`run_id`, `sequence_number`),
                FOREIGN KEY(`run_id`) REFERENCES `runs`(`run_id`)
                    ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_run_music_observations_run_id` ON `run_music_observations` (`run_id`)"
        )
        connection.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_run_music_observations_run_id_observation_key` ON `run_music_observations` (`run_id`, `observation_key`)"
        )
    }
}

/** Version 8 keeps Effort unknown for runs that never had a chance to report it. */
val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `runs` ADD COLUMN `post_run_effort` TEXT")
    }
}

/** Older reflections keep their existing selection deadlines and never gain a new receipt. */
val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "ALTER TABLE `run_reflections` ADD COLUMN `selection_window_started` INTEGER NOT NULL DEFAULT 1"
        )
    }
}

/** Local observation consent on older runs never becomes permission to send their music. */
val MIGRATION_9_10 = object : Migration(9, 10) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            "ALTER TABLE `runs` ADD COLUMN `music_reflection_sharing_allowed` INTEGER NOT NULL DEFAULT 0"
        )
    }
}

/** Add measured timing evidence only for future writes; existing timing stays unknown. */
val MIGRATION_10_11 = object : Migration(10, 11) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `runs` ADD COLUMN `start_elapsed_realtime_millis` INTEGER")
        connection.execSQL("ALTER TABLE `runs` ADD COLUMN `timing_session_id` TEXT")
        connection.execSQL("ALTER TABLE `run_transitions` ADD COLUMN `elapsed_realtime_millis` INTEGER")
        connection.execSQL("ALTER TABLE `run_transitions` ADD COLUMN `timing_session_id` TEXT")
    }
}

/** Weather is optional new evidence; no previous run receives a fabricated attempt or snapshot. */
val MIGRATION_11_12 = object : Migration(11, 12) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `run_weather` (
                `run_id` TEXT NOT NULL,
                `status` TEXT NOT NULL,
                `snapshot_json` TEXT,
                PRIMARY KEY(`run_id`),
                FOREIGN KEY(`run_id`) REFERENCES `runs`(`run_id`)
                    ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
    }
}

/** Split derivation is opt-in by a new completion marker, never migration-time backfill. */
val MIGRATION_12_13 = object : Migration(12, 13) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("""
            CREATE TABLE IF NOT EXISTS `run_split_snapshots` (
                `run_id` TEXT NOT NULL,
                `status` TEXT NOT NULL,
                `derivation_version` INTEGER NOT NULL,
                `display_unit` TEXT NOT NULL,
                PRIMARY KEY(`run_id`),
                FOREIGN KEY(`run_id`) REFERENCES `runs`(`run_id`)
                    ON UPDATE NO ACTION ON DELETE CASCADE
            )
        """.trimIndent())
        connection.execSQL("""
            CREATE TABLE IF NOT EXISTS `run_splits` (
                `run_id` TEXT NOT NULL,
                `split_number` INTEGER NOT NULL,
                `start_distance_meters` REAL NOT NULL,
                `end_distance_meters` REAL NOT NULL,
                `start_active_millis` INTEGER NOT NULL,
                `end_active_millis` INTEGER NOT NULL,
                `start_epoch_millis` INTEGER NOT NULL,
                `end_epoch_millis` INTEGER NOT NULL,
                `is_partial` INTEGER NOT NULL,
                `pace_seconds_per_meter` REAL NOT NULL,
                PRIMARY KEY(`run_id`, `split_number`),
                FOREIGN KEY(`run_id`) REFERENCES `run_split_snapshots`(`run_id`)
                    ON UPDATE NO ACTION ON DELETE CASCADE
            )
        """.trimIndent())
    }
}

/** Claims store no source material or credentials and never create attempts for historical runs. */
val MIGRATION_13_14 = object : Migration(13, 14) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("""
            CREATE TABLE IF NOT EXISTS `run_song_preparations` (
                `run_id` TEXT NOT NULL,
                `preparation_id` TEXT NOT NULL,
                `track_title` TEXT NOT NULL,
                `artist_name` TEXT NOT NULL,
                `observation_sequence_number` INTEGER NOT NULL,
                `destination_fingerprint` TEXT NOT NULL,
                `claimed_at_epoch_millis` INTEGER NOT NULL,
                `status` TEXT NOT NULL,
                PRIMARY KEY(`run_id`),
                FOREIGN KEY(`run_id`) REFERENCES `runs`(`run_id`)
                    ON UPDATE NO ACTION ON DELETE CASCADE
            )
        """.trimIndent())
        connection.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_run_song_preparations_preparation_id` " +
            "ON `run_song_preparations` (`preparation_id`)")
    }
}

/** Widen the preparation key without rewriting any saved run, observation or claimed identity. */
val MIGRATION_14_15 = object : Migration(14, 15) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("""
            CREATE TABLE `run_song_preparations_v15` (
                `run_id` TEXT NOT NULL,
                `preparation_id` TEXT NOT NULL,
                `track_title` TEXT NOT NULL,
                `artist_name` TEXT NOT NULL,
                `observation_sequence_number` INTEGER NOT NULL,
                `destination_fingerprint` TEXT NOT NULL,
                `claimed_at_epoch_millis` INTEGER NOT NULL,
                `status` TEXT NOT NULL,
                PRIMARY KEY(`run_id`, `preparation_id`),
                FOREIGN KEY(`run_id`) REFERENCES `runs`(`run_id`)
                    ON UPDATE NO ACTION ON DELETE CASCADE
            )
        """.trimIndent())
        connection.execSQL("""
            INSERT INTO `run_song_preparations_v15`
                (`run_id`, `preparation_id`, `track_title`, `artist_name`, `observation_sequence_number`,
                 `destination_fingerprint`, `claimed_at_epoch_millis`, `status`)
            SELECT `run_id`, `preparation_id`, `track_title`, `artist_name`, `observation_sequence_number`,
                   `destination_fingerprint`, `claimed_at_epoch_millis`, `status`
            FROM `run_song_preparations`
        """.trimIndent())
        connection.execSQL("DROP TABLE `run_song_preparations`")
        connection.execSQL("ALTER TABLE `run_song_preparations_v15` RENAME TO `run_song_preparations`")
        connection.execSQL("CREATE UNIQUE INDEX `index_run_song_preparations_preparation_id` " +
            "ON `run_song_preparations` (`preparation_id`)")
    }
}

/** Keep historical observations unknown and require an explicit choice on each new run. */
val MIGRATION_15_16 = object : Migration(15, 16) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `run_music_observations` ADD COLUMN `spotify_track_uri` TEXT")
        connection.execSQL("ALTER TABLE `run_music_observations` ADD COLUMN `album_name` TEXT")
        connection.execSQL("ALTER TABLE `run_music_observations` ADD COLUMN `track_duration_millis` INTEGER")
        connection.execSQL("ALTER TABLE `runs` ADD COLUMN `song_snippet_lookup_allowed` INTEGER NOT NULL DEFAULT 0")
    }
}

/** Historical activities remain saved; no invented save time or feeling is added. */
val MIGRATION_16_17 = object : Migration(16, 17) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `runs` ADD COLUMN `activity_finalized` INTEGER NOT NULL DEFAULT 1")
        connection.execSQL("ALTER TABLE `runs` ADD COLUMN `post_run_note` TEXT")
    }
}

/** Existing metadata callbacks are not proof of any listening duration. */
val MIGRATION_17_18 = object : Migration(17, 18) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `run_music_observations` ADD COLUMN `playback_interval_millis` INTEGER")
    }
}

/** Add pair identity without rebuilding runs or assigning any old activity to a shoe. */
val MIGRATION_18_19 = object : Migration(18, 19) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("""
            CREATE TABLE IF NOT EXISTS `shoe_pairs` (
                `shoe_pair_id` TEXT NOT NULL,
                `brand` TEXT NOT NULL,
                `model` TEXT NOT NULL,
                `nickname` TEXT,
                `created_at_epoch_millis` INTEGER NOT NULL,
                `archived` INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(`shoe_pair_id`)
            )
        """.trimIndent())
        connection.execSQL("""
            CREATE TABLE IF NOT EXISTS `shoe_selection` (
                `selection_id` INTEGER NOT NULL,
                `shoe_pair_id` TEXT,
                `revision` INTEGER NOT NULL,
                PRIMARY KEY(`selection_id`),
                FOREIGN KEY(`shoe_pair_id`) REFERENCES `shoe_pairs`(`shoe_pair_id`)
                    ON UPDATE NO ACTION ON DELETE NO ACTION
            )
        """.trimIndent())
        connection.execSQL("CREATE INDEX IF NOT EXISTS `index_shoe_selection_shoe_pair_id` " +
            "ON `shoe_selection` (`shoe_pair_id`)")
        connection.execSQL("ALTER TABLE `runs` ADD COLUMN `shoe_pair_id` TEXT " +
            "REFERENCES `shoe_pairs` (`shoe_pair_id`) ON UPDATE NO ACTION ON DELETE NO ACTION")
        connection.execSQL("CREATE INDEX IF NOT EXISTS `index_runs_shoe_pair_id` ON `runs` (`shoe_pair_id`)")
    }
}

/** Every new answer/provenance field is unknown on existing runs; no old answer is relabeled. */
val MIGRATION_19_20 = object : Migration(19, 20) {
    override fun migrate(connection: SQLiteConnection) {
        listOf("run_intention", "route_label", "first_post_run_energy").forEach { column ->
            connection.execSQL("ALTER TABLE `runs` ADD COLUMN `$column` TEXT")
        }
        listOf("pre_run_energy_recorded_at_epoch_millis", "energy_question_version",
            "post_run_effort_rating", "post_run_effort_recorded_at_epoch_millis",
            "post_run_effort_updated_at_epoch_millis", "post_run_effort_question_version",
            "first_post_run_effort_rating", "post_run_energy_recorded_at_epoch_millis",
            "post_run_energy_updated_at_epoch_millis", "post_run_energy_question_version",
            "first_post_run_energy_question_version").forEach { column ->
            connection.execSQL("ALTER TABLE `runs` ADD COLUMN `$column` INTEGER")
        }
    }
}

/** An existing runner has not chosen a target yet; never invent one or reset their mileage. */
val MIGRATION_20_21 = object : Migration(20, 21) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `shoe_pairs` ADD COLUMN `goal_distance_meters` REAL")
    }
}

/** Past runs never acquire a goal from their result, a current draft, or a shoe's mileage target. */
val MIGRATION_21_22 = object : Migration(21, 22) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `runs` ADD COLUMN `goal_distance_meters` REAL")
        connection.execSQL("ALTER TABLE `runs` ADD COLUMN `goal_active_millis` INTEGER")
    }
}

/** Unknown company stays unknown on every earlier run, including active recoverable runs. */
val MIGRATION_22_23 = object : Migration(22, 23) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `runs` ADD COLUMN `run_company` TEXT")
    }
}
