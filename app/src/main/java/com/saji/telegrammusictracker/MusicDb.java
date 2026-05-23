package com.saji.telegrammusictracker;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.text.format.DateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Date;
import java.util.Locale;

public class MusicDb extends SQLiteOpenHelper {
    private static final String DB_NAME = "music_tracker.db";
    private static final int DB_VERSION = 1;

    public MusicDb(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL(
            "CREATE TABLE tracks (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
            "stable_key TEXT NOT NULL UNIQUE, " +
            "package_name TEXT, " +
            "title TEXT, " +
            "artist TEXT, " +
            "album TEXT, " +
            "duration_ms INTEGER, " +
            "first_seen_ms INTEGER NOT NULL, " +
            "last_seen_ms INTEGER NOT NULL" +
            ")"
        );

        db.execSQL(
            "CREATE TABLE listen_sessions (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
            "track_id INTEGER NOT NULL, " +
            "started_at_ms INTEGER NOT NULL, " +
            "ended_at_ms INTEGER NOT NULL, " +
            "listened_ms INTEGER NOT NULL, " +
            "start_position_ms INTEGER, " +
            "end_position_ms INTEGER, " +
            "max_position_ms INTEGER, " +
            "duration_ms INTEGER, " +
            "counted INTEGER NOT NULL, " +
            "completed INTEGER NOT NULL, " +
            "close_reason TEXT, " +
            "created_at_ms INTEGER NOT NULL, " +
            "FOREIGN KEY(track_id) REFERENCES tracks(id) ON DELETE CASCADE" +
            ")"
        );

        db.execSQL("CREATE INDEX idx_tracks_stable_key ON tracks(stable_key)");
        db.execSQL("CREATE INDEX idx_sessions_track ON listen_sessions(track_id)");
        db.execSQL("CREATE INDEX idx_sessions_started ON listen_sessions(started_at_ms)");

        db.execSQL(
            "CREATE TABLE current_state (" +
            "id INTEGER PRIMARY KEY CHECK (id = 1), " +
            "package_name TEXT, " +
            "title TEXT, " +
            "artist TEXT, " +
            "album TEXT, " +
            "duration_ms INTEGER, " +
            "state TEXT, " +
            "position_ms INTEGER, " +
            "updated_at_ms INTEGER" +
            ")"
        );

        ContentValues values = new ContentValues();
        values.put("id", 1);
        values.put("state", "UNKNOWN");
        values.put("updated_at_ms", System.currentTimeMillis());
        db.insert("current_state", null, values);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // First MVP version. Future migrations go here.
    }

    public synchronized long upsertTrack(TrackInfo info) {
        SQLiteDatabase db = getWritableDatabase();
        long now = System.currentTimeMillis();

        Cursor cursor = db.query(
                "tracks",
                new String[]{"id"},
                "stable_key = ?",
                new String[]{info.stableKey},
                null,
                null,
                null
        );

        try {
            if (cursor.moveToFirst()) {
                long id = cursor.getLong(0);

                ContentValues values = new ContentValues();
                values.put("package_name", info.packageName);
                putIfNotNull(values, "title", info.title);
                putIfNotNull(values, "artist", info.artist);
                putIfNotNull(values, "album", info.album);
                if (info.durationMs > 0) {
                    values.put("duration_ms", info.durationMs);
                }
                values.put("last_seen_ms", now);

                db.update("tracks", values, "id = ?", new String[]{String.valueOf(id)});
                return id;
            }
        } finally {
            cursor.close();
        }

        ContentValues values = new ContentValues();
        values.put("stable_key", info.stableKey);
        values.put("package_name", info.packageName);
        values.put("title", info.title);
        values.put("artist", info.artist);
        values.put("album", info.album);
        values.put("duration_ms", info.durationMs);
        values.put("first_seen_ms", now);
        values.put("last_seen_ms", now);

        return db.insertOrThrow("tracks", null, values);
    }

    public synchronized void insertListenSession(
            long trackId,
            long startedAtMs,
            long endedAtMs,
            long listenedMs,
            long startPositionMs,
            long endPositionMs,
            long maxPositionMs,
            long durationMs,
            boolean counted,
            boolean completed,
            String closeReason
    ) {
        ContentValues values = new ContentValues();
        values.put("track_id", trackId);
        values.put("started_at_ms", startedAtMs);
        values.put("ended_at_ms", endedAtMs);
        values.put("listened_ms", Math.max(0, listenedMs));
        values.put("start_position_ms", startPositionMs);
        values.put("end_position_ms", endPositionMs);
        values.put("max_position_ms", maxPositionMs);
        values.put("duration_ms", durationMs);
        values.put("counted", counted ? 1 : 0);
        values.put("completed", completed ? 1 : 0);
        values.put("close_reason", closeReason);
        values.put("created_at_ms", System.currentTimeMillis());

        getWritableDatabase().insert("listen_sessions", null, values);
    }

    public synchronized void updateCurrentState(TrackInfo info, String state, long positionMs) {
        ContentValues values = new ContentValues();
        values.put("id", 1);

        if (info != null) {
            values.put("package_name", info.packageName);
            values.put("title", info.title);
            values.put("artist", info.artist);
            values.put("album", info.album);
            values.put("duration_ms", info.durationMs);
        }

        values.put("state", state);
        values.put("position_ms", positionMs);
        values.put("updated_at_ms", System.currentTimeMillis());

        getWritableDatabase().replace("current_state", null, values);
    }

    public synchronized String dashboardText() {
        StringBuilder out = new StringBuilder();

        out.append("Current Telegram playback\n");
        out.append("-------------------------\n");
        appendCurrentState(out);

        out.append("\nSummary\n");
        out.append("-------\n");
        appendSummary(out);

        out.append("\nTop tracks\n");
        out.append("----------\n");
        appendTopTracks(out);

        out.append("\nRecent listen sessions\n");
        out.append("----------------------\n");
        appendRecentSessions(out);

        return out.toString();
    }

    private void appendCurrentState(StringBuilder out) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT title, artist, album, duration_ms, state, position_ms, updated_at_ms " +
                "FROM current_state WHERE id = 1",
                null
        );

        try {
            if (c.moveToFirst()) {
                out.append("State: ").append(nullSafe(c.getString(4))).append("\n");
                out.append("Title: ").append(display(c.getString(0), "(unknown title)")).append("\n");
                out.append("Artist: ").append(display(c.getString(1), "(unknown artist)")).append("\n");
                out.append("Album: ").append(display(c.getString(2), "")).append("\n");
                out.append("Position: ").append(formatDuration(c.getLong(5))).append("\n");
                out.append("Duration: ").append(formatDuration(c.getLong(3))).append("\n");
                out.append("Updated: ").append(formatDate(c.getLong(6))).append("\n");
            } else {
                out.append("No current state yet.\n");
            }
        } finally {
            c.close();
        }
    }

    private void appendSummary(StringBuilder out) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT " +
                "COUNT(DISTINCT tracks.id) AS track_count, " +
                "COUNT(listen_sessions.id) AS session_count, " +
                "SUM(CASE WHEN listen_sessions.counted = 1 THEN 1 ELSE 0 END) AS play_count, " +
                "COALESCE(SUM(listen_sessions.listened_ms), 0) AS total_ms " +
                "FROM tracks LEFT JOIN listen_sessions ON tracks.id = listen_sessions.track_id",
                null
        );

        try {
            if (c.moveToFirst()) {
                out.append("Tracks: ").append(c.getLong(0)).append("\n");
                out.append("Sessions stored: ").append(c.getLong(1)).append("\n");
                out.append("Counted plays: ").append(c.getLong(2)).append("\n");
                out.append("Total active listening: ").append(formatDuration(c.getLong(3))).append("\n");
            }
        } finally {
            c.close();
        }
    }

    private void appendTopTracks(StringBuilder out) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT tracks.title, tracks.artist, tracks.album, tracks.duration_ms, " +
                "SUM(CASE WHEN listen_sessions.counted = 1 THEN 1 ELSE 0 END) AS play_count, " +
                "COALESCE(SUM(listen_sessions.listened_ms), 0) AS total_ms " +
                "FROM tracks " +
                "LEFT JOIN listen_sessions ON tracks.id = listen_sessions.track_id " +
                "GROUP BY tracks.id " +
                "ORDER BY play_count DESC, total_ms DESC, tracks.last_seen_ms DESC " +
                "LIMIT 20",
                null
        );

        try {
            int i = 1;
            while (c.moveToNext()) {
                out.append(i++).append(". ");
                out.append(display(c.getString(0), "(unknown title)"));
                out.append(" — ").append(display(c.getString(1), "(unknown artist)"));
                if (c.getString(2) != null) {
                    out.append(" [").append(c.getString(2)).append("]");
                }
                out.append("\n   plays=").append(c.getLong(4));
                out.append(", listened=").append(formatDuration(c.getLong(5)));
                out.append(", duration=").append(formatDuration(c.getLong(3)));
                out.append("\n");
            }

            if (i == 1) {
                out.append("No tracks yet. Play something in Telegram.\n");
            }
        } finally {
            c.close();
        }
    }

    private void appendRecentSessions(StringBuilder out) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT tracks.title, tracks.artist, listen_sessions.started_at_ms, " +
                "listen_sessions.listened_ms, listen_sessions.counted, listen_sessions.completed, " +
                "listen_sessions.close_reason, listen_sessions.max_position_ms " +
                "FROM listen_sessions " +
                "JOIN tracks ON tracks.id = listen_sessions.track_id " +
                "ORDER BY listen_sessions.started_at_ms DESC " +
                "LIMIT 20",
                null
        );

        try {
            int i = 1;
            while (c.moveToNext()) {
                out.append(i++).append(". ");
                out.append(formatDate(c.getLong(2))).append(" — ");
                out.append(display(c.getString(0), "(unknown title)"));
                out.append(" — ").append(display(c.getString(1), "(unknown artist)"));
                out.append("\n   listened=").append(formatDuration(c.getLong(3)));
                out.append(", maxPos=").append(formatDuration(c.getLong(7)));
                out.append(", counted=").append(c.getInt(4) == 1);
                out.append(", completed=").append(c.getInt(5) == 1);
                out.append(", reason=").append(nullSafe(c.getString(6)));
                out.append("\n");
            }

            if (i == 1) {
                out.append("No listen sessions yet.\n");
            }
        } finally {
            c.close();
        }
    }

    private static void putIfNotNull(ContentValues values, String key, String value) {
        if (value != null) {
            values.put(key, value);
        }
    }

    private static String nullSafe(String value) {
        return value == null ? "null" : value;
    }

    private static String display(String value, String fallback) {
        return value == null || value.trim().length() == 0 ? fallback : value;
    }

    private static String formatDate(long ms) {
        if (ms <= 0) {
            return "unknown";
        }
        return DateFormat.format("yyyy-MM-dd HH:mm:ss", new Date(ms)).toString();
    }

    private static String formatDuration(long ms) {
        if (ms <= 0) {
            return "0s";
        }

        long totalSeconds = ms / 1000;
        long hours = totalSeconds / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;

        if (hours > 0) {
            return String.format(Locale.ROOT, "%dh %02dm %02ds", hours, minutes, seconds);
        }
        if (minutes > 0) {
            return String.format(Locale.ROOT, "%dm %02ds", minutes, seconds);
        }
        return String.format(Locale.ROOT, "%ds", seconds);
    }


  public static class TopTrack {
      public final int rank;
      public final String title;
      public final String artist;
      public final String album;
      public final long listenCount;
      public final long totalListenedMs;

      public TopTrack(
              int rank,
              String title,
              String artist,
              String album,
              long listenCount,
              long totalListenedMs
      ) {
          this.rank = rank;
          this.title = title;
          this.artist = artist;
          this.album = album;
          this.listenCount = listenCount;
          this.totalListenedMs = totalListenedMs;
      }
  }

  public synchronized List<TopTrack> getTopTracks(String filterKey) {
      List<TopTrack> result = new ArrayList<>();

      long cutoff = cutoffForFilter(filterKey);

      String whereClause = "";
      if (cutoff > 0) {
          whereClause = "WHERE listen_sessions.started_at_ms >= " + cutoff + " ";
      }

      Cursor c = getReadableDatabase().rawQuery(
              "SELECT " +
              "COALESCE(tracks.title, '(unknown title)') AS title, " +
              "COALESCE(tracks.artist, '(unknown artist)') AS artist, " +
              "COALESCE(tracks.album, '') AS album, " +
              "SUM(CASE WHEN listen_sessions.counted = 1 THEN 1 ELSE 0 END) AS play_count, " +
              "COALESCE(SUM(listen_sessions.listened_ms), 0) AS total_listened_ms " +
              "FROM tracks " +
              "JOIN listen_sessions ON listen_sessions.track_id = tracks.id " +
              whereClause +
              "GROUP BY tracks.id " +
              "HAVING play_count > 0 " +
              "ORDER BY play_count DESC, total_listened_ms DESC, tracks.last_seen_ms DESC",
              null
      );

      try {
          int rank = 1;
          while (c.moveToNext()) {
              result.add(new TopTrack(
                      rank++,
                      c.getString(0),
                      c.getString(1),
                      c.getString(2),
                      c.getLong(3),
                      c.getLong(4)
              ));
          }
      } finally {
          c.close();
      }

      return result;
  }

  public synchronized List<TopTrack> getTopTracks() {
      return getTopTracks("ALL");
  }

  private long cutoffForFilter(String filterKey) {
      long now = System.currentTimeMillis();

      if ("WEEK".equals(filterKey)) {
          return now - 7L * 24L * 60L * 60L * 1000L;
      }

      if ("MONTH".equals(filterKey)) {
          return now - 30L * 24L * 60L * 60L * 1000L;
      }

      if ("YEAR".equals(filterKey)) {
          return now - 365L * 24L * 60L * 60L * 1000L;
      }

      return 0;
  }

  public synchronized void clearHistory() {
      SQLiteDatabase db = getWritableDatabase();
      db.beginTransaction();
      try {
          db.delete("listen_sessions", null, null);
          db.delete("tracks", null, null);
          db.delete("current_state", null, null);

          ContentValues values = new ContentValues();
          values.put("id", 1);
          values.put("state", "UNKNOWN");
          values.put("updated_at_ms", System.currentTimeMillis());
          db.insert("current_state", null, values);

          db.setTransactionSuccessful();
      } finally {
          db.endTransaction();
      }
  }
} 
