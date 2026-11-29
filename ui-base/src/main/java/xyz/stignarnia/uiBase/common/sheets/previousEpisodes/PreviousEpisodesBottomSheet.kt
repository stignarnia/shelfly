package xyz.stignarnia.uiBase.common.sheets.previousEpisodes

import android.os.Bundle
import android.os.Parcelable
import android.view.View
import androidx.fragment.app.setFragmentResult
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.parcelize.Parcelize
import xyz.stignarnia.uiBase.BaseBottomSheetFragment
import xyz.stignarnia.uiBase.R
import xyz.stignarnia.uiBase.databinding.ViewPreviousEpisodesBinding
import xyz.stignarnia.uiBase.utilities.TipsHost
import xyz.stignarnia.uiBase.utilities.extensions.onClick
import xyz.stignarnia.uiBase.utilities.extensions.visibleIf
import xyz.stignarnia.uiBase.utilities.viewBinding
import xyz.stignarnia.uiModel.Tip.PREVIOUS_EPISODES_DEFAULTS
import xyz.stignarnia.uiNavigation.java.NavigationArgs.ARG_OPTIONS

/**
 * Asks whether marking an episode watched should also mark the unwatched episodes before it.
 *
 * Shown ahead of the date selection, so whichever date is picked there applies to every episode marked.
 */
@AndroidEntryPoint
class PreviousEpisodesBottomSheet : BaseBottomSheetFragment(R.layout.view_previous_episodes) {
  companion object {
    const val REQUEST_PREVIOUS_EPISODES = "REQUEST_PREVIOUS_EPISODES"
    const val RESULT_PREVIOUS_EPISODES = "RESULT_PREVIOUS_EPISODES"

    fun createBundle(previousCount: Int): Bundle =
      Bundle().apply {
        putInt(ARG_OPTIONS, previousCount)
      }
  }

  private val binding by viewBinding(ViewPreviousEpisodesBinding::bind)
  private val previousCount by lazy { requireArguments().getInt(ARG_OPTIONS) }

  override fun getTheme(): Int = R.style.CustomBottomSheetDialog

  override fun onViewCreated(
    view: View,
    savedInstanceState: Bundle?,
  ) {
    super.onViewCreated(view, savedInstanceState)
    setupView()
    setupTip()
  }

  private fun setupView() {
    with(binding) {
      subtitle.text = resources.getQuantityString(R.plurals.textPreviousEpisodesDescription, previousCount, previousCount)
      cancelButton.onClick { closeSheet() }
      markPreviousButton.onClick { onSelected(Result.MarkPrevious) }
      onlyThisButton.onClick { onSelected(Result.OnlyThis) }
    }
  }

  private fun setupTip() {
    val isShown = (requireActivity() as TipsHost).isTipShown(PREVIOUS_EPISODES_DEFAULTS)
    with(binding) {
      defaultsTipText.visibleIf(!isShown)
      defaultsTipOkButton.visibleIf(!isShown)
      if (!isShown) {
        defaultsTipOkButton.onClick {
          (requireActivity() as TipsHost).setTipShow(PREVIOUS_EPISODES_DEFAULTS)
          setupTip()
        }
      }
    }
  }

  private fun onSelected(result: Result) {
    closeSheet()
    setFragmentResult(
      requestKey = REQUEST_PREVIOUS_EPISODES,
      result =
        Bundle().apply {
          putParcelable(RESULT_PREVIOUS_EPISODES, result)
        },
    )
  }

  sealed interface Result : Parcelable {
    @Parcelize
    data object MarkPrevious : Result

    @Parcelize
    data object OnlyThis : Result
  }
}
