package xyz.stignarnia.uiShow.episodes.cases

import dagger.hilt.android.scopes.ViewModelScoped
import xyz.stignarnia.repository.EpisodesManager
import xyz.stignarnia.repository.findUnwatchedPreviousEpisodes
import xyz.stignarnia.repository.settings.SettingsRepository
import xyz.stignarnia.repository.shows.ShowsRepository
import xyz.stignarnia.uiModel.EpisodeBundle
import xyz.stignarnia.uiShow.sections.seasons.helpers.SeasonsCache
import java.time.ZonedDateTime
import javax.inject.Inject

@ViewModelScoped
class EpisodesSetEpisodeWatchedCase
  @Inject
  constructor(
    private val showsRepository: ShowsRepository,
    private val episodesManager: EpisodesManager,
    private val seasonsCache: SeasonsCache,
    private val settingsRepository: SettingsRepository,
  ) {
    /**
     * The unwatched episodes before [episodeBundle], across every season of the show this screen has loaded.
     *
     * Read from the seasons cache rather than the database, because a show outside the collection has no episode rows yet.
     */
    suspend fun loadUnwatchedPreviousEpisodes(episodeBundle: EpisodeBundle): List<EpisodeBundle> {
      val show = episodeBundle.show
      val seasons =
        seasonsCache
          .loadSeasons(show.ids.tmdb)
          ?.map { item -> item.season.copy(episodes = item.episodes.map { it.episode }) }
          .orEmpty()
          .ifEmpty { listOf(episodeBundle.season) }
      val watchedIds = episodesManager.getWatchedEpisodesIds(show)
      return findUnwatchedPreviousEpisodes(episodeBundle, seasons, watchedIds)
    }

    suspend fun setEpisodeWatched(
      episodeBundle: EpisodeBundle,
      isChecked: Boolean,
      customDate: ZonedDateTime?,
      includePrevious: Boolean = false,
    ): Result {
      val (episode, _, show) = episodeBundle

      val isMyShows = showsRepository.myShows.exists(show.ids.tmdb)
      val isWatchlist = showsRepository.watchlistShows.exists(show.ids.tmdb)
      val isHidden = showsRepository.hiddenShows.exists(show.ids.tmdb)
      val isCollection = isMyShows || isWatchlist || isHidden

      when {
        isChecked -> {
          val previous = if (includePrevious) loadUnwatchedPreviousEpisodes(episodeBundle) else emptyList()
          episodesManager.setEpisodesWatched(previous + episodeBundle, customDate)
          if (isMyShows) {
          }
          return Result.SUCCESS
        }

        else -> {
          episodesManager.setEpisodeUnwatched(episodeBundle)

          return Result.SUCCESS
        }
      }
    }

    enum class Result {
      SUCCESS,
    }
  }
