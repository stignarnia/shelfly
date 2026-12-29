package xyz.stignarnia.uiMyMovies.common.recycler

import android.view.ViewGroup
import androidx.recyclerview.widget.AsyncListDiffer
import androidx.recyclerview.widget.RecyclerView
import xyz.stignarnia.uiBase.BaseMovieAdapter
import xyz.stignarnia.uiBase.common.ListViewMode
import xyz.stignarnia.uiBase.common.ListViewMode.LIST_NORMAL
import xyz.stignarnia.uiModel.SortOrder
import xyz.stignarnia.uiModel.SortType
import xyz.stignarnia.uiMyMovies.common.recycler.CollectionListItem.FiltersItem
import xyz.stignarnia.uiMyMovies.common.recycler.CollectionListItem.MovieItem
import xyz.stignarnia.uiMyMovies.common.views.CollectionMovieFiltersView
import xyz.stignarnia.uiMyMovies.common.views.CollectionMovieView

class CollectionAdapter(
  listChangeListener: () -> Unit,
  private val itemClickListener: (CollectionListItem) -> Unit,
  private val itemLongClickListener: (CollectionListItem) -> Unit,
  private val sortChipClickListener: (SortOrder, SortType) -> Unit,
  private val upcomingChipClickListener: () -> Unit,
  private val genreChipClickListener: () -> Unit,
  private val missingImageListener: (CollectionListItem, Boolean) -> Unit,
  private val missingTranslationListener: (CollectionListItem) -> Unit,
  private val upcomingChipVisible: Boolean = true,
) : BaseMovieAdapter<CollectionListItem>(
    listChangeListener = listChangeListener,
  ) {
  companion object {
    private const val VIEW_TYPE_SHOW = 1
    private const val VIEW_TYPE_FILTERS = 2
  }

  override val asyncDiffer = AsyncListDiffer(this, CollectionItemDiffCallback())

  var listViewMode: ListViewMode = LIST_NORMAL
    set(value) {
      field = value
      notifyItemRangeChanged(0, asyncDiffer.currentList.size)
    }

  override fun onCreateViewHolder(
    parent: ViewGroup,
    viewType: Int,
  ) = when (viewType) {
    VIEW_TYPE_SHOW -> {
      BaseViewHolder(
        when (listViewMode) {
          LIST_NORMAL -> CollectionMovieView(parent.context)
        }.apply {
          itemClickListener = this@CollectionAdapter.itemClickListener
          itemLongClickListener = this@CollectionAdapter.itemLongClickListener
          missingImageListener = this@CollectionAdapter.missingImageListener
          missingTranslationListener = this@CollectionAdapter.missingTranslationListener
        },
      )
    }

    VIEW_TYPE_FILTERS -> {
      BaseViewHolder(
        CollectionMovieFiltersView(parent.context).apply {
          onSortChipClicked = this@CollectionAdapter.sortChipClickListener
          onFilterUpcomingClicked = this@CollectionAdapter.upcomingChipClickListener
          onGenreChipClicked = this@CollectionAdapter.genreChipClickListener
          isUpcomingChipVisible = upcomingChipVisible
        },
      )
    }

    else -> {
      throw IllegalStateException()
    }
  }

  override fun onBindViewHolder(
    holder: RecyclerView.ViewHolder,
    position: Int,
  ) {
    when (val item: CollectionListItem = asyncDiffer.currentList[position]) {
      is FiltersItem -> {
        (holder.itemView as CollectionMovieFiltersView).bind(item, listViewMode)
      }

      is MovieItem -> {
        when (listViewMode) {
          LIST_NORMAL -> (holder.itemView as CollectionMovieView).bind(item)
        }
      }
    }
  }

  override fun getItemViewType(position: Int) =
    when (asyncDiffer.currentList[position]) {
      is MovieItem -> VIEW_TYPE_SHOW
      is FiltersItem -> VIEW_TYPE_FILTERS
      else -> throw IllegalStateException()
    }
}
