package com.example.data.db

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import com.example.core.ContractConstants

/**
 * Exact SQLite schema (PRAGMA user_version = 1) per OneTube System Contract v2.0.0 §14.
 */
object OneTubeSchema {

    fun applyConnectionPragmas(connection: SQLiteConnection) {
        connection.execSQL("PRAGMA journal_mode = WAL;")
        connection.execSQL("PRAGMA foreign_keys = ON;")
        connection.execSQL("PRAGMA busy_timeout = 5000;")
        connection.execSQL("PRAGMA synchronous = NORMAL;")
    }

    fun initializeSchemaIfNeeded(connection: SQLiteConnection) {
        val currentVersion = connection.prepare("PRAGMA user_version;").use { stmt ->
            if (stmt.step()) stmt.getInt(0) else 0
        }
        if (currentVersion >= ContractConstants.DB_USER_VERSION) {
            return
        }

        connection.execSQL("BEGIN IMMEDIATE;")
        try {
            // §14.2 Catalog tables (client variant includes in_server_catalog & in_local_index per §14.6)
            connection.execSQL(
                """
                CREATE TABLE IF NOT EXISTS channels (
                    channel_id   TEXT    PRIMARY KEY
                                 CHECK (length(channel_id) = 19 AND substr(channel_id, 1, 3) = 'ch_'
                                        AND substr(channel_id, 4) NOT GLOB '*[^0-9a-f]*'),
                    name         TEXT    NOT NULL,
                    norm_name    TEXT    NOT NULL,
                    avatar_ext   TEXT    CHECK (avatar_ext IN ('jpg', 'png', 'webp')),
                    catalog_rev  INTEGER NOT NULL DEFAULT 0,
                    created_at   INTEGER NOT NULL,
                    updated_at   INTEGER NOT NULL,
                    removed_at   INTEGER
                );
                """.trimIndent()
            )

            connection.execSQL(
                """
                CREATE TABLE IF NOT EXISTS videos (
                    row_id            INTEGER PRIMARY KEY,
                    video_id          TEXT    NOT NULL UNIQUE
                                      CHECK ((length(video_id) = 14 AND substr(video_id, 1, 3) = 'yt_'
                                              AND substr(video_id, 4) NOT GLOB '*[^A-Za-z0-9_-]*')
                                          OR (length(video_id) = 20 AND substr(video_id, 1, 4) = 'loc_'
                                              AND substr(video_id, 5) NOT GLOB '*[^0-9a-f]*')),
                    channel_id        TEXT    NOT NULL REFERENCES channels(channel_id),
                    title             TEXT    NOT NULL,
                    description       TEXT    NOT NULL DEFAULT '',
                    duration_ms       INTEGER NOT NULL DEFAULT 0 CHECK (duration_ms >= 0),
                    upload_date       TEXT    CHECK (upload_date IS NULL
                                                     OR (length(upload_date) = 8 AND upload_date NOT GLOB '*[^0-9]*')),
                    view_count        INTEGER CHECK (view_count IS NULL OR view_count >= 0),
                    like_count        INTEGER CHECK (like_count IS NULL OR like_count >= 0),
                    is_onetok         INTEGER NOT NULL DEFAULT 0 CHECK (is_onetok IN (0, 1)),
                    series_id         TEXT,
                    series_title      TEXT,
                    series_position   INTEGER CHECK (series_position IS NULL OR series_position >= 1),
                    width             INTEGER NOT NULL DEFAULT 0,
                    height            INTEGER NOT NULL DEFAULT 0,
                    has_subtitles     INTEGER NOT NULL DEFAULT 0 CHECK (has_subtitles IN (0, 1)),
                    has_thumbnail     INTEGER NOT NULL DEFAULT 0 CHECK (has_thumbnail IN (0, 1)),
                    sponsorblock_json TEXT    NOT NULL DEFAULT '[]',
                    is_available      INTEGER NOT NULL DEFAULT 1 CHECK (is_available IN (0, 1)),
                    added_at          INTEGER NOT NULL,
                    updated_at        INTEGER NOT NULL,
                    catalog_rev       INTEGER NOT NULL DEFAULT 0,
                    removed_at        INTEGER,
                    in_server_catalog INTEGER NOT NULL DEFAULT 0 CHECK (in_server_catalog IN (0, 1)),
                    in_local_index    INTEGER NOT NULL DEFAULT 0 CHECK (in_local_index IN (0, 1)),
                    CHECK ((series_id IS NULL AND series_title IS NULL AND series_position IS NULL)
                        OR (series_id IS NOT NULL AND series_title IS NOT NULL AND series_position IS NOT NULL)),
                    CHECK (is_onetok = 0 OR series_id IS NULL)
                );
                """.trimIndent()
            )
            connection.execSQL("CREATE INDEX IF NOT EXISTS idx_videos_catalog_rev ON videos(catalog_rev);")
            connection.execSQL("CREATE INDEX IF NOT EXISTS idx_videos_channel ON videos(channel_id);")
            connection.execSQL("CREATE INDEX IF NOT EXISTS idx_videos_series ON videos(series_id, series_position) WHERE series_id IS NOT NULL;")
            connection.execSQL("CREATE INDEX IF NOT EXISTS idx_videos_feed ON videos(is_onetok, upload_date DESC, added_at DESC) WHERE removed_at IS NULL;")

            connection.execSQL(
                """
                CREATE TABLE IF NOT EXISTS video_variants (
                    variant_id    TEXT    PRIMARY KEY,
                    video_id      TEXT    NOT NULL REFERENCES videos(video_id) ON DELETE CASCADE,
                    origin        TEXT    NOT NULL CHECK (origin IN ('server', 'local', 'download')),
                    root_id       TEXT,
                    rel_path      TEXT,
                    location      TEXT,
                    container     TEXT    NOT NULL CHECK (container IN ('mkv', 'mp4', 'webm')),
                    width         INTEGER NOT NULL DEFAULT 0,
                    height        INTEGER NOT NULL DEFAULT 0,
                    video_codec   TEXT,
                    audio_codec   TEXT,
                    bitrate_kbps  INTEGER,
                    size_bytes    INTEGER NOT NULL CHECK (size_bytes > 0),
                    mtime_ns      INTEGER,
                    info_mtime_ns INTEGER,
                    etag          TEXT,
                    is_primary    INTEGER NOT NULL DEFAULT 0 CHECK (is_primary IN (0, 1)),
                    is_available  INTEGER NOT NULL DEFAULT 1 CHECK (is_available IN (0, 1)),
                    CHECK ((origin = 'server' AND location IS NULL)
                        OR (origin IN ('local', 'download') AND location IS NOT NULL))
                );
                """.trimIndent()
            )
            connection.execSQL("CREATE INDEX IF NOT EXISTS idx_variants_video ON video_variants(video_id);")
            connection.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_variants_root_path ON video_variants(root_id, rel_path) WHERE root_id IS NOT NULL;")

            connection.execSQL(
                """
                CREATE TABLE IF NOT EXISTS subtitle_tracks (
                    track_id           TEXT    PRIMARY KEY,
                    video_id           TEXT    NOT NULL REFERENCES videos(video_id) ON DELETE CASCADE,
                    variant_id         TEXT    NOT NULL REFERENCES video_variants(variant_id) ON DELETE CASCADE,
                    source             TEXT    NOT NULL CHECK (source IN ('embedded', 'sidecar')),
                    stream_index       INTEGER,
                    sidecar_name       TEXT,
                    codec              TEXT    NOT NULL,
                    kind               TEXT    NOT NULL CHECK (kind IN ('text', 'bitmap')),
                    language           TEXT,
                    label              TEXT    NOT NULL,
                    is_forced          INTEGER NOT NULL DEFAULT 0 CHECK (is_forced IN (0, 1)),
                    is_default_in_file INTEGER NOT NULL DEFAULT 0 CHECK (is_default_in_file IN (0, 1)),
                    CHECK (source = 'sidecar' OR stream_index IS NOT NULL)
                );
                """.trimIndent()
            )
            connection.execSQL("CREATE INDEX IF NOT EXISTS idx_subtitles_video ON subtitle_tracks(video_id);")

            connection.execSQL(
                """
                CREATE TABLE IF NOT EXISTS chapters (
                    video_id  TEXT    NOT NULL REFERENCES videos(video_id) ON DELETE CASCADE,
                    idx       INTEGER NOT NULL CHECK (idx >= 0),
                    start_ms  INTEGER NOT NULL CHECK (start_ms >= 0),
                    end_ms    INTEGER NOT NULL,
                    title     TEXT    NOT NULL,
                    PRIMARY KEY (video_id, idx),
                    CHECK (end_ms > start_ms)
                );
                """.trimIndent()
            )

            connection.execSQL(
                """
                CREATE TABLE IF NOT EXISTS comments_cache (
                    video_id     TEXT    NOT NULL REFERENCES videos(video_id) ON DELETE CASCADE,
                    rank         INTEGER NOT NULL CHECK (rank BETWEEN 1 AND 100),
                    comment_id   TEXT    NOT NULL,
                    author       TEXT    NOT NULL,
                    text         TEXT    NOT NULL,
                    like_count   INTEGER NOT NULL DEFAULT 0 CHECK (like_count >= 0),
                    published_at INTEGER,
                    is_pinned    INTEGER NOT NULL DEFAULT 0 CHECK (is_pinned IN (0, 1)),
                    PRIMARY KEY (video_id, rank)
                );
                """.trimIndent()
            )

            // §14.3 Full-Text Search
            connection.execSQL(
                """
                CREATE VIRTUAL TABLE IF NOT EXISTS videos_fts USING fts5(
                    video_id UNINDEXED,
                    title,
                    channel_name,
                    description,
                    tokenize = 'unicode61 remove_diacritics 2'
                );
                """.trimIndent()
            )

            connection.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS videos_fts_ai AFTER INSERT ON videos BEGIN
                    INSERT INTO videos_fts(rowid, video_id, title, channel_name, description)
                    VALUES (new.row_id, new.video_id, new.title,
                            (SELECT name FROM channels WHERE channel_id = new.channel_id), new.description);
                END;
                """.trimIndent()
            )

            connection.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS videos_fts_ad AFTER DELETE ON videos BEGIN
                    DELETE FROM videos_fts WHERE rowid = old.row_id;
                END;
                """.trimIndent()
            )

            connection.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS videos_fts_au AFTER UPDATE OF title, description, channel_id ON videos BEGIN
                    UPDATE videos_fts
                       SET title        = new.title,
                           description  = new.description,
                           channel_name = (SELECT name FROM channels WHERE channel_id = new.channel_id)
                     WHERE rowid = new.row_id;
                END;
                """.trimIndent()
            )

            connection.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS channels_fts_au AFTER UPDATE OF name ON channels BEGIN
                    UPDATE videos_fts
                       SET channel_name = new.name
                     WHERE rowid IN (SELECT row_id FROM videos WHERE channel_id = new.channel_id);
                END;
                """.trimIndent()
            )

            // §14.4 Synchronized tables (client schema with is_dirty)
            connection.execSQL(
                """
                CREATE TABLE IF NOT EXISTS watch_history (
                    video_id        TEXT    PRIMARY KEY,
                    position_ms     INTEGER NOT NULL DEFAULT 0 CHECK (position_ms >= 0),
                    duration_ms     INTEGER NOT NULL DEFAULT 0 CHECK (duration_ms >= 0),
                    completed       INTEGER NOT NULL DEFAULT 0 CHECK (completed IN (0, 1)),
                    watch_count     INTEGER NOT NULL DEFAULT 1 CHECK (watch_count >= 0),
                    last_watched_at INTEGER NOT NULL,
                    updated_at      INTEGER NOT NULL,
                    deleted_at      INTEGER,
                    device_id       TEXT    NOT NULL,
                    sync_rev        INTEGER NOT NULL DEFAULT 0,
                    is_dirty        INTEGER NOT NULL DEFAULT 0 CHECK (is_dirty IN (0, 1)),
                    CHECK (deleted_at IS NULL OR deleted_at = updated_at)
                );
                """.trimIndent()
            )

            connection.execSQL(
                """
                CREATE TABLE IF NOT EXISTS video_reactions (
                    video_id       TEXT    PRIMARY KEY,
                    reaction       INTEGER CHECK (reaction IS NULL OR reaction IN (1, -1)),
                    not_interested INTEGER NOT NULL DEFAULT 0 CHECK (not_interested IN (0, 1)),
                    updated_at     INTEGER NOT NULL,
                    deleted_at     INTEGER,
                    device_id      TEXT    NOT NULL,
                    sync_rev       INTEGER NOT NULL DEFAULT 0,
                    is_dirty       INTEGER NOT NULL DEFAULT 0 CHECK (is_dirty IN (0, 1)),
                    CHECK (deleted_at IS NULL OR deleted_at = updated_at),
                    CHECK (deleted_at IS NOT NULL OR reaction IS NOT NULL OR not_interested = 1)
                );
                """.trimIndent()
            )

            connection.execSQL(
                """
                CREATE TABLE IF NOT EXISTS playlists (
                    playlist_id TEXT    PRIMARY KEY,
                    title       TEXT    NOT NULL CHECK (length(title) BETWEEN 1 AND 150),
                    description TEXT    NOT NULL DEFAULT '' CHECK (length(description) <= 5000),
                    created_at  INTEGER NOT NULL,
                    updated_at  INTEGER NOT NULL,
                    deleted_at  INTEGER,
                    device_id   TEXT    NOT NULL,
                    sync_rev    INTEGER NOT NULL DEFAULT 0,
                    is_dirty    INTEGER NOT NULL DEFAULT 0 CHECK (is_dirty IN (0, 1)),
                    CHECK (deleted_at IS NULL OR deleted_at = updated_at)
                );
                """.trimIndent()
            )

            connection.execSQL(
                """
                CREATE TABLE IF NOT EXISTS playlist_items (
                    playlist_id TEXT    NOT NULL,
                    video_id    TEXT    NOT NULL,
                    position    REAL    NOT NULL,
                    added_at    INTEGER NOT NULL,
                    updated_at  INTEGER NOT NULL,
                    deleted_at  INTEGER,
                    device_id   TEXT    NOT NULL,
                    sync_rev    INTEGER NOT NULL DEFAULT 0,
                    is_dirty    INTEGER NOT NULL DEFAULT 0 CHECK (is_dirty IN (0, 1)),
                    PRIMARY KEY (playlist_id, video_id),
                    CHECK (deleted_at IS NULL OR deleted_at = updated_at)
                );
                """.trimIndent()
            )

            connection.execSQL(
                """
                CREATE TABLE IF NOT EXISTS channel_subscriptions (
                    channel_id    TEXT    PRIMARY KEY,
                    subscribed_at INTEGER NOT NULL,
                    updated_at    INTEGER NOT NULL,
                    deleted_at    INTEGER,
                    device_id     TEXT    NOT NULL,
                    sync_rev      INTEGER NOT NULL DEFAULT 0,
                    is_dirty      INTEGER NOT NULL DEFAULT 0 CHECK (is_dirty IN (0, 1)),
                    CHECK (deleted_at IS NULL OR deleted_at = updated_at)
                );
                """.trimIndent()
            )

            connection.execSQL(
                """
                CREATE TABLE IF NOT EXISTS user_preferences_sync (
                    pref_key    TEXT    PRIMARY KEY CHECK (length(pref_key) BETWEEN 1 AND 64),
                    value_json  TEXT    NOT NULL CHECK (length(value_json) <= 4096),
                    updated_at  INTEGER NOT NULL,
                    deleted_at  INTEGER,
                    device_id   TEXT    NOT NULL,
                    sync_rev    INTEGER NOT NULL DEFAULT 0,
                    is_dirty    INTEGER NOT NULL DEFAULT 0 CHECK (is_dirty IN (0, 1)),
                    CHECK (deleted_at IS NULL OR deleted_at = updated_at)
                );
                """.trimIndent()
            )

            connection.execSQL("CREATE INDEX IF NOT EXISTS idx_watch_history_dirty ON watch_history(is_dirty) WHERE is_dirty = 1;")
            connection.execSQL("CREATE INDEX IF NOT EXISTS idx_video_reactions_dirty ON video_reactions(is_dirty) WHERE is_dirty = 1;")
            connection.execSQL("CREATE INDEX IF NOT EXISTS idx_playlists_dirty ON playlists(is_dirty) WHERE is_dirty = 1;")
            connection.execSQL("CREATE INDEX IF NOT EXISTS idx_playlist_items_dirty ON playlist_items(is_dirty) WHERE is_dirty = 1;")
            connection.execSQL("CREATE INDEX IF NOT EXISTS idx_channel_subscriptions_dirty ON channel_subscriptions(is_dirty) WHERE is_dirty = 1;")
            connection.execSQL("CREATE INDEX IF NOT EXISTS idx_user_preferences_sync_dirty ON user_preferences_sync(is_dirty) WHERE is_dirty = 1;")

            // §14.6 Client-only tables
            connection.execSQL(
                """
                CREATE TABLE IF NOT EXISTS sync_state (
                    singleton                INTEGER PRIMARY KEY CHECK (singleton = 1),
                    device_id                TEXT    NOT NULL,
                    server_id                TEXT,
                    server_name              TEXT,
                    server_host              TEXT,
                    http_port                INTEGER NOT NULL DEFAULT 8765,
                    last_sync_rev            INTEGER NOT NULL DEFAULT 0,
                    catalog_rev              INTEGER NOT NULL DEFAULT 0,
                    clock_offset_ms          INTEGER NOT NULL DEFAULT 0,
                    clock_offset_measured_at INTEGER,
                    last_sync_at             INTEGER,
                    last_discovery_at        INTEGER
                );
                """.trimIndent()
            )

            connection.execSQL(
                """
                CREATE TABLE IF NOT EXISTS local_roots (
                    root_id       TEXT    PRIMARY KEY,
                    kind          TEXT    NOT NULL CHECK (kind IN ('media', 'onetok')),
                    location      TEXT    NOT NULL UNIQUE,
                    display_name  TEXT    NOT NULL,
                    status        TEXT    NOT NULL CHECK (status IN ('online', 'offline', 'degraded', 'suspect')),
                    last_scan_at  INTEGER
                );
                """.trimIndent()
            )

            connection.execSQL("PRAGMA user_version = ${ContractConstants.DB_USER_VERSION};")
            connection.execSQL("COMMIT;")
        } catch (t: Throwable) {
            runCatching { connection.execSQL("ROLLBACK;") }
            throw t
        }
    }
}
