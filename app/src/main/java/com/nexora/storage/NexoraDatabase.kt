package com.nexora.storage

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "peers")
data class PeerEntity(
    @PrimaryKey val peerId: String,
    val displayName: String,
    val lastSeenAt: Long,
    val blocked: Boolean = false
)

@Dao
abstract class PeerDao {
    @Query("SELECT * FROM peers ORDER BY lastSeenAt DESC")
    abstract fun observeAll(): Flow<List<PeerEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertIfNew(peer: PeerEntity)

    @Query("UPDATE peers SET displayName = :name, lastSeenAt = :seenAt WHERE peerId = :id")
    abstract suspend fun updateSeen(id: String, name: String, seenAt: Long)

    /** Records a sighting without overwriting the blocked flag. */
    @Transaction
    open suspend fun recordSighting(id: String, name: String, seenAt: Long) {
        insertIfNew(PeerEntity(id, name, seenAt))
        updateSeen(id, name, seenAt)
    }

    @Query("UPDATE peers SET blocked = :blocked WHERE peerId = :id")
    abstract suspend fun setBlocked(id: String, blocked: Boolean)

    @Query("DELETE FROM peers")
    abstract suspend fun deleteAll()
}

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey val messageId: String,
    val peerId: String,
    val outgoing: Boolean,
    val text: String,
    val createdAt: Long,
    /** A MessageStatus name. */
    val status: String
)

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages ORDER BY createdAt")
    fun observeAll(): Flow<List<MessageEntity>>

    /** Returns -1 if this message ID is already stored. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(message: MessageEntity): Long

    @Query("SELECT * FROM messages WHERE peerId = :peerId AND outgoing = 1 AND status IN ('QUEUED','SENDING') ORDER BY createdAt")
    suspend fun pending(peerId: String): List<MessageEntity>

    @Query("SELECT messageId FROM messages WHERE peerId = :peerId AND outgoing = 0 AND status = 'READ'")
    suspend fun readIncoming(peerId: String): List<String>

    @Query("UPDATE messages SET status = 'SENDING' WHERE messageId = :id AND status = 'QUEUED'")
    suspend fun markSending(id: String)

    @Query("UPDATE messages SET status = 'QUEUED' WHERE status = 'SENDING'")
    suspend fun requeueUnacknowledged()

    @Query("UPDATE messages SET status = 'DELIVERED' WHERE messageId = :id AND peerId = :peerId AND outgoing = 1 AND status != 'READ'")
    suspend fun markDelivered(id: String, peerId: String)

    @Query("UPDATE messages SET status = 'READ' WHERE messageId = :id AND peerId = :peerId AND outgoing = 1")
    suspend fun markReadByPeer(id: String, peerId: String)

    @Query("UPDATE messages SET status = 'READ' WHERE messageId = :id AND outgoing = 0")
    suspend fun markReadHere(id: String)

    @Query("DELETE FROM messages")
    suspend fun deleteAll()
}

@Database(entities = [PeerEntity::class, MessageEntity::class], version = 2, exportSchema = false)
abstract class NexoraDatabase : RoomDatabase() {
    abstract fun peerDao(): PeerDao
    abstract fun messageDao(): MessageDao

    companion object {
        fun create(context: Context): NexoraDatabase =
            Room.databaseBuilder(context, NexoraDatabase::class.java, "nexora.db")
                .addMigrations(object : Migration(1, 2) {
                    override fun migrate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `messages` (`messageId` TEXT NOT NULL, " +
                                "`peerId` TEXT NOT NULL, `outgoing` INTEGER NOT NULL, `text` TEXT NOT NULL, " +
                                "`createdAt` INTEGER NOT NULL, `status` TEXT NOT NULL, PRIMARY KEY(`messageId`))"
                        )
                    }
                })
                .build()
    }
}
