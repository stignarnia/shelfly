package xyz.stignarnia.common.extensions

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ComparatorExtensionsTest {
  private class Item

  @Test
  fun `Should order the same items consistently within one comparator`() {
    val items = List(50) { Item() }
    val comparator = randomOrderComparator<Item>()

    val expected = items.sortedWith(comparator)

    repeat(20) {
      assertThat(items.shuffled().sortedWith(comparator)).containsExactlyElementsIn(expected).inOrder()
    }
  }

  @Test
  fun `Should sort long lists without breaking the comparator contract`() {
    val items = List(500) { Item() }

    repeat(200) {
      assertThat(items.sortedWith(randomOrderComparator())).containsExactlyElementsIn(items)
    }
  }
}
