package xyz.stignarnia.repository

import xyz.stignarnia.uiModel.EpisodeBundle
import xyz.stignarnia.uiModel.Season

/**
 * The aired, unwatched episodes that come before [target] in the show's running order, oldest first.
 *
 * Specials sit outside that order, so they are never counted, and a special as the target has nothing before it.
 * An episode that has not aired yet is skipped rather than marked, the same rule the check button applies to the target itself.
 */
fun findUnwatchedPreviousEpisodes(
  target: EpisodeBundle,
  seasons: List<Season>,
  watchedEpisodeIds: Collection<Long>,
): List<EpisodeBundle> {
  val (episode, season, show) = target
  if (season.isSpecial()) return emptyList()

  val watched = watchedEpisodeIds.toSet()
  return seasons
    .filter { !it.isSpecial() && it.number <= season.number }
    .sortedBy { it.number }
    .flatMap { previousSeason ->
      previousSeason.episodes
        .filter { previousSeason.number < season.number || it.number < episode.number }
        .filter { !watched.contains(it.ids.tmdb.id) && it.hasAired(previousSeason) }
        .sortedBy { it.number }
        .map { EpisodeBundle(it, previousSeason, show) }
    }
}
