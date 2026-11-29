package xyz.stignarnia.uiModel

import androidx.annotation.StringRes

enum class Tip(
  @param:StringRes val textResId: Int,
) {
  MENU_MODES(R.string.textTipBottomModeMenu),
  MENU_DISCOVER(R.string.textTipDiscover),
  MENU_MY_SHOWS(R.string.textTipMyShows),
  SHOW_DETAILS_GALLERY(R.string.textTipShowDetailsGallery),
  PERSON_DETAILS_GALLERY(R.string.textTipShowDetailsGallery),
  WATCHLIST_ITEM_PIN(R.string.textTipWatchlistPinItem),
  LIST_ITEM_SWIPE_DELETE(R.string.textTipListSwipeToDelete),
  DATE_SELECTION_DEFAULTS(R.string.textTipDefaultOption),
  PREVIOUS_EPISODES_DEFAULTS(R.string.textTipDefaultOption),
  RATINGS_OMDB_KEY(R.string.textTipRatingsOmdbKey),
}
