package xyz.stignarnia.repository

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import xyz.stignarnia.common.extensions.nowUtc
import xyz.stignarnia.uiModel.Episode
import xyz.stignarnia.uiModel.EpisodeBundle
import xyz.stignarnia.uiModel.IdTmdb
import xyz.stignarnia.uiModel.Ids
import xyz.stignarnia.uiModel.Season
import xyz.stignarnia.uiModel.Show

class UnwatchedPreviousEpisodesTest {
  private val aired = nowUtc().minusYears(1)

  private fun episodeId(
    season: Int,
    number: Int,
  ) = season * 100L + number

  private fun season(
    number: Int,
    episodeCount: Int,
    firstAired: (Int) -> java.time.ZonedDateTime? = { aired },
  ) = Season.EMPTY.copy(
    ids = Ids.EMPTY.copy(tmdb = IdTmdb(number + 1000L)),
    number = number,
    episodes =
      (1..episodeCount).map {
        Episode.EMPTY.copy(
          season = number,
          number = it,
          ids = Ids.EMPTY.copy(tmdb = IdTmdb(episodeId(number, it))),
          firstAired = firstAired(it),
        )
      },
  )

  private fun target(
    season: Season,
    number: Int,
  ) = EpisodeBundle(season.episodes.first { it.number == number }, season, Show.EMPTY)

  private fun List<EpisodeBundle>.labels() = map { "${it.season.number}x${it.episode.number}" }

  @Test
  fun `Should return earlier seasons and earlier episodes of the same season in running order`() {
    val seasons = listOf(season(2, 3), season(1, 2), season(3, 2))

    val previous = findUnwatchedPreviousEpisodes(target(seasons[0], 3), seasons, emptyList())

    assertThat(previous.labels()).containsExactly("1x1", "1x2", "2x1", "2x2").inOrder()
  }

  @Test
  fun `Should leave out episodes already watched`() {
    val seasons = listOf(season(1, 3))

    val previous = findUnwatchedPreviousEpisodes(target(seasons[0], 3), seasons, listOf(episodeId(1, 1)))

    assertThat(previous.labels()).containsExactly("1x2")
  }

  @Test
  fun `Should never count specials`() {
    val seasons = listOf(season(0, 4), season(1, 2))

    val previous = findUnwatchedPreviousEpisodes(target(seasons[1], 2), seasons, emptyList())

    assertThat(previous.labels()).containsExactly("1x1")
  }

  @Test
  fun `Should find nothing before a special`() {
    val seasons = listOf(season(0, 4), season(1, 2))

    val previous = findUnwatchedPreviousEpisodes(target(seasons[0], 3), seasons, emptyList())

    assertThat(previous).isEmpty()
  }

  @Test
  fun `Should skip an earlier episode that has not aired`() {
    // Episode 2 has no date and nothing after it in its season has aired either, so it does not count as aired.
    val seasons = listOf(season(1, 2) { if (it == 2) null else aired }, season(2, 1))

    val previous = findUnwatchedPreviousEpisodes(target(seasons[1], 1), seasons, emptyList())

    assertThat(previous.labels()).containsExactly("1x1")
  }

  @Test
  fun `Should find nothing for the first episode`() {
    val seasons = listOf(season(1, 3))

    val previous = findUnwatchedPreviousEpisodes(target(seasons[0], 1), seasons, emptyList())

    assertThat(previous).isEmpty()
  }
}
