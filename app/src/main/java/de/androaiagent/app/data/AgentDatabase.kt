package de.androaiagent.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

class AgentDatabase(context: Context) :
    SQLiteOpenHelper(context, "androaiagent_agent_pro.db", null, 5) {

    @Volatile var ftsTableType: String = "none" // "fts5" | "fts4" | "none"
        private set

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.enableWriteAheadLogging()
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS timers (
                id TEXT PRIMARY KEY,
                label TEXT NOT NULL,
                duration_seconds INTEGER NOT NULL,
                created_at_ms INTEGER NOT NULL,
                expires_at_ms INTEGER NOT NULL,
                status TEXT NOT NULL,
                fired_at_ms INTEGER
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE IF NOT EXISTS notes (
                id TEXT PRIMARY KEY,
                slug TEXT UNIQUE NOT NULL,
                title TEXT NOT NULL,
                tags TEXT NOT NULL,
                file_path TEXT NOT NULL,
                content TEXT NOT NULL,
                created_at_ms INTEGER NOT NULL,
                updated_at_ms INTEGER NOT NULL
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE IF NOT EXISTS todos (
                id TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                status TEXT NOT NULL,
                priority TEXT NOT NULL,
                due_date TEXT NOT NULL,
                category TEXT NOT NULL,
                source_doc TEXT NOT NULL,
                notes TEXT NOT NULL,
                calendar_event_id TEXT,
                created_at_ms INTEGER NOT NULL,
                updated_at_ms INTEGER NOT NULL
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE IF NOT EXISTS calendar_events (
                id TEXT PRIMARY KEY,
                uid TEXT UNIQUE NOT NULL,
                title TEXT NOT NULL,
                start_iso TEXT NOT NULL,
                end_iso TEXT NOT NULL,
                location TEXT NOT NULL,
                description TEXT NOT NULL,
                source TEXT NOT NULL,
                created_at_ms INTEGER NOT NULL,
                updated_at_ms INTEGER NOT NULL
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE IF NOT EXISTS cron_jobs (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                schedule TEXT NOT NULL,
                action_type TEXT NOT NULL,
                payload TEXT NOT NULL,
                lang TEXT NOT NULL,
                enabled INTEGER NOT NULL DEFAULT 1,
                next_run_ms INTEGER NOT NULL,
                last_run_ms INTEGER,
                last_status TEXT NOT NULL DEFAULT '',
                created_at_ms INTEGER NOT NULL
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE IF NOT EXISTS documents (
                id TEXT PRIMARY KEY,
                rel_path TEXT UNIQUE NOT NULL,
                file_path TEXT NOT NULL,
                title TEXT NOT NULL,
                ext TEXT NOT NULL,
                size_bytes INTEGER NOT NULL,
                content TEXT NOT NULL,
                extracted_dates_json TEXT NOT NULL,
                ingested_at_ms INTEGER NOT NULL
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE IF NOT EXISTS habits (
                id TEXT PRIMARY KEY,
                name TEXT UNIQUE NOT NULL,
                frequency TEXT NOT NULL,
                target_count INTEGER NOT NULL DEFAULT 1,
                streak INTEGER NOT NULL DEFAULT 0,
                last_done_date TEXT NOT NULL DEFAULT '',
                created_at_ms INTEGER NOT NULL
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE IF NOT EXISTS habit_logs (
                id TEXT PRIMARY KEY,
                habit_id TEXT NOT NULL,
                done_date TEXT NOT NULL,
                created_at_ms INTEGER NOT NULL,
                FOREIGN KEY(habit_id) REFERENCES habits(id) ON DELETE CASCADE
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE IF NOT EXISTS memories (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL,
                tags TEXT NOT NULL DEFAULT '',
                updated_at_ms INTEGER NOT NULL
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE IF NOT EXISTS tasks (
                id TEXT PRIMARY KEY,
                goal TEXT NOT NULL,
                lang TEXT NOT NULL,
                status TEXT NOT NULL,
                step INTEGER NOT NULL DEFAULT 0,
                max_steps INTEGER NOT NULL DEFAULT 10,
                state_json TEXT NOT NULL,
                last_reply TEXT NOT NULL DEFAULT '',
                error TEXT NOT NULL DEFAULT '',
                created_at_ms INTEGER NOT NULL,
                updated_at_ms INTEGER NOT NULL
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE IF NOT EXISTS idempotency (
                execution_id TEXT PRIMARY KEY,
                tool_name TEXT NOT NULL,
                result_json TEXT NOT NULL,
                created_at_ms INTEGER NOT NULL
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE IF NOT EXISTS audit_log (
                seq INTEGER PRIMARY KEY AUTOINCREMENT,
                timestamp_ms INTEGER NOT NULL,
                session_id TEXT NOT NULL,
                user_prompt TEXT NOT NULL,
                model TEXT NOT NULL,
                tool_name TEXT NOT NULL,
                args_json TEXT NOT NULL,
                policy_decision TEXT NOT NULL,
                approved INTEGER NOT NULL,
                result_summary TEXT NOT NULL,
                undo_id TEXT NOT NULL,
                prev_hash TEXT NOT NULL,
                entry_hash TEXT NOT NULL
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE IF NOT EXISTS undo_stack (
                id TEXT PRIMARY KEY,
                created_at_ms INTEGER NOT NULL,
                action_type TEXT NOT NULL,
                desc_de TEXT NOT NULL,
                desc_en TEXT NOT NULL,
                payload_json TEXT NOT NULL,
                undone INTEGER NOT NULL DEFAULT 0
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE IF NOT EXISTS chat_sessions (
                id TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                pinned INTEGER NOT NULL DEFAULT 0,
                model_hint TEXT NOT NULL DEFAULT '',
                created_at_ms INTEGER NOT NULL,
                updated_at_ms INTEGER NOT NULL
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE IF NOT EXISTS chat_messages (
                id TEXT PRIMARY KEY,
                session_id TEXT NOT NULL DEFAULT 'default',
                role TEXT NOT NULL,
                text TEXT NOT NULL,
                trace_json TEXT NOT NULL DEFAULT '[]',
                image_path TEXT NOT NULL DEFAULT '',
                created_at_ms INTEGER NOT NULL
            )
        """.trimIndent())

        try {
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_chat_messages_session ON chat_messages(session_id, created_at_ms)")
        } catch (_: Exception) {
        }

        db.execSQL("""
            CREATE TABLE IF NOT EXISTS local_models (
                id TEXT PRIMARY KEY,
                repo_id TEXT NOT NULL,
                filename TEXT NOT NULL,
                display_name TEXT NOT NULL,
                file_path TEXT UNIQUE NOT NULL,
                size_bytes INTEGER NOT NULL,
                quant TEXT NOT NULL,
                last_pp_tps REAL NOT NULL DEFAULT 0.0,
                last_tg_tps REAL NOT NULL DEFAULT 0.0,
                created_at_ms INTEGER NOT NULL
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE IF NOT EXISTS job_queue (
                id TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                prompt TEXT NOT NULL,
                priority TEXT NOT NULL DEFAULT 'normal',
                requires_charging INTEGER NOT NULL DEFAULT 1,
                max_steps INTEGER NOT NULL DEFAULT 25,
                current_step INTEGER NOT NULL DEFAULT 0,
                status TEXT NOT NULL DEFAULT 'queued',
                task_id TEXT NOT NULL DEFAULT '',
                result_text TEXT NOT NULL DEFAULT '',
                last_error TEXT NOT NULL DEFAULT '',
                created_at_ms INTEGER NOT NULL,
                updated_at_ms INTEGER NOT NULL,
                finished_at_ms INTEGER
            )
        """.trimIndent())

        ensureFtsTables(db)
        ensureChatSessionSchema(db)
        ensureMediaCatalogSchema(db)
    }

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        if (ftsTableType == "none") ensureFtsTables(db)
        ensureChatSessionSchema(db)
        ensureMediaCatalogSchema(db)
    }

    private fun ensureMediaCatalogSchema(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS media_catalog (
                media_id INTEGER PRIMARY KEY,
                content_uri TEXT NOT NULL,
                media_type TEXT NOT NULL,
                display_name TEXT NOT NULL,
                bucket_name TEXT NOT NULL,
                relative_path TEXT NOT NULL,
                mime_type TEXT NOT NULL,
                size_bytes INTEGER NOT NULL,
                width INTEGER NOT NULL DEFAULT 0,
                height INTEGER NOT NULL DEFAULT 0,
                duration_ms INTEGER NOT NULL DEFAULT 0,
                date_taken_ms INTEGER NOT NULL DEFAULT 0,
                camera_model TEXT NOT NULL DEFAULT '',
                gps_lat REAL,
                gps_lon REAL,
                location_label TEXT NOT NULL DEFAULT '',
                face_count INTEGER NOT NULL DEFAULT 0,
                sharpness REAL NOT NULL DEFAULT 0.0,
                dhash TEXT NOT NULL DEFAULT '',
                category TEXT NOT NULL DEFAULT '',
                tags TEXT NOT NULL DEFAULT '',
                ai_summary TEXT NOT NULL DEFAULT '',
                custom_album TEXT NOT NULL DEFAULT '',
                vision_analyzed INTEGER NOT NULL DEFAULT 0,
                indexed_at_ms INTEGER NOT NULL
            )
        """.trimIndent())
        runCatching { db.execSQL("CREATE INDEX IF NOT EXISTS idx_media_date ON media_catalog(date_taken_ms DESC)") }
        runCatching { db.execSQL("CREATE INDEX IF NOT EXISTS idx_media_cat ON media_catalog(category)") }
        runCatching { db.execSQL("CREATE INDEX IF NOT EXISTS idx_media_dhash ON media_catalog(dhash)") }
        runCatching { db.execSQL("CREATE INDEX IF NOT EXISTS idx_media_album ON media_catalog(custom_album)") }
    }

    private fun ensureChatSessionSchema(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS chat_sessions (
                id TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                pinned INTEGER NOT NULL DEFAULT 0,
                model_hint TEXT NOT NULL DEFAULT '',
                created_at_ms INTEGER NOT NULL,
                updated_at_ms INTEGER NOT NULL
            )
        """.trimIndent())

        var hasSessionCol = false
        db.rawQuery("PRAGMA table_info(chat_messages)", null).use { c ->
            val nameIdx = c.getColumnIndex("name")
            while (c.moveToNext()) {
                if (nameIdx >= 0 && c.getString(nameIdx) == "session_id") {
                    hasSessionCol = true
                    break
                }
            }
        }
        if (!hasSessionCol) {
            db.execSQL("ALTER TABLE chat_messages ADD COLUMN session_id TEXT NOT NULL DEFAULT 'default'")
        }
        var hasImageCol = false
        db.rawQuery("PRAGMA table_info(chat_messages)", null).use { c ->
            val nameIdx = c.getColumnIndex("name")
            while (c.moveToNext()) {
                if (nameIdx >= 0 && c.getString(nameIdx) == "image_path") {
                    hasImageCol = true
                    break
                }
            }
        }
        if (!hasImageCol) {
            db.execSQL("ALTER TABLE chat_messages ADD COLUMN image_path TEXT NOT NULL DEFAULT ''")
        }
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_chat_messages_session ON chat_messages(session_id, created_at_ms)")

        val hasAnySession = db.rawQuery("SELECT COUNT(*) FROM chat_sessions", null).use { c ->
            if (c.moveToFirst()) c.getLong(0) > 0L else false
        }
        if (!hasAnySession) {
            val now = System.currentTimeMillis()
            val cv = android.content.ContentValues().apply {
                put("id", "default")
                put("title", "Hauptchat")
                put("pinned", 0)
                put("model_hint", "")
                put("created_at_ms", now)
                put("updated_at_ms", now)
            }
            db.insertWithOnConflict("chat_sessions", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
        }
    }

    private fun ensureFtsTables(db: SQLiteDatabase) {
        // Probe FTS5 -> FTS4 -> LIKE fallback (resilient on all HyperOS SQLite builds)
        try {
            db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS notes_fts USING fts5(id UNINDEXED, title, tags, content, tokenize='unicode61')")
            db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS documents_fts USING fts5(id UNINDEXED, title, rel_path, content, tokenize='unicode61')")
            ftsTableType = "fts5"
            return
        } catch (_: Exception) {
        }
        try {
            db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS notes_fts USING fts4(id, title, tags, content)")
            db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS documents_fts USING fts4(id, title, rel_path, content)")
            ftsTableType = "fts4"
        } catch (_: Exception) {
            ftsTableType = "none"
        }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        onCreate(db)
        ensureChatSessionSchema(db)
        ensureMediaCatalogSchema(db)
    }

    fun exportAllJson(): String {
        val db = readableDatabase
        val tables = listOf("timers", "notes", "todos", "calendar_events", "cron_jobs", "documents", "habits", "memories")
        val root = JSONObject().put("exportedAtMs", System.currentTimeMillis()).put("version", 1)
        for (tbl in tables) {
            val arr = JSONArray()
            db.rawQuery("SELECT * FROM $tbl", null).use { c ->
                val cols = c.columnNames
                while (c.moveToNext()) {
                    val obj = JSONObject()
                    for (i in cols.indices) {
                        when (c.getType(i)) {
                            android.database.Cursor.FIELD_TYPE_NULL -> obj.put(cols[i], JSONObject.NULL)
                            android.database.Cursor.FIELD_TYPE_INTEGER -> obj.put(cols[i], c.getLong(i))
                            android.database.Cursor.FIELD_TYPE_FLOAT -> obj.put(cols[i], c.getDouble(i))
                            else -> obj.put(cols[i], c.getString(i))
                        }
                    }
                    arr.put(obj)
                }
            }
            root.put(tbl, arr)
        }
        return root.toString(2)
    }

    fun importAllJson(rawJson: String): Map<String, Int> {
        val root = JSONObject(rawJson)
        val counts = linkedMapOf<String, Int>()
        val db = writableDatabase
        val tables = listOf("timers", "notes", "todos", "calendar_events", "cron_jobs", "documents", "habits", "memories")
        db.beginTransaction()
        try {
            for (tbl in tables) {
                val arr = root.optJSONArray(tbl) ?: continue
                var inserted = 0
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val cv = android.content.ContentValues()
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = obj.opt(k)
                        when {
                            v == null || v === JSONObject.NULL -> cv.putNull(k)
                            v is Boolean -> cv.put(k, if (v) 1 else 0)
                            v is Int -> cv.put(k, v)
                            v is Long -> cv.put(k, v)
                            v is Double -> cv.put(k, v)
                            else -> cv.put(k, v.toString())
                        }
                    }
                    db.insertWithOnConflict(tbl, null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                    inserted++
                }
                counts[tbl] = inserted
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return counts
    }
}
