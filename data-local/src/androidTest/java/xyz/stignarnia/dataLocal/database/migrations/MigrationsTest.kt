
package xyz.stignarnia.dataLocal.database.migrations

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import xyz.stignarnia.dataLocal.database.AppDatabase

/**
 * Exercises the migrations against the schemas exported to `data-local/schemas`.
 *
 * These matter more than they look.
 * The database is built with `fallbackToDestructiveMigration(dropAllTables = true)`, so a migration that throws does not crash - Room drops every table and the user silently loses their whole library.
 * A failure here is the only warning that would ever be given.
 *
 * `runMigrationsAndValidate` compares the migrated database against the exported schema, so a migration that runs but produces the wrong shape fails too.
 */
@RunWith(AndroidJUnit4::class)
class MigrationsTest {
  companion object {
    private const val TEST_DB = "migration-test"
  }

  @get:Rule
  val helper =
    MigrationTestHelper(
      InstrumentationRegistry.getInstrumentation(),
      AppDatabase::class.java,
    )

  private fun SupportSQLiteDatabase.insertShow(id: Long) = execSQL("INSERT INTO shows (id_tmdb) VALUES ($id)")

  private fun SupportSQLiteDatabase.insertSeason(
    id: Long,
    showId: Long,
    number: Int,
    episodesCount: Int = 0,
    isWatched: Boolean = false,
  ) = execSQL(
    "INSERT INTO seasons (id_tmdb, id_show_tmdb, season_number, season_title, season_overview, " +
      "episodes_count, episodes_aired_count, is_watched) " +
      "VALUES ($id, $showId, $number, '', '', $episodesCount, $episodesCount, ${if (isWatched) 1 else 0})",
  )

  private fun SupportSQLiteDatabase.insertEpisode(
    id: Long,
    seasonId: Long,
    showId: Long,
    seasonNumber: Int,
    episodeNumber: Int,
    isWatched: Boolean = false,
    lastWatchedAt: Long? = null,
  ) = execSQL(
    "INSERT INTO episodes (id_tmdb, id_season, id_show_tmdb, id_show_tvdb, id_show_imdb, season_number, " +
      "episode_number, episode_overview, episode_title, comments_count, rating, runtime, votes_count, is_watched, last_watched_at) " +
      "VALUES ($id, $seasonId, $showId, -1, '', $seasonNumber, $episodeNumber, '', '', 0, 0, 0, 0, " +
      "${if (isWatched) 1 else 0}, ${lastWatchedAt ?: "NULL"})",
  )

  /**
   * Reads the episodes table as `id|season|episode|isWatched|lastWatchedAt` rows.
   */
  private fun SupportSQLiteDatabase.readEpisodes(): List<String> {
    val rows = mutableListOf<String>()
    query(
      "SELECT id_tmdb, season_number, episode_number, is_watched, last_watched_at FROM episodes ORDER BY id_tmdb",
    ).use { cursor ->
      while (cursor.moveToNext()) {
        val lastWatchedAt = if (cursor.isNull(4)) "null" else cursor.getLong(4).toString()
        rows += "${cursor.getLong(0)}|${cursor.getInt(1)}|${cursor.getInt(2)}|${cursor.getInt(3)}|$lastWatchedAt"
      }
    }
    return rows
  }

  private fun SupportSQLiteDatabase.isSeasonWatched(id: Long): Boolean =
    query("SELECT is_watched FROM seasons WHERE id_tmdb = $id").use { cursor ->
      cursor.moveToFirst()
      cursor.getInt(0) == 1
    }

  private fun SupportSQLiteDatabase.insertRating(
    idTmdb: Long,
    type: String,
    rating: Int,
    seasonNumber: Int? = null,
    episodeNumber: Int? = null,
  ) = execSQL(
    "INSERT INTO ratings (id_tmdb, type, rating, season_number, episode_number, rated_at, created_at, updated_at) " +
      "VALUES ($idTmdb, '$type', $rating, ${seasonNumber ?: "NULL"}, ${episodeNumber ?: "NULL"}, 0, 0, 0)",
  )

  /**
   * Reads the ratings table as a list of rows, so assertions can talk about the whole table rather than one lookup.
   */
  private fun SupportSQLiteDatabase.readRatings(): List<String> {
    val rows = mutableListOf<String>()
    query(
      "SELECT id_tmdb, type, rating, season_number, episode_number FROM ratings ORDER BY id_tmdb, type, season_number, episode_number",
    ).use { cursor ->
      while (cursor.moveToNext()) {
        rows +=
          "${cursor.getLong(0)}|${cursor.getString(1)}|${cursor.getInt(2)}|${cursor.getInt(3)}|${cursor.getInt(4)}"
      }
    }
    return rows
  }

  @Test
  fun migration43To44ReKeysASeasonRatingTheAppWroteOntoItsShow() {
    helper.createDatabase(TEST_DB, 43).use { db ->
      db.insertShow(100)
      db.insertSeason(id = 500, showId = 100, number = 2)
      // The app keyed the rating by the season's own id and left the numbers null.
      db.insertRating(idTmdb = 500, type = "season", rating = 8)
    }

    val db = helper.runMigrationsAndValidate(TEST_DB, 44, true, MIGRATION_43_44)

    assertThat(db.readRatings()).containsExactly("100|season|8|2|-1")
  }

  @Test
  fun migration43To44ReKeysAnEpisodeRatingTheAppWroteOntoItsShow() {
    helper.createDatabase(TEST_DB, 43).use { db ->
      db.insertShow(100)
      db.insertSeason(id = 500, showId = 100, number = 2)
      db.insertEpisode(id = 900, seasonId = 500, showId = 100, seasonNumber = 2, episodeNumber = 7)
      db.insertRating(idTmdb = 900, type = "episode", rating = 9)
    }

    val db = helper.runMigrationsAndValidate(TEST_DB, 44, true, MIGRATION_43_44)

    assertThat(db.readRatings()).containsExactly("100|episode|9|2|7")
  }

  @Test
  fun migration43To44KeepsAnImportedShowKeyedRating() {
    helper.createDatabase(TEST_DB, 43).use { db ->
      db.insertShow(200)
      // An import wrote the show id and the season number, which is the identity a backup file records.
      db.insertRating(idTmdb = 200, type = "season", rating = 7, seasonNumber = 3)
    }

    val db = helper.runMigrationsAndValidate(TEST_DB, 44, true, MIGRATION_43_44)

    assertThat(db.readRatings()).containsExactly("200|season|7|3|-1")
  }

  @Test
  fun migration43To44KeepsShowAndMovieRatingsUnchanged() {
    helper.createDatabase(TEST_DB, 43).use { db ->
      db.insertRating(idTmdb = 300, type = "show", rating = 6)
      db.insertRating(idTmdb = 400, type = "movie", rating = 5)
    }

    val db = helper.runMigrationsAndValidate(TEST_DB, 44, true, MIGRATION_43_44)

    assertThat(db.readRatings()).containsExactly("300|show|6|-1|-1", "400|movie|5|-1|-1")
  }

  @Test
  fun migration43To44DropsARatingThatResolvesToNothing() {
    helper.createDatabase(TEST_DB, 43).use { db ->
      // Neither a known season nor a known show, so there is nothing left to identify it by.
      db.insertRating(idTmdb = 999, type = "season", rating = 4)
    }

    val db = helper.runMigrationsAndValidate(TEST_DB, 44, true, MIGRATION_43_44)

    assertThat(db.readRatings()).isEmpty()
  }

  @Test
  fun migration43To44LetsAnAppWrittenRatingWinOverAnImportedOneForTheSameSeason() {
    helper.createDatabase(TEST_DB, 43).use { db ->
      db.insertShow(100)
      db.insertSeason(id = 500, showId = 100, number = 2)
      // Both rows describe season 2 of show 100 once re-keyed, and the app's row is meant to win.
      db.insertRating(idTmdb = 100, type = "season", rating = 3, seasonNumber = 2)
      db.insertRating(idTmdb = 500, type = "season", rating = 8)
    }

    val db = helper.runMigrationsAndValidate(TEST_DB, 44, true, MIGRATION_43_44)

    assertThat(db.readRatings()).containsExactly("100|season|8|2|-1")
  }

  @Test
  fun migration44To45AddsNetworkLogoPathDefaultingToEmpty() {
    helper.createDatabase(TEST_DB, 44).use { db ->
      db.insertShow(100)
    }

    val db = helper.runMigrationsAndValidate(TEST_DB, 45, true, MIGRATION_44_45)

    db.query("SELECT network_logo_path FROM shows WHERE id_tmdb = 100").use { cursor ->
      assertThat(cursor.moveToFirst()).isTrue()
      assertThat(cursor.getString(0)).isEmpty()
    }
  }

  @Test
  fun migration45To46MovesAMisfiledWatchOntoTheRealEpisodeRow() {
    helper.createDatabase(TEST_DB, 45).use { db ->
      db.insertShow(100)
      db.insertSeason(id = 500, showId = 100, number = 2, episodesCount = 3)
      db.insertEpisode(id = 901, seasonId = 500, showId = 100, seasonNumber = 2, episodeNumber = 1, isWatched = true, lastWatchedAt = 10)
      db.insertEpisode(id = 902, seasonId = 500, showId = 100, seasonNumber = 2, episodeNumber = 2)
      db.insertEpisode(id = 903, seasonId = 500, showId = 100, seasonNumber = 2, episodeNumber = 3)
      // Episode 2 marked watched, but written under the show's id instead of its own.
      db.insertEpisode(id = 100, seasonId = 500, showId = 100, seasonNumber = 2, episodeNumber = 2, isWatched = true, lastWatchedAt = 20)
    }

    val db = helper.runMigrationsAndValidate(TEST_DB, 46, true, MIGRATION_45_46)

    assertThat(db.readEpisodes()).containsExactly("901|2|1|1|10", "902|2|2|1|20", "903|2|3|0|null").inOrder()
  }

  @Test
  fun migration45To46KeepsTheRealRowsDateWhenItWasAlreadyWatched() {
    helper.createDatabase(TEST_DB, 45).use { db ->
      db.insertShow(100)
      db.insertSeason(id = 500, showId = 100, number = 1, episodesCount = 1)
      db.insertEpisode(id = 901, seasonId = 500, showId = 100, seasonNumber = 1, episodeNumber = 1, isWatched = true, lastWatchedAt = 10)
      db.insertEpisode(id = 100, seasonId = 500, showId = 100, seasonNumber = 1, episodeNumber = 1, isWatched = true, lastWatchedAt = 20)
    }

    val db = helper.runMigrationsAndValidate(TEST_DB, 46, true, MIGRATION_45_46)

    assertThat(db.readEpisodes()).containsExactly("901|1|1|1|10")
  }

  @Test
  fun migration45To46RecountsSeasonWatchedFlagsWithoutTheMisfiledRow() {
    helper.createDatabase(TEST_DB, 45).use { db ->
      db.insertShow(100)
      // Season 1 was flagged watched because the misfiled row made up its count.
      db.insertSeason(id = 500, showId = 100, number = 1, episodesCount = 2, isWatched = true)
      db.insertSeason(id = 501, showId = 100, number = 2, episodesCount = 1)
      db.insertEpisode(id = 901, seasonId = 500, showId = 100, seasonNumber = 1, episodeNumber = 1, isWatched = true, lastWatchedAt = 10)
      db.insertEpisode(id = 902, seasonId = 500, showId = 100, seasonNumber = 1, episodeNumber = 2)
      db.insertEpisode(id = 903, seasonId = 501, showId = 100, seasonNumber = 2, episodeNumber = 1)
      // The last mark was season 2's only episode, written into season 1's row.
      db.insertEpisode(id = 100, seasonId = 500, showId = 100, seasonNumber = 2, episodeNumber = 1, isWatched = true, lastWatchedAt = 20)
    }

    val db = helper.runMigrationsAndValidate(TEST_DB, 46, true, MIGRATION_45_46)

    assertThat(db.isSeasonWatched(500)).isFalse()
    assertThat(db.isSeasonWatched(501)).isTrue()
  }

  @Test
  fun migration45To46FlagsASeasonWhoseEpisodesAreAllWatched() {
    helper.createDatabase(TEST_DB, 45).use { db ->
      db.insertShow(300)
      // Imported from a backup numbered differently from TMDB, so the import never set the flag.
      db.insertSeason(id = 700, showId = 300, number = 6, episodesCount = 2)
      db.insertEpisode(id = 921, seasonId = 700, showId = 300, seasonNumber = 6, episodeNumber = 1, isWatched = true, lastWatchedAt = 10)
      db.insertEpisode(id = 922, seasonId = 700, showId = 300, seasonNumber = 6, episodeNumber = 2, isWatched = true, lastWatchedAt = 20)
    }

    val db = helper.runMigrationsAndValidate(TEST_DB, 46, true, MIGRATION_45_46)

    assertThat(db.isSeasonWatched(700)).isTrue()
  }

  @Test
  fun migration45To46UnflagsASeasonWithAnUnwatchedEpisode() {
    helper.createDatabase(TEST_DB, 45).use { db ->
      db.insertShow(300)
      db.insertSeason(id = 700, showId = 300, number = 1, episodesCount = 2, isWatched = true)
      db.insertEpisode(id = 921, seasonId = 700, showId = 300, seasonNumber = 1, episodeNumber = 1, isWatched = true, lastWatchedAt = 10)
      db.insertEpisode(id = 922, seasonId = 700, showId = 300, seasonNumber = 1, episodeNumber = 2)
    }

    val db = helper.runMigrationsAndValidate(TEST_DB, 46, true, MIGRATION_45_46)

    assertThat(db.isSeasonWatched(700)).isFalse()
  }

  @Test
  fun migration45To46KeepsAMisfiledRowThatHasNoRealRow() {
    helper.createDatabase(TEST_DB, 45).use { db ->
      db.insertShow(100)
      db.insertSeason(id = 500, showId = 100, number = 1, episodesCount = 1)
      db.insertEpisode(id = 100, seasonId = 500, showId = 100, seasonNumber = 1, episodeNumber = 1, isWatched = true, lastWatchedAt = 20)
    }

    val db = helper.runMigrationsAndValidate(TEST_DB, 46, true, MIGRATION_45_46)

    assertThat(db.readEpisodes()).containsExactly("100|1|1|1|20")
  }

  @Test
  fun migration45To46LeavesASeasonWithNoEpisodeCountAsItIs() {
    helper.createDatabase(TEST_DB, 45).use { db ->
      db.insertShow(200)
      db.insertSeason(id = 600, showId = 200, number = 1, episodesCount = 0, isWatched = true)
      db.insertEpisode(id = 911, seasonId = 600, showId = 200, seasonNumber = 1, episodeNumber = 1, isWatched = true, lastWatchedAt = 30)
    }

    val db = helper.runMigrationsAndValidate(TEST_DB, 46, true, MIGRATION_45_46)

    assertThat(db.readEpisodes()).containsExactly("911|1|1|1|30")
    assertThat(db.isSeasonWatched(600)).isTrue()
  }

  @Test
  fun migrationsRunAsAChainFrom43To46() {
    helper.createDatabase(TEST_DB, 43).use { db ->
      db.insertShow(100)
      db.insertSeason(id = 500, showId = 100, number = 2)
      db.insertRating(idTmdb = 500, type = "season", rating = 8)
    }

    val db = helper.runMigrationsAndValidate(TEST_DB, 46, true, MIGRATION_43_44, MIGRATION_44_45, MIGRATION_45_46)

    assertThat(db.readRatings()).containsExactly("100|season|8|2|-1")
  }
}
