package xyz.stignarnia.uiProgress.main

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import xyz.stignarnia.repository.settings.SettingsRepository
import xyz.stignarnia.uiBase.events.EventsManager
import xyz.stignarnia.uiBase.events.ReloadData
import xyz.stignarnia.uiBase.utilities.events.Event
import xyz.stignarnia.uiBase.utilities.events.MessageEvent
import xyz.stignarnia.uiBase.utilities.extensions.SUBSCRIBE_STOP_TIMEOUT
import xyz.stignarnia.uiBase.viewmodel.ChannelsDelegate
import xyz.stignarnia.uiBase.viewmodel.DefaultChannelsDelegate
import xyz.stignarnia.uiModel.CalendarMode
import xyz.stignarnia.uiModel.Episode
import xyz.stignarnia.uiModel.EpisodeBundle
import xyz.stignarnia.uiModel.ProgressDateSelectionType
import xyz.stignarnia.uiModel.ProgressPreviousEpisodesType
import xyz.stignarnia.uiModel.Show
import xyz.stignarnia.uiProgress.R
import xyz.stignarnia.uiProgress.main.cases.ProgressMainEpisodesCase
import java.time.ZonedDateTime
import javax.inject.Inject
import xyz.stignarnia.uiBase.events.Event as EventSync

@HiltViewModel
class ProgressMainViewModel
  @Inject
  constructor(
    private val episodesCase: ProgressMainEpisodesCase,
    private val eventsManager: EventsManager,
    private val settingsRepository: SettingsRepository,
  ) : ViewModel(),
    ChannelsDelegate by DefaultChannelsDelegate() {
    private val timestampState = MutableStateFlow<Long?>(null)
    private val searchQueryState = MutableStateFlow<String?>(null)
    private val calendarModeState = MutableStateFlow<CalendarMode?>(null)
    private val scrollState = MutableStateFlow<Event<Boolean>?>(null)

    private var calendarMode = CalendarMode.PRESENT_FUTURE

    init {
      viewModelScope.launch {
        eventsManager.events.collect { onEvent(it) }
      }
    }

    fun loadProgress() {
      viewModelScope.launch {
        timestampState.value = System.currentTimeMillis()
        calendarModeState.value = calendarMode
      }
    }

    fun onSearchQuery(searchQuery: String?) {
      searchQueryState.value = searchQuery ?: ""
    }

    fun onEpisodeDetails(
      show: Show,
      episode: Episode,
    ) {
      viewModelScope.launch {
        val isWatched = episodesCase.isWatched(show, episode)
        eventChannel.send(
          OpenEpisodeDetails(
            show = show,
            episode = episode,
            isWatched = isWatched,
          ),
        )
      }
    }

    fun toggleCalendarMode() {
      calendarMode =
        when (calendarMode) {
          CalendarMode.PRESENT_FUTURE -> CalendarMode.RECENTS
          CalendarMode.RECENTS -> CalendarMode.PRESENT_FUTURE
        }
      calendarModeState.value = calendarMode
    }

    /**
     * Starts marking [bundle] watched from the Progress or Calendar tab.
     *
     * The previous-episodes question comes first and the date second, so the date picked applies to every episode marked.
     * Each step is skipped when its setting answers it already.
     */
    fun onEpisodeChecked(bundle: EpisodeBundle) {
      viewModelScope.launch {
        if (!bundle.episode.hasAired(bundle.season)) {
          messageChannel.send(MessageEvent.Info(R.string.errorEpisodeNotAired))
          return@launch
        }
        val previousCount = episodesCase.loadUnwatchedPreviousEpisodes(bundle).size
        when {
          previousCount == 0 -> {
            continueWithDate(bundle, includePrevious = false)
          }

          else -> {
            when (settingsRepository.progressPreviousEpisodesType) {
              ProgressPreviousEpisodesType.ALWAYS_ASK -> eventChannel.send(OpenPreviousEpisodesSelection(bundle, previousCount))
              ProgressPreviousEpisodesType.ALWAYS -> continueWithDate(bundle, includePrevious = true)
              ProgressPreviousEpisodesType.NEVER -> continueWithDate(bundle, includePrevious = false)
            }
          }
        }
      }
    }

    fun onPreviousEpisodesSelected(
      bundle: EpisodeBundle,
      includePrevious: Boolean,
    ) {
      viewModelScope.launch { continueWithDate(bundle, includePrevious) }
    }

    private suspend fun continueWithDate(
      bundle: EpisodeBundle,
      includePrevious: Boolean,
    ) {
      when (settingsRepository.progressDateSelectionType) {
        ProgressDateSelectionType.ALWAYS_ASK -> eventChannel.send(OpenDateSelection(bundle, includePrevious))
        ProgressDateSelectionType.NOW -> setWatchedEpisode(bundle, includePrevious)
      }
    }

    fun setWatchedEpisode(
      bundle: EpisodeBundle,
      includePrevious: Boolean,
      customDate: ZonedDateTime? = null,
    ) {
      viewModelScope.launch {
        if (!bundle.episode.hasAired(bundle.season)) {
          messageChannel.send(MessageEvent.Info(R.string.errorEpisodeNotAired))
          return@launch
        }
        episodesCase.setEpisodeWatched(bundle, includePrevious, customDate)
        timestampState.value = System.currentTimeMillis()
        scrollState.value = Event(false)
      }
    }

    private fun onEvent(event: EventSync) {
      if (event is ReloadData) {
        loadProgress()
      }
    }

    val uiState =
      combine(
        timestampState,
        searchQueryState,
        calendarModeState,
        scrollState,
      ) { s1, s2, s3, s4 ->
        ProgressMainUiState(
          timestamp = s1,
          searchQuery = s2,
          calendarMode = s3,
          resetScroll = s4,
        )
      }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(SUBSCRIBE_STOP_TIMEOUT),
        initialValue = ProgressMainUiState(),
      )
  }
