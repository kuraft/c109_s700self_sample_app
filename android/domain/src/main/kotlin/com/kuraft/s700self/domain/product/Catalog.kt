package com.kuraft.s700self.domain.product

data class Catalog(val featured: List<Product>, val all: List<Product>) {
    /** How the recommendations are laid out on the first screen: rows of one wide tile or two tiles. */
    val featuredRows: List<List<Product>> get() = FeaturedLayout.rowsOf(featured)

    companion object {
        const val MAX_FEATURED = 4

        fun of(products: List<Product>): Catalog {
            val sorted = products.sortedWith(compareBy<Product> { it.sortOrder }.thenBy { it.name })
            val featured = sorted.filter { it.featured }.sortedBy { it.featuredSlot }.take(MAX_FEATURED)
            return Catalog(featured = featured, all = sorted)
        }
    }
}

/**
 * The two layouts: four recommendations as 2×2, three as one wide tile on top
 * of two. Fewer than three follow the same rule: an odd count puts the first one alone, full width.
 */
enum class FeaturedLayout(val slots: Int) {
    Grid2x2(4),
    WideTop3(3);

    fun <T> rows(items: List<T>): List<List<T>> = when (this) {
        Grid2x2 -> items.take(slots).chunked(2)
        WideTop3 -> items.take(slots).let { if (it.isEmpty()) emptyList() else listOf(it.take(1)) + it.drop(1).chunked(2) }
    }

    companion object {
        /** The layout the customer sees for this many recommendations. */
        fun forCount(count: Int): FeaturedLayout = if (count % 2 == 1) WideTop3 else Grid2x2

        fun <T> rowsOf(items: List<T>): List<List<T>> = forCount(items.size).rows(items)
    }
}
