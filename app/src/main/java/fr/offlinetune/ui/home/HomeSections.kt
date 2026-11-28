package fr.offlinetune.ui.home

/** The sections the home screen can show, in their default order. */
enum class HomeSection(val title: String) {
    RESUME("Reprendre"),
    FAVORITES("Favoris"),
    RECENT("Récents"),
    MOST("Plus écoutés"),
    NEVER("Jamais écoutés"),
    PLAYLISTS("Mes playlists"),
    FOR_YOU("For you"),
}

/** Sections in the user's saved order: unknown names ignored, sections added since come last, hidden ones left out. */
fun orderedSections(order: List<String>, hidden: Set<String>): List<HomeSection> {
    val known = order.mapNotNull { n -> HomeSection.entries.firstOrNull { it.name == n } }.distinct()
    return (known + HomeSection.entries.filter { it !in known }).filter { it.name !in hidden }
}

/** « For you » songs for the home carousel: all suggestion rows flattened, each song once (they are list keys). */
fun forYouHits(rows: List<fr.offlinetune.core.search.RecRow>, n: Int): List<fr.offlinetune.core.search.ProviderHit> =
    rows.filterIsInstance<fr.offlinetune.core.search.RecRow.Tracks>().flatMap { it.hits }.distinctBy { it.url }.take(n)
