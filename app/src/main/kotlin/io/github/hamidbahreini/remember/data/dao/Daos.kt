package io.github.hamidbahreini.remember.data.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import io.github.hamidbahreini.remember.data.entities.CardEntity
import io.github.hamidbahreini.remember.data.entities.DeckConfigEntity
import io.github.hamidbahreini.remember.data.entities.DeckEntity
import io.github.hamidbahreini.remember.data.entities.MediaEntity
import io.github.hamidbahreini.remember.data.entities.NoteEntity
import io.github.hamidbahreini.remember.data.entities.NoteTypeEntity
import io.github.hamidbahreini.remember.data.entities.NoteVersionEntity
import io.github.hamidbahreini.remember.data.entities.ReviewLogEntity
import kotlinx.coroutines.flow.Flow
import java.time.Instant

/**
 * Whether the database holds study of mine (SPEC §9.1): an answer, a note that is not one of the built-in lessons'
 * (they come as imports tagged "lesson-…"), or a note changed by me or the AI. A new installation holds only the
 * built-in lessons, so this is false there; it decides Home's offer to restore and whether a backup is worth uploading.
 */
const val HoldsMyStudySql =
    "SELECT EXISTS(SELECT 1 FROM review_log)" +
        " OR EXISTS(SELECT 1 FROM note WHERE source != 'import' OR tags NOT LIKE '% lesson-%')" +
        " OR EXISTS(SELECT 1 FROM note_version WHERE changedBy != 'import')"

@Dao
interface DeckConfigDao {
    @Insert suspend fun insert(config: DeckConfigEntity): Long
    @Update suspend fun update(config: DeckConfigEntity)
    @Delete suspend fun delete(config: DeckConfigEntity)

    @Query("SELECT * FROM deck_config WHERE id = :id") suspend fun byId(id: Long): DeckConfigEntity?
    @Query("SELECT * FROM deck_config WHERE name = :name") suspend fun byName(name: String): DeckConfigEntity?
    @Query("SELECT * FROM deck_config ORDER BY name COLLATE NOCASE") fun observeAll(): Flow<List<DeckConfigEntity>>
    @Query("SELECT * FROM deck_config ORDER BY name COLLATE NOCASE") suspend fun all(): List<DeckConfigEntity>
}

@Dao
interface DeckDao {
    @Insert suspend fun insert(deck: DeckEntity): Long
    @Update suspend fun update(deck: DeckEntity)
    @Delete suspend fun delete(deck: DeckEntity)

    @Query("SELECT * FROM deck WHERE id = :id") suspend fun byId(id: Long): DeckEntity?
    @Query("SELECT * FROM deck WHERE name = :name") suspend fun byName(name: String): DeckEntity?
    @Query("SELECT * FROM deck ORDER BY name COLLATE NOCASE") fun observeAll(): Flow<List<DeckEntity>>
    @Query("SELECT * FROM deck ORDER BY name COLLATE NOCASE") suspend fun all(): List<DeckEntity>
    @Query("SELECT * FROM deck WHERE configId = :configId ORDER BY name COLLATE NOCASE") suspend fun usingConfig(configId: Long): List<DeckEntity>
    @Query("DELETE FROM deck WHERE id IN (:ids)") suspend fun deleteByIds(ids: List<Long>): Int
    @Update suspend fun updateAll(decks: List<DeckEntity>)
}

@Dao
interface NoteTypeDao {
    @Insert suspend fun insert(noteType: NoteTypeEntity): Long
    @Update suspend fun update(noteType: NoteTypeEntity)
    @Delete suspend fun delete(noteType: NoteTypeEntity)
    @Query("SELECT * FROM note_type WHERE name = :name") suspend fun byName(name: String): NoteTypeEntity?

    @Query("SELECT * FROM note_type WHERE id = :id") suspend fun byId(id: Long): NoteTypeEntity?
    @Query("SELECT * FROM note_type WHERE builtInKey = :key") suspend fun byBuiltInKey(key: String): NoteTypeEntity?
    @Query("SELECT * FROM note_type ORDER BY name COLLATE NOCASE") fun observeAll(): Flow<List<NoteTypeEntity>>
    @Query("SELECT * FROM note_type ORDER BY name COLLATE NOCASE") suspend fun all(): List<NoteTypeEntity>
}

@Dao
interface NoteDao {
    @Insert suspend fun insert(note: NoteEntity): Long
    @Update suspend fun update(note: NoteEntity)
    @Delete suspend fun delete(note: NoteEntity)

    @Query("SELECT * FROM note WHERE id = :id") suspend fun byId(id: Long): NoteEntity?
    @Query("SELECT * FROM note WHERE guid = :guid") suspend fun byGuid(guid: String): NoteEntity?
    @Query("SELECT COUNT(*) FROM note") suspend fun count(): Int
    @Query(HoldsMyStudySql) fun observeHoldsMyStudy(): Flow<Boolean>

    /** Notes that have all their cards in [deckIds]. Deleting those decks deletes these notes. */
    @Query(
        """
        SELECT COUNT(*) FROM note
        WHERE id IN (SELECT noteId FROM card WHERE deckId IN (:deckIds))
          AND id NOT IN (SELECT noteId FROM card WHERE deckId NOT IN (:deckIds))
        """,
    )
    suspend fun countOnlyInDecks(deckIds: List<Long>): Int

    /** Deletes the notes that have all their cards in [deckIds]; their cards and history go with them. */
    @Query(
        """
        DELETE FROM note
        WHERE id IN (SELECT noteId FROM card WHERE deckId IN (:deckIds))
          AND id NOT IN (SELECT noteId FROM card WHERE deckId NOT IN (:deckIds))
        """,
    )
    suspend fun deleteOnlyInDecks(deckIds: List<Long>): Int

    @Insert suspend fun insertVersion(version: NoteVersionEntity): Long
    @Query("SELECT * FROM note_version WHERE noteId = :noteId ORDER BY at DESC, id DESC") suspend fun versionsOf(noteId: Long): List<NoteVersionEntity>

    // Browse (SPEC §5.4). Lists of ids are passed in chunks (see BrowseRepository), below SQLite's limit of variables.
    @Query("SELECT * FROM note") fun observeAll(): Flow<List<NoteEntity>>
    @Query("SELECT * FROM note") suspend fun all(): List<NoteEntity>
    @Query("SELECT * FROM note WHERE noteTypeId = :noteTypeId ORDER BY id") suspend fun ofType(noteTypeId: Long): List<NoteEntity>
    @Update suspend fun updateVersions(versions: List<NoteVersionEntity>)
    @Query("SELECT * FROM note_version") suspend fun allVersions(): List<NoteVersionEntity>
    @Query("SELECT * FROM note WHERE id IN (:ids)") suspend fun byIds(ids: List<Long>): List<NoteEntity>
    @Update suspend fun updateAll(notes: List<NoteEntity>)
    @Query("DELETE FROM note WHERE id IN (:ids)") suspend fun deleteByIds(ids: List<Long>): Int
    @Query("SELECT * FROM note_version WHERE noteId IN (:noteIds)") suspend fun versionsOfNotes(noteIds: List<Long>): List<NoteVersionEntity>

    /** Puts deleted notes back with their old ids (ids are never reused: AUTOINCREMENT). */
    @Insert suspend fun insertAll(notes: List<NoteEntity>)
    @Insert suspend fun insertVersions(versions: List<NoteVersionEntity>)
}

@Dao
interface CardDao {
    @Insert suspend fun insert(card: CardEntity): Long
    @Insert suspend fun insertAll(cards: List<CardEntity>): List<Long>
    @Update suspend fun update(card: CardEntity)
    @Update suspend fun updateAll(cards: List<CardEntity>)
    @Delete suspend fun delete(card: CardEntity)

    @Query("SELECT * FROM card WHERE id = :id") suspend fun byId(id: Long): CardEntity?
    @Query("SELECT * FROM card WHERE noteId = :noteId ORDER BY ord") suspend fun ofNote(noteId: Long): List<CardEntity>
    @Query("UPDATE card SET deckId = :deckId WHERE noteId = :noteId") suspend fun moveNote(noteId: Long, deckId: Long): Int
    @Query("SELECT * FROM card WHERE deckId IN (:deckIds)") suspend fun inDecks(deckIds: List<Long>): List<CardEntity>
    @Query("SELECT COUNT(*) FROM card WHERE deckId = :deckId") suspend fun countInDeck(deckId: Long): Int
    @Query("SELECT COUNT(*) FROM card WHERE deckId IN (:deckIds)") suspend fun countInDecks(deckIds: List<Long>): Int
    @Query("SELECT * FROM card") suspend fun all(): List<CardEntity>
    @Query("SELECT * FROM card") fun observeAll(): Flow<List<CardEntity>>
    @Query("SELECT * FROM card WHERE noteId IN (:noteIds)") suspend fun ofNotes(noteIds: List<Long>): List<CardEntity>
    @Query("UPDATE card SET deckId = :deckId WHERE noteId IN (:noteIds)") suspend fun moveNotes(noteIds: List<Long>, deckId: Long): Int
    @Query("UPDATE card SET suspended = :suspended WHERE noteId IN (:noteIds)") suspend fun setSuspended(noteIds: List<Long>, suspended: Boolean): Int
    @Query("UPDATE card SET flag = :flag WHERE noteId IN (:noteIds)") suspend fun setFlag(noteIds: List<Long>, flag: Int): Int
    @Query("DELETE FROM card WHERE deckId IN (:deckIds)") suspend fun deleteInDecks(deckIds: List<Long>): Int

    /** Emits again after every change to the cards. The number itself is not used. */
    @Query("SELECT COUNT(*) FROM card") fun observeChanges(): Flow<Int>
}

/** One answer and its card. */
data class ReviewLink(val id: Long, val cardId: Long)

/** How many new cards and reviews were answered in a time span. */
data class StudiedCounts(val newCards: Int, val reviews: Int)

@Dao
interface ReviewLogDao {
    @Insert suspend fun insert(log: ReviewLogEntity): Long
    @Query("DELETE FROM review_log WHERE id = :id") suspend fun deleteById(id: Long)

    @Query("SELECT * FROM review_log WHERE cardId = :cardId ORDER BY reviewedAt, id") suspend fun ofCard(cardId: Long): List<ReviewLogEntity>
    @Query("SELECT COUNT(*) FROM review_log") suspend fun count(): Int
    @Query("SELECT * FROM review_log WHERE reviewedAt >= :since ORDER BY reviewedAt, id") suspend fun since(since: Instant): List<ReviewLogEntity>

    /** Emits again after every answer. The number itself is not used. */
    @Query("SELECT COUNT(*) FROM review_log") fun observeChanges(): Flow<Int>

    /** Which answers belong to which card; kept when cards are deleted, so "Undo" can link them again. */
    @Query("SELECT id, cardId FROM review_log WHERE cardId IN (:cardIds)") suspend fun linksOf(cardIds: List<Long>): List<ReviewLink>
    @Query("UPDATE review_log SET cardId = :cardId WHERE id IN (:logIds)") suspend fun link(logIds: List<Long>, cardId: Long): Int

    /**
     * What I studied in [deckIds] from [since] on: cards seen for the first time (state before = new, id 0)
     * and answers to review cards (state before = review, id 2). Used for the daily limits.
     */
    @Query(
        """
        SELECT
            COUNT(DISTINCT CASE WHEN review_log.stateBefore = 0 THEN review_log.cardId END) AS newCards,
            COUNT(CASE WHEN review_log.stateBefore = 2 THEN 1 END) AS reviews
        FROM review_log JOIN card ON card.id = review_log.cardId
        WHERE card.deckId IN (:deckIds) AND review_log.reviewedAt >= :since
        """,
    )
    suspend fun studiedSince(deckIds: List<Long>, since: Instant): StudiedCounts
}

@Dao
interface MediaDao {
    @Insert suspend fun insert(media: MediaEntity): Long
    @Update suspend fun update(media: MediaEntity)
    @Delete suspend fun delete(media: MediaEntity)

    @Query("SELECT * FROM media WHERE sha256 = :sha256") suspend fun bySha256(sha256: String): MediaEntity?
    @Query("SELECT * FROM media WHERE fileName = :fileName") suspend fun byFileName(fileName: String): MediaEntity?
    @Query("SELECT * FROM media ORDER BY id") suspend fun all(): List<MediaEntity>
    @Query("DELETE FROM media WHERE fileName IN (:fileNames)") suspend fun deleteByFileNames(fileNames: List<String>): Int
}
