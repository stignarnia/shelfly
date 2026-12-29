package xyz.stignarnia.common.extensions

import java.util.IdentityHashMap
import kotlin.random.Random

/**
 * A random order that stays the same for the whole of one sort.
 *
 * Drawing a new number on every comparison breaks the Comparator contract, and sorting a long enough list then throws.
 */
fun <T> randomOrderComparator(): Comparator<T> {
  val keys = IdentityHashMap<T, Int>()
  return compareBy { keys.getOrPut(it) { Random.nextInt() } }
}
