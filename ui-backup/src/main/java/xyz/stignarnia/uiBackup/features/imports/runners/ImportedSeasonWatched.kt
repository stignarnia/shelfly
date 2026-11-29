package xyz.stignarnia.uiBackup.features.imports.runners

import xyz.stignarnia.uiBackup.model.BackupEpisode
import xyz.stignarnia.uiModel.Season

/**
 * Whether a season counts as watched once an import has marked its episodes.
 *
 * It is the test EpisodesManager applies when an episode is set: every TMDB episode of the season watched, whether it already was or the backup marks it now.
 * The backup's own episode count is deliberately not compared - a Trakt-numbered Showly export splits double episodes that TMDB merges, so its count never matched even with every TMDB episode watched.
 */
internal fun isImportedSeasonWatched(
  season: Season,
  backupEpisodes: List<BackupEpisode>,
  watchedEpisodeIds: Collection<Long>,
): Boolean =
  season.episodes.isNotEmpty() &&
    season.episodes.all { episode ->
      watchedEpisodeIds.contains(episode.ids.tmdb.id) ||
        backupEpisodes.any { it.seasonNumber == season.number && it.episodeNumber == episode.number }
    }
