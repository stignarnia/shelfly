package xyz.stignarnia.repository.mappers

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import xyz.stignarnia.uiModel.IdTmdb
import xyz.stignarnia.uiModel.Ids
import xyz.stignarnia.uiModel.Season
import xyz.stignarnia.dataLocal.database.model.Episode as EpisodeDb

class EpisodeMapperTest {
  private val mapper = EpisodeMapper(IdsMapper())

  private val episodeDb =
    EpisodeDb(
      idTmdb = 1258360,
      idSeason = 79720,
      idShowTmdb = 63639,
      idShowTvdb = -1,
      idShowImdb = "",
      seasonNumber = 2,
      episodeNumber = 2,
      episodeNumberAbs = null,
      episodeOverview = "",
      title = "Doors & Corners",
      firstAired = null,
      commentsCount = 0,
      rating = 0F,
      runtime = 0,
      votesCount = 0,
      isWatched = false,
      lastExportedAt = null,
      lastWatchedAt = null,
    )

  @Test
  fun `Should read the episode's own id rather than its show's`() {
    val episode = mapper.fromDatabase(episodeDb)

    assertThat(episode.ids.tmdb).isEqualTo(IdTmdb(1258360))
  }

  @Test
  fun `Should write an episode read from the database back onto the same row`() {
    // Marking an episode watched maps a row read from the database back into one, and the primary key decides which row the upsert lands on.
    // Reading the show id into the episode used to send every episode of a show to one shared row keyed by that show id.
    val season = Season.EMPTY.copy(ids = Ids.EMPTY.copy(tmdb = IdTmdb(episodeDb.idSeason)), number = episodeDb.seasonNumber)

    val written =
      mapper.toDatabase(
        episode = mapper.fromDatabase(episodeDb),
        season = season,
        showId = IdTmdb(episodeDb.idShowTmdb),
        isWatched = true,
        lastExportedAt = null,
        lastWatchedAt = null,
      )

    assertThat(written.idTmdb).isEqualTo(episodeDb.idTmdb)
    assertThat(written.idShowTmdb).isEqualTo(episodeDb.idShowTmdb)
  }
}
