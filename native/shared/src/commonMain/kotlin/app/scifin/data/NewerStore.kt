package app.scifin.data

import androidx.room.RoomDatabase
import androidx.sqlite.SQLiteConnection
import app.scifin.model.SCHEMA_VERSION

/** §12 rule 6: the store was written by a newer version of the app, so this one leaves it alone. */
class NewerStoreException(val stored: Int) :
    IllegalStateException("the store is format $stored and this app reads up to $SCHEMA_VERSION")

/**
 * The backstop under the check each platform makes before opening. Room's destructive fallback covers a
 * downgrade too, and calls this after dropping the tables but inside the transaction, so throwing rolls it back.
 */
internal object RefuseDowngrade : RoomDatabase.Callback() {
    override fun onDestructiveMigration(connection: SQLiteConnection) {
        val s = connection.prepare("PRAGMA user_version")
        val stored = try { if (s.step()) s.getInt(0) else 0 } finally { s.close() }
        if (stored > SCHEMA_VERSION) throw NewerStoreException(stored)
    }
}
