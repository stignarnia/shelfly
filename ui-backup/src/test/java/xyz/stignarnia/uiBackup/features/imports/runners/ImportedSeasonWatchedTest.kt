package xyz.stignarnia.uiBackup.features.imports.runners

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import xyz.stignarnia.uiBackup.model.BackupEpisode
import xyz.stignarnia.uiModel.Episode
import xyz.stignarnia.uiModel.IdTmdb
import xyz.stignarnia.uiModel.Ids
import xyz.stignarnia.uiModel.Season

class ImportedSeasonWatchedTest {
  private fun season(
    number: Int,
    episodeCount: Int,
  ) = Season.EMPTY.copy(
    number = number,
    episodes = (1..episodeCount).map { Episode.EMPTY.copy(season = number, number = it, ids = Ids.EMPTY.copy(tmdb = IdTmdb(number * 100L + it))) },
  )

  private fun backup(
    seasonNumber: Int,
    episodes: IntRange,
  ) = episodes.map { BackupEpisode(showTmdbId = 1, episodeNumber = it, seasonNumber = seasonNumber, addedAt = null) }

  @Test
  fun `Should flag a season the backup numbers with more episodes than TMDB`() {
    // Parks and Recreation season 6: 22 episodes in a Trakt-numbered Showly export, 20 on TMDB.
    val watched = isImportedSeasonWatched(season(6, 20), backup(6, 1..22), emptyList())

    assertThat(watched).isTrue()
  }

  @Test
  fun `Should not flag a season with an episode neither the backup nor the database marks`() {
    val watched = isImportedSeasonWatched(season(1, 3), backup(1, 1..2), emptyList())

    assertThat(watched).isFalse()
  }

  @Test
  fun `Should count episodes already watched in the database`() {
    val watched = isImportedSeasonWatched(season(1, 3), backup(1, 1..2), listOf(103L))

    assertThat(watched).isTrue()
  }

  @Test
  fun `Should not take another season's episodes for this one's`() {
    val watched = isImportedSeasonWatched(season(2, 2), backup(1, 1..2), emptyList())

    assertThat(watched).isFalse()
  }

  @Test
  fun `Should not flag a season TMDB lists no episodes for`() {
    val watched = isImportedSeasonWatched(season(1, 0), backup(1, 1..2), emptyList())

    assertThat(watched).isFalse()
  }
}
