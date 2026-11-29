package xyz.stignarnia.uiShow.episodes

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import timber.log.Timber
import xyz.stignarnia.common.extensions.nowUtcMillis
import xyz.stignarnia.repository.settings.SettingsRepository
import xyz.stignarnia.uiBase.utilities.extensions.SUBSCRIBE_STOP_TIMEOUT
import xyz.stignarnia.uiBase.utilities.extensions.findReplace
import xyz.stignarnia.uiBase.utilities.extensions.rethrowCancellation
import xyz.stignarnia.uiBase.viewmodel.ChannelsDelegate
import xyz.stignarnia.uiBase.viewmodel.DefaultChannelsDelegate
import xyz.stignarnia.uiModel.Episode
import xyz.stignarnia.uiModel.EpisodeBundle
import xyz.stignarnia.uiModel.IdTmdb
import xyz.stignarnia.uiModel.ProgressDateSelectionType.ALWAYS_ASK
import xyz.stignarnia.uiModel.ProgressPreviousEpisodesType
import xyz.stignarnia.uiModel.Show
import xyz.stignarnia.uiModel.Translation
import xyz.stignarnia.uiNavigation.java.NavigationArgs.ARG_OPTIONS
import xyz.stignarnia.uiShow.episodes.ShowDetailsEpisodesFragment.Options
import xyz.stignarnia.uiShow.episodes.cases.EpisodesAnnouncementsCase
import xyz.stignarnia.uiShow.episodes.cases.EpisodesLoadShowCase
import xyz.stignarnia.uiShow.episodes.cases.EpisodesMarkWatchedCase
import xyz.stignarnia.uiShow.episodes.cases.EpisodesRatingCase
import xyz.stignarnia.uiShow.episodes.cases.EpisodesSetEpisodeWatchedCase
import xyz.stignarnia.uiShow.episodes.cases.EpisodesSetSeasonWatchedCase
import xyz.stignarnia.uiShow.episodes.cases.EpisodesTranslationCase
import xyz.stignarnia.uiShow.episodes.recycler.EpisodeListItem
import xyz.stignarnia.uiShow.sections.seasons.helpers.SeasonsCache
import xyz.stignarnia.uiShow.sections.seasons.recycler.SeasonListItem
import java.time.ZonedDateTime
import javax.inject.Inject
import kotlin.properties.Delegates.notNull

@HiltViewModel
class ShowDetailsEpisodesViewModel
  @Inject
  constructor(
    savedStateHandle: SavedStateHandle,
    private val loadShowCase: EpisodesLoadShowCase,
    private val episodeWatchedCase: EpisodesSetEpisodeWatchedCase,
    private val seasonWatchedCase: EpisodesSetSeasonWatchedCase,
    private val ratingsCase: EpisodesRatingCase,
    private val translationCase: EpisodesTranslationCase,
    private val announcementsCase: EpisodesAnnouncementsCase,
    private val markWatchedCase: EpisodesMarkWatchedCase,
    private val seasonsCache: SeasonsCache,
    private val settingsRepository: SettingsRepository,
  ) : ViewModel(),
    ChannelsDelegate by DefaultChannelsDelegate() {
    private val seasonState = MutableStateFlow<SeasonListItem?>(null)
    private val episodesState = MutableStateFlow<List<EpisodeListItem>?>(null)
    private val initialLoadState = MutableStateFlow<Boolean?>(null)

    private var show by notNull<Show>()

    init {
      val (showId, seasonId) = savedStateHandle.get<Options>(ARG_OPTIONS)!!
      loadInitialData(showId, seasonId)
    }

    private fun loadInitialData(
      showId: IdTmdb,
      seasonId: IdTmdb,
    ) {
      viewModelScope.launch {
        this@ShowDetailsEpisodesViewModel.show = loadShowCase.loadDetails(showId)

        val seasons = seasonsCache.loadSeasons(showId)
        val season = seasons?.find { it.id == seasonId.id }
        if (seasons == null || season == null) {
          eventChannel.send(ShowDetailsEpisodesEvent.Finish)
          return@launch
        }
        val ratingSeason = ratingsCase.loadRating(showId, season.season)
        seasonState.value =
          season.copy(
            userRating = season.userRating.copy(ratingSeason),
          )

        delay(265) // Let enter transition animation complete peacefully.
        episodesState.value = season.episodes
        initialLoadState.value = true

        loadEpisodesRating().join()
        loadTranslations()
      }
    }

    fun loadEpisodesRating(): Job =
      viewModelScope.launch {
        val seasonItem = seasonState.value
        val episodeItems = episodesState.value ?: emptyList()

        seasonItem?.let {
          val updatedEpisodesItems =
            episodeItems
              .map { episodeItem ->
                async {
                  val ratingEpisode = ratingsCase.loadRating(show.ids.tmdb, episodeItem.episode)
                  episodeItem.copy(myRating = ratingEpisode)
                }
              }.awaitAll()
          val updatedSeasonItem =
            seasonItem.copy(
              episodes = updatedEpisodesItems,
            )
          seasonState.value = updatedSeasonItem
          episodesState.value = updatedEpisodesItems
          initialLoadState.value = false
        }
      }

    fun loadSeasonRating() {
      viewModelScope.launch {
        val seasonItem = seasonState.value
        seasonItem?.let {
          val ratingSeason = ratingsCase.loadRating(show.ids.tmdb, seasonItem.season)
          val updatedSeasonItem =
            seasonItem.copy(
              userRating = seasonItem.userRating.copy(ratingSeason),
            )
          seasonState.value = updatedSeasonItem
          initialLoadState.value = false
        }
      }
    }

    private suspend fun loadTranslations() {
      try {
        val season = seasonState.value?.season
        val episodes = episodesState.value?.toMutableList() ?: mutableListOf()
        val translations = translationCase.loadTranslations(season, show)

        if (translations.isEmpty() || episodes.isEmpty()) {
          return
        }

        translations.forEach { translation ->
          val episode = episodes.find { it.id == translation.ids.tmdb.id }
          episode?.let { ep ->
            if (translation.title.isNotBlank() || translation.overview.isNotBlank()) {
              val t = Translation(translation.title, translation.overview, translation.language)
              val withTranslation = ep.copy(translation = t)
              episodes.findReplace(withTranslation) { it.id == withTranslation.id }
            }
          }
        }

        val updatedSeason = seasonState.value?.copy(episodes = episodes, updatedAt = nowUtcMillis())
        updatedSeason?.let {
          val marked = markWatchedCase.markWatchedEpisodes(show, updatedSeason)
          seasonState.value = marked
          episodesState.value = marked.episodes
          initialLoadState.value = false
        }
      } catch (error: Throwable) {
        Timber.e(error)
        rethrowCancellation(error)
      }
    }

    fun onEpisodeCheck(
      episode: Episode,
      isChecked: Boolean,
    ) {
      if (!isChecked) {
        setEpisodeWatched(episode, false)
        return
      }
      // The previous-episodes question comes first and the date second, so the date picked applies to every episode marked.
      viewModelScope.launch {
        val season = seasonState.value?.season ?: return@launch
        val previousCount = episodeWatchedCase.loadUnwatchedPreviousEpisodes(EpisodeBundle(episode, season, show)).size
        when {
          previousCount == 0 -> {
            continueWithDate(episode, includePrevious = false)
          }

          else -> {
            when (settingsRepository.progressPreviousEpisodesType) {
              ProgressPreviousEpisodesType.ALWAYS_ASK -> {
                eventChannel.send(ShowDetailsEpisodesEvent.OpenPreviousEpisodesSelection(episode, previousCount))
              }

              ProgressPreviousEpisodesType.ALWAYS -> {
                continueWithDate(episode, includePrevious = true)
              }

              ProgressPreviousEpisodesType.NEVER -> {
                continueWithDate(episode, includePrevious = false)
              }
            }
          }
        }
      }
    }

    fun onPreviousEpisodesSelected(
      episode: Episode,
      includePrevious: Boolean,
    ) {
      viewModelScope.launch { continueWithDate(episode, includePrevious) }
    }

    private suspend fun continueWithDate(
      episode: Episode,
      includePrevious: Boolean,
    ) {
      if (settingsRepository.progressDateSelectionType == ALWAYS_ASK) {
        eventChannel.send(ShowDetailsEpisodesEvent.OpenEpisodeDateSelection(episode, includePrevious))
      } else {
        setEpisodeWatched(episode, true, includePrevious = includePrevious)
      }
    }

    fun setEpisodeWatched(
      episode: Episode,
      isChecked: Boolean,
      customDate: ZonedDateTime? = null,
      includePrevious: Boolean = false,
    ) {
      viewModelScope.launch {
        seasonState.value?.let {
          val bundle = EpisodeBundle(episode, it.season, show)
          val result = episodeWatchedCase.setEpisodeWatched(bundle, isChecked, customDate, includePrevious)
          refreshWatchedEpisodes()
          announcementsCase.refreshAnnouncements(show.ids.tmdb)
        }
      }
    }

    fun onSeasonChecked(
      season: SeasonListItem,
      isChecked: Boolean,
    ) {
      if (!isChecked) {
        setSeasonWatched(season, false)
        return
      }
      if (settingsRepository.progressDateSelectionType == ALWAYS_ASK) {
        viewModelScope.launch {
          val event = ShowDetailsEpisodesEvent.OpenSeasonDateSelection(season)
          eventChannel.send(event)
        }
      } else {
        setSeasonWatched(season, true)
      }
    }

    fun setSeasonWatched(
      season: SeasonListItem,
      isChecked: Boolean,
      customDate: ZonedDateTime? = null,
    ) {
      viewModelScope.launch {
        val result = seasonWatchedCase.setSeasonWatched(show, season.season, isChecked, customDate)
        refreshWatchedEpisodes()
        announcementsCase.refreshAnnouncements(show.ids.tmdb)
      }
    }

    fun openEpisodeDetails(episode: Episode) {
      val currentEpisode =
        episodesState.value?.find {
          it.season.number == episode.season && it.episode.number == episode.number
        }!!
      openEpisodeDetails(episode, currentEpisode.isWatched)
    }

    fun openEpisodeDetails(
      episode: Episode,
      isWatched: Boolean,
    ) {
      val currentSeason = seasonState.value?.season
      val currentEpisode =
        episodesState.value
          ?.find { it.season.number == episode.season && it.episode.number == episode.number }

      if (currentSeason == null || currentEpisode == null) {
        return
      }

      viewModelScope.launch {
        val episodeBundle =
          EpisodeBundle(
            episode = currentEpisode.episode,
            season = currentSeason,
            show = show,
          )
        eventChannel.send(ShowDetailsEpisodesEvent.OpenEpisodeDetails(episodeBundle, isWatched))
      }
    }

    fun openRateSeasonDialog() {
      viewModelScope.launch {
        seasonState.value?.season?.let {
          eventChannel.send(ShowDetailsEpisodesEvent.OpenRateSeason(show.ids.tmdb, it))
        }
      }
    }

    fun launchRefreshWatchedEpisodes() {
      viewModelScope.launch {
        refreshWatchedEpisodes()
      }
    }

    private suspend fun refreshWatchedEpisodes() {
      val season = seasonState.value?.copy()
      season?.let {
        val marked = markWatchedCase.markWatchedEpisodes(show, it)
        seasonState.value = marked
        episodesState.value = marked.episodes
        initialLoadState.value = false
        eventChannel.send(ShowDetailsEpisodesEvent.RequestWidgetsUpdate)
      }
    }

    private fun refreshSeasonsCache() {
      val cachedSeasons = seasonsCache.loadSeasons(show.ids.tmdb)?.toMutableList()
      val currentSeason = seasonState.value
      val currentEpisodes = episodesState.value
      val isSeasonLocal = seasonsCache.areSeasonsLocal(show.ids.tmdb)

      if (currentSeason != null && currentEpisodes != null) {
        cachedSeasons?.find { it.id == currentSeason.id }?.let { season ->
          val updated =
            currentSeason.copy(
              episodes = currentEpisodes,
              userRating = currentSeason.userRating,
            )
          cachedSeasons.findReplace(updated) { it.id == season.id }
          seasonsCache.setSeasons(show.ids.tmdb, cachedSeasons, isSeasonLocal)
        }
      }
    }

    override fun onCleared() {
      refreshSeasonsCache()
    }

    val uiState =
      combine(
        seasonState,
        episodesState,
        initialLoadState,
      ) { s2, s3, s4 ->
        ShowDetailsEpisodesUiState(
          season = s2,
          episodes = s3,
          isInitialLoad = s4,
        )
      }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(SUBSCRIBE_STOP_TIMEOUT),
        initialValue = ShowDetailsEpisodesUiState(),
      )
  }
