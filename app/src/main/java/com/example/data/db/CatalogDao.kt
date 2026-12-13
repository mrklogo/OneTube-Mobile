package com.example.data.db

import androidx.compose.runtime.Immutable
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import com.example.core.DeterministicIds
import com.example.data.model.ChannelRecord
import com.example.data.model.ChapterRecord
import com.example.data.model.CommentRecord
import com.example.data.model.LocalRootRecord
import com.example.data.model.SponsorBlockSegment
import com.example.data.model.SubtitleTrackRecord
import com.example.data.model.VideoDetail
import com.example.data.model.VideoRecord
import com.example.data.model.VideoVariantRecord
import com.example.data.model.VideoWithChannel

/**
 * Queries and writes for catalog, local SAF roots, FTS5 search, feeds, and video details (§7, §8, §11, §13, §14).
 */
class CatalogDao(private val db: OneTubeDatabase) {

    /**
     * §13.1 Home feed: active videos with is_onetok = 0, excluding active video_reactions with not_interested = 1,
     * sorted by upload_date DESC (NULL last), then added_at DESC.
     */
    suspend fun getHomeFeed(): List<VideoWithChannel> = db.read { conn ->
        conn.prepare(
            """
            SELECT v.row_id, v.video_id, v.channel_id, v.title, v.description, v.duration_ms,
                   v.upload_date, v.view_count, v.like_count, v.is_onetok, v.series_id,
                   v.series_title, v.series_position, v.width, v.height, v.has_subtitles,
                   v.has_thumbnail, v.sponsorblock_json, v.is_available, v.added_at, v.updated_at,
                   v.catalog_rev, v.removed_at, v.in_server_catalog, v.in_local_index,
                   c.name AS channel_name, c.avatar_ext,
                   COALESCE(wh.position_ms, 0) AS watch_pos,
                   COALESCE(wh.completed, 0) AS watch_completed,
                   EXISTS(SELECT 1 FROM video_variants vv WHERE vv.video_id = v.video_id AND vv.origin = 'download' AND vv.is_available = 1) AS has_dl,
                   EXISTS(SELECT 1 FROM video_variants vv WHERE vv.video_id = v.video_id AND vv.origin = 'local' AND vv.is_available = 1) AS has_local
            FROM videos v
            JOIN channels c ON c.channel_id = v.channel_id
            LEFT JOIN watch_history wh ON wh.video_id = v.video_id AND wh.deleted_at IS NULL
            LEFT JOIN video_reactions vr ON vr.video_id = v.video_id AND vr.deleted_at IS NULL
            WHERE v.removed_at IS NULL
              AND v.is_onetok = 0
              AND COALESCE(vr.not_interested, 0) = 0
            ORDER BY CASE WHEN v.upload_date IS NULL THEN 1 ELSE 0 END ASC,
                     v.upload_date DESC,
                     v.added_at DESC,
                     v.video_id ASC;
            """.trimIndent()
        ).use { stmt -> readVideoWithChannelList(stmt) }
    }

    /**
     * §14.3 Local FTS5 search, restricted to is_onetok = 0 per §11.1.
     */
    suspend fun searchVideos(rawQuery: String, channelId: String? = null): List<VideoWithChannel> {
        val ftsQuery = DeterministicIds.buildFts5Query(rawQuery) ?: return emptyList()
        return db.read { conn ->
            val sql = buildString {
                append(
                    """
                    SELECT v.row_id, v.video_id, v.channel_id, v.title, v.description, v.duration_ms,
                           v.upload_date, v.view_count, v.like_count, v.is_onetok, v.series_id,
                           v.series_title, v.series_position, v.width, v.height, v.has_subtitles,
                           v.has_thumbnail, v.sponsorblock_json, v.is_available, v.added_at, v.updated_at,
                           v.catalog_rev, v.removed_at, v.in_server_catalog, v.in_local_index,
                           c.name AS channel_name, c.avatar_ext,
                           COALESCE(wh.position_ms, 0) AS watch_pos,
                           COALESCE(wh.completed, 0) AS watch_completed,
                           EXISTS(SELECT 1 FROM video_variants vv WHERE vv.video_id = v.video_id AND vv.origin = 'download' AND vv.is_available = 1) AS has_dl,
                           EXISTS(SELECT 1 FROM video_variants vv WHERE vv.video_id = v.video_id AND vv.origin = 'local' AND vv.is_available = 1) AS has_local
                    FROM videos_fts f
                    JOIN videos v ON v.row_id = f.rowid
                    JOIN channels c ON c.channel_id = v.channel_id
                    LEFT JOIN watch_history wh ON wh.video_id = v.video_id AND wh.deleted_at IS NULL
                    WHERE videos_fts MATCH ?
                      AND v.removed_at IS NULL
                      AND v.is_onetok = 0
                    """.trimIndent()
                )
                if (channelId != null) {
                    append(" AND v.channel_id = ?")
                }
                append(" ORDER BY bm25(videos_fts, 0.0, 10.0, 5.0, 1.0), v.video_id;")
            }
            conn.prepare(sql).use { stmt ->
                stmt.bindText(1, ftsQuery)
                if (channelId != null) {
                    stmt.bindText(2, channelId)
                }
                readVideoWithChannelList(stmt)
            }
        }
    }

    /**
     * §11.2 OneTok feed: active clips with is_onetok = 1, excluding not_interested = 1.
     * Unwatched (no watch_history or completed = 0) come first, then watched; each group shuffled with fixed session seed.
     */
    suspend fun getOneTokFeed(sessionSeed: Long): List<VideoWithChannel> = db.read { conn ->
        val all = conn.prepare(
            """
            SELECT v.row_id, v.video_id, v.channel_id, v.title, v.description, v.duration_ms,
                   v.upload_date, v.view_count, v.like_count, v.is_onetok, v.series_id,
                   v.series_title, v.series_position, v.width, v.height, v.has_subtitles,
                   v.has_thumbnail, v.sponsorblock_json, v.is_available, v.added_at, v.updated_at,
                   v.catalog_rev, v.removed_at, v.in_server_catalog, v.in_local_index,
                   c.name AS channel_name, c.avatar_ext,
                   COALESCE(wh.position_ms, 0) AS watch_pos,
                   COALESCE(wh.completed, 0) AS watch_completed,
                   EXISTS(SELECT 1 FROM video_variants vv WHERE vv.video_id = v.video_id AND vv.origin = 'download' AND vv.is_available = 1) AS has_dl,
                   EXISTS(SELECT 1 FROM video_variants vv WHERE vv.video_id = v.video_id AND vv.origin = 'local' AND vv.is_available = 1) AS has_local
            FROM videos v
            JOIN channels c ON c.channel_id = v.channel_id
            LEFT JOIN watch_history wh ON wh.video_id = v.video_id AND wh.deleted_at IS NULL
            LEFT JOIN video_reactions vr ON vr.video_id = v.video_id AND vr.deleted_at IS NULL
            WHERE v.removed_at IS NULL
              AND v.is_onetok = 1
              AND COALESCE(vr.not_interested, 0) = 0
            ORDER BY v.video_id ASC;
            """.trimIndent()
        ).use { stmt -> readVideoWithChannelList(stmt) }

        val unwatched = all.filter { !it.watchCompleted && it.isPlayable }
            .sortedBy { DeterministicIds.sha256Hex("$sessionSeed:u:${it.video.videoId}") }
        val watched = all.filter { it.watchCompleted && it.isPlayable }
            .sortedBy { DeterministicIds.sha256Hex("$sessionSeed:w:${it.video.videoId}") }
        unwatched + watched
    }

    /**
     * §11.1 Subscriptions feed: is_onetok = 0 videos from actively subscribed channels.
     */
    suspend fun getSubscriptionsFeed(): List<VideoWithChannel> = db.read { conn ->
        conn.prepare(
            """
            SELECT v.row_id, v.video_id, v.channel_id, v.title, v.description, v.duration_ms,
                   v.upload_date, v.view_count, v.like_count, v.is_onetok, v.series_id,
                   v.series_title, v.series_position, v.width, v.height, v.has_subtitles,
                   v.has_thumbnail, v.sponsorblock_json, v.is_available, v.added_at, v.updated_at,
                   v.catalog_rev, v.removed_at, v.in_server_catalog, v.in_local_index,
                   c.name AS channel_name, c.avatar_ext,
                   COALESCE(wh.position_ms, 0) AS watch_pos,
                   COALESCE(wh.completed, 0) AS watch_completed,
                   EXISTS(SELECT 1 FROM video_variants vv WHERE vv.video_id = v.video_id AND vv.origin = 'download' AND vv.is_available = 1) AS has_dl,
                   EXISTS(SELECT 1 FROM video_variants vv WHERE vv.video_id = v.video_id AND vv.origin = 'local' AND vv.is_available = 1) AS has_local
            FROM videos v
            JOIN channels c ON c.channel_id = v.channel_id
            JOIN channel_subscriptions cs ON cs.channel_id = v.channel_id AND cs.deleted_at IS NULL
            LEFT JOIN watch_history wh ON wh.video_id = v.video_id AND wh.deleted_at IS NULL
            LEFT JOIN video_reactions vr ON vr.video_id = v.video_id AND vr.deleted_at IS NULL
            WHERE v.removed_at IS NULL
              AND v.is_onetok = 0
              AND COALESCE(vr.not_interested, 0) = 0
            ORDER BY CASE WHEN v.upload_date IS NULL THEN 1 ELSE 0 END ASC,
                     v.upload_date DESC,
                     v.added_at DESC;
            """.trimIndent()
        ).use { stmt -> readVideoWithChannelList(stmt) }
    }

    suspend fun getSubscribedChannels(): List<ChannelRecord> = db.read { conn ->
        conn.prepare(
            """
            SELECT c.channel_id, c.name, c.norm_name, c.avatar_ext, c.catalog_rev, c.created_at, c.updated_at, c.removed_at,
                   (SELECT COUNT(*) FROM videos v WHERE v.channel_id = c.channel_id AND v.removed_at IS NULL AND v.is_onetok = 0) AS vid_cnt,
                   (SELECT COUNT(*) FROM videos v WHERE v.channel_id = c.channel_id AND v.removed_at IS NULL AND v.is_onetok = 1) AS ot_cnt
            FROM channels c
            JOIN channel_subscriptions cs ON cs.channel_id = c.channel_id AND cs.deleted_at IS NULL
            WHERE c.removed_at IS NULL
            ORDER BY c.norm_name ASC;
            """.trimIndent()
        ).use { stmt ->
            buildList {
                while (stmt.step()) {
                    add(readChannel(stmt))
                }
            }
        }
    }

    suspend fun getChannel(channelId: String): ChannelRecord? = db.read { conn ->
        conn.prepare(
            """
            SELECT c.channel_id, c.name, c.norm_name, c.avatar_ext, c.catalog_rev, c.created_at, c.updated_at, c.removed_at,
                   (SELECT COUNT(*) FROM videos v WHERE v.channel_id = c.channel_id AND v.removed_at IS NULL AND v.is_onetok = 0) AS vid_cnt,
                   (SELECT COUNT(*) FROM videos v WHERE v.channel_id = c.channel_id AND v.removed_at IS NULL AND v.is_onetok = 1) AS ot_cnt
            FROM channels c
            WHERE c.channel_id = ?;
            """.trimIndent()
        ).use { stmt ->
            stmt.bindText(1, channelId)
            if (stmt.step()) readChannel(stmt) else null
        }
    }

    /**
     * §11.1 Channel page videos: is_onetok = 0 only.
     */
    suspend fun getChannelVideos(channelId: String): List<VideoWithChannel> = db.read { conn ->
        conn.prepare(
            """
            SELECT v.row_id, v.video_id, v.channel_id, v.title, v.description, v.duration_ms,
                   v.upload_date, v.view_count, v.like_count, v.is_onetok, v.series_id,
                   v.series_title, v.series_position, v.width, v.height, v.has_subtitles,
                   v.has_thumbnail, v.sponsorblock_json, v.is_available, v.added_at, v.updated_at,
                   v.catalog_rev, v.removed_at, v.in_server_catalog, v.in_local_index,
                   c.name AS channel_name, c.avatar_ext,
                   COALESCE(wh.position_ms, 0) AS watch_pos,
                   COALESCE(wh.completed, 0) AS watch_completed,
                   EXISTS(SELECT 1 FROM video_variants vv WHERE vv.video_id = v.video_id AND vv.origin = 'download' AND vv.is_available = 1) AS has_dl,
                   EXISTS(SELECT 1 FROM video_variants vv WHERE vv.video_id = v.video_id AND vv.origin = 'local' AND vv.is_available = 1) AS has_local
            FROM videos v
            JOIN channels c ON c.channel_id = v.channel_id
            LEFT JOIN watch_history wh ON wh.video_id = v.video_id AND wh.deleted_at IS NULL
            WHERE v.channel_id = ?
              AND v.removed_at IS NULL
              AND v.is_onetok = 0
            ORDER BY CASE WHEN v.upload_date IS NULL THEN 1 ELSE 0 END ASC,
                     v.upload_date DESC,
                     v.added_at DESC;
            """.trimIndent()
        ).use { stmt ->
            stmt.bindText(1, channelId)
            readVideoWithChannelList(stmt)
        }
    }

    /**
     * §13.3 Series queue: all playable videos with same series_id ordered by series_position.
     */
    suspend fun getSeriesVideos(seriesId: String): List<VideoWithChannel> = db.read { conn ->
        conn.prepare(
            """
            SELECT v.row_id, v.video_id, v.channel_id, v.title, v.description, v.duration_ms,
                   v.upload_date, v.view_count, v.like_count, v.is_onetok, v.series_id,
                   v.series_title, v.series_position, v.width, v.height, v.has_subtitles,
                   v.has_thumbnail, v.sponsorblock_json, v.is_available, v.added_at, v.updated_at,
                   v.catalog_rev, v.removed_at, v.in_server_catalog, v.in_local_index,
                   c.name AS channel_name, c.avatar_ext,
                   COALESCE(wh.position_ms, 0) AS watch_pos,
                   COALESCE(wh.completed, 0) AS watch_completed,
                   EXISTS(SELECT 1 FROM video_variants vv WHERE vv.video_id = v.video_id AND vv.origin = 'download' AND vv.is_available = 1) AS has_dl,
                   EXISTS(SELECT 1 FROM video_variants vv WHERE vv.video_id = v.video_id AND vv.origin = 'local' AND vv.is_available = 1) AS has_local
            FROM videos v
            JOIN channels c ON c.channel_id = v.channel_id
            LEFT JOIN watch_history wh ON wh.video_id = v.video_id AND wh.deleted_at IS NULL
            WHERE v.series_id = ?
              AND v.removed_at IS NULL
              AND v.is_onetok = 0
            ORDER BY v.series_position ASC, v.video_id ASC;
            """.trimIndent()
        ).use { stmt ->
            stmt.bindText(1, seriesId)
            readVideoWithChannelList(stmt).filter { it.isPlayable }
        }
    }

    suspend fun getDownloadedVideos(): List<VideoWithChannel> = db.read { conn ->
        conn.prepare(
            """
            SELECT DISTINCT v.row_id, v.video_id, v.channel_id, v.title, v.description, v.duration_ms,
                   v.upload_date, v.view_count, v.like_count, v.is_onetok, v.series_id,
                   v.series_title, v.series_position, v.width, v.height, v.has_subtitles,
                   v.has_thumbnail, v.sponsorblock_json, v.is_available, v.added_at, v.updated_at,
                   v.catalog_rev, v.removed_at, v.in_server_catalog, v.in_local_index,
                   c.name AS channel_name, c.avatar_ext,
                   COALESCE(wh.position_ms, 0) AS watch_pos,
                   COALESCE(wh.completed, 0) AS watch_completed,
                   1 AS has_dl,
                   EXISTS(SELECT 1 FROM video_variants vv2 WHERE vv2.video_id = v.video_id AND vv2.origin = 'local' AND vv2.is_available = 1) AS has_local
            FROM videos v
            JOIN channels c ON c.channel_id = v.channel_id
            JOIN video_variants vv ON vv.video_id = v.video_id AND vv.origin = 'download' AND vv.is_available = 1
            LEFT JOIN watch_history wh ON wh.video_id = v.video_id AND wh.deleted_at IS NULL
            ORDER BY v.updated_at DESC;
            """.trimIndent()
        ).use { stmt -> readVideoWithChannelList(stmt) }
    }

    suspend fun getWatchHistoryVideos(): List<VideoWithChannel> = db.read { conn ->
        conn.prepare(
            """
            SELECT v.row_id, v.video_id, v.channel_id, v.title, v.description, v.duration_ms,
                   v.upload_date, v.view_count, v.like_count, v.is_onetok, v.series_id,
                   v.series_title, v.series_position, v.width, v.height, v.has_subtitles,
                   v.has_thumbnail, v.sponsorblock_json, v.is_available, v.added_at, v.updated_at,
                   v.catalog_rev, v.removed_at, v.in_server_catalog, v.in_local_index,
                   c.name AS channel_name, c.avatar_ext,
                   wh.position_ms AS watch_pos,
                   wh.completed AS watch_completed,
                   EXISTS(SELECT 1 FROM video_variants vv WHERE vv.video_id = v.video_id AND vv.origin = 'download' AND vv.is_available = 1) AS has_dl,
                   EXISTS(SELECT 1 FROM video_variants vv WHERE vv.video_id = v.video_id AND vv.origin = 'local' AND vv.is_available = 1) AS has_local
            FROM watch_history wh
            JOIN videos v ON v.video_id = wh.video_id
            JOIN channels c ON c.channel_id = v.channel_id
            WHERE wh.deleted_at IS NULL
              AND v.removed_at IS NULL
            ORDER BY wh.last_watched_at DESC;
            """.trimIndent()
        ).use { stmt -> readVideoWithChannelList(stmt) }
    }

    suspend fun getPlaylistVideos(playlistId: String): List<VideoWithChannel> = db.read { conn ->
        conn.prepare(
            """
            SELECT v.row_id, v.video_id, v.channel_id, v.title, v.description, v.duration_ms,
                   v.upload_date, v.view_count, v.like_count, v.is_onetok, v.series_id,
                   v.series_title, v.series_position, v.width, v.height, v.has_subtitles,
                   v.has_thumbnail, v.sponsorblock_json, v.is_available, v.added_at, v.updated_at,
                   v.catalog_rev, v.removed_at, v.in_server_catalog, v.in_local_index,
                   c.name AS channel_name, c.avatar_ext,
                   COALESCE(wh.position_ms, 0) AS watch_pos,
                   COALESCE(wh.completed, 0) AS watch_completed,
                   EXISTS(SELECT 1 FROM video_variants vv WHERE vv.video_id = v.video_id AND vv.origin = 'download' AND vv.is_available = 1) AS has_dl,
                   EXISTS(SELECT 1 FROM video_variants vv WHERE vv.video_id = v.video_id AND vv.origin = 'local' AND vv.is_available = 1) AS has_local
            FROM playlist_items pi
            JOIN playlists p ON p.playlist_id = pi.playlist_id AND p.deleted_at IS NULL
            JOIN videos v ON v.video_id = pi.video_id AND v.removed_at IS NULL
            JOIN channels c ON c.channel_id = v.channel_id
            LEFT JOIN watch_history wh ON wh.video_id = v.video_id AND wh.deleted_at IS NULL
            WHERE pi.playlist_id = ?
              AND pi.deleted_at IS NULL
            ORDER BY pi.position ASC, pi.video_id ASC;
            """.trimIndent()
        ).use { stmt ->
            stmt.bindText(1, playlistId)
            readVideoWithChannelList(stmt)
        }
    }

    suspend fun getVideoDetail(videoId: String): VideoDetail? = db.read { conn ->
        val video = conn.prepare(
            """
            SELECT row_id, video_id, channel_id, title, description, duration_ms, upload_date,
                   view_count, like_count, is_onetok, series_id, series_title, series_position,
                   width, height, has_subtitles, has_thumbnail, sponsorblock_json, is_available,
                   added_at, updated_at, catalog_rev, removed_at, in_server_catalog, in_local_index
            FROM videos WHERE video_id = ?;
            """.trimIndent()
        ).use { stmt ->
            stmt.bindText(1, videoId)
            if (stmt.step()) readVideo(stmt, 0) else null
        } ?: return@read null

        val channel = conn.prepare(
            """
            SELECT c.channel_id, c.name, c.norm_name, c.avatar_ext, c.catalog_rev, c.created_at, c.updated_at, c.removed_at,
                   (SELECT COUNT(*) FROM videos v WHERE v.channel_id = c.channel_id AND v.removed_at IS NULL AND v.is_onetok = 0) AS vid_cnt,
                   (SELECT COUNT(*) FROM videos v WHERE v.channel_id = c.channel_id AND v.removed_at IS NULL AND v.is_onetok = 1) AS ot_cnt
            FROM channels c WHERE c.channel_id = ?;
            """.trimIndent()
        ).use { stmt ->
            stmt.bindText(1, video.channelId)
            if (stmt.step()) readChannel(stmt) else null
        } ?: return@read null

        val variants = conn.prepare(
            """
            SELECT variant_id, video_id, origin, root_id, rel_path, location, container, width, height,
                   video_codec, audio_codec, bitrate_kbps, size_bytes, mtime_ns, info_mtime_ns, etag,
                   is_primary, is_available
            FROM video_variants
            WHERE video_id = ?
            ORDER BY CASE origin WHEN 'download' THEN 0 WHEN 'local' THEN 1 ELSE 2 END ASC,
                     height DESC, size_bytes DESC;
            """.trimIndent()
        ).use { stmt ->
            stmt.bindText(1, videoId)
            buildList {
                while (stmt.step()) {
                    add(readVariant(stmt))
                }
            }
        }

        val subtitles = conn.prepare(
            """
            SELECT track_id, video_id, variant_id, source, stream_index, sidecar_name, codec, kind,
                   language, label, is_forced, is_default_in_file
            FROM subtitle_tracks
            WHERE video_id = ?
            ORDER BY variant_id ASC,
                     CASE source WHEN 'embedded' THEN 0 ELSE 1 END ASC,
                     COALESCE(stream_index, 999999) ASC,
                     label ASC;
            """.trimIndent()
        ).use { stmt ->
            stmt.bindText(1, videoId)
            buildList {
                while (stmt.step()) {
                    add(
                        SubtitleTrackRecord(
                            trackId = stmt.getText(0),
                            videoId = stmt.getText(1),
                            variantId = stmt.getText(2),
                            source = stmt.getText(3),
                            streamIndex = if (stmt.isNull(4)) null else stmt.getInt(4),
                            sidecarName = if (stmt.isNull(5)) null else stmt.getText(5),
                            codec = stmt.getText(6),
                            kind = stmt.getText(7),
                            language = if (stmt.isNull(8)) null else stmt.getText(8),
                            label = stmt.getText(9),
                            isForced = stmt.getInt(10) == 1,
                            isDefaultInFile = stmt.getInt(11) == 1
                        )
                    )
                }
            }
        }

        val chapters = conn.prepare(
            "SELECT video_id, idx, start_ms, end_ms, title FROM chapters WHERE video_id = ? ORDER BY idx ASC;"
        ).use { stmt ->
            stmt.bindText(1, videoId)
            buildList {
                while (stmt.step()) {
                    add(
                        ChapterRecord(
                            videoId = stmt.getText(0),
                            idx = stmt.getInt(1),
                            startMs = stmt.getLong(2),
                            endMs = stmt.getLong(3),
                            title = stmt.getText(4)
                        )
                    )
                }
            }
        }

        val comments = conn.prepare(
            "SELECT video_id, rank, comment_id, author, text, like_count, published_at, is_pinned FROM comments_cache WHERE video_id = ? ORDER BY rank ASC;"
        ).use { stmt ->
            stmt.bindText(1, videoId)
            buildList {
                while (stmt.step()) {
                    add(
                        CommentRecord(
                            videoId = stmt.getText(0),
                            rank = stmt.getInt(1),
                            commentId = stmt.getText(2),
                            author = stmt.getText(3),
                            text = stmt.getText(4),
                            likeCount = stmt.getLong(5),
                            publishedAt = if (stmt.isNull(6)) null else stmt.getLong(6),
                            isPinned = stmt.getInt(7) == 1
                        )
                    )
                }
            }
        }

        val watchHistory = conn.prepare(
            """
            SELECT video_id, position_ms, duration_ms, completed, watch_count, last_watched_at,
                   updated_at, deleted_at, device_id, sync_rev, is_dirty
            FROM watch_history WHERE video_id = ? AND deleted_at IS NULL;
            """.trimIndent()
        ).use { stmt ->
            stmt.bindText(1, videoId)
            if (stmt.step()) SyncDao.readWatchHistory(stmt) else null
        }

        val reaction = conn.prepare(
            """
            SELECT video_id, reaction, not_interested, updated_at, deleted_at, device_id, sync_rev, is_dirty
            FROM video_reactions WHERE video_id = ? AND deleted_at IS NULL;
            """.trimIndent()
        ).use { stmt ->
            stmt.bindText(1, videoId)
            if (stmt.step()) SyncDao.readVideoReaction(stmt) else null
        }

        val isSubscribed = conn.prepare(
            "SELECT COUNT(*) FROM channel_subscriptions WHERE channel_id = ? AND deleted_at IS NULL;"
        ).use { stmt ->
            stmt.bindText(1, video.channelId)
            stmt.step() && stmt.getInt(0) > 0
        }

        VideoDetail(
            video = video,
            channel = channel,
            variants = variants,
            subtitleTracks = subtitles,
            chapters = chapters,
            sponsorBlockSegments = SponsorBlockSegment.parseList(video.sponsorblockJson),
            comments = comments,
            watchHistory = watchHistory,
            reaction = reaction,
            isSubscribed = isSubscribed
        )
    }

    suspend fun getLocalRoots(): List<LocalRootRecord> = db.read { conn ->
        conn.prepare(
            "SELECT root_id, kind, location, display_name, status, last_scan_at FROM local_roots ORDER BY kind ASC, display_name ASC;"
        ).use { stmt ->
            buildList {
                while (stmt.step()) {
                    add(
                        LocalRootRecord(
                            rootId = stmt.getText(0),
                            kind = stmt.getText(1),
                            location = stmt.getText(2),
                            displayName = stmt.getText(3),
                            status = stmt.getText(4),
                            lastScanAt = if (stmt.isNull(5)) null else stmt.getLong(5)
                        )
                    )
                }
            }
        }
    }

    suspend fun upsertLocalRoot(root: LocalRootRecord) = db.writeTransaction { conn ->
        conn.prepare(
            """
            INSERT INTO local_roots(root_id, kind, location, display_name, status, last_scan_at)
            VALUES (?, ?, ?, ?, ?, ?)
            ON CONFLICT(root_id) DO UPDATE SET
                kind = excluded.kind,
                location = excluded.location,
                display_name = excluded.display_name,
                status = excluded.status,
                last_scan_at = excluded.last_scan_at;
            """.trimIndent()
        ).use { stmt ->
            stmt.bindText(1, root.rootId)
            stmt.bindText(2, root.kind)
            stmt.bindText(3, root.location)
            stmt.bindText(4, root.displayName)
            stmt.bindText(5, root.status)
            if (root.lastScanAt == null) stmt.bindNull(6) else stmt.bindLong(6, root.lastScanAt)
            stmt.step()
        }
    }

    suspend fun removeLocalRoot(rootId: String) = db.writeTransaction { conn ->
        // §10.2.5 explicit user action removes variants belonging to this root
        conn.prepare("DELETE FROM video_variants WHERE root_id = ? AND origin = 'local';").use {
            it.bindText(1, rootId)
            it.step()
        }
        conn.prepare("DELETE FROM local_roots WHERE root_id = ?;").use {
            it.bindText(1, rootId)
            it.step()
        }
        reconcileOrphanedCatalogRows(conn)
    }

    suspend fun saveVideoDetailFromServer(
        video: VideoRecord,
        channel: ChannelRecord,
        variants: List<VideoVariantRecord>,
        subtitles: List<SubtitleTrackRecord>,
        chapters: List<ChapterRecord>,
        comments: List<CommentRecord>
    ) = db.writeTransaction { conn ->
        upsertChannel(conn, channel)
        upsertServerVideo(conn, video)

        // Replace server variants (preserve local & download variants)
        conn.prepare("DELETE FROM video_variants WHERE video_id = ? AND origin = 'server';").use {
            it.bindText(1, video.videoId)
            it.step()
        }
        for (v in variants) {
            upsertVariant(conn, v)
        }

        // Replace subtitles belonging to server variants
        conn.prepare(
            "DELETE FROM subtitle_tracks WHERE video_id = ? AND variant_id NOT IN (SELECT variant_id FROM video_variants WHERE video_id = ? AND origin IN ('local', 'download'));"
        ).use {
            it.bindText(1, video.videoId)
            it.bindText(2, video.videoId)
            it.step()
        }
        for (st in subtitles) {
            upsertSubtitleTrack(conn, st)
        }

        // Replace chapters & comments
        conn.prepare("DELETE FROM chapters WHERE video_id = ?;").use {
            it.bindText(1, video.videoId)
            it.step()
        }
        for (ch in chapters) {
            conn.prepare(
                "INSERT INTO chapters(video_id, idx, start_ms, end_ms, title) VALUES (?, ?, ?, ?, ?);"
            ).use { stmt ->
                stmt.bindText(1, ch.videoId)
                stmt.bindInt(2, ch.idx)
                stmt.bindLong(3, ch.startMs)
                stmt.bindLong(4, ch.endMs)
                stmt.bindText(5, ch.title)
                stmt.step()
            }
        }

        conn.prepare("DELETE FROM comments_cache WHERE video_id = ?;").use {
            it.bindText(1, video.videoId)
            it.step()
        }
        for (cm in comments) {
            conn.prepare(
                """
                INSERT INTO comments_cache(video_id, rank, comment_id, author, text, like_count, published_at, is_pinned)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?);
                """.trimIndent()
            ).use { stmt ->
                stmt.bindText(1, cm.videoId)
                stmt.bindInt(2, cm.rank)
                stmt.bindText(3, cm.commentId)
                stmt.bindText(4, cm.author)
                stmt.bindText(5, cm.text)
                stmt.bindLong(6, cm.likeCount)
                if (cm.publishedAt == null) stmt.bindNull(7) else stmt.bindLong(7, cm.publishedAt)
                stmt.bindInt(8, if (cm.isPinned) 1 else 0)
                stmt.step()
            }
        }
    }

    suspend fun upsertDownloadVariant(variant: VideoVariantRecord) = db.writeTransaction { conn ->
        upsertVariant(conn, variant)
    }

    suspend fun deleteDownloadVariant(videoId: String) = db.writeTransaction { conn ->
        conn.prepare("DELETE FROM video_variants WHERE video_id = ? AND origin = 'download';").use {
            it.bindText(1, videoId)
            it.step()
        }
        reconcileOrphanedCatalogRows(conn)
    }

    suspend fun getDownloadVariants(videoId: String): List<VideoVariantRecord> = db.read { conn ->
        conn.prepare(
            """
            SELECT variant_id, video_id, origin, root_id, rel_path, location, container, width, height,
                   video_codec, audio_codec, bitrate_kbps, size_bytes, mtime_ns, info_mtime_ns, etag,
                   is_primary, is_available
            FROM video_variants WHERE video_id = ? AND origin = 'download';
            """.trimIndent()
        ).use { stmt ->
            stmt.bindText(1, videoId)
            buildList {
                while (stmt.step()) add(readVariant(stmt))
            }
        }
    }

    suspend fun getDownloadedVariantsWithHistory(): List<DownloadedVariantInfo> = db.read { conn ->
        conn.prepare(
            """
            SELECT vv.video_id, vv.size_bytes, COALESCE(vv.mtime_ns, 0),
                   COALESCE(wh.completed, 0), COALESCE(wh.last_watched_at, 0)
            FROM video_variants vv
            LEFT JOIN watch_history wh ON wh.video_id = vv.video_id AND wh.deleted_at IS NULL
            WHERE vv.origin = 'download' AND vv.is_available = 1;
            """.trimIndent()
        ).use { stmt ->
            buildList {
                while (stmt.step()) {
                    add(
                        DownloadedVariantInfo(
                            videoId = stmt.getText(0),
                            sizeBytes = stmt.getLong(1),
                            mtimeNs = stmt.getLong(2),
                            completed = stmt.getInt(3) == 1,
                            lastWatchedAt = stmt.getLong(4)
                        )
                    )
                }
            }
        }
    }

    suspend fun searchChannels(rawQuery: String): List<ChannelRecord> {
        val norm = DeterministicIds.norm(rawQuery)
        if (norm.isBlank()) return emptyList()
        return db.read { conn ->
            conn.prepare(
                """
                SELECT c.channel_id, c.name, c.norm_name, c.avatar_ext, c.catalog_rev, c.created_at, c.updated_at, c.removed_at,
                       (SELECT COUNT(*) FROM videos v WHERE v.channel_id = c.channel_id AND v.removed_at IS NULL AND v.is_onetok = 0) AS vid_cnt,
                       (SELECT COUNT(*) FROM videos v WHERE v.channel_id = c.channel_id AND v.removed_at IS NULL AND v.is_onetok = 1) AS ot_cnt
                FROM channels c
                WHERE c.removed_at IS NULL
                  AND (c.norm_name LIKE ? OR LOWER(c.name) LIKE ?)
                ORDER BY CASE WHEN c.norm_name LIKE ? THEN 0 ELSE 1 END ASC,
                         c.norm_name ASC
                LIMIT 25;
                """.trimIndent()
            ).use { stmt ->
                stmt.bindText(1, "%$norm%")
                stmt.bindText(2, "%${rawQuery.trim().lowercase()}%")
                stmt.bindText(3, "$norm%")
                buildList { while (stmt.step()) add(readChannel(stmt)) }
            }
        }
    }

    suspend fun searchPlaylists(rawQuery: String): List<com.example.data.model.PlaylistRecord> {
        val needle = rawQuery.trim().lowercase()
        if (needle.isBlank()) return emptyList()
        return db.read { conn ->
            conn.prepare(
                """
                SELECT p.playlist_id, p.title, p.description, p.created_at, p.updated_at, p.deleted_at,
                       p.device_id, p.sync_rev, p.is_dirty,
                       (SELECT COUNT(*) FROM playlist_items pi WHERE pi.playlist_id = p.playlist_id AND pi.deleted_at IS NULL) AS item_cnt
                FROM playlists p
                WHERE p.deleted_at IS NULL
                  AND (LOWER(p.title) LIKE ? OR LOWER(p.description) LIKE ?)
                ORDER BY p.title ASC
                LIMIT 25;
                """.trimIndent()
            ).use { stmt ->
                stmt.bindText(1, "%$needle%")
                stmt.bindText(2, "%$needle%")
                buildList {
                    while (stmt.step()) {
                        add(
                            com.example.data.model.PlaylistRecord(
                                playlistId = stmt.getText(0),
                                title = stmt.getText(1),
                                description = stmt.getText(2),
                                createdAt = stmt.getLong(3),
                                updatedAt = stmt.getLong(4),
                                deletedAt = if (stmt.isNull(5)) null else stmt.getLong(5),
                                deviceId = stmt.getText(6),
                                syncRev = stmt.getLong(7),
                                isDirty = stmt.getInt(8) == 1,
                                itemCount = stmt.getInt(9)
                            )
                        )
                    }
                }
            }
        }
    }

    suspend fun getLikedVideos(): List<VideoWithChannel> = db.read { conn ->
        conn.prepare(
            """
            SELECT v.row_id, v.video_id, v.channel_id, v.title, v.description, v.duration_ms,
                   v.upload_date, v.view_count, v.like_count, v.is_onetok, v.series_id,
                   v.series_title, v.series_position, v.width, v.height, v.has_subtitles,
                   v.has_thumbnail, v.sponsorblock_json, v.is_available, v.added_at, v.updated_at,
                   v.catalog_rev, v.removed_at, v.in_server_catalog, v.in_local_index,
                   c.name AS channel_name, c.avatar_ext,
                   COALESCE(wh.position_ms, 0) AS watch_pos,
                   COALESCE(wh.completed, 0) AS watch_completed,
                   EXISTS(SELECT 1 FROM video_variants vv WHERE vv.video_id = v.video_id AND vv.origin = 'download' AND vv.is_available = 1) AS has_dl,
                   EXISTS(SELECT 1 FROM video_variants vv WHERE vv.video_id = v.video_id AND vv.origin = 'local' AND vv.is_available = 1) AS has_local
            FROM video_reactions vr
            JOIN videos v ON v.video_id = vr.video_id AND v.removed_at IS NULL
            JOIN channels c ON c.channel_id = v.channel_id
            LEFT JOIN watch_history wh ON wh.video_id = v.video_id AND wh.deleted_at IS NULL
            WHERE vr.deleted_at IS NULL
              AND vr.reaction = 1
            ORDER BY vr.updated_at DESC;
            """.trimIndent()
        ).use { stmt -> readVideoWithChannelList(stmt) }
    }

    suspend fun getWatchHistoryWithTimestamps(): List<HistoryEntryWithVideo> = db.read { conn ->
        conn.prepare(
            """
            SELECT v.row_id, v.video_id, v.channel_id, v.title, v.description, v.duration_ms,
                   v.upload_date, v.view_count, v.like_count, v.is_onetok, v.series_id,
                   v.series_title, v.series_position, v.width, v.height, v.has_subtitles,
                   v.has_thumbnail, v.sponsorblock_json, v.is_available, v.added_at, v.updated_at,
                   v.catalog_rev, v.removed_at, v.in_server_catalog, v.in_local_index,
                   c.name AS channel_name, c.avatar_ext,
                   wh.position_ms AS watch_pos,
                   wh.completed AS watch_completed,
                   EXISTS(SELECT 1 FROM video_variants vv WHERE vv.video_id = v.video_id AND vv.origin = 'download' AND vv.is_available = 1) AS has_dl,
                   EXISTS(SELECT 1 FROM video_variants vv WHERE vv.video_id = v.video_id AND vv.origin = 'local' AND vv.is_available = 1) AS has_local,
                   wh.last_watched_at
            FROM watch_history wh
            JOIN videos v ON v.video_id = wh.video_id
            JOIN channels c ON c.channel_id = v.channel_id
            WHERE wh.deleted_at IS NULL
              AND v.removed_at IS NULL
            ORDER BY wh.last_watched_at DESC;
            """.trimIndent()
        ).use { stmt ->
            buildList {
                while (stmt.step()) {
                    val video = readVideo(stmt, 0)
                    val vwc = VideoWithChannel(
                        video = video,
                        channelName = stmt.getText(25),
                        channelAvatarExt = if (stmt.isNull(26)) null else stmt.getText(26),
                        watchPositionMs = stmt.getLong(27),
                        watchCompleted = stmt.getInt(28) == 1,
                        hasDownloadVariant = stmt.getInt(29) == 1,
                        hasLocalVariant = stmt.getInt(30) == 1
                    )
                    add(HistoryEntryWithVideo(item = vwc, lastWatchedAt = stmt.getLong(31)))
                }
            }
        }
    }

    suspend fun getFolderPathsByVideoId(): Map<String, String> = db.read { conn ->
        conn.prepare(
            "SELECT video_id, rel_path FROM video_variants WHERE rel_path IS NOT NULL AND length(rel_path) > 0;"
        ).use { stmt ->
            buildMap {
                while (stmt.step()) {
                    put(stmt.getText(0), stmt.getText(1))
                }
            }
        }
    }

    suspend fun getPrimaryCodecsByVideoId(): Map<String, String> = db.read { conn ->
        conn.prepare(
            """
            SELECT video_id, video_codec
            FROM video_variants
            WHERE is_available = 1 AND video_codec IS NOT NULL AND length(video_codec) > 0
            ORDER BY is_primary DESC, height DESC;
            """.trimIndent()
        ).use { stmt ->
            buildMap {
                while (stmt.step()) {
                    val vid = stmt.getText(0)
                    if (!containsKey(vid)) {
                        put(vid, stmt.getText(1))
                    }
                }
            }
        }
    }

    suspend fun getSavedFolderSeries(): List<SeriesSummary> = db.read { conn ->
        val videos = conn.prepare(
            """
            SELECT v.row_id, v.video_id, v.channel_id, v.title, v.description, v.duration_ms,
                   v.upload_date, v.view_count, v.like_count, v.is_onetok, v.series_id,
                   v.series_title, v.series_position, v.width, v.height, v.has_subtitles,
                   v.has_thumbnail, v.sponsorblock_json, v.is_available, v.added_at, v.updated_at,
                   v.catalog_rev, v.removed_at, v.in_server_catalog, v.in_local_index,
                   c.name AS channel_name, c.avatar_ext,
                   COALESCE(wh.position_ms, 0) AS watch_pos,
                   COALESCE(wh.completed, 0) AS watch_completed,
                   EXISTS(SELECT 1 FROM video_variants vv WHERE vv.video_id = v.video_id AND vv.origin = 'download' AND vv.is_available = 1) AS has_dl,
                   EXISTS(SELECT 1 FROM video_variants vv WHERE vv.video_id = v.video_id AND vv.origin = 'local' AND vv.is_available = 1) AS has_local
            FROM videos v
            JOIN channels c ON c.channel_id = v.channel_id
            LEFT JOIN watch_history wh ON wh.video_id = v.video_id AND wh.deleted_at IS NULL
            WHERE v.removed_at IS NULL
              AND v.is_onetok = 0
              AND v.series_id IS NOT NULL
            ORDER BY v.series_title ASC, v.series_position ASC, v.video_id ASC;
            """.trimIndent()
        ).use { stmt -> readVideoWithChannelList(stmt) }

        videos.groupBy { it.video.seriesId!! }.map { (sid, eps) ->
            val first = eps.first()
            val nextUnwatched = eps.firstOrNull { !it.watchCompleted } ?: first
            SeriesSummary(
                seriesId = sid,
                seriesTitle = first.video.seriesTitle ?: first.video.title,
                channelId = first.video.channelId,
                channelName = first.channelName,
                episodeCount = eps.size,
                nextVideoId = nextUnwatched.video.videoId,
                coverVideo = first,
                episodes = eps
            )
        }
    }

    companion object {
        fun upsertChannel(conn: SQLiteConnection, channel: ChannelRecord) {
            val existingName = conn.prepare(
                "SELECT name FROM channels WHERE channel_id = ?;"
            ).use { stmt ->
                stmt.bindText(1, channel.channelId)
                if (stmt.step()) stmt.getText(0) else null
            }
            val canonicalName = if (existingName != null && existingName.isNotBlank()) {
                if (com.example.core.DeterministicIds.compareNatural(channel.name, existingName) < 0) {
                    channel.name
                } else {
                    existingName
                }
            } else {
                channel.name
            }

            conn.prepare(
                """
                INSERT INTO channels(channel_id, name, norm_name, avatar_ext, catalog_rev, created_at, updated_at, removed_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, NULL)
                ON CONFLICT(channel_id) DO UPDATE SET
                    name = excluded.name,
                    norm_name = excluded.norm_name,
                    avatar_ext = COALESCE(excluded.avatar_ext, channels.avatar_ext),
                    catalog_rev = CASE WHEN excluded.catalog_rev > 0 THEN excluded.catalog_rev ELSE channels.catalog_rev END,
                    updated_at = excluded.updated_at,
                    removed_at = NULL;
                """.trimIndent()
            ).use { stmt ->
                stmt.bindText(1, channel.channelId)
                stmt.bindText(2, canonicalName)
                stmt.bindText(3, channel.normName)
                if (channel.avatarExt == null) stmt.bindNull(4) else stmt.bindText(4, channel.avatarExt)
                stmt.bindLong(5, channel.catalogRev)
                stmt.bindLong(6, channel.createdAt)
                stmt.bindLong(7, channel.updatedAt)
                stmt.step()
            }
        }

        fun upsertServerVideo(conn: SQLiteConnection, v: VideoRecord) {
            conn.prepare(
                """
                INSERT INTO videos(
                    video_id, channel_id, title, description, duration_ms, upload_date,
                    view_count, like_count, is_onetok, series_id, series_title, series_position,
                    width, height, has_subtitles, has_thumbnail, sponsorblock_json, is_available,
                    added_at, updated_at, catalog_rev, removed_at, in_server_catalog, in_local_index
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, 1, 0)
                ON CONFLICT(video_id) DO UPDATE SET
                    channel_id = excluded.channel_id,
                    title = excluded.title,
                    description = CASE WHEN length(excluded.description) > 0 THEN excluded.description ELSE videos.description END,
                    duration_ms = excluded.duration_ms,
                    upload_date = excluded.upload_date,
                    view_count = excluded.view_count,
                    like_count = excluded.like_count,
                    is_onetok = excluded.is_onetok,
                    series_id = excluded.series_id,
                    series_title = excluded.series_title,
                    series_position = excluded.series_position,
                    width = excluded.width,
                    height = excluded.height,
                    has_subtitles = excluded.has_subtitles,
                    has_thumbnail = excluded.has_thumbnail,
                    sponsorblock_json = CASE WHEN excluded.sponsorblock_json != '[]' THEN excluded.sponsorblock_json ELSE videos.sponsorblock_json END,
                    is_available = excluded.is_available,
                    added_at = excluded.added_at,
                    updated_at = excluded.updated_at,
                    catalog_rev = excluded.catalog_rev,
                    removed_at = NULL,
                    in_server_catalog = 1;
                """.trimIndent()
            ).use { stmt ->
                bindVideoCommon(stmt, v)
                stmt.step()
            }
        }

        fun upsertLocalVideo(conn: SQLiteConnection, v: VideoRecord) {
            // §14.6.3: Metadata of a video that exists both on server and locally comes from server
            conn.prepare(
                """
                INSERT INTO videos(
                    video_id, channel_id, title, description, duration_ms, upload_date,
                    view_count, like_count, is_onetok, series_id, series_title, series_position,
                    width, height, has_subtitles, has_thumbnail, sponsorblock_json, is_available,
                    added_at, updated_at, catalog_rev, removed_at, in_server_catalog, in_local_index
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, NULL, 0, 1)
                ON CONFLICT(video_id) DO UPDATE SET
                    channel_id = CASE WHEN videos.in_server_catalog = 1 THEN videos.channel_id ELSE excluded.channel_id END,
                    title = CASE WHEN videos.in_server_catalog = 1 THEN videos.title ELSE excluded.title END,
                    description = CASE WHEN videos.in_server_catalog = 1 THEN videos.description ELSE excluded.description END,
                    duration_ms = CASE WHEN videos.in_server_catalog = 1 THEN videos.duration_ms ELSE excluded.duration_ms END,
                    upload_date = CASE WHEN videos.in_server_catalog = 1 THEN videos.upload_date ELSE excluded.upload_date END,
                    view_count = CASE WHEN videos.in_server_catalog = 1 THEN videos.view_count ELSE excluded.view_count END,
                    like_count = CASE WHEN videos.in_server_catalog = 1 THEN videos.like_count ELSE excluded.like_count END,
                    is_onetok = CASE WHEN videos.in_server_catalog = 1 THEN videos.is_onetok ELSE excluded.is_onetok END,
                    series_id = CASE WHEN videos.in_server_catalog = 1 THEN videos.series_id ELSE excluded.series_id END,
                    series_title = CASE WHEN videos.in_server_catalog = 1 THEN videos.series_title ELSE excluded.series_title END,
                    series_position = CASE WHEN videos.in_server_catalog = 1 THEN videos.series_position ELSE excluded.series_position END,
                    width = CASE WHEN videos.in_server_catalog = 1 THEN videos.width ELSE excluded.width END,
                    height = CASE WHEN videos.in_server_catalog = 1 THEN videos.height ELSE excluded.height END,
                    has_subtitles = CASE WHEN videos.in_server_catalog = 1 THEN (videos.has_subtitles OR excluded.has_subtitles) ELSE excluded.has_subtitles END,
                    has_thumbnail = CASE WHEN videos.in_server_catalog = 1 THEN (videos.has_thumbnail OR excluded.has_thumbnail) ELSE excluded.has_thumbnail END,
                    sponsorblock_json = CASE WHEN videos.in_server_catalog = 1 THEN videos.sponsorblock_json ELSE excluded.sponsorblock_json END,
                    is_available = CASE WHEN videos.is_available = 1 OR excluded.is_available = 1 THEN 1 ELSE 0 END,
                    updated_at = excluded.updated_at,
                    in_local_index = 1;
                """.trimIndent()
            ).use { stmt ->
                bindVideoCommon(stmt, v, bindCatalogRev = false)
                stmt.step()
            }
        }

        private fun bindVideoCommon(stmt: SQLiteStatement, v: VideoRecord, bindCatalogRev: Boolean = true) {
            stmt.bindText(1, v.videoId)
            stmt.bindText(2, v.channelId)
            stmt.bindText(3, v.title)
            stmt.bindText(4, v.description)
            stmt.bindLong(5, v.durationMs)
            if (v.uploadDate == null) stmt.bindNull(6) else stmt.bindText(6, v.uploadDate)
            if (v.viewCount == null) stmt.bindNull(7) else stmt.bindLong(7, v.viewCount)
            if (v.likeCount == null) stmt.bindNull(8) else stmt.bindLong(8, v.likeCount)
            stmt.bindInt(9, if (v.isOneTok) 1 else 0)
            if (v.seriesId == null) stmt.bindNull(10) else stmt.bindText(10, v.seriesId)
            if (v.seriesTitle == null) stmt.bindNull(11) else stmt.bindText(11, v.seriesTitle)
            if (v.seriesPosition == null) stmt.bindNull(12) else stmt.bindInt(12, v.seriesPosition)
            stmt.bindInt(13, v.width)
            stmt.bindInt(14, v.height)
            stmt.bindInt(15, if (v.hasSubtitles) 1 else 0)
            stmt.bindInt(16, if (v.hasThumbnail) 1 else 0)
            stmt.bindText(17, v.sponsorblockJson)
            stmt.bindInt(18, if (v.isAvailable) 1 else 0)
            stmt.bindLong(19, v.addedAt)
            stmt.bindLong(20, v.updatedAt)
            if (bindCatalogRev) {
                stmt.bindLong(21, v.catalogRev)
            }
        }

        fun upsertVariant(conn: SQLiteConnection, v: VideoVariantRecord) {
            conn.prepare(
                """
                INSERT INTO video_variants(
                    variant_id, video_id, origin, root_id, rel_path, location, container,
                    width, height, video_codec, audio_codec, bitrate_kbps, size_bytes,
                    mtime_ns, info_mtime_ns, etag, is_primary, is_available
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(variant_id) DO UPDATE SET
                    video_id = excluded.video_id,
                    origin = excluded.origin,
                    root_id = excluded.root_id,
                    rel_path = excluded.rel_path,
                    location = excluded.location,
                    container = excluded.container,
                    width = excluded.width,
                    height = excluded.height,
                    video_codec = excluded.video_codec,
                    audio_codec = excluded.audio_codec,
                    bitrate_kbps = excluded.bitrate_kbps,
                    size_bytes = excluded.size_bytes,
                    mtime_ns = excluded.mtime_ns,
                    info_mtime_ns = excluded.info_mtime_ns,
                    etag = excluded.etag,
                    is_primary = excluded.is_primary,
                    is_available = excluded.is_available;
                """.trimIndent()
            ).use { stmt ->
                stmt.bindText(1, v.variantId)
                stmt.bindText(2, v.videoId)
                stmt.bindText(3, v.origin)
                if (v.rootId == null) stmt.bindNull(4) else stmt.bindText(4, v.rootId)
                if (v.relPath == null) stmt.bindNull(5) else stmt.bindText(5, v.relPath)
                if (v.location == null) stmt.bindNull(6) else stmt.bindText(6, v.location)
                stmt.bindText(7, v.container)
                stmt.bindInt(8, v.width)
                stmt.bindInt(9, v.height)
                if (v.videoCodec == null) stmt.bindNull(10) else stmt.bindText(10, v.videoCodec)
                if (v.audioCodec == null) stmt.bindNull(11) else stmt.bindText(11, v.audioCodec)
                if (v.bitrateKbps == null) stmt.bindNull(12) else stmt.bindInt(12, v.bitrateKbps)
                stmt.bindLong(13, v.sizeBytes)
                if (v.mtimeNs == null) stmt.bindNull(14) else stmt.bindLong(14, v.mtimeNs)
                if (v.infoMtimeNs == null) stmt.bindNull(15) else stmt.bindLong(15, v.infoMtimeNs)
                if (v.etag == null) stmt.bindNull(16) else stmt.bindText(16, v.etag)
                stmt.bindInt(17, if (v.isPrimary) 1 else 0)
                stmt.bindInt(18, if (v.isAvailable) 1 else 0)
                stmt.step()
            }
        }

        fun upsertSubtitleTrack(conn: SQLiteConnection, st: SubtitleTrackRecord) {
            conn.prepare(
                """
                INSERT INTO subtitle_tracks(
                    track_id, video_id, variant_id, source, stream_index, sidecar_name,
                    codec, kind, language, label, is_forced, is_default_in_file
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(track_id) DO UPDATE SET
                    codec = excluded.codec,
                    kind = excluded.kind,
                    language = excluded.language,
                    label = excluded.label,
                    is_forced = excluded.is_forced,
                    is_default_in_file = excluded.is_default_in_file;
                """.trimIndent()
            ).use { stmt ->
                stmt.bindText(1, st.trackId)
                stmt.bindText(2, st.videoId)
                stmt.bindText(3, st.variantId)
                stmt.bindText(4, st.source)
                if (st.streamIndex == null) stmt.bindNull(5) else stmt.bindInt(5, st.streamIndex)
                if (st.sidecarName == null) stmt.bindNull(6) else stmt.bindText(6, st.sidecarName)
                stmt.bindText(7, st.codec)
                stmt.bindText(8, st.kind)
                if (st.language == null) stmt.bindNull(9) else stmt.bindText(9, st.language)
                stmt.bindText(10, st.label)
                stmt.bindInt(11, if (st.isForced) 1 else 0)
                stmt.bindInt(12, if (st.isDefaultInFile) 1 else 0)
                stmt.step()
            }
        }

        /**
         * §14.6.2 Reconcile video & channel lifecycle:
         * - Update in_local_index based on remaining local variants.
         * - Delete video rows where in_server_catalog = 0 AND in_local_index = 0 AND no download variants remain.
         * - Delete channel rows with no referencing videos.
         */
        fun reconcileOrphanedCatalogRows(conn: SQLiteConnection) {
            conn.prepare(
                """
                UPDATE videos
                   SET in_local_index = CASE
                       WHEN EXISTS(SELECT 1 FROM video_variants vv WHERE vv.video_id = videos.video_id AND vv.origin = 'local')
                       THEN 1 ELSE 0 END;
                """.trimIndent()
            ).use { it.step() }

            conn.prepare(
                """
                DELETE FROM videos
                 WHERE in_server_catalog = 0
                   AND in_local_index = 0
                   AND NOT EXISTS(SELECT 1 FROM video_variants vv WHERE vv.video_id = videos.video_id AND vv.origin = 'download');
                """.trimIndent()
            ).use { it.step() }

            conn.prepare(
                """
                DELETE FROM channels
                 WHERE NOT EXISTS(SELECT 1 FROM videos v WHERE v.channel_id = channels.channel_id);
                """.trimIndent()
            ).use { it.step() }
        }

        private fun readVideoWithChannelList(stmt: SQLiteStatement): List<VideoWithChannel> = buildList {
            while (stmt.step()) {
                val video = readVideo(stmt, 0)
                add(
                    VideoWithChannel(
                        video = video,
                        channelName = stmt.getText(25),
                        channelAvatarExt = if (stmt.isNull(26)) null else stmt.getText(26),
                        watchPositionMs = stmt.getLong(27),
                        watchCompleted = stmt.getInt(28) == 1,
                        hasDownloadVariant = stmt.getInt(29) == 1,
                        hasLocalVariant = stmt.getInt(30) == 1
                    )
                )
            }
        }

        private fun readVideo(stmt: SQLiteStatement, offset: Int): VideoRecord = VideoRecord(
            rowId = stmt.getLong(offset + 0),
            videoId = stmt.getText(offset + 1),
            channelId = stmt.getText(offset + 2),
            title = stmt.getText(offset + 3),
            description = stmt.getText(offset + 4),
            durationMs = stmt.getLong(offset + 5),
            uploadDate = if (stmt.isNull(offset + 6)) null else stmt.getText(offset + 6),
            viewCount = if (stmt.isNull(offset + 7)) null else stmt.getLong(offset + 7),
            likeCount = if (stmt.isNull(offset + 8)) null else stmt.getLong(offset + 8),
            isOneTok = stmt.getInt(offset + 9) == 1,
            seriesId = if (stmt.isNull(offset + 10)) null else stmt.getText(offset + 10),
            seriesTitle = if (stmt.isNull(offset + 11)) null else stmt.getText(offset + 11),
            seriesPosition = if (stmt.isNull(offset + 12)) null else stmt.getInt(offset + 12),
            width = stmt.getInt(offset + 13),
            height = stmt.getInt(offset + 14),
            hasSubtitles = stmt.getInt(offset + 15) == 1,
            hasThumbnail = stmt.getInt(offset + 16) == 1,
            sponsorblockJson = stmt.getText(offset + 17),
            isAvailable = stmt.getInt(offset + 18) == 1,
            addedAt = stmt.getLong(offset + 19),
            updatedAt = stmt.getLong(offset + 20),
            catalogRev = stmt.getLong(offset + 21),
            removedAt = if (stmt.isNull(offset + 22)) null else stmt.getLong(offset + 22),
            inServerCatalog = stmt.getInt(offset + 23) == 1,
            inLocalIndex = stmt.getInt(offset + 24) == 1
        )

        private fun readChannel(stmt: SQLiteStatement): ChannelRecord = ChannelRecord(
            channelId = stmt.getText(0),
            name = stmt.getText(1),
            normName = stmt.getText(2),
            avatarExt = if (stmt.isNull(3)) null else stmt.getText(3),
            catalogRev = stmt.getLong(4),
            createdAt = stmt.getLong(5),
            updatedAt = stmt.getLong(6),
            removedAt = if (stmt.isNull(7)) null else stmt.getLong(7),
            videoCount = stmt.getInt(8),
            onetokCount = stmt.getInt(9)
        )

        private fun readVariant(stmt: SQLiteStatement): VideoVariantRecord = VideoVariantRecord(
            variantId = stmt.getText(0),
            videoId = stmt.getText(1),
            origin = stmt.getText(2),
            rootId = if (stmt.isNull(3)) null else stmt.getText(3),
            relPath = if (stmt.isNull(4)) null else stmt.getText(4),
            location = if (stmt.isNull(5)) null else stmt.getText(5),
            container = stmt.getText(6),
            width = stmt.getInt(7),
            height = stmt.getInt(8),
            videoCodec = if (stmt.isNull(9)) null else stmt.getText(9),
            audioCodec = if (stmt.isNull(10)) null else stmt.getText(10),
            bitrateKbps = if (stmt.isNull(11)) null else stmt.getInt(11),
            sizeBytes = stmt.getLong(12),
            mtimeNs = if (stmt.isNull(13)) null else stmt.getLong(13),
            infoMtimeNs = if (stmt.isNull(14)) null else stmt.getLong(14),
            etag = if (stmt.isNull(15)) null else stmt.getText(15),
            isPrimary = stmt.getInt(16) == 1,
            isAvailable = stmt.getInt(17) == 1
        )
    }
}

data class DownloadedVariantInfo(
    val videoId: String,
    val sizeBytes: Long,
    val mtimeNs: Long,
    val completed: Boolean,
    val lastWatchedAt: Long
)

@Immutable
data class HistoryEntryWithVideo(
    val item: VideoWithChannel,
    val lastWatchedAt: Long
)

@Immutable
data class SeriesSummary(
    val seriesId: String,
    val seriesTitle: String,
    val channelId: String,
    val channelName: String,
    val episodeCount: Int,
    val nextVideoId: String,
    val coverVideo: VideoWithChannel,
    val episodes: List<VideoWithChannel>
)
